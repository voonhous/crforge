/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A dasher's targeting visit that finds no reference in dash range clears the dash wind-up only on
 * a step whose time passes for the unit: every character carries the buff component, and with it
 * the visit asks the buffs' scaled time step first. A frozen dasher whose reference has just gone
 * keeps its wind-up through that visit, so the wind-up still stops it and shuts its push until the
 * freeze switches its targeting component off.
 *
 * <p>The scene: the bottom side's Mega Knight walks up to a standing enemy across the river and
 * winds a long dash up. The enemy is killed by a hit dealt at a step's drain, after the Mega
 * Knight's targeting visit, and the Mega Knight is frozen before its next targeting visit, as a
 * freeze a hit lands after the unit's combat gate is. The towers are passive. The scene writes
 * every column its outcome is read from: the units' hit points, movement, mass, radius, range,
 * sight, attack pace and dash columns, and the freeze's multipliers.
 */
class BattleFrozenWindupNoReferenceTest {

  /** The level the scene's units are placed at: the first, whose stats are the rows' own. */
  private static final int LEVEL = 1;

  /** The dash wind-up, long enough to outlast the scene. */
  private static final int DASH_COOLDOWN = 6000;

  /** How long the freeze lasts. */
  private static final int FREEZE_TIME = 500;

  /** Long enough for the Mega Knight to deploy, walk up and start winding up. */
  private static final int TICKS = 400;

  /** The configured tables with the scene's columns written. */
  private static GameTables written(Path folder) throws IOException {
    GameData.copyConfigured(folder);
    GameData.alterLoaded(
        folder,
        "characters",
        rows -> {
          GameData.columns(rows, "MegaKnight")
              .put("Hitpoints", 100_000)
              .put("Speed", 60)
              .put("Mass", 18)
              .put("CollisionRadius", 750)
              .put("Range", 1200)
              .put("SightRange", 5500)
              .put("DeployTime", 1000)
              .put("HitSpeed", 1700)
              .put("LoadTime", 1200)
              .put("Damage", 10)
              .put("DashMinRange", 3500)
              .put("DashMaxRange", 5000)
              .put("DashCooldown", DASH_COOLDOWN)
              .put("DashConstantTime", 800)
              .put("DashLandingTime", 300)
              .put("DashDamage", 10)
              .put("DashRadius", 2200)
              .put("JumpHeight", 3000)
              .put("JumpSpeed", 250);
          GameData.columns(rows, "Golem")
              .put("Hitpoints", 100_000)
              .put("Speed", 0)
              .put("Mass", 20)
              .put("CollisionRadius", 750)
              .put("Range", 500)
              .put("SightRange", 500)
              .put("DeployTime", 50)
              .put("Damage", 1);
        });
    GameData.alterLoaded(
        folder,
        "character_buffs",
        rows ->
            GameData.columns(rows, "ZapFreeze")
                .put("HitSpeedMultiplier", -100)
                .put("SpeedMultiplier", -100)
                .put("SpawnSpeedMultiplier", -100));
    GameData.writeTowers(folder);
    return GameTables.load(folder);
  }

  /** The Mega Knight winding its dash up on the standing enemy, one step into the wind-up. */
  private record Scene(Standard1v1Battle match, CharacterEntity megaKnight, CharacterEntity enemy) {

    static Scene windingUp(Path folder) throws IOException {
      Standard1v1Battle match = new Standard1v1Battle(written(folder), LEVEL, false);
      CharacterEntity enemy =
          match.deploy(
              0, match.getWorld().getRecords().unit("Golem"), LEVEL, 1, 3500, 23000, "golem");
      CharacterEntity megaKnight =
          match.deploy(
              0, match.getWorld().getRecords().unit("MegaKnight"), LEVEL, 0, 3500, 13000, "mk");
      while (megaKnight.getUnit().targeting().getDashWindupMs() <= 0) {
        assertThat(match.getBattle().getTick()).as("the wind-up starts").isLessThan(TICKS);
        match.getBattle().step();
      }
      match.getBattle().step();
      return new Scene(match, megaKnight, enemy);
    }

    /**
     * Kills the enemy at the next step's drain and runs that step: its death takes the reference
     * after the targeting visit, so the wind-up is still running.
     */
    void killEnemy() {
      match.getWorld().getHits().kill(enemy, null);
      match.getBattle().step();
      assertThat(enemy.getHitPoints().getHitPoints()).as("the enemy is dead").isLessThan(1);
      assertThat(megaKnight.getUnit().targeting().getReference()).as("no reference").isNull();
      assertThat(windup()).as("the wind-up still running").isPositive();
    }

    int windup() {
      return megaKnight.getUnit().targeting().getDashWindupMs();
    }
  }

  @Test
  @DisplayName(
      "a frozen dasher whose reference has just gone keeps its wind-up through its targeting visit,"
          + " and stands")
  void aFrozenDasherKeepsItsWindupWhenItsReferenceGoes(@TempDir Path folder) throws IOException {
    Scene scene = Scene.windingUp(folder);
    scene.killEnemy();
    scene
        .megaKnight()
        .getBuffs()
        .apply(scene.match().getWorld().getRecords().buff("ZapFreeze"), FREEZE_TIME, 0, null, 1);
    int windup = scene.windup();
    int x = scene.megaKnight().getView().getX();
    int y = scene.megaKnight().getView().getY();
    assertThat(scene.megaKnight().isActive(CharacterEntity.TARGETING_SLOT))
        .as("the targeting component is still on as the step starts")
        .isTrue();

    scene.match().getBattle().step();

    assertThat(scene.megaKnight().getUnit().targeting().getReference()).as("no reference").isNull();
    assertThat(scene.windup()).as("the wind-up, kept and not lowered").isEqualTo(windup);
    assertThat(scene.megaKnight().getView().getX()).as("x").isEqualTo(x);
    assertThat(scene.megaKnight().getView().getY()).as("y").isEqualTo(y);
    assertThat(scene.megaKnight().isActive(CharacterEntity.TARGETING_SLOT))
        .as("the freeze has switched the targeting component off at the step's end")
        .isFalse();
  }

  @Test
  @DisplayName("a dasher whose reference has gone on a step whose time passes clears its wind-up")
  void aDasherNotFrozenClearsItsWindupWhenItsReferenceGoes(@TempDir Path folder)
      throws IOException {
    Scene scene = Scene.windingUp(folder);
    scene.killEnemy();

    scene.match().getBattle().step();

    assertThat(scene.megaKnight().getUnit().targeting().getReference()).as("no reference").isNull();
    assertThat(scene.windup()).as("the wind-up, cleared").isZero();
  }
}
