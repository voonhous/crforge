/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

/**
 * Asks both endpoint selectors every question and refuses to go on when they differ.
 *
 * <p>The faithful answer is the one handed back, so a battle run this way is the faithful battle,
 * and it is also the optimized one for as long as nothing is refused. The reference battles run
 * this way, which holds the faithful selector to the game's recordings and the optimized selector
 * to the faithful one, question by question.
 */
public final class CheckedEndpointSelector implements EndpointSelector {

  private final EndpointSelector faithful;
  private final EndpointSelector optimized;

  /**
   * @param faithful the selector whose answers are handed back
   * @param optimized the selector held to it
   */
  public CheckedEndpointSelector(EndpointSelector faithful, EndpointSelector optimized) {
    this.faithful = faithful;
    this.optimized = optimized;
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
    int expected =
        faithful.select(grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range);
    int actual =
        optimized.select(grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range);
    if (expected != actual) {
      throw new IllegalStateException(
          "The optimized endpoint selector differs from the faithful one: unit at ("
              + unitX
              + ", "
              + unitY
              + "), air "
              + air
              + ", target at ("
              + targetX
              + ", "
              + targetY
              + ") in cell ("
              + targetCol
              + ", "
              + targetRow
              + "), range "
              + range
              + ", overlay version "
              + grid.overlayVersion()
              + ": faithful "
              + describe(expected)
              + ", optimized "
              + describe(actual));
    }
    return expected;
  }

  /** A packed answer as a cell, or as the -1 it is. */
  private static String describe(int packed) {
    return packed < 0
        ? Integer.toString(packed)
        : "cell ("
            + ReferenceEndpoint.unpackCol(packed)
            + ", "
            + ReferenceEndpoint.unpackRow(packed)
            + ")";
  }
}
