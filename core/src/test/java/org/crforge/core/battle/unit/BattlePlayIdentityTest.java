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
import java.util.Collections;
import java.util.List;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The card play identity every object carries: the play writes it on what it makes, and every
 * object hands it on to the objects it makes. A hand-written Goblin Party Hut row, cheap and short
 * lived, is played in a Ladder match; its death spawn and its death area effect are made by the
 * hut.
 */
class BattlePlayIdentityTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String HUT = "GoblinPartyHut";

  @TempDir Path folder;

  /**
   * The tables with the hut costing one elixir, ending after a few seconds and leaving two Spear
   * Goblins, and, when asked, a Poison death area effect whose buff is cast-specific.
   */
  private GameTables hutTables(boolean poisonOnDeath) throws IOException {
    GameData.altered(
        folder,
        "buildings",
        rows -> {
          ObjectNode columns =
              GameData.columns(rows, HUT)
                  .put("LifeTime", 3000)
                  .put("DeathSpawnCharacter", "SpearGoblin")
                  .put("DeathSpawnCount", 2);
          columns.remove("DeathAreaEffect");
          if (poisonOnDeath) {
            columns.put("DeathAreaEffect", "Poison");
          }
        });
    GameData.alterLoaded(
        folder, "spells_buildings", rows -> GameData.columns(rows, HUT).put("ManaCost", 1));
    GameData.alterLoaded(
        folder,
        "character_buffs",
        rows -> GameData.columns(rows, "Poison").put("CastIdSpecificBuff", poisonOnDeath));
    return GameTables.load(folder);
  }

  /** A Ladder match of eight huts against eight Knights, the hut played by side 0. */
  private static Standard1v1Battle hutMatch(GameTables tables) {
    Standard1v1Battle battle = new Standard1v1Battle(tables);
    battle.startLadderMatch(Collections.nCopies(8, HUT), Collections.nCopies(8, "Knight"), 0, 0);
    battle.play(
        Shipped.startCooldownTicks() + 20,
        battle.getWorld().getRecords().card(HUT),
        LEVEL,
        0,
        3500,
        10000,
        "Hut");
    return battle;
  }

  private static <T extends BattleEntity> List<T> all(Standard1v1Battle battle, Class<T> kind) {
    List<T> found = new ArrayList<>();
    for (BattleEntity entity : battle.getWorld().getHolder().entities()) {
      if (kind.isInstance(entity)) {
        found.add(kind.cast(entity));
      }
    }
    return found;
  }

  /** The four game values of an identity, without the battle core's own mark. */
  private static List<Integer> values(PlayIdentity identity) {
    return List.of(identity.deckSlot(), identity.castId(), identity.variant(), identity.cardId());
  }

  @Test
  @DisplayName("a match's towers carry no card play")
  void towersCarryNoPlay() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables());
    battle.startLadderMatch(
        Collections.nCopies(8, "Knight"), Collections.nCopies(8, "Knight"), 0, 0);

    assertThat(all(battle, TowerEntity.class))
        .isNotEmpty()
        .allSatisfy(tower -> assertThat(tower.identity()).isEqualTo(PlayIdentity.NO_PLAY));
  }

  @Test
  @DisplayName(
      "a played building's death spawn carries the play's deck slot, cast id, variant and card id")
  void aDeathSpawnCarriesThePlay() throws IOException {
    Standard1v1Battle battle = hutMatch(hutTables(false));
    List<CharacterEntity> goblins = new ArrayList<>();
    PlayIdentity hut = null;
    while (battle.getBattle().getTick() <= 600 && goblins.isEmpty()) {
      battle.getBattle().step();
      for (CharacterEntity unit : all(battle, CharacterEntity.class)) {
        if (unit.getData().name().equals(HUT)) {
          hut = unit.identity();
        } else if (unit.side() == 0 && unit.getData().name().equals("SpearGoblin")) {
          goblins.add(unit);
        }
      }
    }

    assertThat(hut).isNotNull();
    assertThat(hut.deckSlot()).isBetween(0, 7);
    assertThat(hut.castId()).as("the side's first card play").isZero();
    assertThat(hut.variant()).isZero();
    assertThat(hut.cardId()).isEqualTo(battle.getWorld().getRecords().cardId(HUT));
    PlayIdentity played = hut;
    assertThat(goblins)
        .hasSize(2)
        .allSatisfy(goblin -> assertThat(values(goblin.identity())).isEqualTo(values(played)));
  }

  @Test
  @DisplayName(
      "a cast-specific buff applied from an object whose identity a death handed on is refused,"
          + " as no reference battle holds one")
  void aCastSpecificBuffFromAHandedOnIdentityIsRefused() throws IOException {
    Standard1v1Battle battle = hutMatch(hutTables(true));
    int tick = Shipped.startCooldownTicks() + 21;
    // An enemy Knight beside the hut, which the death area effect reaches.
    battle.deploy(tick, GameData.unit("Knight"), LEVEL, 1, 3500, 9000);

    assertThatThrownBy(
            () -> {
              while (battle.getBattle().getTick() <= tick + 200) {
                battle.getBattle().step();
              }
            })
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Poison is applied to")
        .hasMessageContaining("whose cast id reached it by a path no reference battle holds");
  }

  @Test
  @DisplayName("an object made by a path that carries no identity carries one that is not modelled")
  void notModelledIsNoGameValue() {
    assertThat(PlayIdentity.NOT_MODELLED.modelled()).isFalse();
    assertThat(PlayIdentity.NOT_MODELLED.castId()).isEqualTo(SpawnHost.UNMODELLED_CAST_ID);
    assertThat(PlayIdentity.NO_PLAY.modelled()).isTrue();
    assertThat(PlayIdentity.NO_PLAY.castBuffsHeld()).isFalse();
  }
}
