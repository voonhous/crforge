/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.Test;

/**
 * The reader of a replay's avatars alone: side 1's account (its high word left out) and arena, held
 * to what {@link ReplayScenario#translate} gives for them, with the avatar's lines in their order
 * for the every-field replay, and a field of an avatar it does not know refused at its path after
 * the avatar's pins and before its other lines. What the reader's other tests hold through {@link
 * ReplayScenario#translate} and {@link ReplayScenario#survey} is not repeated here: the order of
 * the avatars' refusals, side 0's before side 1's ({@link ReplayScenarioRefusalOrderTest}), every
 * side line of side 0 before a refused field of side 1's avatar ({@link
 * ReplayScenarioLedgerOnRefusalTest}), a generated case's avatar pins ({@link
 * ReplayScenarioLedgerTest}) and an arena the tables cannot name ({@link ScenarioArenaTest}).
 */
class AvatarReaderTest {

  /** A reader of the tables' version's replays, on a context of its own. */
  private static AvatarReader reader(GameTables tables, ReadingContext context) {
    return new AvatarReader(
        ReplayFormat.orShared(tables.version()), new ReplayRows(tables, context), context);
  }

  @Test
  void readsASidesAccountAndArenaAndWritesTheAvatarsLinesInOrder() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    JsonNode battle = scenario.get("battle");
    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
    ReadingContext context = new ReadingContext();
    List<String> arenas = new ArrayList<>();

    int[] account = reader(tables, context).read(battle, 1, arenas);

    assertThat(account).isEqualTo(plan.accounts().get(1));
    assertThat(arenas).containsExactly(plan.arenas().get(1));
    // The every-field replay's lines of an avatar: written after its side's tower lines and before
    // the card level minimum's.
    ReplayScenarioLedgerTest.Ledger everyField = ReplayScenarioLedgerTest.everyField();
    List<String> before = everyField.keysBefore("npc");
    Map<String, String> avatar = new LinkedHashMap<>();
    for (String key : everyField.keysBefore(ReplayFormat.CARD_LEVEL_MIN_FIELD)) {
      if (!before.contains(key)) {
        avatar.put(key, everyField.entries().get(key));
      }
    }
    assertThat(context.mapping()).containsExactlyEntriesOf(avatar);
  }

  @Test
  void refusesAFieldOfAnAvatarItDoesNotKnowAtItsPathAfterItsPins() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.everyField(tables).get("battle");
    ((ObjectNode) battle.get("avatar1")).put("zz", 1);
    ReadingContext context = new ReadingContext();
    AvatarReader reader = reader(tables, context);
    List<String> arenas = new ArrayList<>();

    assertThatThrownBy(() -> reader.read(battle, 1, arenas))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("the field zz, which has no mapping");
              assertThat(e.input()).isEqualTo("battle.avatar1.zz");
            });
    // The pins are checked and written first; the arena is read before the known fields' check.
    assertThat(context.mapping().keySet())
        .containsExactlyElementsOf(ReplayFormat.orShared(tables.version()).avatarPins().keySet());
    assertThat(arenas).hasSize(1);
  }
}
