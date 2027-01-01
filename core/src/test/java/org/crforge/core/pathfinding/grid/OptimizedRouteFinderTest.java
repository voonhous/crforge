/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link OptimizedRouteFinder} held to {@link FaithfulRouteFinder}: the same route for every
 * question, whatever it has kept from the questions before.
 */
class OptimizedRouteFinderTest {

  private static final int WIDTH = 36;
  private static final int HEIGHT = 64;

  /** The states a unit searches in, the three that ignore roads among them. */
  private static final int[] STATES = {
    GridEntityState.STANDING,
    GridEntityState.MOVING,
    GridEntityState.ATTACKING,
    GridEntityState.SPAWN_PATHFIND,
    GridEntityState.INGAME_PATHFIND,
    GridEntityState.ROUTE_FOLLOWING_ALTERNATE,
    GridEntityState.JUMPING
  };

  private CellGrid grid;
  private RouteFinder faithful;
  private RouteFinder optimized;

  @BeforeEach
  void setUp() {
    grid = new CellGrid(TileMap.standard1v1(), true, PathfindingGlobals.PATHFINDING_BUILDING_COST);
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    faithful = new FaithfulRouteFinder();
    optimized = new OptimizedRouteFinder();
  }

  private static GridEntity building(int id, int x, int y, int radius) {
    GridEntity entity = new GridEntity();
    entity.setId(id);
    entity.setSide(id & 1);
    entity.setX(x);
    entity.setY(y);
    entity.setCollisionRadius(radius);
    entity.setOccludes(true);
    return entity;
  }

  /** The towers and a few buildings at random places: one tick's occluders. */
  private static List<GridEntity> occluders(Random random) {
    List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
    int buildings = random.nextInt(4);
    for (int i = 0; i < buildings; i++) {
      entities.add(
          building(
              7 + i,
              1500 + random.nextInt(15000),
              1500 + random.nextInt(29000),
              500 + random.nextInt(3) * 250));
    }
    return entities;
  }

  /** The faithful route of a moving left lane unit without water permissions. */
  private Route route(int startCol, int startRow, int goalCol, int goalRow) {
    return faithful.route(
        grid,
        CellCosts.standard(),
        GridEntityState.MOVING,
        1,
        false,
        false,
        startCol,
        startRow,
        goalCol,
        goalRow,
        1);
  }

  /** Asks both finders one question and holds the optimized answer to the faithful one. */
  private void assertSameRoute(
      CellCosts costs,
      int state,
      int lane,
      boolean water,
      boolean alternate,
      int startCol,
      int startRow,
      int goalCol,
      int goalRow,
      int adjust) {
    Route expected =
        faithful.route(
            grid, costs, state, lane, water, alternate, startCol, startRow, goalCol, goalRow,
            adjust);
    Route actual =
        optimized.route(
            grid, costs, state, lane, water, alternate, startCol, startRow, goalCol, goalRow,
            adjust);
    assertThat(actual)
        .as(
            "from (%d, %d) to (%d, %d), state %d, lane %d, water %s / %s, adjust %d",
            startCol, startRow, goalCol, goalRow, state, lane, water, alternate, adjust)
        .isEqualTo(expected);
  }

  @Test
  void answersAsTheFaithfulFinderAlongBothLanes() {
    int[][] trips = {{7, 20, 6, 48}, {6, 48, 7, 20}, {28, 20, 29, 48}, {17, 5, 18, 58}};
    for (int[] trip : trips) {
      assertSameRoute(
          CellCosts.standard(),
          GridEntityState.MOVING,
          1,
          false,
          false,
          trip[0],
          trip[1],
          trip[2],
          trip[3],
          1);
    }
  }

