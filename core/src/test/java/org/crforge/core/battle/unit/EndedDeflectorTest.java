/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.crforge.core.battle.Shipped.actionNames;
import static org.crforge.core.battle.Shipped.row;
import static org.crforge.core.battle.Shipped.text;
import static org.crforge.core.battle.Shipped.unitRow;

import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.projectile.ProjectileData;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A deflecting area effect on its last update, against a projectile with a body that flies to a
 * point. The pass over what such a body covers takes the deflecting area effects from the spatial
 * index, built at the head of the tick, so it still lists an area effect whose update earlier in
 * the same tick took its countdown below 0, which the cleanup at the end of the tick removes.
 * Client 17's deflection asks the area effect's removal test first and turns nothing then; earlier
 * clients' deflection does not ask it, so the area effect turns the projectile on its last update.
 *
 * <p>The scene: a still Knight of the bottom side carries a written deflecting area effect, which
 * follows it; a written body projectile of the top side is launched, after the area effect, onto
 * the tick of the area effect's last update, so the area effect updates before the projectile
 * flies, and the projectile's first step ends within the area effect's reach and outside the
 * Knight's body.
 */
class EndedDeflectorTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The Knight's point, far from the towers. */
  private static final int X = 9000;

  private static final int Y = 12000;

  /**
   * The shooter's point, behind the projectile's start: the launch aims from the shooter toward the
   * Knight, stretched to the row's range, which reaches past the Knight.
   */
  private static final int SHOOTER_Y = Y + 4000;

  /** The written area effect's radius and lifetime. */
  private static final int AREA_RADIUS = 2000;

  private static final int AREA_LIFE_MS = 500;

  /** The written projectile's body radius and speed, per step. */
  private static final int BODY_RADIUS = 500;

  private static final int SPEED = 100;

  /** Milliseconds one tick takes off an area effect's countdown. */
  private static final int STEP_MS = 50;

  /** The area effect the Monk's ability spawns as it activates: the row the written one copies. */
  private static final String DEFLECT =
      actionNames(
              text(
                  row("character_abilities", text(unitRow("Monk"), "Ability")),
                  "OnActivationAction"),
              "SubActions")
          .stream()
          .filter(action -> "AreaEffectType".equals(text(action, "SpawnType")))
          .map(action -> text(action, "SpawnData"))
          .findFirst()
          .orElseThrow();

  /** The Bowler's ball: the row the written projectile copies. */
  private static final String BALL = text(unitRow("Bowler"), "Projectile");

  /** What one run left: the projectile, the Knight and its hit points before the last step. */
  private record Run(ProjectileEntity projectile, CharacterEntity knight, int knightFull) {}

  /**
   * Runs the scene, with the projectile launched on the tick of the area effect's last update
   * (lastUpdate true) or on the one before it.
   */
  private static Run run(boolean lastUpdate, List<Integer> deflectionTicks) {
    Standard1v1Battle match = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    BattleWorld world = match.getWorld();
    UnitData knightRow = world.getRecords().unit("Knight");
    CharacterEntity knight = match.deploy(0, knightRow, LEVEL, 0, X, Y, "knight");
    CharacterEntity shooter = match.deploy(0, knightRow, LEVEL, 1, X, SHOOTER_Y, "shooter");
    for (CharacterEntity unit : new CharacterEntity[] {knight, shooter}) {
      unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      unit.setActive(CharacterEntity.TARGETING_SLOT, false);
    }
    world.addObserver(
        new WorldObserver() {
          @Override
          public void projectileDeflected(
              int tick,
              AreaEffectEntity deflector,
              ProjectileEntity projectile,
              WorldEntity parent,
              WorldEntity source) {
            deflectionTicks.add(tick);
          }
        });
    // Past the deploys.
    for (int i = 0; i < 40; i++) {
      match.getBattle().step();
    }
    AreaEffectData areaRow =
        world.getRecords().areaEffect(DEFLECT).toBuilder()
            .radius(AREA_RADIUS)
            .maxRadius(0)
            .lifeDurationMs(AREA_LIFE_MS)
            .deflectsProjectiles(true)
            .followsParent(true)
            .stayAfterParentDies(false)
            .build();
    AreaEffectEntity area =
        new AreaEffectEntity(
            world,
            areaRow,
            0,
            knight.x(),
            knight.y(),
            PackedLevel.pack(LEVEL - 1, areaRow.rarity()),
            knight,
            knight);
    world.getHolder().add(area);
    // Up to the head of the tick whose update takes the countdown below 0, or one tick before.
    int until = lastUpdate ? 0 : STEP_MS;
    int steps = 0;
    while (area.getCountdown() > until) {
      match.getBattle().step();
      assertThat(++steps).as("the area effect counts down").isLessThan(AREA_LIFE_MS / STEP_MS + 5);
    }
    ProjectileData ballRow =
        world.getRecords().projectile(BALL).toBuilder()
            .projectileRadius(BODY_RADIUS)
            .projectileRadiusY(0)
            .speed(SPEED)
            .deflectBehaviour(ProjectileData.INVERT_DIRECTION)
            .deflectRadius(0)
            .build();
    // Its first step ends within the reach (the area's radius and the body's) and far outside the
    // Knight's body.
    int reach = AREA_RADIUS + BODY_RADIUS;
    int startY = knight.y() + reach - 1 + SPEED;
    ProjectileEntity ball = new ProjectileEntity(world, ballRow, 1);
    ball.launchFromUnit(shooter, -1, knight.x(), startY, 0, knight.x(), knight.y());
    world.getHolder().add(ball);
    int full = knight.getHitPoints().getHitPoints();
    match.getBattle().step();
    assertThat(ball.getY()).as("the ball's first step").isLessThan(knight.y() + reach);
    assertThat(ball.getY()).as("the ball's first step").isGreaterThan(knight.y() + AREA_RADIUS);
    return new Run(ball, knight, full);
  }

  @Test
  @DisplayName(
      "on client 17 an area effect on its last update turns nothing the cell pass reaches it with;"
          + " earlier clients' turns the projectile")
  void anEndedAreaEffectTurnsNothingOnClient17() {
    List<Integer> deflections = new ArrayList<>();
    Run run = run(true, deflections);

    if (GameData.client17()) {
      assertThat(deflections).as("deflections").isEmpty();
      assertThat(run.projectile().side()).as("the projectile's side").isEqualTo(1);
      assertThat(run.knight().getHitPoints().getHitPoints())
          .as("the Knight's hit points")
          .isEqualTo(run.knightFull());
    } else {
      assertThat(deflections).as("deflections").hasSize(1);
      assertThat(run.projectile().side()).as("the projectile's side").isEqualTo(0);
    }
  }

  @Test
  @DisplayName("an area effect before its last update turns the projectile on every client")
  void aLivingAreaEffectTurnsTheProjectile() {
    List<Integer> deflections = new ArrayList<>();
    Run run = run(false, deflections);

    assertThat(deflections).as("deflections").hasSize(1);
    assertThat(run.projectile().side()).as("the projectile's side").isEqualTo(0);
  }
}
