/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import java.util.Arrays;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.math.FixedMath;

/**
 * The endpoint scan written for speed. It must answer every question as {@link
 * FaithfulEndpointSelector} does; where the two differ, this class is wrong and the faithful one is
 * right.
 *
 * <p>It is not the place to change what the game does. A change to the endpoint rule goes into
 * {@link ReferenceEndpoint}, and this class is then made to follow, or removed.
 *
 * <p>The faithful scan visits every cell of a square around the target for every unit, every time.
 * Which of those cells qualify, and how each ranks, depends on the target, the range, whether the
 * unit flies and the building overlay, not on where the unit stands. So for a target asked about
 * twice, this class keeps the cells that can win: the qualifying cells of the best rank any of them
 * has, as runs of neighbouring columns, row by row. A unit then only needs the nearest cell of each
 * run, which is the run's cell in or next to the unit's own column, and the nearest of those wins.
 *
 * <p>Ties fall as in the faithful scan, which visits the rows from low to high and the columns of a
 * row in the direction the unit's side of the arena gives: the first cell visited wins. A unit
 * standing exactly between two columns is as near to both, so it takes the one its direction visits
 * first; two runs of one row that are as near go to the one visited first; and an earlier row beats
 * a later one.
 *
 * <p>The cells are kept for one target position, range and kind of unit while the overlay stays the
 * same ({@link CellGrid#overlayVersion()}). A question is passed to the faithful selector the first
 * time its target is asked about, so a target that moves every step costs nothing more than before,
 * and also when the unit stands outside the map, when the grid is too large for the distances to
 * fit, when the overlay's content is not known and when a target's cells make too many runs to
 * keep.
 *
 * <p>Everything kept belongs to this instance, which serves one battle's grid; a copied battle
 * carries a copy of it.
 *
 * <p>The approach is the one of crcore (https://github.com/Saulildo/crcore), a C++ port of crforge,
 * which showed what keeping a target's cells is worth.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Not written against the game: written to answer as FaithfulEndpointSelector does, and"
            + " held to it on every endpoint question of the reference battles, which run both"
            + " and refuse a difference, and on random questions by"
            + " OptimizedEndpointSelectorTest. It is as settled as the faithful selector and"
            + " open where that one is open.")
public final class OptimizedEndpointSelector implements EndpointSelector {

  /** The preferred rank, as {@link ReferenceEndpoint} has it: a cell with nothing against it. */
  private static final int RANK_PLAIN = 2;

  /** The rank of a cell the unit would rather not stop on. */
  private static final int RANK_AVOIDED = 1;

  /**
   * The longest side, in cells, of a grid this class answers for: on it the squared distance
   * between a unit inside the map and a cell centre fits a signed 32-bit value, so comparing
   * distances column by column is safe.
   */
  private static final int LONGEST_SIDE = 64;

  /** How many targets' cells are kept; a power of two. */
  private static final int SLOTS = 32;

  /** How far a hash is shifted down to name one of the {@link #SLOTS} targets. */
  private static final int SLOT_SHIFT = 32 - Integer.numberOfTrailingZeros(SLOTS);

  /** The most runs kept for one target. */
  private static final int MOST_RUNS = 64;

  /** In {@link #slotRuns}: the target has been asked about once and its cells are not kept yet. */
  private static final int ASKED_ONCE = -1;

  /** In {@link #slotRuns}: the target's cells make more runs than are kept. */
  private static final int TOO_MANY_RUNS = -2;

  /** Answers what is not kept here. */
  private final EndpointSelector faithful = new FaithfulEndpointSelector();

  /** The grid everything kept here was worked out for. */
  private CellGrid grid;

  /** The overlay version each slot's cells were worked out under; unknown for an empty slot. */
  private final int[] slotVersion = new int[SLOTS];

  private final int[] slotTargetX = new int[SLOTS];
  private final int[] slotTargetY = new int[SLOTS];
  private final int[] slotTargetCol = new int[SLOTS];
  private final int[] slotTargetRow = new int[SLOTS];
  private final int[] slotRange = new int[SLOTS];
  private final boolean[] slotAir = new boolean[SLOTS];

  /** How many runs each slot keeps, or {@link #ASKED_ONCE} or {@link #TOO_MANY_RUNS}. */
  private final int[] slotRuns = new int[SLOTS];

  /**
   * The runs, three entries each (row, first column, last column), rows from low to high and the
   * runs of a row from left to right; {@link #MOST_RUNS} runs a slot. A row or column fills a byte
   * on a grid of at most {@link #LONGEST_SIDE} cells a side, which keeps what a copied battle
   * carries small.
   */
  private final byte[] runs = new byte[SLOTS * MOST_RUNS * 3];

  /** Starts with every slot empty. */
  public OptimizedEndpointSelector() {
    Arrays.fill(slotVersion, CellGrid.OVERLAY_UNKNOWN);
  }

  @Override
  public int select(
      CellGrid grid,
      int unitX,
      int unitY,
      boolean air,
      int targetCol,
      int targetRow,
      int targetX,
      int targetY,
      int range) {
    int version = grid.overlayVersion();
    int width = grid.getWidth();
    int height = grid.getHeight();
    if (version == CellGrid.OVERLAY_UNKNOWN
        || width > LONGEST_SIDE
        || height > LONGEST_SIDE
        || unitX < 0
        || unitY < 0
        || unitX >= width * TileMap.CELL_UNITS
        || unitY >= height * TileMap.CELL_UNITS) {
      return faithful.select(
          grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range);
    }
    if (grid != this.grid) {
      this.grid = grid;
      Arrays.fill(slotVersion, CellGrid.OVERLAY_UNKNOWN);
    }
    // Every bit turned for a flying unit, so that the same target has a slot for either kind.
    int hash = (targetX * 0x9E3779B1) ^ (targetY * 0x85EBCA6B) ^ (range * 0xC2B2AE35);
    int slot = (air ? ~hash : hash) >>> SLOT_SHIFT;
    if (slotVersion[slot] != version
        || slotTargetX[slot] != targetX
        || slotTargetY[slot] != targetY
        || slotTargetCol[slot] != targetCol
        || slotTargetRow[slot] != targetRow
        || slotRange[slot] != range
        || slotAir[slot] != air) {
      // The first question about this target: note it, and keep its cells if it is asked again.
      slotVersion[slot] = version;
      slotTargetX[slot] = targetX;
      slotTargetY[slot] = targetY;
      slotTargetCol[slot] = targetCol;
      slotTargetRow[slot] = targetRow;
      slotRange[slot] = range;
      slotAir[slot] = air;
      slotRuns[slot] = ASKED_ONCE;
      return faithful.select(
          grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range);
    }
    if (slotRuns[slot] == ASKED_ONCE) {
      slotRuns[slot] = keepRuns(slot, air, targetCol, targetRow, targetX, targetY, range);
    }
    if (slotRuns[slot] == TOO_MANY_RUNS) {
      return faithful.select(
          grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range);
    }
    return nearest(slot, unitX, unitY, width);
  }

  /**
   * Works out the cells of one target that can win and keeps them in a slot as runs.
   *
   * @return how many runs were kept, or {@link #TOO_MANY_RUNS}
   */
  private int keepRuns(
      int slot, boolean air, int targetCol, int targetRow, int targetX, int targetY, int range) {
    // The square the faithful scan visits, clipped to the map.
    int extent = range / TileMap.CELL_UNITS + 1;
    int lowCol = Math.max(targetCol - extent, 0);
    int highCol = Math.min(targetCol + extent, grid.getWidth() - 1);
    int lowRow = Math.max(targetRow - extent, 0);
    int highRow = Math.min(targetRow + extent, grid.getHeight() - 1);

    // A higher rank always wins, so only the cells of the best rank present can.
    int bestRank = 0;
    for (int row = lowRow; row <= highRow && bestRank != RANK_PLAIN; row++) {
      for (int col = lowCol; col <= highCol && bestRank != RANK_PLAIN; col++) {
        bestRank = Math.max(bestRank, rank(air, col, row, targetX, targetY, range));
      }
    }

    int count = 0;
    int at = slot * MOST_RUNS * 3;
    for (int row = lowRow; row <= highRow; row++) {
      boolean open = false;
      for (int col = lowCol; col <= highCol; col++) {
        if (bestRank == 0 || rank(air, col, row, targetX, targetY, range) != bestRank) {
          open = false;
          continue;
        }
        if (open) {
          runs[at - 1] = (byte) col;
          continue;
        }
        if (count == MOST_RUNS) {
          return TOO_MANY_RUNS;
        }
        runs[at++] = (byte) row;
        runs[at++] = (byte) col;
        runs[at++] = (byte) col;
        count++;
        open = true;
      }
    }
    return count;
  }

  /**
   * The rank of one cell of the square for one target, as {@link ReferenceEndpoint} ranks it, or 0
   * when the cell does not qualify because its centre is beyond the range.
   */
  private int rank(boolean air, int col, int row, int targetX, int targetY, int range) {
    int centreX = col * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
    int centreY = row * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
    if (FixedMath.squaredDistance(targetX, targetY, centreX, centreY) > range * range) {
      return 0;
    }
    boolean useWaterRank = !air || !PathfindingGlobals.KS_POS_TO_TARGET_FLYING_NO_WATER;
    boolean useOverlayRank = !air && PathfindingGlobals.KS_POS_TO_TARGET_GROUND_AVOID_BUILDINGS;
    if (useWaterRank && grid.water(col, row) != 0) {
      return RANK_AVOIDED;
    }
    if (useOverlayRank && CellTests.overlayBlocks(grid, col, row) != 0) {
      return RANK_AVOIDED;
    }
    return RANK_PLAIN;
  }

  /**
   * The kept cell nearest to a unit, the first one the faithful scan would visit among those as
   * near, packed; -1 when no cell is kept.
   */
  private int nearest(int slot, int unitX, int unitY, int width) {
    // A unit strictly left of the centre line scans a row from left to right.
    boolean leftToRight = unitX < width * (TileMap.CELL_UNITS / 2);
    // The column whose centre is nearest to the unit. A unit exactly between two columns is as
    // near to both: a scan from the left visits the lower one first.
    int nearestCol = (unitX - (leftToRight ? 1 : 0)) / TileMap.CELL_UNITS;
    int best = -1;
    int bestDistance = Integer.MAX_VALUE;
    int bestRow = -1;
    int count = slotRuns[slot];
    for (int i = 0, at = slot * MOST_RUNS * 3; i < count; i++, at += 3) {
      int row = runs[at];
      int col = Math.min(Math.max(nearestCol, runs[at + 1]), runs[at + 2]);
      int dx = col * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2 - unitX;
      int dy = row * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2 - unitY;
      int distance = dx * dx + dy * dy;
      // Within a row, a scan from the right visits a later run first, so it wins a tie there.
      if (distance < bestDistance || (distance == bestDistance && !leftToRight && row == bestRow)) {
        best = (col << 16) | row;
        bestDistance = distance;
        bestRow = row;
      }
    }
    return best;
  }
}