  @Test
  void answersAsTheFaithfulFinderForRandomQuestionsWhileTheBuildingsComeAndGo() {
    Random random = new Random(20270101L);
    List<int[]> asked = new ArrayList<>();
    for (int question = 0; question < 6000; question++) {
      if (question % 40 == 39) {
        // A new tick: sometimes the same buildings, sometimes others.
        List<GridEntity> entities =
            random.nextInt(3) == 0 ? StandardTowers.entities() : occluders(random);
        grid.swap();
        FootprintOverlay.buildOverlay(grid, entities);
      }
      int[] q;
      if (!asked.isEmpty() && random.nextInt(4) == 0) {
        // An earlier question again, which the optimized finder may have kept an answer for.
        q = asked.get(random.nextInt(asked.size()));
      } else {
        // Cells a little beyond the map's edges are asked too.
        q =
            new int[] {
              STATES[random.nextInt(STATES.length)],
              random.nextInt(4),
              random.nextInt(2),
              random.nextInt(2),
              random.nextInt(WIDTH + 2) - 1,
              random.nextInt(HEIGHT + 2) - 1,
              random.nextInt(WIDTH + 2) - 1,
              random.nextInt(HEIGHT + 2) - 1,
              random.nextInt(2)
            };
        asked.add(q);
      }
      assertSameRoute(
          CellCosts.standard(), q[0], q[1], q[2] == 1, q[3] == 1, q[4], q[5], q[6], q[7], q[8]);
    }
  }

  @Test
  void answersAsTheFaithfulFinderForNeighbouringUnitsOfOneKind() {
    // Many units of one kind about one place, heading for one goal: the case the kept costs and
    // routes are for.
    Random random = new Random(7L);
    for (int question = 0; question < 2000; question++) {
      assertSameRoute(
          CellCosts.standard(),
          GridEntityState.MOVING,
          1,
          false,
          false,
          5 + random.nextInt(6),
          18 + random.nextInt(6),
          6 + random.nextInt(2),
          47 + random.nextInt(3),
          1);
    }
  }

  @Test
  void answersAsTheFaithfulFinderWithOtherCostWeights() {
    // Road and matching road priced apart, so the lane matters, and a dear building.
    CellCosts costs = new CellCosts(3, 90, 70, 9, 6, 2);
    CellCosts others = new CellCosts(11, 20, 50, 4, 8, 8);
    Random random = new Random(99L);
    for (int question = 0; question < 1500; question++) {
      assertSameRoute(
          question % 3 == 0 ? others : costs,
          STATES[random.nextInt(STATES.length)],
          random.nextInt(4),
          random.nextBoolean(),
          random.nextBoolean(),
          random.nextInt(WIDTH),
          random.nextInt(HEIGHT),
          random.nextInt(WIDTH),
          random.nextInt(HEIGHT),
          1);
    }
  }

  @Test
  void answersAsTheFaithfulFinderOnAnOpenFieldWhereManyRoutesCostTheSame() {
    // A field of one cost, where the routes around a building cost the same on either side of it:
    // which one is taken is down to the order the neighbours are looked at and to how the heap
    // breaks its ties.
    int width = 20;
    int height = 24;
    grid = new CellGrid(new TileMap(width, height, new int[width * height]), true, 50);
    Random random = new Random(5L);
    for (int question = 0; question < 6000; question++) {
      if (question % 25 == 0) {
        List<GridEntity> entities = new ArrayList<>();
        int buildings = 1 + random.nextInt(4);
        for (int i = 0; i < buildings; i++) {
          // Centred on a cell, so a trip along its row or column meets it head on.
          entities.add(
              building(
                  1 + i,
                  (2 + random.nextInt(width - 4)) * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2,
                  (2 + random.nextInt(height - 4)) * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2,
                  250 + random.nextInt(3) * 500));
        }
        grid.swap();
        FootprintOverlay.buildOverlay(grid, entities);
      }
      int startCol = random.nextInt(width);
      int startRow = random.nextInt(height);
      // Half the trips run along a row or a column.
      int goalCol = random.nextInt(4) == 0 ? startCol : random.nextInt(width);
      int goalRow = random.nextInt(4) == 1 ? startRow : random.nextInt(height);
      assertSameRoute(
          CellCosts.standard(),
          GridEntityState.MOVING,
          1,
          false,
          false,
          startCol,
          startRow,
          goalCol,
          goalRow,
          1);
    }
  }

