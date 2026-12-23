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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
 * hut. A curse written for the test, whose only columns are a death spawn of one Skeleton, is put
 * on two Knights of two card plays as they die.
 */
class BattlePlayIdentityTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String HUT = "GoblinPartyHut";

  /** The curse written for the test. */
  private static final String CURSE = "Test_Death_Spawn_Curse";

  /** The curse's time, far past the scenes' end. */
  private static final int CURSE_MS = 10_000;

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

  /**
   * The tables with the Knight costing one elixir and the curse written, a death spawn of one
   * Skeleton for its holder's own side or, when asked, for the enemy side.
   */
  private GameTables curseTables(boolean forTheEnemy) throws IOException {
    GameData.altered(
        folder,
        "character_buffs",
        rows -> {
          ObjectNode row = rows.putObject(CURSE);
          row.put("index", rows.size() - 1);
          row.put("class", "LogicCharacterBuffData");
          ObjectNode columns = row.putObject("columns");
          columns.put("DeathSpawn", "Skeleton");
          columns.put("DeathSpawnCount", 1);
          columns.put("DeathSpawnIsEnemy", forTheEnemy);
          columns.put("Rarity", "Common");
        });
    GameData.alterLoaded(
        folder, "spells_characters", rows -> GameData.columns(rows, "Knight").put("ManaCost", 1));
    return GameTables.load(folder);
  }

  /**
   * Side 0's two Knight plays, one in each lane, in a Ladder match of eight Knights a side; once
   * both stand, each is given the curse from the side it spawns for, with no source, and killed.
   * Returns what the curse made of each Knight, by the Knight's identity as it died.
   */
  private static Map<PlayIdentity, List<CharacterEntity>> cursedKnights(
      GameTables tables, boolean forTheEnemy) {
    Standard1v1Battle battle = new Standard1v1Battle(tables);
    battle.startLadderMatch(
        Collections.nCopies(8, "Knight"), Collections.nCopies(8, "Knight"), 0, 0);
    int first = Shipped.startCooldownTicks() + 20;
    battle.play(first, battle.getWorld().getRecords().card("Knight"), LEVEL, 0, 3500, 8000, "K");
    battle.play(
        first + 10, battle.getWorld().getRecords().card("Knight"), LEVEL, 0, 14500, 8000, "L");
    Map<PlayIdentity, List<CharacterEntity>> made = new LinkedHashMap<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void buffDeathSpawn(
                  int tick, WorldEntity dying, BuffInstance buff, List<CharacterEntity> spawned) {
                made.put(dying.identity(), List.copyOf(spawned));
              }
            });
    while (battle.getBattle().getTick() < first + 60) {
      battle.getBattle().step();
    }
    BuffData curse = battle.getWorld().getRecords().buff(CURSE);
    List<CharacterEntity> knights = new ArrayList<>();
    for (CharacterEntity unit : all(battle, CharacterEntity.class)) {
      if (unit.side() == 0 && unit.getData().name().equals("Knight")) {
        knights.add(unit);
      }
    }
    assertThat(knights).hasSize(2);
    for (CharacterEntity knight : knights) {
      knight.getBuffs().apply(curse, CURSE_MS, 0, null, forTheEnemy ? 1 : 0);
      battle.getWorld().getHits().kill(knight, null);
    }
    while (battle.getBattle().getTick() < first + 80) {
      battle.getBattle().step();
    }
    return made;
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
      "a buff's death spawn for its holder's own side carries the dying holder's deck slot, cast"
          + " id, variant and card id")
  void anOwnSideBuffDeathSpawnCarriesItsHoldersPlay() throws IOException {
    Map<PlayIdentity, List<CharacterEntity>> made = cursedKnights(curseTables(false), false);

    assertThat(made).hasSize(2);
    assertThat(made.keySet())
        .extracting(PlayIdentity::castId)
        .as("the side's first and second card plays")
        .containsExactlyInAnyOrder(0, 1);
    made.forEach(
        (holder, skeletons) ->
            assertThat(skeletons)
                .hasSize(1)
                .allSatisfy(
                    skeleton -> {
                      assertThat(skeleton.side()).isZero();
                      assertThat(values(skeleton.identity())).isEqualTo(values(holder));
                      // The path is newly carried: no reference battle holds a cast-specific
                      // buff applied from what it makes.
                      assertThat(skeleton.identity().castBuffsHeld()).isFalse();
                    }));
  }

  @Test
  @DisplayName("a buff's death spawn for the enemy side carries no card play")
  void anEnemySideBuffDeathSpawnCarriesNoPlay() throws IOException {
    Map<PlayIdentity, List<CharacterEntity>> made = cursedKnights(curseTables(true), true);

    assertThat(made).hasSize(2);
    assertThat(made.values())
        .allSatisfy(
            skeletons ->
                assertThat(skeletons)
                    .hasSize(1)
                    .allSatisfy(
                        skeleton -> {
                          assertThat(skeleton.side()).isOne();
                          assertThat(skeleton.identity()).isEqualTo(PlayIdentity.NO_PLAY);
                        }));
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
