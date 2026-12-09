/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.pathfinding.grid.TileMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The lock claim and the arc pull, as the Barbarian King's pull runs them: an area effect's
 * starting group claims a lock on every enemy its resolver finds into a list of its context, and a
 * step later runs the pull on each listed unit, which yanks it in an arc onto a ring around the
 * area effect, its place in the list giving its angle.
 *
 * <p>The altered tables give a new area effect such a starting group, with hand-written action,
 * resolver and shape rows; two enemy Knights, their movement and targeting switched off, stand in
 * its radius.
 */
class BattleArcPullTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String AREA = "Test_pull_area";
  private static final String START = "Test_pull_start";
  private static final String CLAIM = "Test_pull_claim";
  private static final String EXECUTE = "Test_pull_execute";
  private static final String YANK = "Test_pull_yank";
  private static final String RESOLVER = "Test_pull_resolver";
  private static final String SHAPE = "Test_pull_shape";
  private static final String LIST = "TestPullTargets";

  /** The pull's duration and the ring's radius the rows write. */
  private static final int DURATION_MS = 700;

  private static final int RING = 800;

  /** An action row of a class, its fields to fill. */
  private static ObjectNode action(ObjectNode rows, String name, String type) {
    ObjectNode row = rows.putObject(name);
    row.putNull("class");
    row.put("ClassType", type);
    ObjectNode fields = row.putObject("fields");
    fields.put("ClassType", type);
    return fields;
  }

  /** A new row of a table, after every configured one. */
  private static ObjectNode row(ObjectNode rows, String name, String type) {
    int index = rows.size();
    ObjectNode row = rows.putObject(name);
    row.put("index", index);
    row.put("class", type);
    return row.putObject("columns");
  }

  /**
   * The tables with the pull's rows.
   *
   * @param lockDuration the claim's lock duration expression
   */
  private static GameTables tables(Path folder, String lockDuration) throws IOException {
    GameData.altered(
        folder,
        "actions",
        actions -> {
          ObjectNode start = action(actions, START, "ActionGroup");
          start.put("ContextMode", "Create");
          start.putArray("SubActions").add(CLAIM).add(EXECUTE);
          start.putArray("SubActionsDelay").add(0).add(50);
          ObjectNode claim = action(actions, CLAIM, "ActionClaimLocksOnResolvedGameObjects");
          claim.put("Amount", 999);
          claim.put("Resolver", RESOLVER);
          claim.put("ResultKey", LIST);
          claim.put("LockDurationExpression", lockDuration);
          ObjectNode execute = action(actions, EXECUTE, "ActionRunActionOnObjectsInContext");
          execute.put("Key", LIST);
          execute.put("ActionToExecute", YANK);
          ObjectNode yank = action(actions, YANK, "ActionArcPullToPosition");
          yank.put("DestinationMode", "Frozen");
          yank.put("LandingSpread", "Ring");
          yank.put("SpreadRadiusExpression", String.valueOf(RING));
          yank.put("TargetListKey", LIST);
          yank.put("TimeExpression", String.valueOf(DURATION_MS));
          yank.put("XPositionExpression", "x");
          yank.put("YPositionExpression", "y");
          yank.put("PeakHeight", 5000);
          yank.put("PeakHeightCap", 6000);
        });
    GameData.alterLoaded(
        folder,
        "area_effect_objects",
        rows -> {
          ObjectNode columns = row(rows, AREA, "LogicAreaEffectObjectData");
          columns.put("LifeDuration", 2000);
          columns.put("OnStartingAction", START);
          columns.put("Radius", 5500);
          columns.put("Rarity", "Common");
        });
    GameData.alterLoaded(
        folder,
        "shapes",
        rows -> {
          ObjectNode columns = row(rows, SHAPE, "LogicCircleShapeData");
          columns.put("ClassType", "Circle");
          columns.put("Radius", 5500);
        });
    GameData.alterLoaded(
        folder,
        "target_resolvers",
        rows -> {
          ObjectNode columns = row(rows, RESOLVER, "LogicGameObjectResolverData");
          columns.put("Filter", GameData.TEST_FILTER);
          columns.put("Shape", SHAPE);
          columns.putArray("StrategyList").add("RESOLVER_STRATEGY_CLOSEST_TARGET");
        });
    GameData.addTestFilter(
        folder, columns -> columns.put("MatchTeamOwn", false).put("MatchTeamEnemy", true));
    return GameTables.load(folder);
  }

  /** A pull as it started and as it ended, for one unit. */
  private record Pull(String unit, int toX, int toY, Boolean cutShort, int endX, int endY) {}

  /** The battle, the pulls it saw, by unit, and the area effect's point. */
  private record Scene(Standard1v1Battle battle, List<Pull> pulls) {}

  /**
   * Places two enemy Knights, held where they stand, and the area effect for side 0 at a point, and
   * runs the battle until both pulls ended.
   *
   * @param nearY the near Knight's point along the length, the far one 1000 further
   */
  private static Scene run(GameTables tables, int x, int y, int nearY) {
    return run(tables, x, y, nearY, false);
  }

  /**
   * As {@link #run(GameTables, int, int, int)}, the far Knight's hit points set to none after the
   * step that claimed it when asked, so it leaves before its pull starts.
   */
  private static Scene run(GameTables tables, int x, int y, int nearY, boolean farLeaves) {
    BattleRecords records = new BattleRecords(tables);
    Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);
    BattleWorld world = battle.getWorld();
    CharacterEntity near = battle.deploy(0, records.unit("Knight"), LEVEL, 1, x, nearY, "near");
    CharacterEntity far =
        battle.deploy(0, records.unit("Knight"), LEVEL, 1, x, nearY + 1000, "far");
    for (CharacterEntity knight : List.of(near, far)) {
      knight.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      knight.setActive(CharacterEntity.TARGETING_SLOT, false);
    }
    List<Pull> pulls = new ArrayList<>();
    int[] admitted = {-1};
    world.addObserver(
        new WorldObserver() {
          @Override
          public void arcPullStarted(
              int tick,
              CharacterEntity unit,
              String action,
              int fromX,
              int fromY,
              int toX,
              int toY,
              int duration) {
            pulls.add(new Pull(unit.name(), toX, toY, null, 0, 0));
          }

          @Override
          public void areaEffectAdmitted(int tick, AreaEffectEntity areaEffect) {
            admitted[0] = tick;
          }

          @Override
          public void arcPullEnded(int tick, CharacterEntity unit, String action, boolean cut) {
            for (int i = 0; i < pulls.size(); i++) {
              Pull pull = pulls.get(i);
              if (pull.unit().equals(unit.name())) {
                int ex = unit.getView().getX();
                int ey = unit.getView().getY();
                pulls.set(i, new Pull(pull.unit(), pull.toX(), pull.toY(), cut, ex, ey));
              }
            }
          }
        });
    battle.placeAreaEffect(2, AREA, LEVEL, 0, x, y, "pull");
    while (battle.getBattle().getTick() < 40) {
      battle.getBattle().step();
      // The claim runs in the first step after the area effect is admitted; the pull starts a
      // step later.
      if (farLeaves && admitted[0] >= 0 && battle.getBattle().getTick() == admitted[0] + 2) {
        far.getHitPoints().setHitPoints(0);
      }
    }
    return new Scene(battle, pulls);
  }

  private static Pull pull(Scene scene, String unit) {
    return scene.pulls().stream().filter(p -> p.unit().equals(unit)).findFirst().orElseThrow();
  }

  @Test
  @DisplayName(
      "the claim lists the enemies nearest first, and each is pulled onto the ring around the area"
          + " effect at its place's angle, landing on the destination")
  void eachListedEnemyLandsOnTheRing(@TempDir Path folder) throws IOException {
    Scene scene = run(tables(folder, "750"), 9000, 12000, 13500);

    assertThat(scene.pulls()).hasSize(2);
    // Two listed: the nearest at the angle 0, the other at 180.
    assertThat(pull(scene, "near"))
        .isEqualTo(new Pull("near", 9000 + RING, 12000, false, 9000 + RING, 12000));
    assertThat(pull(scene, "far"))
        .isEqualTo(new Pull("far", 9000 - RING, 12000, false, 9000 - RING, 12000));
  }

  @Test
  @DisplayName(
      "a ring point on water moves to the centre of a tile near it that is not water, and the unit"
          + " lands there")
  void aRingPointOnWaterMovesOffTheWater(@TempDir Path folder) throws IOException {
    GameTables tables = tables(folder, "750");
    BattleWorld probe = new Standard1v1Battle(tables, LEVEL, false).getWorld();
    TileMap map = probe.getTileMap();
    // A point in the river, away from both bridges, whose ring points lie on water too.
    int x = map.widthUnits() / 2;
    int y = map.heightUnits() / 2;
    int cell = TileMap.CELL_UNITS;
    assertThat(map.isWater((x + RING) / cell, y / cell))
        .as("the ring point lies on water")
        .isTrue();

    Scene scene = run(tables, x, y, y - 3000);

    Pull near = pull(scene, "near");
    assertThat(near.toX() % cell).isEqualTo(cell / 2);
    assertThat(near.toY() % cell).isEqualTo(cell / 2);
    assertThat(map.isWater(near.toX() / cell, near.toY() / cell)).isFalse();
    assertThat(Math.abs(near.toX() / cell - (x + RING) / cell)).isLessThanOrEqualTo(5);
    assertThat(Math.abs(near.toY() / cell - y / cell)).isLessThanOrEqualTo(5);
    assertThat(near.cutShort()).isFalse();
    assertThat(near.endX()).isEqualTo(near.toX());
    assertThat(near.endY()).isEqualTo(near.toY());
  }

  @Test
  @DisplayName(
      "a claimed unit that leaves before the pulls start is taken out of the list, so the ring"
          + " counts only the unit left, which is pulled onto the area effect's own point")
  void aUnitThatLeavesBeforeThePullIsCountedOut(@TempDir Path folder) throws IOException {
    Scene scene = run(tables(folder, "750"), 9000, 12000, 13500, true);

    assertThat(scene.pulls()).extracting(Pull::unit).containsExactly("near");
    // One listed: no ring, the destination the area effect's point.
    assertThat(pull(scene, "near")).isEqualTo(new Pull("near", 9000, 12000, false, 9000, 12000));
  }

  @Test
  @DisplayName(
      "a lock that runs out before the pull lands cuts the pull short, the unit left part of the"
          + " way")
  void aLockThatRunsOutCutsThePullShort(@TempDir Path folder) throws IOException {
    Scene scene = run(tables(folder, "200"), 9000, 12000, 13500);

    Pull near = pull(scene, "near");
    assertThat(near.cutShort()).isTrue();
    assertThat(near.endX()).isBetween(9000, 9000 + RING - 1);
    assertThat(near.endY()).isBetween(12001, 13499);
  }
}
