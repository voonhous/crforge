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

import java.io.IOException;
import java.nio.file.Path;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A deflecting area effect is in the spatial index while it lives, and it has no movement
 * component, so the aligned static check after the push pass counts it as a static object: with a
 * building in line with the pushed unit it makes the second aligned static object, and the push
 * along one axis is copied onto the other.
 *
 * <p>The scene writes every size it relies on: the Knights' radius 500, the Cannon's radius 600,
 * the area effect's radius 2000. Two Knights of the bottom side stand on one point, the Cannon 1000
 * above them on the same x, within the pushed Knight's reach. The other Knight stands still with
 * its movement off and carries the area effect, which follows it. The pushed Knight has its
 * targeting off and walks nowhere, so its step is the push alone: from the other Knight along the
 * length (two units on one point separate along the length) and from the Cannon along the length
 * too.
 */
class AlignedDeflectorPushTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The Knights' point, far from the towers. */
  private static final int X = 9000;

  private static final int Y = 10000;

  /** How far above the Knights the Cannon stands, within its radius and the Knight's. */
  private static final int CANNON_ABOVE = 1000;

  /** The written area effect's radius. */
  private static final int AREA_RADIUS = 2000;

  /** A building of the buildings table. */
  private static final String BUILDING = "Cannon";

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

  @TempDir static Path folder;

  private static GameTables tables;

  private static BattleRecords records;

  @BeforeAll
  static void writeTheScene() throws IOException {
    GameData.altered(
        folder, "characters", rows -> GameData.columns(rows, "Knight").put("CollisionRadius", 500));
    GameData.alterLoaded(
        folder, "buildings", rows -> GameData.columns(rows, BUILDING).put("CollisionRadius", 600));
    tables = GameTables.load(folder);
    records = new BattleRecords(tables);
  }

  /**
   * The pushed Knight's step on the first tick its movement runs, as {dx, dy}: with the area effect
   * on the other Knight (deflecting or not) or without one.
   */
  private static int[] firstStep(boolean area, boolean deflects) {
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    BattleWorld world = match.getWorld();
    UnitData knightRow = records.unit("Knight");
    CharacterEntity cannon =
        match.deploy(0, records.unit(BUILDING), LEVEL, 1, X, Y + CANNON_ABOVE, "cannon");
    CharacterEntity pushed = match.deploy(0, knightRow, LEVEL, 0, X, Y, "pushed");
    CharacterEntity carrier = match.deploy(0, knightRow, LEVEL, 0, X, Y, "carrier");
    cannon.setActive(CharacterEntity.TARGETING_SLOT, false);
    for (CharacterEntity unit : new CharacterEntity[] {pushed, carrier}) {
      unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      unit.setActive(CharacterEntity.TARGETING_SLOT, false);
    }
    // Past the deploys.
    for (int i = 0; i < 40; i++) {
      match.getBattle().step();
    }
    assertThat(new int[] {pushed.x(), pushed.y()}).containsExactly(X, Y);
    assertThat(new int[] {carrier.x(), carrier.y()}).containsExactly(X, Y);
    if (area) {
      AreaEffectData areaRow =
          world.getRecords().areaEffect(DEFLECT).toBuilder()
              .radius(AREA_RADIUS)
              .maxRadius(0)
              .lifeDurationMs(10000)
              .deflectsProjectiles(deflects)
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
                  carrier.x(),
                  carrier.y(),
                  PackedLevel.pack(LEVEL - 1, areaRow.rarity()),
                  carrier,
                  carrier));
      match.getBattle().step();
    }
    pushed.setActive(CharacterEntity.MOVEMENT_SLOT, true);
    match.getBattle().step();
    assertThat(new int[] {carrier.x(), carrier.y()}).as("the carrier").containsExactly(X, Y);
    return new int[] {pushed.x() - X, pushed.y() - Y};
  }

  @Test
  @DisplayName(
      "without a deflecting area effect the Cannon is the one aligned static object: the push"
          + " stays along the length")
  void withoutADeflectorThePushStaysOnOneAxis() {
    int[] alone = firstStep(false, false);
    assertThat(alone[0]).as("dx").isZero();
    assertThat(alone[1]).as("dy").isNegative();

    assertThat(firstStep(true, false)).as("an area effect that deflects nothing").isEqualTo(alone);
  }

  @Test
  @DisplayName(
      "a deflecting area effect on the pushed unit's point is the second aligned static object:"
          + " the push along the length is copied onto the width")
  void aDeflectorCopiesThePushOntoTheOtherAxis() {
    int[] step = firstStep(true, true);

    assertThat(step[0]).as("dx").isNegative();
    assertThat(step[0]).as("dx").isEqualTo(step[1]);
  }
}
