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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link OptimizedEndpointSelector} held to {@link FaithfulEndpointSelector}: the same cell for
 * every question, whether it answers from the cells it kept or passes the question on.
 */
class OptimizedEndpointSelectorTest {

  private static final int CELL = TileMap.CELL_UNITS;
  private static final int WIDTH_UNITS = 36 * CELL;
  private static final int HEIGHT_UNITS = 64 * CELL;

  private CellGrid grid;
  private EndpointSelector faithful;
  private EndpointSelector optimized;

  @BeforeEach
  void setUp() {
    grid = new CellGrid(TileMap.standard1v1(), true, PathfindingGlobals.PATHFINDING_BUILDING_COST);
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    faithful = new FaithfulEndpointSelector();
    optimized = new OptimizedEndpointSelector();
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

  /** Asks both selectors one question about a target in its own cell. */
  private void assertSameCell(
      int unitX, int unitY, boolean air, int targetX, int targetY, int range) {
    assertSameCell(unitX, unitY, air, targetX / CELL, targetY / CELL, targetX, targetY, range);
  }

  /** Asks both selectors one question and holds the optimized answer to the faithful one. */
  private void assertSameCell(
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
    assertThat(actual)
        .as(
            "unit at (%d, %d), air %s, target at (%d, %d) in cell (%d, %d), range %d",
            unitX, unitY, air, targetX, targetY, targetCol, targetRow, range)
        .isEqualTo(expected);
  }

  /** A position on a column or row edge, on a cell centre or anywhere, which is where ties are. */
  private static int coordinate(Random random, int limit) {
    return switch (random.nextInt(4)) {
      case 0 -> random.nextInt(limit / CELL) * CELL;
      case 1 -> random.nextInt(limit / CELL) * CELL + CELL / 2;
      default -> random.nextInt(limit);
    };
  }

  @Test
  void answersAsTheFaithfulSelectorForUnitsAboutOneTower() {
    // The left princess tower of side 1 as the target, for a melee and a ranged reach.
    for (int range : new int[] {1200, 1600, 2200, 5000, 6500}) {
      for (int unitX = 0; unitX < WIDTH_UNITS; unitX += 250) {
        for (int unitY = 18000; unitY < 32000; unitY += 1750) {
          assertSameCell(unitX, unitY, false, 3500, 25500, range);
          assertSameCell(unitX, unitY, true, 3500, 25500, range);
        }
      }
    }
  }

  @Test
  void answersAsTheFaithfulSelectorForRandomQuestionsWhileTheBuildingsComeAndGo() {
    Random random = new Random(20270101L);
    List<int[]> targets = new ArrayList<>();
    for (int question = 0; question < 60000; question++) {
      if (question % 500 == 499) {
        // A new tick, with the towers alone or with a building about the middle of a lane.
        List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
        if (random.nextBoolean()) {
          entities.add(
              building(7, 2000 + random.nextInt(14000), 9000 + random.nextInt(14000), 750));
        }
        grid.swap();
        FootprintOverlay.buildOverlay(grid, entities);
      }
      int[] target;
      if (!targets.isEmpty() && random.nextInt(8) != 0) {
        // Most questions are about a target asked about before, as in a battle.
        target = targets.get(random.nextInt(Math.min(targets.size(), 12)));
      } else {
        target =
            new int[] {
              coordinate(random, WIDTH_UNITS),
              coordinate(random, HEIGHT_UNITS),
              random.nextInt(5) == 0 ? random.nextInt(12000) : 800 + random.nextInt(6) * 700,
              random.nextInt(3) == 0 ? 1 : 0
            };
        targets.add(0, target);
      }
      assertSameCell(
          coordinate(random, WIDTH_UNITS),
          coordinate(random, HEIGHT_UNITS),
          target[3] == 1,
          target[0],
          target[1],
          target[2]);
    }
  }

  @Test
  void aUnitExactlyBetweenTwoColumnsTakesTheOneItsSideVisitsFirst() {
    // A wide reach about the middle of the arena, so both columns beside the unit qualify.
    for (int unitX = CELL; unitX < WIDTH_UNITS; unitX += CELL) {
      for (int repeat = 0; repeat < 2; repeat++) {
        assertSameCell(unitX, 14000, false, 9000, 20000, 9000);
        assertSameCell(unitX, 20250, false, 9000, 20000, 9000);
      }
    }
  }

  @Test
  void twoStretchesOfOneRowAsNearGoToTheOneVisitedFirst() {
    // A building in the middle of the reach splits its rows in two; a unit above the middle of the
    // gap is as near to the cell on either side of it.
    List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
    entities.add(building(7, 6000, 20000, 500));
    grid.swap();
    FootprintOverlay.buildOverlay(grid, entities);
    for (int unitX : new int[] {5750, 6000, 6250, 12000, 12250}) {
      for (int unitY : new int[] {19750, 20250, 24000, 16000}) {
        for (int repeat = 0; repeat < 2; repeat++) {
          assertSameCell(unitX, unitY, false, 6000, 20000, 3000);
          assertSameCell(WIDTH_UNITS - unitX, unitY, false, WIDTH_UNITS - 6000, 20000, 3000);
        }
      }
    }
  }

  @Test
  void answersAsTheFaithfulSelectorAcrossTheRiverWhereOnlyWaterIsInReach() {
    // A target in the river with a short reach: every qualifying cell is one to avoid.
    for (int unitX = 250; unitX < WIDTH_UNITS; unitX += 1500) {
      for (int repeat = 0; repeat < 2; repeat++) {
        assertSameCell(unitX, 12000, false, 1750, 15750, 400);
        assertSameCell(unitX, 12000, true, 1750, 15750, 400);
        assertSameCell(unitX, 12000, false, 1750, 15750, 0);
      }
    }
  }

  @Test
  void answersAsTheFaithfulSelectorForUnitsAndTargetsOffTheMap() {
    int[][] questions = {
      {-1, 5000, 3500, 6500, 1600},
      {5000, -1, 3500, 6500, 1600},
      {WIDTH_UNITS, 5000, 3500, 6500, 1600},
      {5000, HEIGHT_UNITS, 3500, 6500, 1600},
      {5000, 5000, -3000, 6500, 1600},
      {5000, 5000, 3500, -9000, 1600},
      {5000, 5000, WIDTH_UNITS + 4000, 6500, 1600},
      {5000, 5000, 3500, 6500, 60000},
    };
    for (int[] q : questions) {
      for (int repeat = 0; repeat < 3; repeat++) {
        assertSameCell(q[0], q[1], false, q[2], q[3], q[4]);
        assertSameCell(q[0], q[1], true, q[2], q[3], q[4]);
      }
    }
  }

  @Test
  void oneTargetAskedAboutWithManyRangesKeepsEachRangesCells() {
    // The same point with a hundred reaches, over and over: far more than there are slots, so a
    // slot is taken over by another reach of the same target all the time.
    for (int pass = 0; pass < 4; pass++) {
      for (int range = 0; range <= 6000; range += 60) {
        assertSameCell(7250 + pass * 500, 9000, false, 3500, 25500, range);
        assertSameCell(1250, 30000 - pass * 500, true, 3500, 25500, range);
      }
    }
  }

  @Test
  void theSquareLiesAboutTheTargetCellGivenNotAboutThePointsOwn() {
    // The scan's square is about the cell it is given, the distances are from the point: the same
    // point with the square moved keeps other cells.
    for (int pass = 0; pass < 3; pass++) {
      for (int shiftCol = -3; shiftCol <= 3; shiftCol++) {
        for (int shiftRow = -3; shiftRow <= 3; shiftRow++) {
          for (int unitX : new int[] {1250, 9000, 16750}) {
            assertSameCell(unitX, 21000, false, 18 + shiftCol, 40 + shiftRow, 9250, 20250, 1600);
          }
        }
      }
    }
  }

  @Test
  void aTargetThatMovesWithinItsCellIsAnotherTarget() {
    // A target walking across one cell, a few units a step: the cells in reach change with it
    // though its cell does not, so the cells kept for where it was do not answer for where it is.
    for (int pass = 0; pass < 3; pass++) {
      for (int step = 0; step < CELL; step += 7) {
        for (int unit = 0; unit < 6; unit++) {
          int unitX = 1250 + unit * 3000;
          assertSameCell(unitX, 21000, false, 9000 + step, 25250, 1650);
          assertSameCell(unitX, 21000, false, 9000 + step, 25250, 1650);
          assertSameCell(21000 - unitX, 30000, false, 9250, 25000 + step, 1650);
          assertSameCell(21000 - unitX, 30000, false, 9250, 25000 + step, 1650);
        }
      }
    }
  }

  @Test
  void keepsNothingFromAnotherGrid() {
    int here = faithful.select(grid, 9250, 14000, false, 18, 40, 9250, 20250, 1600);
    for (int repeat = 0; repeat < 3; repeat++) {
      assertSameCell(9250, 14000, false, 9250, 20250, 1600);
    }

    // Another battle's grid, with a building on the cell that was the answer, asked the same.
    CellGrid other = new CellGrid(TileMap.standard1v1(), true, 50);
    List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
    entities.add(
        building(
            7,
            ReferenceEndpoint.unpackCol(here) * CELL + CELL / 2,
            ReferenceEndpoint.unpackRow(here) * CELL + CELL / 2,
            750));
    FootprintOverlay.buildOverlay(other, entities);
    // The two grids' overlays carry the same number and are not the same overlay.
    assertThat(other.overlayVersion()).isEqualTo(grid.overlayVersion());
    assertThat(faithful.select(other, 9250, 14000, false, 18, 40, 9250, 20250, 1600))
        .isNotEqualTo(here);
    grid = other;

    for (int repeat = 0; repeat < 3; repeat++) {
      assertSameCell(9250, 14000, false, 9250, 20250, 1600);
    }
  }

  @Test
  void answersAsTheFaithfulSelectorBeforeAnyBuildAndRightAfterARotation() {
    grid = new CellGrid(TileMap.standard1v1(), true, 50);
    for (int repeat = 0; repeat < 3; repeat++) {
      assertSameCell(7250, 9000, false, 3500, 25500, 1600);
    }
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    for (int repeat = 0; repeat < 3; repeat++) {
      assertSameCell(7250, 9000, false, 3500, 25500, 1600);
    }
    // The overlay is all zero until the next build: the cells kept from before are not its answer.
    grid.swap();
    for (int repeat = 0; repeat < 3; repeat++) {
      assertSameCell(7250, 9000, false, 3500, 25500, 1600);
    }
  }
}
