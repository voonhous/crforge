/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

/**
 * Finds a unit's route from one cell to another: the question route preparation asks of the grid.
 *
 * <p>There are two answers to choose from, and a battle is built with one of them ({@link
 * org.crforge.core.pathfinding.ImplementationMode}):
 *
 * <ul>
 *   <li>{@link FaithfulRouteFinder} runs the traced route query as it is written, every time. It is
 *       the authority: the reference battles hold it, and a change to the game's rule is made
 *       there.
 *   <li>{@link OptimizedRouteFinder} is written for speed and must give the faithful answer for
 *       every question. Where the two differ, the optimized one is wrong.
 * </ul>
 *
 * <p>A route finder may keep state between questions, so one instance serves one battle's grid.
 */
public interface RouteFinder {

  /**
   * Routes a unit from one cell to another.
   *
   * @param grid the arena's routing state, read as it stands
   * @param costs the six cost weights
   * @param state the unit's state, which decides whether roads are priced at all
   * @param lane the road id the unit is assigned to
   * @param waterPermission whether the unit hovers, which lets it enter water
   * @param alternateWaterPermission whether the unit's row jumps the river, which also lets it
   *     enter water
   * @param startCol the cell the unit stands on
   * @param startRow the cell the unit stands on
   * @param goalCol the cell it is heading for
   * @param goalRow the cell it is heading for
   * @param adjust when its low bit is set, an unusable goal is moved to the nearest usable cell
   * @return the route, goal first with the next waypoint last, or an empty route when there is
   *     none; the caller's own, which it may change
   */
  Route route(
      CellGrid grid,
      CellCosts costs,
      int state,
      int lane,
      boolean waterPermission,
      boolean alternateWaterPermission,
      int startCol,
      int startRow,
      int goalCol,
      int goalRow,
      int adjust);
}
