/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.unit.CombatObserver.Death;
import org.crforge.core.battle.unit.CombatObserver.Hit;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A combat observer is told every hit that lands, with who dealt it, what it came from, the amount
 * it came with, the amount that reached the target's hit points and what it took, and every death a
 * hit causes, with its killer and the side the kill counts for: a direct hit, a projectile's impact
 * before and after its shooter has left, an area effect's hit, a buff's damage over time with and
 * without a source, a reflected attack, a kill, a killing hit's overkill, and a hit lowered by the
 * target's damage reduction on a living target and on one already at 0 hit points.
 */
class CombatObserverTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The packed level a buff is applied at in these tests. */
  private static final int PACKED_LEVEL = 10;

  /** A battle with the towers passive, and every hit, death and launch it tells. */
  private static final class Scene {
    final Standard1v1Battle match;
    final List<Hit> hits = new ArrayList<>();
    final List<Death> deaths = new ArrayList<>();
    final List<ProjectileEntity> launched = new ArrayList<>();

    Scene() {
      this(GameData.tables());
    }

    Scene(GameTables tables) {
      match = new Standard1v1Battle(tables, LEVEL, false);
      match
          .getWorld()
          .addCombatObserver(
              new CombatObserver() {
                @Override
                public void hit(Hit hit) {
                  hits.add(hit);
                }

                @Override
                public void died(Death death) {
                  deaths.add(death);
                }
              });
      match
          .getWorld()
          .addObserver(
              new WorldObserver() {
                @Override
                public void projectileLaunched(int tick, ProjectileEntity projectile) {
                  launched.add(projectile);
                }
              });
    }

    /** A unit placed on tick 0 that never moves, under a name of its own. */
    CharacterEntity still(int side, String row, int x, int y, String name) {
      CharacterEntity unit = match.deploy(0, GameData.unit(row), LEVEL, side, x, y, name);
      unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      return unit;
    }

    /** A unit that neither moves nor attacks. */
    CharacterEntity idle(int side, String row, int x, int y, String name) {
      CharacterEntity unit = still(side, row, x, y, name);
      unit.setActive(CharacterEntity.TARGETING_SLOT, false);
      return unit;
    }

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        match.getBattle().step();
      }
    }

    HitQueue queue() {
      return match.getWorld().getHits();
    }

    List<Hit> on(WorldEntity target) {
      return hits.stream().filter(h -> h.target() == target).toList();
    }

    List<Death> deathsOf(WorldEntity dying) {
      return deaths.stream().filter(d -> d.dying() == dying).toList();
    }
  }

  private static int hitPoints(WorldEntity entity) {
    return entity.getHitPoints().getHitPoints();
  }

  @Test
  @DisplayName(
      "a direct hit is told with its dealer as dealer and cause, the amount asked and the hit"
          + " points lost")
  void aDirectHit() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    scene.step(40);
    assertThat(scene.hits).isEmpty();
    int before = hitPoints(red);

    scene.queue().dealDirectHit(blue, red.getTargetView(), 100, 0, 1000);
    scene.step(1);

    assertThat(scene.hits).hasSize(1);
    Hit hit = scene.hits.get(0);
    assertThat(hit.tick()).isEqualTo(40);
    assertThat(hit.target()).isSameAs(red);
    assertThat(hit.dealer()).isSameAs(blue);
    assertThat(hit.cause()).isSameAs(blue);
    assertThat(hit.asked()).isEqualTo(100);
    assertThat(hit.reached()).isEqualTo(100);
    assertThat(hit.hitPointsLost()).isPositive().isEqualTo(before - hitPoints(red));
    assertThat(hit.shieldLost()).isZero();
    assertThat(scene.deaths).isEmpty();
  }

  @Test
  @DisplayName(
      "a killing hit is told without its overkill, then the death once, with the dealer as killer"
          + " and its side as the killing side")
  void aKillingHitAndItsOverkill() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    scene.step(40);
    int before = hitPoints(red);

    scene.queue().dealDirectHit(blue, red.getTargetView(), before + 500, 0, 1000);
    scene.step(30);

    assertThat(scene.on(red)).hasSize(1);
    Hit hit = scene.on(red).get(0);
    assertThat(hit.asked()).isEqualTo(before + 500);
    assertThat(hit.hitPointsLost()).isEqualTo(before).isLessThan(hit.asked());
    assertThat(scene.deathsOf(red)).hasSize(1);
    Death death = scene.deathsOf(red).get(0);
    assertThat(death.tick()).isEqualTo(hit.tick());
    assertThat(death.killer()).isSameAs(blue);
    assertThat(death.killingSide()).isEqualTo(0);
    assertThat(scene.deaths).hasSize(1);
  }

  @Test
  @DisplayName(
      "a kill action's kill is told with no dealer and its killer as the cause, then the death"
          + " once, for the killer's side")
  void aKill() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    scene.step(40);
    int before = hitPoints(red);

    scene.queue().kill(red, blue);
    scene.step(30);

    assertThat(scene.on(red)).hasSize(1);
    Hit hit = scene.on(red).get(0);
    assertThat(hit.dealer()).isNull();
    assertThat(hit.cause()).isSameAs(blue);
    assertThat(hit.asked()).isEqualTo(before);
    assertThat(hit.hitPointsLost()).isEqualTo(before);
    assertThat(scene.deaths).hasSize(1);
    Death death = scene.deaths.get(0);
    assertThat(death.dying()).isSameAs(red);
    assertThat(death.killer()).isSameAs(blue);
    assertThat(death.killingSide()).isEqualTo(0);
  }

  @Test
  @DisplayName(
      "a projectile's impact is told with its shooter as the dealer and the projectile as the"
          + " cause, and with no dealer once the shooter has left the battle")
  void aProjectilesImpact() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.idle(0, "Knight", 3500, 10000, "knight");
    CharacterEntity musketeer = scene.still(1, "Musketeer", 3500, 15000, "musketeer");
    for (int i = 0; i < 200 && scene.on(knight).isEmpty(); i++) {
      scene.step(1);
    }
    assertThat(scene.on(knight)).isNotEmpty();

    Hit first = scene.on(knight).get(0);
    assertThat(first.dealer()).isSameAs(musketeer);
    assertThat(first.cause()).isInstanceOf(ProjectileEntity.class);
    assertThat(((ProjectileEntity) first.cause()).getOwner()).isSameAs(musketeer);
    assertThat(first.hitPointsLost()).isPositive();

    // The next shot launched, its shooter leaves before it lands.
    int shots = scene.launched.size();
    for (int i = 0; i < 200 && scene.launched.size() == shots; i++) {
      scene.step(1);
    }
    assertThat(scene.launched).hasSizeGreaterThan(shots);
    ProjectileEntity shot = scene.launched.get(scene.launched.size() - 1);
    int hitsBefore = scene.on(knight).size();
    scene.queue().kill(musketeer, null);
    scene.step(1);
    assertThat(scene.deathsOf(musketeer)).hasSize(1);
    assertThat(scene.deathsOf(musketeer).get(0).killer()).isNull();
    assertThat(scene.deathsOf(musketeer).get(0).killingSide()).isEqualTo(-1);
    assertThat(scene.on(knight)).as("the shot is still in flight").hasSize(hitsBefore);
    scene.step(40);

    List<Hit> late = scene.on(knight).subList(hitsBefore, scene.on(knight).size());
    assertThat(late).hasSize(1);
    assertThat(late.get(0).dealer()).isNull();
    assertThat(late.get(0).cause()).isSameAs(shot);
    assertThat(late.get(0).hitPointsLost()).isPositive();
  }

  @Test
  @DisplayName("an area effect's hit is told with no dealer and the area effect as the cause")
  void anAreaEffectsHit() {
    Scene scene = new Scene();
    CharacterEntity red = scene.idle(1, "Knight", 3500, 22000, "red");
    scene.step(40);
    int before = hitPoints(red);

    scene.match.play(40, GameData.card("Zap"), LEVEL, 0, 3500, 22000, "zap");
    scene.step(40);

    assertThat(scene.on(red)).isNotEmpty();
    for (Hit hit : scene.on(red)) {
      assertThat(hit.dealer()).isNull();
      assertThat(hit.cause()).isInstanceOf(AreaEffectEntity.class);
    }
    assertThat(scene.on(red).stream().mapToInt(Hit::hitPointsLost).sum())
        .isPositive()
        .isEqualTo(before - hitPoints(red));
  }

  @Test
  @DisplayName(
      "a buff's damage over time is told with its source as dealer and cause, and with neither"
          + " for a buff with no source, whose death counts for the buff's side")
  void aBuffsDamageOverTime() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    CharacterEntity other = scene.idle(1, "Knight", 3500, 22000, "other");
    scene.step(40);
    BuffData poison = GameData.records().buff("Poison");

    red.getBuffs().apply(poison, 5000, PACKED_LEVEL, blue, 0);
    other.getBuffs().apply(poison, 5000, PACKED_LEVEL, null, 0);
    // A sliver of hit points left, so the poison's first hit kills.
    other.getHitPoints().setHitPoints(1);
    other.refreshHitPoints();
    scene.step(60);

    assertThat(scene.on(red)).isNotEmpty();
    for (Hit hit : scene.on(red)) {
      assertThat(hit.dealer()).isSameAs(blue);
      assertThat(hit.cause()).isSameAs(blue);
    }
    assertThat(scene.on(other)).hasSize(1);
    assertThat(scene.on(other).get(0).dealer()).isNull();
    assertThat(scene.on(other).get(0).cause()).isNull();
    assertThat(scene.on(other).get(0).hitPointsLost()).isEqualTo(1);
    assertThat(scene.deathsOf(other)).hasSize(1);
    assertThat(scene.deathsOf(other).get(0).killer()).isNull();
    assertThat(scene.deathsOf(other).get(0).killingSide()).isEqualTo(0);
  }

  @Test
  @DisplayName("a reflected attack is told with the reflecting unit as the dealer and the cause")
  void aReflectedAttack() {
    Scene scene = new Scene();
    CharacterEntity giant = scene.still(0, "ElectroGiant", 3500, 11000, "giant");
    CharacterEntity musketeer = scene.still(1, "Musketeer", 3500, 12500, "musketeer");
    scene.step(60);

    assertThat(scene.on(giant)).isNotEmpty();
    for (Hit hit : scene.on(giant)) {
      assertThat(hit.dealer()).isSameAs(musketeer);
      assertThat(hit.cause()).isInstanceOf(ProjectileEntity.class);
    }
    // The Electro Giant attacks buildings alone: every hit on the Musketeer is the reflect's.
    assertThat(scene.on(musketeer)).isNotEmpty();
    for (Hit hit : scene.on(musketeer)) {
      assertThat(hit.dealer()).isSameAs(giant);
      assertThat(hit.cause()).isSameAs(giant);
      assertThat(hit.hitPointsLost()).isPositive();
    }
  }

  /** The buff whose damage reduction the reduced hits below are lowered by. */
  private static final String REDUCTION_BUFF = "Knight_Fortify_EV1";

  /** The damage reduction written on {@link #REDUCTION_BUFF}, in percent. */
  private static final int REDUCTION = 60;

  @Test
  @DisplayName(
      "a hit is told with the amount that reached the target's hit points: what it asked for on a"
          + " target with no reduction, and less the target's damage reduction on a reduced one,"
          + " living or already at 0 hit points")
  void theAmountThatReachedTheHitPoints(@TempDir Path folder) throws IOException {
    // A reduction of 60 percent, under a protection cap of 100, written into the tables.
    GameData.altered(
        folder,
        "character_buffs",
        rows -> GameData.columns(rows, REDUCTION_BUFF).put("DamageReduction", REDUCTION));
    GameData.alterLoaded(
        folder,
        "globals",
        rows -> GameData.columns(rows, "PROTECTION_CAP_PERCENTAGE").put("NumberValue", 100));
    GameTables tables = GameTables.load(folder);
    Scene scene = new Scene(tables);
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity plain = scene.idle(1, "Knight", 14500, 22000, "plain");
    CharacterEntity reduced = scene.idle(1, "Knight", 3500, 22000, "reduced");
    CharacterEntity dying = scene.idle(1, "Knight", 9000, 22000, "dying");
    scene.step(40);
    BuffData reduction = new BattleRecords(tables).buff(REDUCTION_BUFF);
    reduced.getBuffs().apply(reduction, 5000, PACKED_LEVEL, null, 0);
    dying.getBuffs().apply(reduction, 5000, PACKED_LEVEL, null, 0);
    int reducedBefore = hitPoints(reduced);
    int dyingBefore = hitPoints(dying);
    // What the reduction leaves of a hit of 100.
    int left = 100 * (100 - REDUCTION) / 100;

    scene.queue().dealDirectHit(blue, plain.getTargetView(), 100, 0, 1000);
    scene.queue().dealDirectHit(blue, reduced.getTargetView(), 100, 0, 1000);
    // A hit that kills the reduced unit, then a second one of the same step on it at 0 hit points.
    scene.queue().dealDirectHit(blue, dying.getTargetView(), dyingBefore * 3, 0, 1000);
    scene.queue().dealDirectHit(blue, dying.getTargetView(), 100, 0, 1000);
    scene.step(1);

    assertThat(scene.on(plain)).hasSize(1);
    Hit plainHit = scene.on(plain).get(0);
    assertThat(plainHit.asked()).isEqualTo(100);
    assertThat(plainHit.reached()).isEqualTo(100);
    assertThat(plainHit.hitPointsLost()).isEqualTo(100);

    assertThat(scene.on(reduced)).hasSize(1);
    Hit reducedHit = scene.on(reduced).get(0);
    assertThat(reducedHit.asked()).isEqualTo(100);
    assertThat(reducedHit.reached()).isEqualTo(left);
    assertThat(reducedHit.hitPointsLost())
        .isEqualTo(left)
        .isEqualTo(reducedBefore - hitPoints(reduced));

    assertThat(scene.on(dying)).hasSize(2);
    Hit killing = scene.on(dying).get(0);
    assertThat(killing.reached()).isEqualTo(dyingBefore * 3 * (100 - REDUCTION) / 100);
    assertThat(killing.hitPointsLost()).isEqualTo(dyingBefore);
    Hit onTheDead = scene.on(dying).get(1);
    assertThat(onTheDead.asked()).isEqualTo(100);
    assertThat(onTheDead.reached()).isEqualTo(left);
    assertThat(onTheDead.hitPointsLost()).isZero();
    assertThat(onTheDead.shieldLost()).isZero();
    assertThat(scene.deathsOf(dying)).hasSize(1);
  }
}