  @Test
  void answersAsTheFaithfulFinderOnRandomFieldsOfEveryKindOfCell() {
    // Small fields of random cells (plain, the three roads, water, blocked) with random
    // buildings, each asked by units of every kind: many short trips with many equal routes.
    Random random = new Random(3L);
    int[] cells = {
      0, 0, 0, 0, 1, 2, 3, TileMap.WATER_BIT, TileMap.BLOCKED_BIT, TileMap.NOT_PLACEABLE_BIT
    };
    for (int field = 0; field < 300; field++) {
      int width = 3 + random.nextInt(14);
      int height = 3 + random.nextInt(14);
      int[] raw = new int[width * height];
      // Some fields are of one kind of cell throughout, the others a mix.
      boolean plain = random.nextInt(3) == 0;
      for (int i = 0; i < raw.length; i++) {
        raw[i] = plain ? 0 : cells[random.nextInt(cells.length)];
      }
      grid = new CellGrid(new TileMap(width, height, raw), true, 50);
      // Each field gets finders of its own half the time, so both a fresh one and one that has
      // served other fields are asked.
      if (random.nextBoolean()) {
        optimized = new OptimizedRouteFinder();
      }
      for (int tick = 0; tick < 4; tick++) {
        List<GridEntity> entities = new ArrayList<>();
        int buildings = random.nextInt(3);
        for (int i = 0; i < buildings; i++) {
          entities.add(
              building(
                  1 + i,
                  random.nextInt(width * TileMap.CELL_UNITS),
                  random.nextInt(height * TileMap.CELL_UNITS),
                  250 + random.nextInt(4) * 250));
        }
        grid.swap();
        FootprintOverlay.buildOverlay(grid, entities);
        for (int question = 0; question < 40; question++) {
          assertSameRoute(
              CellCosts.standard(),
              STATES[random.nextInt(STATES.length)],
              random.nextInt(4),
              random.nextInt(4) == 0,
              random.nextInt(8) == 0,
              random.nextInt(width),
              random.nextInt(height),
              random.nextInt(width),
              random.nextInt(height),
              random.nextInt(2));
        }
      }
    }
  }

  @Test
  void aRememberedRouteIsNotHandedOutOnceTheBuildingsChange() {
    // A short walk up the left lane, asked every tick while a building comes to stand across it
    // and leaves again.
    List<GridEntity> blocked = new ArrayList<>(StandardTowers.entities());
    blocked.add(building(7, 3750, 11750, 500));
    Route open = route(7, 20, 7, 27);

    for (int tick = 0; tick < 6; tick++) {
      grid.swap();
      FootprintOverlay.buildOverlay(grid, tick % 2 == 0 ? blocked : StandardTowers.entities());
      for (int repeat = 0; repeat < 2; repeat++) {
        assertSameRoute(
            CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 7, 27, 1);
      }
      // The building changes the walk, so a route kept from the tick before would be wrong.
      assertThat(route(7, 20, 7, 27).equals(open)).isEqualTo(tick % 2 == 1);
    }
  }

