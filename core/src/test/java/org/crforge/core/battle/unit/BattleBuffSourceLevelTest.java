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
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileData;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The level of a buff instance that is applied again. Client 17 keeps, for each source that applied
 * it, that source's latest application (its time, stepped down on each visit until it runs out, and
 * its level), and the instance takes the highest level among the sources whose time has not run out
 * whenever one applies it; a projectile counts as the unit that fired it. So a source whose level
 * drops lowers the instance at its next application, unless another source still holds a higher
 * one. Earlier clients keep the higher level of the instance and the application, whatever the
 * source. An application with no source keeps the higher level on every client.
 *
 * <p>The scene: two Knights of the bottom side and one of the top side stand still far from each
 * other and from the passive towers. A written buff with a death spawn (the shape of the Witch
 * Mother's curse) is put on the top Knight with the sources and levels under test; the levels are
 * given as bare level indices, which the apply packs on the buff's rarity.
 */
class BattleBuffSourceLevelTest {

  /** The level of the towers and of the Knights. */
  private static final int LEVEL = 1;

  /** The written buff. */
  private static final String CURSE = "Test_Source_Curse";

  /** A long time, past the scene's end. */
  private static final int LONG_MS = 10_000;

  /** A short time, which runs out within the scene. */
  private static final int SHORT_MS = 500;

  /** A princess tower's arrow, the row of the shots that apply the buff. */
  private static final String ARROW = "TowerPrincessProjectile";

  /** The tables with the buff written in. */
  private static GameTables withCurse(Path folder) throws IOException {
    return GameData.altered(
        folder,
        "character_buffs",
        rows -> {
          ObjectNode curse = rows.putObject(CURSE);
          curse.put("index", rows.size() - 1);
          curse.put("class", "LogicCharacterBuffData");
          curse
              .putObject("columns")
              .put("DeathSpawn", "Skeleton")
              .put("DeathSpawnCount", 1)
              .put("DeathSpawnIsEnemy", true)
              .put("OtherBuffDeathSpawnAllowed", true)
              .put("Rarity", "Common");
        });
  }

  /** The three Knights' scene on the tables. */
  private static final class Scene {
    final Standard1v1Battle match;
    final CharacterEntity shooter;
    final CharacterEntity other;
    final CharacterEntity target;
    final BuffData curse;

    Scene(GameTables tables) {
      match = new Standard1v1Battle(tables, LEVEL, false);
      UnitData knight = match.getWorld().getRecords().unit("Knight");
      shooter = match.deploy(0, knight, LEVEL, 0, 3500, 4000, "shooter");
      other = match.deploy(0, knight, LEVEL, 0, 14500, 4000, "other");
      target = match.deploy(0, knight, LEVEL, 1, 14500, 28000, "target");
      for (CharacterEntity knightUnit : new CharacterEntity[] {shooter, other, target}) {
        knightUnit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
        knightUnit.setActive(CharacterEntity.TARGETING_SLOT, false);
      }
      curse = match.getWorld().buffData(CURSE);
      // Past the deploys.
      step(40);
    }

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        match.getBattle().step();
      }
    }

    /** A shot of the shooter at the target, never registered. */
    ProjectileEntity shot() {
      ProjectileData data = match.getWorld().getRecords().projectile(ARROW);
      ProjectileEntity projectile = new ProjectileEntity(match.getWorld(), data, 0);
      projectile.launchFromUnit(shooter, -1, shooter.x(), shooter.y(), 0, target.x(), target.y());
      return projectile;
    }

    /** Puts the buff on the target for the bottom side and answers the instance's level. */
    int curse(int time, int levelIndex, SpawnHost source) {
      target.getBuffs().apply(curse, time, levelIndex, source, 0);
      return PackedLevel.level(instance().getPackedLevel());
    }

    BuffInstance instance() {
      assertThat(target.getBuffs().items()).hasSize(1);
      return target.getBuffs().items().get(0);
    }
  }

  @Test
  @DisplayName(
      "two shots of one unit share its entry: on client 17 the second shot's lower level replaces"
          + " the instance's, earlier clients keep the higher")
  void theShotsOfOneUnitShareItsLevel(@TempDir Path folder) throws IOException {
    Scene scene = new Scene(withCurse(folder));

    assertThat(scene.curse(LONG_MS, 4, scene.shot())).isEqualTo(5);
    int level = scene.curse(LONG_MS, 3, scene.shot());

    assertThat(level).isEqualTo(GameData.client17() ? 4 : 5);
  }

  @Test
  @DisplayName(
      "on client 17 the instance takes the highest level of the sources whose time has not run"
          + " out, and a source whose time ran out no longer counts at the next application;"
          + " earlier clients keep the highest level ever applied")
  void theLiveSourcesHoldTheLevel(@TempDir Path folder) throws IOException {
    Scene scene = new Scene(withCurse(folder));

    assertThat(scene.curse(SHORT_MS, 4, scene.shooter)).isEqualTo(5);
    // The other source's lower level: the shooter's still holds the instance.
    assertThat(scene.curse(LONG_MS, 2, scene.other)).isEqualTo(5);
    // The shooter's entry runs out over its time in visits; the level is kept until the next
    // application.
    scene.step(SHORT_MS / 50 + 2);
    assertThat(PackedLevel.level(scene.instance().getPackedLevel())).isEqualTo(5);
    int level = scene.curse(LONG_MS, 2, scene.other);

    assertThat(level).isEqualTo(GameData.client17() ? 3 : 5);
  }

  @Test
  @DisplayName("an application with no source keeps the higher level on every client")
  void noSourceKeepsTheHigherLevel(@TempDir Path folder) throws IOException {
    Scene scene = new Scene(withCurse(folder));

    assertThat(scene.curse(LONG_MS, 4, null)).isEqualTo(5);
    assertThat(scene.curse(LONG_MS, 3, null)).isEqualTo(5);
    assertThat(scene.curse(LONG_MS, 6, null)).isEqualTo(7);
  }
}
