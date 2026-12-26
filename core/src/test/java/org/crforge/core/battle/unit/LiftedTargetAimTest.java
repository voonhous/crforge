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
import org.crforge.core.battle.projectile.ProjectileLauncher;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A homing shot whose target leaves the battle while it is lifted off the ground. The removal
 * notice pins the shot's aim where the target last stood, at the target's live height: its height
 * and the height offset its pushes folded in together, the height the shot's homing aimed at. So
 * the shot flies on to that point in the air, and a deflecting area effect beside the point on the
 * ground does not reach it there.
 *
 * <p>The scene: a still Knight of the bottom side, held in the air by a height pushed to it on
 * every step, is the target of a written homing shot of the top side. The Knight dies early in the
 * shot's flight. A still Knight of the bottom side beside the target's spot carries a written
 * deflecting area effect, which follows it.
 */
class LiftedTargetAimTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The target's point, far from the towers. */
  private static final int X = 9000;

  private static final int Y = 12000;

  /** How high the target is held: well above the deflecting area effect's reach. */
  private static final int LIFT = 4000;

  /** Where the shot starts, along the length from the target, and at what height. */
  private static final int START_GAP = 5000;

  private static final int START_Z = 1000;

  /** The written shot's speed, per step. */
  private static final int SPEED = 300;

  /** How many steps the shot flies before its target dies. */
  private static final int STEPS_BEFORE_KILL = 2;

  /** The written area effect's radius, and how far across the width it stands from the target. */
  private static final int AREA_RADIUS = 1500;

  private static final int AREA_GAP = 500;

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

  /** The Mother Witch's shot: the row the written shot copies. */
  private static final String SHOT = text(unitRow("WitchMother"), "Projectile");

  /** What one run left: the shot, the deflecting area effect's parent and its full hit points. */
  private record Run(
      ProjectileEntity shot,
      CharacterEntity parent,
      int parentFull,
      int aimZAfterRemoval,
      List<Integer> deflections) {}

  /** A unit of the row standing still: its movement and targeting off. */
  private static CharacterEntity still(Standard1v1Battle match, int side, int x, int y) {
    UnitData knightRow = match.getWorld().getRecords().unit("Knight");
    CharacterEntity unit = match.deploy(0, knightRow, LEVEL, side, x, y, "knight");
    unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
    unit.setActive(CharacterEntity.TARGETING_SLOT, false);
    return unit;
  }

  /**
   * Runs the scene, with or without the deflecting area effect, until the shot has left the battle.
   */
  private static Run run(boolean withDeflector) {
    Standard1v1Battle match = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    BattleWorld world = match.getWorld();
    CharacterEntity target = still(match, 0, X, Y);
    CharacterEntity shooter = still(match, 1, X, Y + START_GAP + 1000);
    CharacterEntity parent = still(match, 0, X + AREA_GAP, Y);
    List<Integer> deflections = new ArrayList<>();
    world.addObserver(
        new WorldObserver() {
          @Override
          public void projectileDeflected(
              int tick,
              AreaEffectEntity deflector,
              ProjectileEntity projectile,
              WorldEntity deflectedParent,
              WorldEntity source) {
            deflections.add(tick);
          }
        });
    // Past the deploys, the target held in the air from the start.
    for (int i = 0; i < 40; i++) {
      target.pushHeight(LIFT, LIFT);
      match.getBattle().step();
    }
    assertThat(target.getView().getZ() + target.getView().getHeightOffset())
        .as("the target's live height")
        .isEqualTo(LIFT);
    if (withDeflector) {
      AreaEffectData areaRow =
          world.getRecords().areaEffect(DEFLECT).toBuilder()
              .radius(AREA_RADIUS)
              .maxRadius(0)
              .lifeDurationMs(60_000)
              .deflectsProjectiles(true)
              .followsParent(true)
              .stayAfterParentDies(false)
              .build();
      world
          .getHolder()
          .add(
              new AreaEffectEntity(
                  world,
                  areaRow,
                  0,
                  parent.x(),
                  parent.y(),
                  PackedLevel.pack(LEVEL - 1, areaRow.rarity()),
                  parent,
                  parent));
    }
    ProjectileData shotRow =
        world.getRecords().projectile(SHOT).toBuilder()
            .homing(true)
            .homingTimeMs(0)
            .speed(SPEED)
            .gravity(0)
            .constantHeight(0)
            .projectileRadius(0)
            .projectileRadiusY(0)
            .deflectBehaviour(0)
            .deflectRadius(0)
            .targetBuff(null)
            .build();
    ProjectileEntity shot = new ProjectileEntity(world, shotRow, 1);
    ProjectileLauncher.launchThrown(shot, shooter, target, X, Y + START_GAP, START_Z);
    world.getHolder().add(shot);
    int parentFull = parent.getHitPoints().getHitPoints();
    for (int i = 0; i < STEPS_BEFORE_KILL; i++) {
      target.pushHeight(LIFT, LIFT);
      match.getBattle().step();
    }
    // The target dies at the next step's drain, still held in the air, and leaves at its cleanup.
    world.getHits().kill(target, null);
    target.pushHeight(LIFT, LIFT);
    match.getBattle().step();
    assertThat(world.getHolder().entities()).as("the target has left").doesNotContain(target);
    assertThat(shot.getTarget()).as("the shot has forgotten its target").isNull();
    assertThat(shot.isReleased()).as("the shot still flies").isFalse();
    int aimZ = shot.getAimZ();
    for (int i = 0; i < 100 && world.getHolder().entities().contains(shot); i++) {
      match.getBattle().step();
    }
    assertThat(world.getHolder().entities()).as("the shot has left").doesNotContain(shot);
    return new Run(shot, parent, parentFull, aimZ, deflections);
  }

  @Test
  @DisplayName(
      "a homing shot whose lifted target leaves aims at the point where the target last stood, at"
          + " its live height")
  void theAimKeepsTheTargetsLiveHeight() {
    Run run = run(false);

    assertThat(run.aimZAfterRemoval()).as("the aim's height").isEqualTo(LIFT);
  }

  @Test
  @DisplayName(
      "a deflecting area effect beside the spot of a lifted target that left does not turn the shot"
          + " flying on to it")
  void theShotFliesOverTheDeflector() {
    Run run = run(true);

    assertThat(run.deflections()).as("deflections").isEmpty();
    assertThat(run.shot().side()).as("the shot's side").isEqualTo(1);
    assertThat(run.parent().getHitPoints().getHitPoints())
        .as("the deflector's parent's hit points")
        .isEqualTo(run.parentFull());
  }
}
