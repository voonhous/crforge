/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.math.FixedMath;

/**
 * The traced endpoint scan, run anew every time: {@link ReferenceEndpoint#selectEndpoint} with the
 * answers a battle's grid gives it, and nothing else.
 *
 * <p>It keeps nothing between questions. What the game does is in the class it calls, which is the
 * one to read beside the game and to change when a trace finds a difference.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "The endpoint scan of ReferenceEndpoint over the battle's grid: the distance from the"
            + " target's point, the grid's water and its overlay; held by the walks of the"
            + " reference battles. Supplied: every map cell an acceptable endpoint.")
public final class FaithfulEndpointSelector implements EndpointSelector {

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
    return ReferenceEndpoint.selectEndpoint(
        grid.getWidth(),
        grid.getHeight(),
        unitX,
        unitY,
        targetCol,
        targetRow,
        range,
        air,
        PathfindingGlobals.KS_POS_TO_TARGET_FLYING_NO_WATER,
        PathfindingGlobals.KS_POS_TO_TARGET_GROUND_AVOID_BUILDINGS,
        ReferenceEndpoint.everyCellInBounds(grid.getWidth(), grid.getHeight()),
        (x, y) -> FixedMath.squaredDistance(targetX, targetY, x, y),
        grid::water,
        (col, row) -> CellTests.overlayBlocks(grid, col, row),
        null);
  }
}
