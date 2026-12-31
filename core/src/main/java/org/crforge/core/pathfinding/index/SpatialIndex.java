/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.index;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.math.FixedMath;

/**
 * The per-tick bucket index that answers "which entities are near this point".
 *
 * <p>The arena is covered by square buckets of 1024 game units, sized from the arena's cell counts
 * as {@code (cells * 500 + 1023) / 1024} each way, which gives 18 by 32 buckets for the standard
 * arena. Bucket {@code (cx, cy)} is entry {@code width * cy + cx}.
 *
 * <p>An entity joins every bucket its collision square touches; a moving entity's square is widened
 * by half a cell (250 units) so a query still finds it after it has stepped, and an entity with a
 * collision radius below one is not indexed at all. The index is rebuilt from the entity list in
 * creation order at the start of every tick, before any component pass runs, and cleared at the end
 * of the tick. Bucket membership is therefore fixed for the whole tick while the geometric tests
 * read live positions.
 *
 * <p>Each entity put in the index is given a slot, its place in the order the entities were put in,
 * and the buckets hold slots. A query marks the slots it has seen in a word array, one bit a slot,
 * so it tells an entity it has already met in an earlier bucket from a bit test.
 *
 * <p>The circle and box query ({@link #query(SpatialQuery)}) does not walk the buckets while every
 * entity was put in once, as a rebuild does: it tests each entity once, by slot, and sorts the
 * accepted ones into the order the walk would have met them in (see {@link #scan}). The answer is
 * the same list; the other queries walk the buckets.
 *
 * <p>The buckets themselves are filled late. Putting an entity in notes its slot and its bucket
 * columns and rows; the buckets get their slots when a query first walks them, or when an entity is
 * put in a second time. Most steps of a battle ask only queries that go by slot, and their buckets
 * are never filled. What a bucket holds when it is walked is what it would hold had each entity
 * gone into it as it was put in.
 *
 * <p>Results come from a pool of ten lists. A query takes one and answers null when the pool is
 * empty; the caller returns the list with {@link #release(List)} when it is done with it.
 *
 * <p>The class is not thread safe.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "Bucket layout, insertion margin, bucket visiting order, the seen mark, the type mask,"
            + " the team rule and both kings-last orderings agree with the reference line for"
            + " line; the walks of the reference battles hold the circle query, with several"
            + " movers at once in the random battles. The box query of a shaped area effect, a"
            + " building by its square and anything else by its circle after the filter, is held"
            + " by the reference battle evo_babydragon_vs_musketeer and SpatialIndexTest.")
public final class SpatialIndex {

  /** Bucket edge length in game units; the bucket of a coordinate is that coordinate shifted. */
  public static final int BUCKET_UNITS = 1024;

  /** Shift that turns a game-unit coordinate into a bucket coordinate. */
  public static final int BUCKET_SHIFT = 10;

  /** Number of result lists a query may hold at once. */
  public static final int RESULT_LIST_POOL_SIZE = 10;

  /** Extra reach, in game units, given to an entity whose movement component is active. */
  public static final int MOVING_ENTITY_MARGIN = 250;

  /** Side value that stands for a neutral entity, which forms a team of its own. */
  public static final int NEUTRAL_SIDE = 100;

  /** Size of the bucket grid covering the arena. */
  public record Dimensions(int wide, int high) {}

  private final int width;
  private final int high;

  /** No slots: every bucket's array until an insert fills the bucket. */
  private static final int[] NO_SLOTS = new int[0];

  /**
   * The buckets, entry {@code width * cy + cx}, each the slots of its entities in insertion order:
   * the first {@code bucketSizes[entry]} of the array are in use.
   */
  private final int[][] buckets;

  /** How many slots each bucket holds. */
  private final int[] bucketSizes;

  /**
   * The entities put in the index since the last clear, by slot: the first {@code entityCount} are
   * in use, each entity once.
   */
  private GridEntity[] entities = new GridEntity[16];

  private int entityCount;

  /**
   * Per slot, the bucket columns its entity was put in, bit {@code cx} for column {@code cx}, and
   * the bucket rows, bit {@code cy} for row {@code cy}: the entity is in every bucket of those
   * columns and rows, and in no other. Both are zero for an entity that lies off the arena.
   */
  private long[] slotColumns = new long[16];

  private long[] slotRows = new long[16];

  /**
   * True while every entity in the index was put in once since the last clear. Each bucket then
   * holds its slots in ascending order, which is what lets a query go through the slots instead of
   * the buckets (see {@link #scan}).
   */
  private boolean insertedOnce = true;

  /**
   * Whether an entity's slot goes into its buckets as the entity is put in. False on an arena whose
   * bucket columns fit in a word: the entity's columns and rows are noted, and the buckets are
   * filled from them when they are first needed (see {@link #fillBuckets()}).
   */
  private final boolean fillsAtOnce;

  /**
   * Whether the buckets hold the slot of every entity put in since the last clear. While false the
   * entities' slots, columns and rows alone say what is in the index.
   */
  private boolean bucketsFilled;

  /**
   * The accepted slots of a query that goes through the slots, each under the bucket the walk would
   * first meet it in: that bucket's column, then its row, then the slot, from the highest bits
   * down.
   */
  private long[] scanKeys = new long[16];

  /**
   * The words a query marks the slots it has seen in, one bit a slot, kept between queries; {@code
   * marksTaken} while a query uses them, so a query run from within another's filter takes words of
   * its own.
   */
  private long[] marks = new long[1];

  private boolean marksTaken;

  /**
   * The entries of the buckets that hold an entity, in the order they were first filled, so a clear
   * empties only those: {@code filledCount} of them are in use.
   */
  private final int[] filled;

  private int filledCount;

  /**
   * One word per bucket column: bit {@code cy} is set while bucket {@code (cx, cy)} holds an
   * entity, so a query visits only the buckets that do, in the same ascending order.
   */
  private final long[] occupied;

  /** Number of result lists still available to a query. */
  private int freeResultLists = RESULT_LIST_POOL_SIZE;

  /**
   * True once at least one entity with a collision radius has been inserted since the last clear.
   */
  private boolean populated;

  /** Creates an empty index covering an arena of the given size in routing cells. */
  public SpatialIndex(int cellsWide, int cellsHigh) {
    Dimensions dimensions = dimensions(cellsWide, cellsHigh);
    this.width = dimensions.wide();
    this.high = dimensions.high();
    if (high > Long.SIZE) {
      throw new IllegalArgumentException(
          "an arena of " + high + " bucket rows; the index keeps at most " + Long.SIZE);
    }
    this.buckets = new int[width * high][];
    Arrays.fill(buckets, NO_SLOTS);
    this.bucketSizes = new int[width * high];
    this.filled = new int[width * high];
    this.occupied = new long[width];
    this.fillsAtOnce = width > Long.SIZE;
    this.bucketsFilled = fillsAtOnce;
  }

  /**
   * Bucket counts for an arena of the given size in routing cells: the arena's extent in game units
   * rounded up to whole buckets.
   */
  public static Dimensions dimensions(int cellsWide, int cellsHigh) {
    return new Dimensions(
        (cellsWide * 500 + BUCKET_UNITS - 1) >> BUCKET_SHIFT,
        (cellsHigh * 500 + BUCKET_UNITS - 1) >> BUCKET_SHIFT);
  }

  /**
   * Team of an entity as every team comparison in the targeting code computes it: a neutral entity
   * forms team 2, everything else belongs to team {@code side & 1}.
   */
  public static int team(GridEntity entity) {
    return entity.getSide() == NEUTRAL_SIDE ? 2 : entity.getSide() & 1;
  }

  /** Number of buckets across the arena's width. */
  public int getWidth() {
    return width;
  }

  /** Number of buckets along the arena's length. */
  public int getHigh() {
    return high;
  }

  /** True once an entity with a collision radius has been inserted since the last clear. */
  public boolean isPopulated() {
    return populated;
  }

  /**
   * Puts one entity into every bucket its collision square touches. An entity with a collision
   * radius below one is skipped; a moving entity's square is widened by {@link
   * #MOVING_ENTITY_MARGIN}. An entity put in again before a clear keeps its slot, so a query still
   * answers it once.
   *
   * <p>The entity's slot goes into those buckets at once only when the buckets are already filled;
   * otherwise its columns and rows are noted and {@link #fillBuckets()} puts it in later. An entity
   * put in a second time fills the buckets first, so that they hold the entities put in before it,
   * and then goes into the buckets of where it stands now, after them.
   */
  public void insert(GridEntity entity) {
    int radius = entity.getCollisionRadius();
    if (radius < 1) {
      return;
    }
    int known = entityCount;
    int slot = slotOf(entity);
    if (slot < known) {
      insertedOnce = false;
      fillBuckets();
    }
    int margin = entity.isMovementActive() ? radius + MOVING_ENTITY_MARGIN : radius;
    int xLow = (entity.getX() - margin) >> BUCKET_SHIFT;
    int xHigh = (entity.getX() + margin) >> BUCKET_SHIFT;
    int yLow = (entity.getY() - margin) >> BUCKET_SHIFT;
    int yHigh = (entity.getY() + margin) >> BUCKET_SHIFT;
    if (slot == known) {
      // The columns and rows the loop below fills, as bits; none when the square is off the arena.
      long columns = xLow <= xHigh && yLow <= yHigh ? span(xLow, xHigh, width) : 0;
      long rows = columns != 0 ? span(yLow, yHigh, high) : 0;
      slotColumns[slot] = rows != 0 ? columns : 0;
      slotRows[slot] = rows;
    }
    if (bucketsFilled && xLow <= xHigh && yLow <= yHigh) {
      for (int cx = xLow; cx <= xHigh; cx++) {
        if (cx < 0 || cx >= width) {
          continue;
        }
        for (int cy = yLow; cy <= yHigh; cy++) {
          if (cy < 0 || cy >= high) {
            continue;
          }
          addToBucket(cx, cy, slot);
        }
      }
    }
    populated = true;
  }

  /** Adds a slot at the end of bucket {@code (cx, cy)}. */
  private void addToBucket(int cx, int cy, int slot) {
    int entry = width * cy + cx;
    int size = bucketSizes[entry];
    if (size == 0) {
      filled[filledCount++] = entry;
      occupied[cx] |= 1L << cy;
    }
    if (size == buckets[entry].length) {
      buckets[entry] = Arrays.copyOf(buckets[entry], Math.max(4, 2 * size));
    }
    buckets[entry][size] = slot;
    bucketSizes[entry] = size + 1;
  }

  /**
   * Fills the buckets, if they are not filled yet, with the entities put in so far: each slot in
   * turn into the buckets of its columns and rows, by ascending column and then row, which is the
   * order in which the entities were put in and the buckets each went into. A query that walks the
   * buckets asks for it first.
   */
  private void fillBuckets() {
    if (bucketsFilled) {
      return;
    }
    bucketsFilled = true;
    for (int slot = 0; slot < entityCount; slot++) {
      long slotsRows = slotRows[slot];
      for (long columns = slotColumns[slot]; columns != 0; columns &= columns - 1) {
        int cx = Long.numberOfTrailingZeros(columns);
        for (long rows = slotsRows; rows != 0; rows &= rows - 1) {
          addToBucket(cx, Long.numberOfTrailingZeros(rows), slot);
        }
      }
    }
  }

  /**
   * The slot of an entity: the one it was given when it was first put in since the last clear, else
   * the next. The index holds a few entities, so looking through them is cheaper than a map.
   */
  private int slotOf(GridEntity entity) {
    for (int slot = 0; slot < entityCount; slot++) {
      if (entities[slot] == entity) {
        return slot;
      }
    }
    if (entityCount == entities.length) {
      entities = Arrays.copyOf(entities, 2 * entityCount);
      slotColumns = Arrays.copyOf(slotColumns, 2 * entityCount);
      slotRows = Arrays.copyOf(slotRows, 2 * entityCount);
    }
    entities[entityCount] = entity;
    return entityCount++;
  }

  /** Empties every bucket: only those an insert filled hold anything. Every slot is free again. */
  public void clear() {
    for (int i = 0; i < filledCount; i++) {
      bucketSizes[filled[i]] = 0;
      occupied[filled[i] % width] = 0;
    }
    filledCount = 0;
    Arrays.fill(entities, 0, entityCount, null);
    entityCount = 0;
    insertedOnce = true;
    bucketsFilled = fillsAtOnce;
    populated = false;
  }

  /** Empties every bucket and inserts the given entities in the order they are listed. */
  public void rebuild(List<GridEntity> entities) {
    clear();
    for (GridEntity entity : entities) {
      insert(entity);
    }
  }

  /** Returns a result list to the pool so a later query can use it. */
  public void release(List<GridEntity> result) {
    if (result != null) {
      freeResultLists++;
    }
  }

  /**
   * Answers the entities accepted by the given query, in bucket order with x outer and y inner and
   * each bucket in insertion order, each entity at most once. Crown towers are moved to the end
   * when the query asks for it. Answers null when no result list is free.
   */
  public List<GridEntity> query(SpatialQuery query) {
    if (freeResultLists <= 0) {
      return null;
    }
    freeResultLists--;
    List<GridEntity> result = new ArrayList<>();
    int xLow = (query.x() - query.radius()) >> BUCKET_SHIFT;
    int xHigh = (query.x() + query.radius()) >> BUCKET_SHIFT;
    int yLow = (query.y() - query.radius()) >> BUCKET_SHIFT;
    int yHigh = (query.y() + query.radius()) >> BUCKET_SHIFT;
    if (xLow > xHigh || yLow > yHigh) {
      return result;
    }
    long rowRange = span(yLow, yHigh, high);
    if (insertedOnce && width <= Long.SIZE) {
      // Every entity once, by slot: the same answer in the same order as the walk below.
      scan(query, span(xLow, xHigh, width), rowRange, result);
      if (!result.isEmpty() && query.kingsLast()) {
        moveKingsLast(result);
      }
      return result;
    }
    fillBuckets();
    long[] seen = takeMarks();
    try {
      for (int cx = Math.max(xLow, 0), lastCx = Math.min(xHigh, width - 1); cx <= lastCx; cx++) {
        // The column's buckets in range that hold an entity, by ascending row.
        for (long rows = occupied[cx] & rowRange; rows != 0; rows &= rows - 1) {
          int entry = width * Long.numberOfTrailingZeros(rows) + cx;
          int[] slots = buckets[entry];
          for (int i = 0, size = bucketSizes[entry]; i < size; i++) {
            int slot = slots[i];
            // The reference marks only an accepted entity and tests a rejected one again in its
            // next bucket. The tests read the entity's type, team and position and the query
            // alone, none of which a query changes, so the second test answers as the first: every
            // entity met is marked here, and tested once.
            if (marked(seen, slot)) {
              continue;
            }
            mark(seen, slot);
            GridEntity entity = entities[slot];
            if (query.typeMask() >= 1 && ((query.typeMask() >>> entity.getType()) & 1) == 0) {
              continue;
            }
            if (query.excludeTeam() != -1 && team(entity) == query.excludeTeam()) {
              continue;
            }
            if (!accepts(entity, query)) {
              continue;
            }
            result.add(entity);
          }
        }
      }
    } finally {
      returnMarks(seen);
    }
    if (!result.isEmpty() && query.kingsLast()) {
      moveKingsLast(result);
    }
    return result;
  }

  /**
   * Answers a query by going through the slots instead of the buckets, with the same entities in
   * the same order as the walk over the buckets gives.
   *
   * <p>An entity is in every bucket of its columns and rows, and the query covers every bucket of
   * its own, so the buckets they share are a rectangle too. The walk goes by ascending column, then
   * ascending row, so it first meets the entity in the rectangle's lowest column and, there, its
   * lowest row. Within one bucket it meets the slots in ascending order, since every entity was put
   * in once. The accepted entities sorted by that first column, then that first row, then the slot
   * are therefore in the walk's order.
   *
   * <p>The index holds a few entities, each in several buckets, so this tests each entity once
   * where the walk meets most of them several times.
   *
   * @param query the query
   * @param columns the bucket columns the query covers, as bits, cut to the arena
   * @param rows the bucket rows the query covers, as bits, cut to the arena
   * @param result the list the accepted entities are added to
   */
  private void scan(SpatialQuery query, long columns, long rows, List<GridEntity> result) {
    if (scanKeys.length < entityCount) {
      scanKeys = new long[entities.length];
    }
    long[] keys = scanKeys;
    int accepted = 0;
    for (int slot = 0; slot < entityCount; slot++) {
      long sharedColumns = slotColumns[slot] & columns;
      long sharedRows = slotRows[slot] & rows;
      if (sharedColumns == 0 || sharedRows == 0) {
        continue;
      }
      GridEntity entity = entities[slot];
      if (query.typeMask() >= 1 && ((query.typeMask() >>> entity.getType()) & 1) == 0) {
        continue;
      }
      if (query.excludeTeam() != -1 && team(entity) == query.excludeTeam()) {
        continue;
      }
      if (!accepts(entity, query)) {
        continue;
      }
      // The bucket the walk first meets the entity in: at most 64 columns and 64 rows, so six
      // bits each.
      long first =
          (Long.numberOfTrailingZeros(sharedColumns) << 6) | Long.numberOfTrailingZeros(sharedRows);
      long key = (first << Integer.SIZE) | slot;
      // Sorted as they come: the keys before this one are in order, and it goes after the last
      // that is lower.
      int at = accepted++;
      while (at > 0 && keys[at - 1] > key) {
        keys[at] = keys[at - 1];
        at--;
      }
      keys[at] = key;
    }
    for (int i = 0; i < accepted; i++) {
      result.add(entities[(int) keys[i]]);
    }
  }

  /**
   * The bits of the buckets from {@code low} to {@code high}, both included, cut to the {@code
   * count} buckets the arena has that way; none when nothing of the range is on the arena.
   */
  private static long span(int low, int high, int count) {
    int first = Math.max(low, 0);
    int last = Math.min(high, count - 1);
    if (first > last) {
      return 0;
    }
    return (-1L >>> (Long.SIZE - 1 - (last - first))) << first;
  }

  /**
   * Answers the entities a segment query accepts: the buckets over the segment's box widened by the
   * width each way, x outer and y inner, each bucket in insertion order. Every entity is visited
   * once, whether accepted or not, and accepted by the test, which the caller gives: the filter and
   * the segment test on its live position. Answers null when no result list is free.
   *
   * @param ax the segment's start along the width
   * @param ay the segment's start along the length
   * @param bx the segment's end along the width
   * @param by the segment's end along the length
   * @param width how far either side of the segment the box reaches
   * @param accepts whether an entity is answered
   */
  public List<GridEntity> segmentQuery(
      int ax, int ay, int bx, int by, int width, Predicate<GridEntity> accepts) {
    if (freeResultLists <= 0) {
      return null;
    }
    freeResultLists--;
    List<GridEntity> result = new ArrayList<>();
    int xLow = (Math.min(ax, bx) - width) >> BUCKET_SHIFT;
    int xHigh = (Math.max(ax, bx) + width) >> BUCKET_SHIFT;
    int yLow = (Math.min(ay, by) - width) >> BUCKET_SHIFT;
    int yHigh = (Math.max(ay, by) + width) >> BUCKET_SHIFT;
    if (xLow > xHigh || yLow > yHigh) {
      return result;
    }
    long rowRange = span(yLow, yHigh, high);
    fillBuckets();
    long[] seen = takeMarks();
    try {
      for (int cx = Math.max(xLow, 0), lastCx = Math.min(xHigh, this.width - 1);
          cx <= lastCx;
          cx++) {
        // The column's buckets in range that hold an entity, by ascending row.
        for (long rows = occupied[cx] & rowRange; rows != 0; rows &= rows - 1) {
          int entry = this.width * Long.numberOfTrailingZeros(rows) + cx;
          int[] slots = buckets[entry];
          for (int i = 0, size = bucketSizes[entry]; i < size; i++) {
            int slot = slots[i];
            // Unlike the point queries, a rejected entity is marked too and never tested again.
            if (marked(seen, slot)) {
              continue;
            }
            mark(seen, slot);
            GridEntity entity = entities[slot];
            if (accepts.test(entity)) {
              result.add(entity);
            }
          }
        }
      }
    } finally {
      returnMarks(seen);
    }
    return result;
  }

  /**
   * Answers the entities a centre query accepts: the buckets over the circle, x outer and y inner,
   * each bucket in insertion order, each entity at most once. An entity is tested by the filter
   * first, then accepted when its centre, where it stands now, lies strictly within the radius: its
   * squared distance from the point, saturating, below the radius squared. No collision radius is
   * added and a building is tested like anything else. Only an accepted entity is marked, so a
   * rejected one is tested again in its next bucket. Answers null when no result list is free.
   *
   * @param x the circle's centre along the width
   * @param y the circle's centre along the length
   * @param radius the circle's radius
   * @param passes the filter
   */
  public List<GridEntity> centreQuery(int x, int y, int radius, Predicate<GridEntity> passes) {
    if (freeResultLists <= 0) {
      return null;
    }
    freeResultLists--;
    List<GridEntity> result = new ArrayList<>();
    int xLow = (x - radius) >> BUCKET_SHIFT;
    int xHigh = (x + radius) >> BUCKET_SHIFT;
    if (xLow > xHigh) {
      return result;
    }
    int yLow = (y - radius) >> BUCKET_SHIFT;
    int yHigh = (y + radius) >> BUCKET_SHIFT;
    if (yLow > yHigh) {
      return result;
    }
    int reach = radius * radius;
    long rowRange = span(yLow, yHigh, high);
    fillBuckets();
    long[] seen = takeMarks();
    try {
      for (int cx = Math.max(xLow, 0), lastCx = Math.min(xHigh, width - 1); cx <= lastCx; cx++) {
        // The column's buckets in range that hold an entity, by ascending row.
        for (long rows = occupied[cx] & rowRange; rows != 0; rows &= rows - 1) {
          int entry = width * Long.numberOfTrailingZeros(rows) + cx;
          int[] slots = buckets[entry];
          for (int i = 0, size = bucketSizes[entry]; i < size; i++) {
            int slot = slots[i];
            // Only the accepted entities are marked.
            if (marked(seen, slot)) {
              continue;
            }
            GridEntity entity = entities[slot];
            if (!passes.test(entity)) {
              continue;
            }
            if (FixedMath.squaredDistance(entity.getX(), entity.getY(), x, y) < reach) {
              mark(seen, slot);
              result.add(entity);
            }
          }
        }
      }
    } finally {
      returnMarks(seen);
    }
    return result;
  }

  /**
   * Answers the entities a rectangle about a point reaches that pass a filter: the buckets over the
   * rectangle, x outer and y inner, each bucket in insertion order, each entity at most once. An
   * entity is tested by the filter first, then by its geometry on its live position: a building by
   * its square overlapping the rectangle, anything else by its circle meeting it. Only an accepted
   * entity is marked, so a rejected one is tested again in its next bucket. The answer is a list of
   * the caller's, not one of the pool's.
   *
   * @param x the rectangle's centre along the width
   * @param y the rectangle's centre along the length
   * @param halfWidth half the rectangle's width
   * @param halfHeight half its height
   * @param passes the filter
   */
  public List<GridEntity> boxQuery(
      int x, int y, int halfWidth, int halfHeight, Predicate<GridEntity> passes) {
    List<GridEntity> result = new ArrayList<>();
    int xLow = (x - halfWidth) >> BUCKET_SHIFT;
    int xHigh = (x + halfWidth) >> BUCKET_SHIFT;
    if (xLow > xHigh) {
      return result;
    }
    int yLow = (y - halfHeight) >> BUCKET_SHIFT;
    int yHigh = (y + halfHeight) >> BUCKET_SHIFT;
    if (yLow > yHigh) {
      return result;
    }
    long rowRange = span(yLow, yHigh, high);
    fillBuckets();
    long[] seen = takeMarks();
    try {
      for (int cx = Math.max(xLow, 0), lastCx = Math.min(xHigh, width - 1); cx <= lastCx; cx++) {
        // The column's buckets in range that hold an entity, by ascending row.
        for (long rows = occupied[cx] & rowRange; rows != 0; rows &= rows - 1) {
          int entry = width * Long.numberOfTrailingZeros(rows) + cx;
          int[] slots = buckets[entry];
          for (int i = 0, size = bucketSizes[entry]; i < size; i++) {
            int slot = slots[i];
            // Only the accepted entities are marked.
            if (marked(seen, slot)) {
              continue;
            }
            GridEntity entity = entities[slot];
            if (!passes.test(entity)) {
              continue;
            }
            boolean inside =
                entity.isBuilding()
                    ? ShapeTests.boxOverlap(entity, x, y, halfWidth, halfHeight)
                    : ShapeTests.withinBox(
                        entity, x - halfWidth, y - halfHeight, 2 * halfWidth, 2 * halfHeight);
            if (inside) {
              mark(seen, slot);
              result.add(entity);
            }
          }
        }
      }
    } finally {
      returnMarks(seen);
    }
    return result;
  }

  /**
   * Answers every indexed entity once, bucket by bucket with x outer and y inner. When {@code
   * kingsLast} is set the entities that are not crown towers come first, then the crown towers,
   * each group keeping its bucket order. Answers null when no result list is free.
   */
  public List<GridEntity> listQuery(boolean kingsLast) {
    if (freeResultLists <= 0) {
      return null;
    }
    freeResultLists--;
    List<GridEntity> result = new ArrayList<>();
    fillBuckets();
    long[] seen = takeMarks();
    try {
      for (int cx = 0; cx < width; cx++) {
        for (int cy = 0; cy < high; cy++) {
          int entry = width * cy + cx;
          int[] slots = buckets[entry];
          for (int i = 0, size = bucketSizes[entry]; i < size; i++) {
            int slot = slots[i];
            if (!marked(seen, slot)) {
              mark(seen, slot);
              result.add(entities[slot]);
            }
          }
        }
      }
    } finally {
      returnMarks(seen);
    }
    if (kingsLast) {
      List<GridEntity> partitioned = new ArrayList<>(result.size());
      for (GridEntity entity : result) {
        if (!entity.isCrownTower()) {
          partitioned.add(entity);
        }
      }
      for (GridEntity entity : result) {
        if (entity.isCrownTower()) {
          partitioned.add(entity);
        }
      }
      return partitioned;
    }
    return result;
  }

  /**
   * Cleared words for a query to mark the slots it has seen in, one bit a slot: the index's own,
   * unless a query running further out is using them, as when a query is run from within another
   * query's filter; that query gets words of its own. Give them back with {@link
   * #returnMarks(long[])}.
   */
  private long[] takeMarks() {
    int words = (entityCount + Long.SIZE - 1) >>> 6;
    if (marksTaken) {
      return new long[words];
    }
    marksTaken = true;
    if (marks.length < words) {
      marks = new long[words];
    } else {
      Arrays.fill(marks, 0, words, 0L);
    }
    return marks;
  }

  /** Gives back the words {@link #takeMarks()} answered. */
  private void returnMarks(long[] taken) {
    if (taken == marks) {
      marksTaken = false;
    }
  }

  /** Whether a slot is marked in the words. */
  private static boolean marked(long[] seen, int slot) {
    return (seen[slot >>> 6] & (1L << slot)) != 0;
  }

  /** Marks a slot in the words. */
  private static void mark(long[] seen, int slot) {
    seen[slot >>> 6] |= 1L << slot;
  }

  /** The geometric test selected by the query's half height and building-aware flag. */
  private static boolean accepts(GridEntity entity, SpatialQuery query) {
    if (query.halfHeight() != 0) {
      if (query.buildingAware() && entity.isBuilding()) {
        return ShapeTests.boxOverlap(
            entity, query.x(), query.y(), query.radius(), query.halfHeight());
      }
      return ShapeTests.withinBox(
          entity,
          query.x() - query.radius(),
          query.y() - query.halfHeight(),
          2 * query.radius(),
          2 * query.halfHeight());
    }
    if (query.buildingAware()) {
      return ShapeTests.withinCircleShape(entity, query.x(), query.y(), query.radius());
    }
    return ShapeTests.withinCircle(entity, query.x(), query.y(), query.radius());
  }

  /**
   * Moves the crown towers to the end of the result. The list is scanned from its last entry down
   * to its first, so a crown tower found nearer the front ends up after one found nearer the back.
   */
  private static void moveKingsLast(List<GridEntity> result) {
    for (int i = result.size() - 1; i >= 0; i--) {
      GridEntity entity = result.get(i);
      if (entity.isCrownTower()) {
        result.remove(i);
        result.add(entity);
      }
    }
  }
}
