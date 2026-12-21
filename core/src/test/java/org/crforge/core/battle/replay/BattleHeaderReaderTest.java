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
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reader of a replay's battle header alone: the header's ledger lines in their order with the
 * header given back, a best-of Duel's and a clan war Duel's header, a battle field it does not know
 * refused at {@code battle} before any of the header's lines, and the card level minimum read at
 * the second point, given back with its ledger line. What the reader's other tests hold through
 * {@link ReplayScenario#translate} and {@link ReplayScenario#survey} is not repeated here: the
 * order of the header's refusals ({@link ReplayScenarioRefusalOrderTest}), the header's lines
 * before a refused header pin ({@link ReplayScenarioLedgerOnRefusalTest}), the header pins of each
 * game mode and the Friendly levels ({@link ReplayScenarioLedgerTest}, {@link
 * ReplayScenarioEveryFieldTest}), and the card level minimum's refusals ({@link
 * ReplayScenarioEveryFieldTest}).
 */
class BattleHeaderReaderTest {

  @TempDir Path folder;

  /** A reader of the tables' version's replays, on a context of its own. */
  private static BattleHeaderReader reader(GameTables tables, ReadingContext context) {
    return new BattleHeaderReader(
        tables,
        new BattleRecords(tables),
        ReplayFormat.orShared(tables.version()),
        new ReplayRows(tables, context),
        context);
  }

  /**
   * The every-field replay's ledger entries of its battle header: those written after its root's
   * and before its players' data.
   */
  private static Map<String, String> headerEntries() {
    ReplayScenarioLedgerTest.Ledger everyField = ReplayScenarioLedgerTest.everyField();
    List<String> root = everyField.keysBefore("battle.gamemode");
    Map<String, String> header = new LinkedHashMap<>();
    for (String key : everyField.keysBefore("battle.hbd[i]")) {
      if (!root.contains(key)) {
        header.put(key, everyField.entries().get(key));
      }
    }
    return header;
  }

  @Test
  void writesTheHeadersLinesInOrderAndGivesTheLadderHeaderBack() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.everyField(tables).get("battle");
    ReadingContext context = new ReadingContext();

    BattleHeader header = reader(tables, context).read(battle);

    assertThat(header).isEqualTo(new BattleHeader(ReplayScenario.LADDER_HEADER, 0, false, false));
    assertThat(context.mapping()).containsExactlyEntriesOf(headerEntries());
  }

  @Test
  void givesABestOfDuelsHeaderBackOnTheLadderHeader() throws IOException {
    GameTables duel = ReaderFixtures.withDuelRow(folder, ReplayScenario.QUAD_DECK_PICK);
    JsonNode battle = ReaderFixtures.duel(duel).get("battle");

    BattleHeader header = reader(duel, new ReadingContext()).read(battle);

    assertThat(header).isEqualTo(new BattleHeader(ReplayScenario.LADDER_HEADER, 0, true, false));
  }

  @Test
  void givesAClanWarDuelsHeaderBackOnTheClanWarHeader() throws IOException {
    GameTables war = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    JsonNode battle = ReaderFixtures.clanWar(war).get("battle");

    BattleHeader header = reader(war, new ReadingContext()).read(battle);

    assertThat(header)
        .isEqualTo(
            new BattleHeader(
                Map.of(
                    "gmt",
                    String.valueOf(BestOfMatch.CLAN_WAR_GAME_MODE_TYPE),
                    "lvlcap",
                    "0",
                    "trail",
                    "-1"),
                0,
                true,
                true));
  }

  @Test
  void refusesABattleFieldItDoesNotKnowAtTheBattleBeforeAnyOfTheHeadersLines() {
    GameTables tables = GameData.tables();
    ObjectNode battle = (ObjectNode) ReaderFixtures.everyField(tables).get("battle");
    battle.put("unmapped", 1);
    ReadingContext context = new ReadingContext();
    BattleHeaderReader reader = reader(tables, context);

    assertThatThrownBy(() -> reader.read(battle))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("the field unmapped, which has no mapping");
              assertThat(e.input()).isEqualTo("battle.unmapped");
            });
    assertThat(context.mapping()).isEmpty();
  }

  @Test
  void readsTheCardLevelMinimumAtItsOwnPointAndGivesItBackWithItsLine() {
    GameTables tables = GameData.tables();
    // The highest minimum that raises no rarity's level index past its levels.
    int highest = Integer.MAX_VALUE;
    for (String table : List.of(ReplayScenario.RARITIES, ReplayScenario.SUPPORT_RARITIES)) {
      for (GameRow rarity : tables.table(table).rows()) {
        highest =
            Math.min(highest, rarity.intValue("LevelCount") + rarity.intValue("RelativeLevel"));
      }
    }
    ObjectNode battle = (ObjectNode) ReaderFixtures.everyField(tables).get("battle");
    battle.put(ReplayFormat.CARD_LEVEL_MIN_FIELD, highest);
    ReadingContext context = new ReadingContext();

    int minimum = reader(tables, context).cardLevelMinimum(battle);

    assertThat(minimum).isEqualTo(highest);
    assertThat(context.mapping())
        .containsExactly(
            Map.entry(ReplayFormat.CARD_LEVEL_MIN_FIELD, ReplayScenario.CARD_LEVEL_MIN_READ));
  }
}
