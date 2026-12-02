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
import org.crforge.core.pathfinding.GridEntityState;
import org.crforge.core.pathfinding.grid.TileMap;
import org.crforge.core.pathfinding.math.FixedMath;
import org.crforge.core.pathfinding.move.MovementState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A jump over the river that an area pushes back while it is in the air. The pushback flies, and
 * its end drops the route the unit holds, here the jump's single landing node.
 *
 * <p>Client 17 keeps the landing node apart from the route as the jump starts and aims every step
 * of the jump at it, so the jump goes on to the cell it started for after the flight and lands
 * there. Earlier clients aim the jump at the route's node, which the flight's end dropped, so the
 * jump does not reach that cell.
 *
 * <p>The scene: the bottom side's Hog Rider walks up the middle of the arena, away from both
 * bridges, and jumps the river; a few steps into the jump an area in front of it pushes it back.
 * The towers stay passive. The scene writes the columns its outcome is read from: the hit points no
 * hit of the scene takes, the pace and the jump, and no action as it starts (an earlier data
 * version's jump check, which keeps a jumping hog from being pushed at all).
 */
class BattleJumpPushedTest {

  /** The level the Hog Rider is placed at: the first, whose stats are the row's own. */
  private static final int LEVEL = 1;

  /** Long enough to walk to the river, jump, be pushed and land. */
  private static final int TICKS = 400;

  /** The steps of the jump before the area pushes the hog. */
  private static final int STEPS_BEFORE_PUSH = 3;

  /** The jump's speed, about the distance the hog covers in a step of its jump. */
  private static final int JUMP_SPEED = 160;

  /** How far the area pushes the hog back. */
  private static final int PUSH = 600;

  /** The configured tables with the scene's columns written. */
  private static GameTables written(Path folder) throws IOException {
    return GameData.altered(
        folder,
        "characters",
        rows ->
            GameData.columns(rows, "HogRider")
                .put("Hitpoints", 1_000_000)
                .put("Speed", 120)
                .put("JumpEnabled", true)
                .put("JumpSpeed", JUMP_SPEED)
                .put("JumpHeight", 4000)
                .put("OnStartingAction", ""));
  }

  /**
   * What the scene saw: whether the push flew and ended inside the jump, the centre of the cell the
   * jump started for, and where the hog landed.
   */
  private record Seen(boolean pushedInJump, int landingX, int landingY, int landedX, int landedY) {

    /** How far from the centre of the jump's landing cell the hog landed. */
    int miss() {
      return FixedMath.guardedDistance(landedX - landingX, landedY - landingY);
    }
  }

  /** Plays the scene. */
  private static Seen play(GameTables tables) {
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    CharacterEntity hog =
        match.deploy(0, match.getWorld().getRecords().unit("HogRider"), LEVEL, 0, 9000, 13000);
    int width = match.getWorld().getMovementGlobals().width();
    int jumpSteps = 0;
    int landingX = -1;
    int landingY = -1;
    boolean pushed = false;
    boolean flewInJump = false;
    for (int step = 0; step < TICKS; step++) {
      match.getBattle().step();
      MovementState movement = hog.getUnit().movement();
      boolean jumping = hog.getView().getState() == GridEntityState.JUMPING;
      if (jumping && jumpSteps++ == 0) {
        // The jump's single landing node, as the jump starts.
        int node = movement.getRoute().last();
        landingX = (node % width) * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
        landingY = (node / width) * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
      }
      if (jumping && jumpSteps == STEPS_BEFORE_PUSH && !pushed) {
        // An area in front of the hog, between it and its landing cell, pushes it back.
        pushed = hog.pushedByArea(hog.getView().getX(), hog.getView().getY() + 100, PUSH);
      }
      flewInJump |= jumping && movement.getPushbackInFlight() != 0;
      if (pushed && !jumping) {
        return new Seen(flewInJump, landingX, landingY, hog.getView().getX(), hog.getView().getY());
      }
    }
    return new Seen(flewInJump, landingX, landingY, -1, -1);
  }

  @Test
  @DisplayName(
      "a jump an area pushes back goes on to its landing cell after the push on client 17, and"
          + " not on earlier clients")
  void aPushedJumpLandsByItsClientsRule(@TempDir Path folder) throws IOException {
    Seen scene = play(written(folder));

    assertThat(scene.pushedInJump()).as("the push flew while the hog jumped").isTrue();
    assertThat(scene.landedX()).as("the hog landed").isNotNegative();
    if (GameData.client17()) {
      assertThat(scene.miss())
          .as("landed within the last step of the jump's landing cell")
          .isLessThan(2 * JUMP_SPEED);
    } else {
      assertThat(scene.miss())
          .as("the jump lost its landing cell with the route")
          .isGreaterThanOrEqualTo(2 * JUMP_SPEED);
    }
  }
}
