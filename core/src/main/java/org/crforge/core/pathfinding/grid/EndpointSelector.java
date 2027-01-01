/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

/**
 * Chooses the cell a unit walks to in order to reach its target: the question route preparation
 * asks before it looks for a route.
 *
 * <p>There are two answers to choose from, and a battle is built with one of them ({@link
 * org.crforge.core.pathfinding.ImplementationMode}):
 *
 * <ul>
 *   <li>{@link FaithfulEndpointSelector} runs the traced scan as it is written, every time. It is
 *       the authority: the reference battles hold it, and a change to the game's rule is made
 *       there.
 *   <li>{@link OptimizedEndpointSelector} is written for speed and must give the faithful answer
 *       for every question. Where the two differ, the optimized one is wrong.
 * </ul>
 *
 * <p>A selector may keep state between questions, so one instance serves one battle's grid.
 */
public interface EndpointSelector {

  /**
   * Chooses the cell a unit should walk to in order to reach its target.
   *
   * @param grid the arena's routing state, read as it stands
   * @param unitX the unit's position along the arena's width in game units
   * @param unitY the unit's position along the arena's length in game units
   * @param air whether the unit flies, which selects the rule for the cells it would rather not
   *     stop on
   * @param targetCol the target's own cell
   * @param targetRow the target's own cell
   * @param targetX the target's position along the arena's width in game units
   * @param targetY the target's position along the arena's length in game units
   * @param range how far the unit can reach, in game units
   * @return the chosen cell packed as {@code (col << 16) | row}, or -1 when no cell qualified
   */
  int select(
      CellGrid grid,
      int unitX,
      int unitY,
      boolean air,
      int targetCol,
      int targetRow,
      int targetX,
      int targetY,
      int range);
}
