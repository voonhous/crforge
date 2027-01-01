/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.crforge.core.pathfinding.GridEntityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** {@link CheckedRouteFinder}: the faithful route handed back, and a difference refused. */
class CheckedRouteFinderTest {

  private CellGrid grid;

  @BeforeEach
  void setUp() {
    grid = new CellGrid(TileMap.standard1v1(), true, PathfindingGlobals.PATHFINDING_BUILDING_COST);
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
  }

  private Route route(RouteFinder finder) {
    return finder.route(
        grid, CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);
  }

  /** A finder that answers a fixed route whatever it is asked. */
  private static RouteFinder answering(Route route) {
    return (grid,
        costs,
        state,
        lane,
        water,
        alternate,
        startCol,
        startRow,
        goalCol,
        goalRow,
        adjust) -> route.copy();
  }

  @Test
  void handsBackTheFaithfulRouteWhenBothAgree() {
    Route faithful = route(new FaithfulRouteFinder());

    Route checked =
        route(new CheckedRouteFinder(new FaithfulRouteFinder(), new OptimizedRouteFinder()));

    assertThat(checked).isEqualTo(faithful);
  }

  @Test
  void asksBothFindersEveryQuestion() {
    int[] asked = new int[2];
    Route answer = Route.of(5, 4, 3);
    RouteFinder first =
        (grid,
            costs,
            state,
            lane,
            water,
            alternate,
            startCol,
            startRow,
            goalCol,
            goalRow,
            adjust) -> {
          asked[0]++;
          return answer.copy();
        };
    RouteFinder second =
        (grid,
            costs,
            state,
            lane,
            water,
            alternate,
            startCol,
            startRow,
            goalCol,
            goalRow,
            adjust) -> {
          asked[1]++;
          return answer.copy();
        };
    RouteFinder checked = new CheckedRouteFinder(first, second);

    route(checked);
    route(checked);

    assertThat(asked).containsExactly(2, 2);
  }

  @Test
  void refusesARouteThatDiffersInOneNode() {
    Route faithful = route(new FaithfulRouteFinder());
    Route wrong = faithful.copy();
    wrong.set(3, wrong.get(3) + 1);
    RouteFinder checked = new CheckedRouteFinder(new FaithfulRouteFinder(), answering(wrong));

    assertThatThrownBy(() -> route(checked))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("from cell (7, 20) to cell (6, 48)")
        .hasMessageContaining("faithful " + faithful)
        .hasMessageContaining("optimized " + wrong);
  }

  @Test
  void refusesARouteThatIsOneNodeShortAndAnEmptyOne() {
    Route shorter = route(new FaithfulRouteFinder());
    shorter.pop();

    assertThatThrownBy(
            () -> route(new CheckedRouteFinder(new FaithfulRouteFinder(), answering(shorter))))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(
            () -> route(new CheckedRouteFinder(new FaithfulRouteFinder(), answering(new Route()))))
        .isInstanceOf(IllegalStateException.class);
  }
}
