/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.deploy.CardPlacement;
import org.crforge.core.pathfinding.grid.TileMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The area effect a unit's ability makes as it fires is created at the unit's point kept the
 * creation's inset inside each edge of the arena, though the unit itself stands on the edge (pushed
 * there). A row that follows its parent then stands on the unit's own point from its first update.
 */
class BattleAbilityAreaInsetTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** A unit whose ability makes an area effect that follows it: the Skeleton King. */
  private static final String UNIT = "SkeletonKing";

  /** The unit's ability row. */
  private static final GameRow ABILITY =
      Shipped.row("character_abilities", Shipped.text(Shipped.unitRow(UNIT), "Ability"));

  /** The area effect the ability makes. */
  private static final String AREA = Shipped.text(ABILITY, "AreaEffectObject");

  /** An area effect as it was created and on each later step: its point. */
  private record Seen(int tick, int x, int y) {}

  @Test
  @DisplayName(
      "an ability fired on the arena's edge makes its area effect the creation's inset inside the"
          + " edge, and the area effect then follows its unit onto the edge")
  void anAbilityAreaOnTheEdgeIsCreatedInsideTheArena() {
    assertThat(GameData.records().areaEffect(AREA).followsParent())
        .as("the ability's area effect follows its parent")
        .isTrue();
    int inset = CardPlacement.CREATION_INSET;
    int[] made = abilityArea(0, 0, 10000);
    // Created at the inset, not on the edge where the unit stands.
    assertThat(made[0]).isEqualTo(inset);
    assertThat(made[1]).isEqualTo(10000);
    // From its first update it stands on the unit's point, on the edge.
    assertThat(made[2]).isEqualTo(0);
    assertThat(made[3]).isEqualTo(10000);
  }

  @Test
  @DisplayName(
      "an ability fired in the arena's far corner makes its area effect the creation's inset"
          + " inside both edges, and one fired inside the arena makes it on the unit's point")
  void anAbilityAreaInTheCornerOrInsideTheArena() {
    BattleWorld world = new Standard1v1Battle(GameData.tables(), LEVEL, false).getWorld();
    int width = world.getGrid().getWidth() * TileMap.CELL_UNITS;
    int height = world.getGrid().getHeight() * TileMap.CELL_UNITS;
    int inset = CardPlacement.CREATION_INSET;
    // Side 1's own corner, out of every enemy tower's reach.
    int[] corner = abilityArea(1, width - 1, height - 1);
    assertThat(corner[0]).isEqualTo(width - inset);
    assertThat(corner[1]).isEqualTo(height - inset);
    assertThat(corner[2]).isEqualTo(width - 1);
    assertThat(corner[3]).isEqualTo(height - 1);
    int[] inside = abilityArea(0, 6000, 10000);
    assertThat(inside).containsExactly(6000, 10000, 6000, 10000);
  }

  /**
   * Places the unit for a side at a point, holds it there, has its ability fire and answers its
   * area effect's point as it was created and after its first update.
   */
  private static int[] abilityArea(int side, int x, int y) {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    BattleWorld world = battle.getWorld();
    CharacterEntity unit = battle.deploy(0, GameData.unit(UNIT), LEVEL, side, x, y, "u");
    unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
    unit.setActive(CharacterEntity.TARGETING_SLOT, false);
    List<AreaEffectEntity> areas = new ArrayList<>();
    List<Seen> created = new ArrayList<>();
    world.addObserver(
        new WorldObserver() {
          @Override
          public void areaEffectCreated(
              int tick, AreaEffectEntity areaEffect, String how, String source) {
            if (how.equals("ability") && areaEffect.getData().name().equals(AREA)) {
              areas.add(areaEffect);
              created.add(new Seen(tick, areaEffect.getX(), areaEffect.getY()));
            }
          }
        });
    while (battle.getBattle().getTick() < 30) {
      battle.getBattle().step();
    }
    unit.requestAbility();
    while (areas.isEmpty() && battle.getBattle().getTick() < 200) {
      battle.getBattle().step();
    }
    assertThat(areas).as("the ability made its area effect").hasSize(1);
    // The step it was created on, then its first update on the next.
    battle.getBattle().step();
    assertThat(unit.getView().getX()).as("the unit stays where it was placed").isEqualTo(x);
    assertThat(unit.getView().getY()).as("the unit stays where it was placed").isEqualTo(y);
    AreaEffectEntity area = areas.get(0);
    return new int[] {created.get(0).x(), created.get(0).y(), area.getX(), area.getY()};
  }
}
