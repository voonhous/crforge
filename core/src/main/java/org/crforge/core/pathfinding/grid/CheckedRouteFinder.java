/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

/**
 * Asks both route finders every question and refuses to go on when they differ.
 *
 * <p>The faithful answer is the one handed back, so a battle run this way is the faithful battle,
 * and it is also the optimized one for as long as nothing is refused: every answer the optimized
 * finder would have given is the answer that was used. The reference battles run this way, which
 * holds the faithful finder to the game's recordings and the optimized finder to the faithful one,
 * question by question.
 */
public final class CheckedRouteFinder implements RouteFinder {

  private final RouteFinder faithful;
  private final RouteFinder optimized;

  /**
   * @param faithful the finder whose answers are handed back
   * @param optimized the finder held to it
   */
  public CheckedRouteFinder(RouteFinder faithful, RouteFinder optimized) {
    this.faithful = faithful;
    this.optimized = optimized;
  }

  @Override
  public Route route(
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
      int adjust) {
    Route expected =
        faithful.route(
            grid,
            costs,
            state,
            lane,
            waterPermission,
            alternateWaterPermission,
            startCol,
            startRow,
            goalCol,
            goalRow,
            adjust);
    Route actual =
        optimized.route(
            grid,
            costs,
            state,
            lane,
            waterPermission,
            alternateWaterPermission,
            startCol,
            startRow,
            goalCol,
            goalRow,
            adjust);
    if (!expected.equals(actual)) {
      throw new IllegalStateException(
          "The optimized route finder differs from the faithful one: from cell ("
              + startCol
              + ", "
              + startRow
              + ") to cell ("
              + goalCol
              + ", "
              + goalRow
              + "), state "
              + state
              + ", lane "
              + lane
              + ", water permissions "
              + waterPermission
              + " and "
              + alternateWaterPermission
              + ", adjust "
              + adjust
              + ", overlay version "
              + grid.overlayVersion()
              + ": faithful "
              + expected
              + ", optimized "
              + actual);
    }
    return expected;
  }
}
