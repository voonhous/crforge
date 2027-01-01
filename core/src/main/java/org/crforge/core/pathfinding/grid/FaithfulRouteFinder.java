/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * The traced route query, asked anew every time: {@link GridSearchService#route} and nothing else.
 *
 * <p>It keeps nothing between questions. What the game does is in the classes it calls, which are
 * the ones to read beside the game and to change when a trace finds a difference.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "The route query of GridSearchService and nothing more, so as settled as that class is"
            + " and open where it is open. Nothing is decided here.")
public final class FaithfulRouteFinder implements RouteFinder {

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
    return GridSearchService.route(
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
  }
}
