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
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A pingpong launch holds its launcher's targeting on the projectile itself, as a hooking launch
 * does: the visit returns early while the hold lasts, and the notice of the projectile's removal
 * clears it, whatever removes it. The tiebreaker's clearing removes a projectile at once, before it
 * comes back, and resumes the launcher into the moving state, its kill queued for the drain of the
 * update the clearing runs. When the resume delay the launch started runs out in that update, the
 * targeting visit goes on past it - its attack timer and resume flag set, the hold gone - and the
 * launcher locks on its target again and stands; it does not walk.
 *
 * <p>The hand-written rows: a thrower, a plain walker whose shot is a pingpong projectile, standing
 * in reach of the bottom side's left princess tower. Its projectile is out and its resume delay one
 * step from its end when the clearing reaches it.
 */
class BattlePingpongRemovedHoldTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String THROWER = "Test_thrower";

  private static final String THROWN = "Test_thrown";

  /** The sweep's time, which the launch starts the resume delay at. */
  private static final int SWEEP_MS = 1500;

  /** Where the thrower stands, in reach of the bottom side's left princess tower. */
  private static final int X = 3500;

  private static final int Y = 11000;

  /** One step of game time. */
  private static final int STEP_MS = 50;

  /** Long enough for the deploy and the first throw. */
  private static final int TICKS = 400;

  /** The configured tables with the thrower and its pingpong projectile. */
  private static GameTables tables(Path folder) throws IOException {
    GameData.altered(
        folder,
        "projectiles",
        projectiles ->
            WrittenRows.row(projectiles, THROWN, "Projectile")
                .put("Name", THROWN)
                .put("Rarity", "Common")
                .put("Damage", 10)
                .put("Speed", 550)
                .put("Radius", 1000)
                .put("PingpongVisualTime", SWEEP_MS));
    GameData.alterLoaded(
        folder,
        "characters",
        characters ->
            WrittenRows.walker(characters, THROWER).put("Projectile", THROWN).put("Range", 4500));
    return GameTables.load(folder);
  }

  @Test
  @DisplayName(
      "a pingpong projectile removed at once lets its launcher's targeting go on: the clearing's"
          + " launcher, its resume delay ending in the update, locks on again and stands")
  void theRemovalClearsTheHold(@TempDir Path folder) throws IOException {
    GameTables tables = tables(folder);
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, true);
    List<ProjectileEntity> thrown = new ArrayList<>();
    List<String> kills = new ArrayList<>();
    match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void projectileLaunched(int tick, ProjectileEntity projectile) {
                if (projectile.getData().pingpongVisualTimeMs() >= 1) {
                  thrown.add(projectile);
                }
              }

              @Override
              public void clearingKilled(int tick, WorldEntity target) {
                kills.add(
                    target.name() + " " + target.getView().getX() + "," + target.getView().getY());
              }
            });
    CharacterEntity thrower =
        match.deploy(0, new BattleRecords(tables).unit(THROWER), LEVEL, 1, X, Y);
    for (int step = 0; step < TICKS && thrown.isEmpty(); step++) {
      match.getBattle().step();
    }
    assertThat(thrown).as("the projectile is out").hasSize(1);
    ProjectileEntity projectile = thrown.get(0);
    assertThat(thrower.getTargeting().isVisitSuspended()).as("the launch holds").isTrue();
    // On until the resume delay is one step from its end, the projectile still out.
    for (int step = 0;
        step < TICKS
            && thrower.getTargeting().getResumeDelayElapsedMs()
                < thrower.getTargeting().getResumeDelayMs() - STEP_MS;
        step++) {
      match.getBattle().step();
    }
    assertThat(projectile.isReleased()).isFalse();
    assertThat(thrower.getTargeting().getResumeDelayMs()).isEqualTo(SWEEP_MS);
    assertThat(thrower.getTargeting().getResumeDelayElapsedMs()).isEqualTo(SWEEP_MS - STEP_MS);
    int x = thrower.getView().getX();
    int y = thrower.getView().getY();

    // The clearing, in its order: the projectile removed at once, then the thrower's kill.
    match.getWorld().clearingRemoval(projectile);
    assertThat(thrower.getTargeting().isVisitSuspended())
        .as("the removal's notice clears the hold")
        .isFalse();
    match.getWorld().getHits().clearingKill(thrower);
    assertThat(thrower.getView().getState()).isEqualTo(GridEntityState.MOVING);
    match.getBattle().step();

    // The resume delay ran out in the update and the visit went on: it stood, and died there.
    assertThat(thrower.getTargeting().getResumeDelayMs()).isZero();
    assertThat(kills).containsExactly(THROWER + " " + x + "," + y);
    assertThat(thrower.getHitPoints().getHitPoints()).isZero();
  }
}
