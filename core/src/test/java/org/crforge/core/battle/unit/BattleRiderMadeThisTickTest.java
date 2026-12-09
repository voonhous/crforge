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
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A buff on a parent is handed to the riders the battle lists: a rider made in the tick of the
 * apply waits for the next cleanup to be listed and takes nothing. A unit that waits its turn makes
 * its riders as its state visit sets it deploying, so an area that buffs it on that same tick
 * reaches the parent alone; an area that buffs it a tick later reaches the riders too.
 */
class BattleRiderMadeThisTickTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The riders the Goblin Giant's row attaches, written into it. */
  private static final int RIDERS = 2;

  /** The wait the Goblin Giant's card gives its one listed unit before it deploys, written. */
  private static final int WAIT_MS = 50;

  /** The point both cards are played at, on the bottom side's half. */
  private static final int X = 3500;

  private static final int Y = 10000;

  /** How many ticks after the Vines the Giant is played, at most, in the sweep. */
  private static final int MAX_OFFSET = 40;

  @TempDir static Path tablesFolder;

  private static GameTables tables;

  private static BattleRecords records;

  /**
   * The configured tables with the Goblin Giant's riders written, two Spear Goblins, and its card
   * written to list the Giant with a wait, so the Giant waits its turn and makes its riders as it
   * starts deploying, after the play's tick.
   */
  @BeforeAll
  static void writeTheWaitingGiant() throws IOException {
    GameData.altered(
        tablesFolder,
        "characters",
        rows ->
            GameData.columns(rows, "GoblinGiant")
                .put("SpawnAttach", true)
                .put("SpawnCharacter", "SpearGoblinGiant")
                .put("SpawnNumber", RIDERS));
    GameData.alterLoaded(
        tablesFolder,
        "spells_characters",
        rows -> {
          var card = GameData.columns(rows, "GoblinGiant");
          card.put("SummonCharacter", "").put("SummonNumber", 1);
          card.putArray("SummonCharactersList").add("GoblinGiant");
          card.putArray("SummonCharactersOffsetsX").add(0);
          card.putArray("SummonCharactersOffsetsY").add(0);
          card.putArray("SummonCharactersDelayList").add(WAIT_MS);
        });
    tables = GameTables.load(tablesFolder);
    records = new BattleRecords(tables);
  }

  /** What one battle of the sweep saw: the ticks of the riders' making and of the first buff. */
  private record Seen(int madeTick, int parentBuffTick, int riderBuffs) {}

  /**
   * Plays a red Vines on tick 0 and a blue waiting Goblin Giant on the given tick at the same
   * point, and steps until the Vines is long gone. The Vines' area hits its biggest enemy troop a
   * few times over its life, each hit putting its snare on the unit it hits.
   */
  private static Seen play(int offset) {
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    int[] made = {-1};
    int[] parentBuff = {-1};
    int[] riderBuffs = {0};
    match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void riderAttached(
                  int tick, CharacterEntity parent, CharacterEntity rider, int index, int angle) {
                made[0] = tick;
              }

              @Override
              public void buffApplied(int tick, WorldEntity target, BuffInstance instance) {
                if (target.getData().name().equals("GoblinGiant")) {
                  if (parentBuff[0] < 0) {
                    parentBuff[0] = tick;
                  }
                } else if (target.getData().name().equals("SpearGoblinGiant")) {
                  riderBuffs[0]++;
                }
              }
            });
    match.play(0, records.card("Vines"), LEVEL, 1, X, Y, "Vines");
    match.play(offset, records.card("GoblinGiant"), LEVEL, 0, X, Y, "GoblinGiant");
    for (int i = 0; i < MAX_OFFSET + 40; i++) {
      match.getBattle().step();
    }
    return new Seen(made[0], parentBuff[0], riderBuffs[0]);
  }

  @Test
  @DisplayName(
      "a Vines that snares a waiting Goblin Giant on the tick it makes its riders snares the Giant"
          + " alone; a hit after that tick snares the riders too")
  void ridersMadeInTheTickOfTheApplyTakeNothing() {
    List<Seen> sameTick = new ArrayList<>();
    List<Seen> later = new ArrayList<>();
    for (int offset = 0; offset <= MAX_OFFSET; offset++) {
      Seen seen = play(offset);
      if (seen.madeTick() < 0 || seen.parentBuffTick() < 0) {
        continue;
      }
      if (seen.parentBuffTick() == seen.madeTick()) {
        sameTick.add(seen);
      } else if (seen.parentBuffTick() > seen.madeTick()) {
        later.add(seen);
      }
    }

    assertThat(sameTick).as("a play whose riders are made on the snare's tick").isNotEmpty();
    assertThat(later).as("a play whose riders are listed before the snare").isNotEmpty();
    for (Seen seen : sameTick) {
      assertThat(seen.riderBuffs()).as("riders made on the snare's tick, " + seen).isZero();
    }
    for (Seen seen : later) {
      assertThat(seen.riderBuffs())
          .as("riders listed before the snare, " + seen)
          .isGreaterThanOrEqualTo(RIDERS);
    }
  }
}