  @Test
  void unitsOfManyKindsTakingTurnsNeverShareARememberedRoute() {
    // A few trips across the river, asked by more kinds of unit than cost tables are kept, in
    // turns: a unit that may enter the water walks straight over, one that may not goes by a
    // bridge, and a route kept for one kind must never answer the other.
    int[][] trips = {
      {2, 28, 2, 35}, {12, 29, 12, 34}, {17, 28, 18, 35}, {24, 29, 23, 34}, {33, 28, 33, 35},
      {2, 35, 2, 28}, {12, 34, 12, 29}, {17, 35, 18, 28}, {24, 34, 23, 29}, {33, 35, 33, 28}
    };
    int[] states = {
      GridEntityState.STANDING,
      GridEntityState.MOVING,
      GridEntityState.ATTACKING,
      GridEntityState.JUMPING
    };
    Random random = new Random(11L);
    int different = 0;
    for (int question = 0; question < 6000; question++) {
      int[] trip = trips[random.nextInt(trips.length)];
      int state = states[random.nextInt(states.length)];
      int lane = random.nextInt(2);
      boolean water = random.nextBoolean();
      assertSameRoute(
          CellCosts.standard(), state, lane, water, false, trip[0], trip[1], trip[2], trip[3], 1);
      Route other =
          faithful.route(
              grid,
              CellCosts.standard(),
              state,
              lane,
              !water,
              false,
              trip[0],
              trip[1],
              trip[2],
              trip[3],
              1);
      Route own =
          faithful.route(
              grid,
              CellCosts.standard(),
              state,
              lane,
              water,
              false,
              trip[0],
              trip[1],
              trip[2],
              trip[3],
              1);
      if (!own.equals(other)) {
        different++;
      }
    }
    // The kinds do take different routes here, so sharing one would have shown.
    assertThat(different).isGreaterThan(3000);
  }

  @Test
  void aTripAlongARowOrAColumnPastABuildingStandingSquareOnIt() {
    // A field of one cost with one building centred on a cell: a trip along the building's own
    // row or column can pass it on either side at the same cost, and next to the building the
    // first step is straight up or down, left or right.
    int width = 20;
    int height = 24;
    for (int radius : new int[] {250, 750, 1250, 1750, 2250}) {
      grid = new CellGrid(new TileMap(width, height, new int[width * height]), true, 50);
      FootprintOverlay.buildOverlay(
          grid,
          List.of(
              building(
                  1,
                  10 * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2,
                  12 * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2,
                  radius)));
      for (int from = 0; from < height; from++) {
        for (int to = 0; to < height; to++) {
          for (int line = 9; line <= 11; line++) {
            // Along a column, and along a row where the field is wide enough.
            assertSameRoute(
                CellCosts.standard(),
                GridEntityState.MOVING,
                1,
                false,
                false,
                line,
                from,
                line,
                to,
                1);
            if (from < width && to < width) {
              assertSameRoute(
                  CellCosts.standard(),
                  GridEntityState.MOVING,
                  1,
                  false,
                  false,
                  from,
                  line + 2,
                  to,
                  line + 2,
                  1);
            }
          }
        }
      }
    }
  }

  @Test
  void answersAsTheFaithfulFinderBeforeAnyBuildAndRightAfterARotation() {
    CellGrid fresh = new CellGrid(TileMap.standard1v1(), true, 50);
    grid = fresh;
    assertSameRoute(CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);

    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    assertSameRoute(CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);

    // The overlay is all zero until the next build: the route kept from before is not its answer.
    grid.swap();
    assertSameRoute(CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);
  }

  @Test
  void keepsNothingFromAnotherGrid() {
    assertSameRoute(CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);

    // Another arena's grid with a building across the lane, asked the same question.
    CellGrid other = new CellGrid(TileMap.standard1v1(), true, 50);
    List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
    entities.add(building(7, 3500, 14000, 1000));
    FootprintOverlay.buildOverlay(other, entities);
    grid = other;

    assertSameRoute(CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);
  }

  @Test
  void handsOutARouteTheCallerMayChange() {
    Route first =
        optimized.route(
            grid, CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);
    Route expected = first.copy();
    first.pop();
    first.set(0, 0);

    Route second =
        optimized.route(
            grid, CellCosts.standard(), GridEntityState.MOVING, 1, false, false, 7, 20, 6, 48, 1);

    assertThat(second).isEqualTo(expected).isNotSameAs(first);
  }
}
