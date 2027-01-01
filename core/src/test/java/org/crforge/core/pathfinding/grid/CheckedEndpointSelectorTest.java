/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link CheckedEndpointSelector}: the faithful cell handed back, and a difference refused. */
class CheckedEndpointSelectorTest {

  private CellGrid grid;

  @BeforeEach
  void setUp() {
    grid = new CellGrid(TileMap.standard1v1(), true, PathfindingGlobals.PATHFINDING_BUILDING_COST);
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
  }

  /** A ground unit below the left princess tower of side 1, asking for a cell in reach of it. */
  private int select(EndpointSelector selector) {
    return selector.select(grid, 7250, 9000, false, 7, 51, 3500, 25500, 1600);
  }

  /** A selector that answers a fixed cell whatever it is asked. */
  private static EndpointSelector answering(int packed) {
    return (grid, unitX, unitY, air, targetCol, targetRow, targetX, targetY, range) -> packed;
  }

  @Test
  void handsBackTheFaithfulCellWhenBothAgree() {
    int faithful = select(new FaithfulEndpointSelector());
    EndpointSelector checked =
        new CheckedEndpointSelector(
            new FaithfulEndpointSelector(), new OptimizedEndpointSelector());

    // The optimized selector passes a target's first question on and answers the later ones.
    for (int repeat = 0; repeat < 3; repeat++) {
      assertThat(select(checked)).isEqualTo(faithful);
    }
    assertThat(faithful).isNotNegative();
  }

  @Test
  void refusesACellThatDiffers() {
    int faithful = select(new FaithfulEndpointSelector());
    EndpointSelector checked =
        new CheckedEndpointSelector(new FaithfulEndpointSelector(), answering(faithful + 1));

    assertThatThrownBy(() -> select(checked))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("unit at (7250, 9000)")
        .hasMessageContaining("target at (3500, 25500)")
        .hasMessageContaining("range 1600");
  }

  @Test
  void refusesACellWhereTheFaithfulSelectorFindsNoneAndNoneWhereItFindsOne() {
    EndpointSelector found = answering(select(new FaithfulEndpointSelector()));
    EndpointSelector none = answering(-1);

    assertThatThrownBy(() -> select(new CheckedEndpointSelector(none, found)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("faithful -1");
    assertThatThrownBy(() -> select(new CheckedEndpointSelector(found, none)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("optimized -1");
  }
}
