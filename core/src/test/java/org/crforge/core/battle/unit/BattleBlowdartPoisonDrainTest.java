/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.crforge.core.battle.GameData.fields;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.BattleTowers;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.pathfinding.combat.DamageResult;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * When the evolved Dart Goblin's poison damage lands: its run hands each hit to the game's damage
 * entry, which queues it for the holder's damage drain, after every post-hook. So a target the
 * poison kills is still alive through the post-hooks of that tick, and dies at the drain: a
 * spawner's child made in a post-hook of that tick still finds it with its hit points.
 *
 * <p>The scene: the evolved Dart Goblin of the bottom side throws at the top side's right princess
 * tower until a poison damage run is going on it, then leaves; the poison keeps going on the tower
 * (the controller's crown tower duration is written longer than the scene). A Witch of the bottom
 * side, at its own end of the arena and written to make one child in each post-hook, is played;
 * once every dart has landed the tower is left with one hit point, so the next poison hit kills it.
 *
 * <p>Before client 17, the hit the run queues carries the side of the poison area that last raised
 * its amount, the thrower's: a unit the poison kills at the drain dies for that side, so in a match
 * a unit whose row gives the opponent elixir on its death pays it to the thrower's king. The hit
 * has no attacker, so the killed action of such a unit is handed a cause that carries that side
 * alone, no object.
 *
 * <p>Client 17's damage entry takes no side: a queued hit's side is its attacker's, and none
 * without one. The poison's hit has no attacker, so a unit it kills dies for no side: its death
 * pays no elixir and its killed action is not scheduled.
 */
class BattleBlowdartPoisonDrainTest {

  private static final String CONTROLLER = "blowdart_evo_darts_controller";

  private static final String POISON = "blowdart_aeo_evo_poison";

  private static final List<String> AREAS =
      List.of(
          "BlowDartPoisonAeO_baseDamage",
          "BlowDartPoisonAeO_midDamage",
          "BlowDartPoisonAeO_fullDamage");

  /** A Rare card at its first level. */
  private static final int LEVEL = 3;

  /** Side 1's right princess tower, at (14500, 25500). */
  private static final String TOWER = "PrincessTower_1_2";

  /** The Witch's time between its waves: one step, so it makes a child in each post-hook. */
  private static final int STEP_MS = 50;

  /** Steps after the Dart Goblin leaves by which every dart it threw has landed. */
  private static final int DARTS_LANDED = 100;

  /** The steps the scene may take to reach each of its points. */
  private static final int LIMIT = 400;

  /** The smallest blob of the Elixir Golem, which gives the opponent elixir as it dies. */
  private static final String BLOB = "ElixirGolem4";

  /** The poisoned unit's level, high enough for it to outlive the darts that start the poison. */
  private static final int BLOB_LEVEL = 11;

  /** Each side's deck in the match: the scene plays no card. */
  private static final List<String> DECK = Collections.nCopies(8, "Knight");

  @TempDir static Path folder;

  private static GameTables tables;

  private static BattleRecords records;

  @BeforeAll
  static void writeTheScene() throws IOException {
    GameData.altered(
        folder,
        "actions",
        rows -> {
          ObjectNode controller = fields(rows, CONTROLLER);
          controller
              .put("MaxStacks", 3)
              .put("SpawnInterval", 1000)
              .put("CrownTowerDuration", 60000)
              .put("Duration", 999999);
          ArrayNode checks = controller.putArray("StackAmountChecks");
          checks.add(1).add(4).add(7);
          fields(rows, POISON)
              .put("HitSpeed", 1000)
              .put("Duration", 1000)
              .put("CrownTowerDuration", 1000);
        });
    GameData.alterLoaded(
        folder,
        "area_effect_objects",
        rows -> {
          for (String area : AREAS) {
            GameData.columns(rows, area)
                .put("HitSpeedOffset", 250)
                .put("HitSpeed", 250)
                .put("LifeDuration", 1000)
                .put("Radius", 1500);
          }
        });
    GameData.alterLoaded(
        folder,
        "characters",
        rows -> {
          GameData.columns(rows, "BlowdartGoblin_EV1")
              .put("HitSpeed", 800)
              .put("LoadTime", 450)
              .put("DeployTime", 1000)
              .put("Range", 6500)
              .put("SightRange", 7000)
              .put("ProjectileStartRadius", 1200)
              .put("ProjectileStartZ", 1600);
          GameData.columns(rows, "Witch")
              .put("SpawnCharacter", "Skeleton")
              .put("SpawnNumber", 1)
              .put("SpawnPauseTime", STEP_MS)
              .put("SpawnStartTime", 0);
        });
    GameData.alterLoaded(
        folder,
        "projectiles",
        rows -> {
          GameData.columns(rows, "BlowdartGoblinEvoProjectile").put("Speed", 800);
          GameData.columns(rows, "BlowdartGoblinEvoProjectile_Special").put("Speed", 800);
        });
    GameData.alterLoaded(folder, "spawn_groups", GameData::placeTowers);
    tables = GameTables.load(folder);
    records = new BattleRecords(tables);
  }

  /** True while a poison damage run is going on the entity. */
  private static boolean poisoned(WorldEntity entity) {
    for (ActionInstance run : entity.actionHolder().running()) {
      if (run instanceof BlowdartDamageRun) {
        return true;
      }
    }
    return false;
  }

  @Test
  @DisplayName(
      "the poison's damage lands at the drain: on the step it kills the tower, a child made in a"
          + " post-hook of that step still finds the tower with its hit points")
  void thePoisonKillsAtTheDrain() {
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    TowerEntity tower = BattleTowers.towerNamed(match.getBattle(), TOWER);
    int[] killed = {-1};
    // The tower's hit points as each step's Witch child is made, by step.
    Map<Integer, Integer> atSpawn = new HashMap<>();
    match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void directHitDealt(
                  int tick, WorldEntity target, int damage, DamageResult result) {
                if (target == tower && result.died()) {
                  killed[0] = tick;
                }
              }

              @Override
              public void characterSpawned(
                  int tick, SpawnHost source, CharacterEntity child, int x, int y) {
                if (source instanceof CharacterEntity spawner
                    && spawner.getData().name().equals("Witch")) {
                  atSpawn.put(tick, tower.getHitPoints().getHitPoints());
                }
              }
            });
    CharacterEntity goblin =
        match.deploy(0, records.unit("BlowdartGoblin_EV1"), LEVEL, 0, 14500, 18000);
    while (!poisoned(tower) && match.getBattle().getTick() < LIMIT) {
      match.getBattle().step();
    }
    assertThat(poisoned(tower)).as("a poison damage run goes on the tower").isTrue();
    match.getWorld().getHits().kill(goblin, null);
    match.deploy(match.getBattle().getTick() + 1, records.unit("Witch"), LEVEL, 0, 3500, 5000);
    for (int i = 0; i < DARTS_LANDED; i++) {
      match.getBattle().step();
    }
    assertThat(poisoned(tower)).as("the poison keeps going after the darts").isTrue();
    tower.getHitPoints().setHitPoints(1);
    int until = match.getBattle().getTick() + LIMIT;
    while (killed[0] < 0 && match.getBattle().getTick() < until) {
      match.getBattle().step();
    }

    assertThat(killed[0]).as("the poison kills the tower").isNotNegative();
    assertThat(atSpawn)
        .as("the Witch makes a child on the step of the kill")
        .containsKey(killed[0]);
    assertThat(atSpawn.get(killed[0]))
        .as("the tower still has its hit point in the post-hooks of the step the poison kills it")
        .isEqualTo(1);
  }

  /**
   * Plays the evolved Dart Goblin of the bottom side at a unit of the top side, walking down past
   * it, until a poison damage run goes on the unit; then takes the Dart Goblin away, lets every
   * dart it threw land, and leaves the unit with one hit point, so the next poison hit kills it.
   *
   * @param battle the battle
   * @param row the unit's row
   * @param level the unit's level, high enough for it to outlive the darts
   * @return the unit
   */
  private static CharacterEntity poisonedToOneHitPoint(
      Standard1v1Battle battle, String row, int level) {
    CharacterEntity unit = battle.deploy(0, records.unit(row), level, 1, 14500, 22000);
    CharacterEntity goblin =
        battle.deploy(0, records.unit("BlowdartGoblin_EV1"), LEVEL, 0, 14500, 16000);
    while (!poisoned(unit) && battle.getBattle().getTick() < LIMIT) {
      battle.getBattle().step();
    }
    assertThat(poisoned(unit)).as("a poison damage run goes on the unit").isTrue();
    battle.getWorld().getHits().kill(goblin, null);
    for (int i = 0; i < DARTS_LANDED; i++) {
      battle.getBattle().step();
    }
    assertThat(unit.getHitPoints().getHitPoints()).as("the unit outlives the darts").isPositive();
    assertThat(poisoned(unit)).as("the poison keeps going after the darts").isTrue();
    unit.getHitPoints().setHitPoints(1);
    return unit;
  }

  /** Steps the battle until the unit has died, at most {@link #LIMIT} steps. */
  private static void stepUntilDead(Standard1v1Battle battle, CharacterEntity unit) {
    int until = battle.getBattle().getTick() + LIMIT;
    while (HitPoints.alive(unit.getHitPoints()) && battle.getBattle().getTick() < until) {
      battle.getBattle().step();
    }
    assertThat(HitPoints.alive(unit.getHitPoints())).as("the poison kills the unit").isFalse();
  }

  /** Whether the tables are of a data version client 17's rules play. */
  private static boolean client17() {
    return GameVersions.CLIENT_17_456_DATA.contains(tables.version());
  }

  @Test
  @DisplayName(
      "a unit the poison kills at the drain pays its ManaOnDeathForOpponent to the thrower's side,"
          + " and nothing on client 17, where the poison's hit carries no side")
  void aPoisonKillPaysTheThrowersSide() {
    Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);
    LadderMatch match = battle.startLadderMatch(DECK, DECK, 0, 0);
    List<String> paid = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void deathElixirPaid(int tick, WorldEntity dying, int side, int amount) {
                paid.add(dying.name() + " " + side + " " + amount);
              }
            });
    // The smallest Elixir Golem blob, which gives the opponent elixir as it dies.
    CharacterEntity blob = poisonedToOneHitPoint(battle, BLOB, BLOB_LEVEL);
    int before = match.side(0).getElixir();
    stepUntilDead(battle, blob);

    if (client17()) {
      // A death for no side pays no one.
      assertThat(paid).isEmpty();
      return;
    }
    // The row's ManaOnDeathForOpponent in thousandths of an elixir, paid in ten-thousandths.
    int payout = records.unit(BLOB).manaOnDeathForOpponent() * 10;
    assertThat(paid).containsExactly(BLOB + " 0 " + payout);
    assertThat(match.side(0).getElixir()).isGreaterThanOrEqualTo(before + payout);
  }

  @Test
  @DisplayName(
      "the Boss Bandit the poison kills checks its killer with a cause that carries the thrower's"
          + " side alone, no object: its check of the killer's row runs nothing; on client 17 it"
          + " dies for no side and its check is not scheduled")
  void aPoisonKillHandsTheKilledActionTheSideAlone() {
    Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);
    List<String> scheduled = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void deathHooksScheduled(
                  int tick,
                  WorldEntity dying,
                  BattleEntity attacker,
                  int side,
                  List<String> hooks,
                  boolean inPendingPass) {
                scheduled.add(dying.name() + " by " + attacker + " side " + side + " " + hooks);
              }
            });
    CharacterEntity bossBandit = poisonedToOneHitPoint(battle, "BossBandit", BLOB_LEVEL);
    List<String> runs = new ArrayList<>();
    bossBandit
        .actionHolder()
        .setListener(
            new ActionHolder.Listener() {
              @Override
              public void started(BattleAction action, int phase) {
                runs.add(action.name());
              }
            });
    stepUntilDead(battle, bossBandit);
    battle.getBattle().step();

    if (client17()) {
      assertThat(scheduled).isEmpty();
      assertThat(runs).isEmpty();
      return;
    }
    String check = records.unit("BossBandit").onKilledAction();
    assertThat(scheduled).containsExactly("BossBandit by null side 0 [" + check + "]");
    // The check runs with no object to compare, and so schedules neither of its actions.
    assertThat(runs).containsExactly(check);
  }
}
