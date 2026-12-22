/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.CombatObserver;
import org.crforge.core.battle.unit.CombatObserver.Hit;
import org.crforge.core.battle.unit.HitQueue;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.stats.Groupings.SideAndName;
import org.crforge.stats.Tally.Totals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the credits of a battle sum to per object and per side and name: a unit's hits and kill, a
 * projectile's hit after its shooter has left, an area effect's damage, a kill by an entity's own
 * hand and one with no source, the damage on a crown tower, and the shield's damage apart.
 */
class CombatStatsTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** A battle with the towers passive, its stats attached, and every hit and launch it tells. */
  private static final class Scene {
    final Standard1v1Battle match = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    final CombatStats stats = CombatStats.attach(match.getWorld());
    final List<Hit> hits = new ArrayList<>();
    final List<ProjectileEntity> launched = new ArrayList<>();

    Scene() {
      match
          .getWorld()
          .addCombatObserver(
              new CombatObserver() {
                @Override
                public void hit(Hit hit) {
                  hits.add(hit);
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

    /** A unit placed on tick 0 that never moves. */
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

    Tally<SpawnHost> perObject() {
      return stats.by(Groupings.perObject());
    }

    Tally<SideAndName> perSideAndName() {
      return stats.by(Groupings.perSideAndName());
    }
  }

  private static int hitPoints(WorldEntity entity) {
    return entity.getHitPoints().getHitPoints();
  }

  /** A direct hit of a given amount, dealt at the next drain. */
  private static void hit(Scene scene, WorldEntity dealer, WorldEntity target, int amount) {
    scene.queue().dealDirectHit(dealer, target.getTargetView(), amount, 0, 1000);
  }

  @Test
  @DisplayName("a unit's hits and its kill count for it, per object and per side and name")
  void aUnitsHitsAndKill() {
    Scene scene = new Scene();
    CharacterEntity first = scene.idle(0, "Knight", 3500, 10000, "first");
    CharacterEntity second = scene.idle(0, "Knight", 4500, 10000, "second");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    scene.step(40);
    int full = hitPoints(red);

    hit(scene, first, red, 100);
    scene.step(1);
    int firstDamage = full - hitPoints(red);
    hit(scene, second, red, full + 500);
    scene.step(30);

    assertThat(firstDamage).isPositive();
    Tally<SpawnHost> perObject = scene.perObject();
    assertThat(perObject.byKey().keySet()).containsExactly(first, second);
    assertThat(perObject.of(first)).isEqualTo(new Totals(firstDamage, 0, 0, 0));
    assertThat(perObject.of(second)).isEqualTo(new Totals(full - firstDamage, 0, 0, 1));
    assertThat(perObject.of(red)).isEqualTo(Totals.NONE);

    SideAndName knights = new SideAndName(0, first.getData().name());
    assertThat(SideAndName.of(second)).isEqualTo(knights);
    assertThat(scene.perSideAndName().byKey())
        .isEqualTo(Map.of(knights, new Totals(full, 0, 0, 1)));
    assertThat(perObject.noSource()).isEqualTo(Totals.NONE);
    assertThat(perObject.toItself()).isEqualTo(Totals.NONE);
  }

  @Test
  @DisplayName(
      "a projectile's hit after its shooter has left counts for the shooter, and the kill with no"
          + " source goes to the no-source bucket")
  void aProjectilesHitAfterItsShooterLeft() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.idle(0, "Knight", 3500, 10000, "knight");
    CharacterEntity musketeer = scene.still(1, "Musketeer", 3500, 15000, "musketeer");
    int knightFull = hitPoints(knight);
    for (int i = 0; i < 200 && scene.hits.isEmpty(); i++) {
      scene.step(1);
    }
    assertThat(scene.hits).isNotEmpty();
    // The next shot launched, its shooter is killed with no source before the shot lands.
    int shots = scene.launched.size();
    for (int i = 0; i < 200 && scene.launched.size() == shots; i++) {
      scene.step(1);
    }
    assertThat(scene.launched).hasSizeGreaterThan(shots);
    int musketeerHitPoints = hitPoints(musketeer);
    int hitsBefore = scene.hits.size();
    scene.queue().kill(musketeer, null);
    scene.step(1);
    assertThat(hitPoints(musketeer)).isZero();
    scene.step(40);

    // The late shot's hit has no dealer: its shooter had left.
    Hit late = scene.hits.get(scene.hits.size() - 1);
    assertThat(scene.hits.size()).isGreaterThan(hitsBefore + 1);
    assertThat(late.target()).isSameAs(knight);
    assertThat(late.dealer()).isNull();
    assertThat(late.cause()).isSameAs(scene.launched.get(scene.launched.size() - 1));

    Credit lateCredit = scene.stats.credits().get(scene.stats.credits().size() - 1);
    assertThat(lateCredit.by()).isSameAs(musketeer);
    assertThat(lateCredit.cause()).isSameAs(late.cause());
    Tally<SpawnHost> perObject = scene.perObject();
    assertThat(perObject.byKey().keySet()).containsExactly(musketeer);
    assertThat(perObject.of(musketeer))
        .isEqualTo(new Totals(knightFull - hitPoints(knight), 0, 0, 0));
    assertThat(perObject.noSource()).isEqualTo(new Totals(musketeerHitPoints, 0, 0, 1));
    assertThat(scene.perSideAndName().byKey())
        .isEqualTo(
            Map.of(
                new SideAndName(1, musketeer.getData().name()),
                new Totals(knightFull - hitPoints(knight), 0, 0, 0)));
  }

  @Test
  @DisplayName("an area effect's damage counts for the area effect, under its own name and side")
  void anAreaEffectsDamage() {
    Scene scene = new Scene();
    CharacterEntity red = scene.idle(1, "Knight", 3500, 22000, "red");
    scene.step(40);
    int before = hitPoints(red);

    scene.match.play(40, GameData.card("Zap"), LEVEL, 0, 3500, 22000, "zap");
    scene.step(40);

    Tally<SpawnHost> perObject = scene.perObject();
    assertThat(perObject.byKey()).hasSize(1);
    SpawnHost zap = perObject.byKey().keySet().iterator().next();
    assertThat(zap).isInstanceOf(AreaEffectEntity.class);
    assertThat(zap.side()).isZero();
    long onRed =
        scene.stats.credits().stream()
            .filter(c -> c.target() == red)
            .peek(c -> assertThat(c.by()).isSameAs(zap))
            .mapToLong(Credit::damage)
            .sum();
    assertThat(onRed).isPositive().isEqualTo(before - hitPoints(red));
    assertThat(perObject.of(zap).damage()).isGreaterThanOrEqualTo(onRed);
    assertThat(scene.perSideAndName().byKey())
        .containsOnlyKeys(new SideAndName(0, ((AreaEffectEntity) zap).getData().name()));
  }

  @Test
  @DisplayName(
      "a kill by an entity's own hand counts for nobody, and a kill with no source is kept in its"
          + " own bucket")
  void aKillByItsOwnHandAndOneWithNoSource() {
    Scene scene = new Scene();
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    CharacterEntity other = scene.idle(1, "Knight", 3500, 22000, "other");
    scene.step(40);
    int redHitPoints = hitPoints(red);
    int otherHitPoints = hitPoints(other);

    scene.queue().kill(red, red);
    scene.queue().kill(other, null);
    scene.step(30);

    Tally<SpawnHost> perObject = scene.perObject();
    assertThat(perObject.byKey()).isEmpty();
    assertThat(scene.perSideAndName().byKey()).isEmpty();
    assertThat(perObject.toItself()).isEqualTo(new Totals(redHitPoints, 0, 0, 1));
    assertThat(perObject.noSource()).isEqualTo(new Totals(otherHitPoints, 0, 0, 1));
    assertThat(perObject.total()).isEqualTo(new Totals(redHitPoints + otherHitPoints, 0, 0, 2));
  }

  @Test
  @DisplayName("tower damage is the damage on a crown tower only, not on a unit or a building")
  void towerDamage() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    CharacterEntity cannon = scene.idle(1, "Cannon", 9000, 20000, "cannon");
    // The building's lifetime held, so only the hit lowers it.
    cannon.getHitPoints().setDecayStep(0);
    scene.step(40);
    TowerEntity tower =
        scene.match.getWorld().present().stream()
            .filter(e -> e instanceof TowerEntity && e.side() == 1)
            .map(TowerEntity.class::cast)
            .findFirst()
            .orElseThrow();
    int towerBefore = hitPoints(tower);
    int redBefore = hitPoints(red);
    int cannonBefore = hitPoints(cannon);

    hit(scene, blue, tower, 100);
    hit(scene, blue, red, 100);
    hit(scene, blue, cannon, 100);
    scene.step(1);

    int towerLost = towerBefore - hitPoints(tower);
    int others = redBefore - hitPoints(red) + cannonBefore - hitPoints(cannon);
    assertThat(towerLost).isPositive();
    assertThat(redBefore - hitPoints(red)).isPositive();
    assertThat(cannonBefore - hitPoints(cannon)).isPositive();
    assertThat(scene.perObject().of(blue))
        .isEqualTo(new Totals(towerLost + others, 0, towerLost, 0));
  }

  @Test
  @DisplayName("shield damage is summed apart from hit point damage")
  void shieldDamage() {
    Scene scene = new Scene();
    CharacterEntity blue = scene.idle(0, "Knight", 3500, 10000, "blue");
    CharacterEntity red = scene.idle(1, "Knight", 14500, 22000, "red");
    scene.step(40);
    int shield = 200;
    red.getHitPoints().setShieldMaximum(shield);
    red.getHitPoints().setShield(shield);
    int before = hitPoints(red);

    hit(scene, blue, red, 100);
    scene.step(1);
    int shieldLost = shield - red.getHitPoints().getShield();
    assertThat(shieldLost).isPositive();
    assertThat(hitPoints(red)).isEqualTo(before);
    assertThat(scene.perObject().of(blue)).isEqualTo(new Totals(0, shieldLost, 0, 0));
    hit(scene, blue, red, 500);
    scene.step(1);
    hit(scene, blue, red, 100);
    scene.step(1);

    assertThat(red.getHitPoints().getShield()).isZero();
    assertThat(before - hitPoints(red)).isPositive();
    assertThat(scene.perObject().of(blue))
        .isEqualTo(new Totals(before - hitPoints(red), shield, 0, 0));
  }
}
