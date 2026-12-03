/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding;

import java.util.List;
import lombok.RequiredArgsConstructor;
import org.crforge.core.pathfinding.index.SpatialIndex;
import org.crforge.core.pathfinding.index.SpatialQuery;
import org.crforge.core.pathfinding.move.NeighbourQuery;

/**
 * The neighbour answers the push pass and the avoidance handler pull, taken from this tick's
 * spatial index.
 *
 * <p>Both passes ask the same question with their own point and radius: the plain circle test that
 * keeps an entity whose own collision circle reaches within the radius of the point, in the index's
 * bucket order, with no king-tower ordering, no type mask and no team exclusion. The asking entity
 * is in the answer and each pass skips it itself.
 *
 * <p>The index lends out a fixed number of result lists, so every answer is handed back as soon as
 * the pass that asked for it has finished. When none is free the answer is the shared empty list,
 * which is never handed back.
 *
 * <p>This index holds the arena entities' views only; the other objects the game's index holds by a
 * radius, the deflecting area effects, are kept by the battle, which answers {@link
 * #otherObjectsNear} for them with the same circle test.
 */
@RequiredArgsConstructor
public final class IndexNeighbourQuery implements NeighbourQuery {

  /** The spatial index, rebuilt once per tick before any pass asks. */
  private final SpatialIndex index;

  /** The battle's answer for the other objects the game's index holds. */
  private final OtherObjects others;

  /** The points, {x, y}, of the other objects a circle question lists, in the index's order. */
  @FunctionalInterface
  public interface OtherObjects {

    /**
     * The points of the other objects within the radius of the point.
     *
     * @param x point along the arena's width, in game units
     * @param y point along the arena's length, in game units
     * @param radius query radius in game units
     */
    List<int[]> near(int x, int y, int radius);
  }

  /** What a query answers when the index has no result list to lend. */
  private final List<GridEntity> noNeighbours = List.of();

  @Override
  public List<GridEntity> near(int x, int y, int radius) {
    List<GridEntity> result = index.query(new SpatialQuery(x, y, radius, 0, false, false, 0, -1));
    return result == null ? noNeighbours : result;
  }

  @Override
  public List<int[]> otherObjectsNear(int x, int y, int radius) {
    return others.near(x, y, radius);
  }

  @Override
  public void release(List<GridEntity> result) {
    if (result != noNeighbours) {
      index.release(result);
    }
  }
}
