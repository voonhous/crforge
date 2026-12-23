/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An area effect's projectile where the reference runs leave it: the area effect as the
 * projectile's launcher and the cause it names, forgotten as it leaves, and a launched row its
 * impact does not model refused. Every area effect that launches a projectile does so in the filter
 * form.
 */
class BattleAreaEffectLaunchTest {

  private static final int LEVEL = 1;

  /** A tick after every unit placed on the first one has deployed. */
  private static final int CAST_TICK = 25;

  /** The area effect's point, on the bottom side's left, its circle clear of every tower. */
  private static final int X = 3500;

  private static final int Y = 12000;

  /** The configured tables with the Royal Delivery's area hitting once at 2000 ms of its life. */
  private static GameTables delivery;

  @TempDir static Path tablesFolder;

  @BeforeAll
  static void writeTheDelivery() throws IOException {
    delivery =
        GameData.altered(
            tablesFolder,
            "area_effect_objects",
            rows -> {
              ObjectNode columns = GameData.columns(rows, "RoyalDeliveryArea");
              columns.put("HitSpeedOffset", 2000);
              columns.put("LifeDuration", 2000);
            });
  }

  /** A battle with the towers passive that lists every projectile launched. */
  private static final class Scene {
    final Standard1v1Battle match = new Standard1v1Battle(delivery, LEVEL, false);
    final List<ProjectileEntity> launched = new ArrayList<>();

    Scene() {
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

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        match.getBattle().step();
      }
    }
  }

  @Test
  @DisplayName(
      "a Royal Delivery's projectile has the area effect as its launcher and creator, forgotten as"
          + " it leaves")
  void theAreaEffectIsTheLauncher() {
    Scene scene = new Scene();
    List<AreaEffectEntity> admitted = new ArrayList<>();
    scene
        .match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void areaEffectAdmitted(int tick, AreaEffectEntity areaEffect) {
                admitted.add(areaEffect);
              }
            });
    scene.match.placeAreaEffect(CAST_TICK, "RoyalDeliveryArea", LEVEL, 0, X, Y, "RD");
    // Its row's HitSpeedOffset of 2000 ms falls in its forty-first update, which starts at 2000 ms
    // and launches; the countdown below 0 then, the same step's cleanup removes it.
    scene.step(CAST_TICK + 40);
    assertThat(scene.launched).isEmpty();
    ProjectileEntity[] seen = new ProjectileEntity[1];
    String[] names = new String[1];
    scene
        .match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void projectileLaunched(int tick, ProjectileEntity projectile) {
                seen[0] = projectile;
                names[0] = projectile.launcherName();
                assertThat(projectile.getAreaLauncher()).isSameAs(admitted.get(0));
                assertThat(projectile.actionCreator()).isSameAs(admitted.get(0));
                assertThat(projectile.getOwner()).isNull();
                assertThat(projectile.getTarget()).isNull();
              }
            });
    scene.step(1);

    assertThat(names[0]).isEqualTo("RD");
    assertThat(seen[0].getAreaLauncher()).as("forgotten as it leaves").isNull();
    assertThat(seen[0].launcherName()).isNull();
    assertThat(seen[0].actionCreator()).isNull();
  }

  @Test
  @DisplayName(
      "an area effect whose projectile sets a column its impact does not model is refused as it is"
          + " created")
  void aLaunchedRowNotModelledIsRefused(@TempDir Path folder) throws IOException {
    Standard1v1Battle match =
        new Standard1v1Battle(
            GameData.altered(
                folder,
                "projectiles",
                rows -> GameData.columns(rows, "LighningSpell").put("MinPushback", 100)),
            LEVEL,
            false);
    match.placeAreaEffect(CAST_TICK, "Lightning", LEVEL, 1, X, Y, "L");

    assertThatThrownBy(
            () -> {
              for (int i = 0; i <= CAST_TICK; i++) {
                match.getBattle().step();
              }
            })
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("launches LighningSpell");
  }
}
