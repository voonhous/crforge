/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.crforge.core.pathfinding.GridEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * {@link CellGrid#overlayVersion()}: one number for one content of the overlay, known from the end
 * of a build until the overlay is next written.
 */
class OverlayVersionTest {

  private CellGrid grid;

  @BeforeEach
  void setUp() {
    grid = new CellGrid(TileMap.standard1v1(), true, PathfindingGlobals.PATHFINDING_BUILDING_COST);
  }

  private static GridEntity building(int id, int side, int x, int y, int radius) {
    GridEntity entity = new GridEntity();
    entity.setId(id);
    entity.setSide(side);
    entity.setX(x);
    entity.setY(y);
    entity.setCollisionRadius(radius);
    entity.setOccludes(true);
    return entity;
  }

  /** The towers and one more building. */
  private static List<GridEntity> towersAnd(GridEntity building) {
    List<GridEntity> entities = new ArrayList<>(StandardTowers.entities());
    entities.add(building);
    return entities;
  }

  /** One tick's build, after the rotation that ends the tick before. */
  private int nextTick(List<GridEntity> entities) {
    grid.swap();
    FootprintOverlay.buildOverlay(grid, entities);
    return grid.overlayVersion();
  }

  @Test
  void isUnknownUntilTheFirstBuildFinishes() {
    assertThat(grid.overlayVersion()).isEqualTo(CellGrid.OVERLAY_UNKNOWN);

    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());

    assertThat(grid.overlayVersion()).isNotEqualTo(CellGrid.OVERLAY_UNKNOWN);
  }

  @Test
  void staysTheSameWhileEveryTickStampsTheSameBoxes() {
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    int first = grid.overlayVersion();
    int[] overlay = grid.getCurrent().clone();

    for (int tick = 0; tick < 5; tick++) {
      assertThat(nextTick(StandardTowers.entities())).isEqualTo(first);
      assertThat(grid.getCurrent()).isEqualTo(overlay);
    }
  }

  @Test
  void isUnknownBetweenTheRotationAndTheNextBuild() {
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());

    grid.swap();

    // The overlay is all zero here, which is not what the number of the last build stood for.
    assertThat(grid.getCurrent()).containsOnly(0);
    assertThat(grid.overlayVersion()).isEqualTo(CellGrid.OVERLAY_UNKNOWN);
  }

  @Test
  void aBuildingThatAppearsOrLeavesTakesANewNumber() {
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    int towers = grid.overlayVersion();

    int withBuilding = nextTick(towersAnd(building(7, 0, 9000, 12000, 600)));
    int withoutIt = nextTick(StandardTowers.entities());

    assertThat(withBuilding).isNotEqualTo(towers);
    // The overlay is the first one again, yet a number is never handed out twice.
    assertThat(withoutIt).isNotIn(towers, withBuilding, CellGrid.OVERLAY_UNKNOWN);
  }

  @Test
  void anOccluderThatMovesTakesANewNumberThoughTheChangeFlagsStayDown() {
    nextTick(towersAnd(building(7, 0, 9000, 12000, 600)));
    int before = nextTick(towersAnd(building(7, 0, 9000, 12000, 600)));
    int[] overlayBefore = grid.getCurrent().clone();

    // The same entities with the same ids, one of them two cells further along.
    int after = nextTick(towersAnd(building(7, 0, 10000, 12000, 600)));

    // The per-side hash folds in ids only, so it does not see the move.
    assertThat(grid.getChangeFlags()).containsExactly(0, 0);
    assertThat(grid.getCurrent()).isNotEqualTo(overlayBefore);
    assertThat(after).isNotEqualTo(before);
  }

  @Test
  void anOccluderThatMovesWithinItsCellsKeepsTheNumber() {
    int before = nextTick(towersAnd(building(7, 0, 9100, 12100, 600)));
    int[] overlayBefore = grid.getCurrent().clone();

    // A few units further, onto the same cell edges: the same box.
    int after = nextTick(towersAnd(building(7, 0, 9200, 12200, 600)));

    assertThat(grid.getCurrent()).isEqualTo(overlayBefore);
    assertThat(after).isEqualTo(before);
  }

  @Test
  void aBoxStampedOutsideABuildMakesItUnknownUntilTheNextBuild() {
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    int built = grid.overlayVersion();

    FootprintOverlay.rasterize(grid, 9000, 16000, 500, 500, 50);

    assertThat(grid.overlayVersion()).isEqualTo(CellGrid.OVERLAY_UNKNOWN);
    // The next tick's build starts from a cleared overlay and stamps the towers alone again.
    assertThat(nextTick(StandardTowers.entities())).isEqualTo(built);
  }

  @Test
  void aSecondBuildWithoutARotationTakesANewNumber() {
    FootprintOverlay.buildOverlay(grid, towersAnd(building(7, 0, 9000, 12000, 600)));
    int first = grid.overlayVersion();

    // Nothing cleared the overlay, so it now holds the first build's boxes as well.
    FootprintOverlay.buildOverlay(grid, StandardTowers.entities());
    int second = grid.overlayVersion();

    assertThat(second).isNotIn(first, CellGrid.OVERLAY_UNKNOWN);
    // A clean build of the towers alone is another content again.
    assertThat(nextTick(StandardTowers.entities())).isNotIn(first, second);
  }

  @Test
  void aGridWithoutOcclusionsKeepsOneNumber() {
    CellGrid plain = new CellGrid(TileMap.standard1v1(), false, 50);

    FootprintOverlay.buildOverlay(plain, StandardTowers.entities());
    int first = plain.overlayVersion();
    plain.swap();
    FootprintOverlay.buildOverlay(plain, towersAnd(building(7, 0, 9000, 12000, 600)));

    assertThat(first).isNotEqualTo(CellGrid.OVERLAY_UNKNOWN);
    assertThat(plain.overlayVersion()).isEqualTo(first);
  }
}
