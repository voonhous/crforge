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
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reader of a replay's players' data alone: the players' data's ledger lines in their order
 * with the players' data given back, a best-of Duel's decks its players may pick, listed and
 * absent, the choices of a format that gives no king level there, and a field of an entry it does
 * not know refused at the entry's path before any of the players' data's lines. What the reader's
 * other tests hold through {@link ReplayScenario#translate} and {@link ReplayScenario#survey} is
 * not repeated here: the order of the players' data's refusals ({@link
 * ReplayScenarioRefusalOrderTest}), an entry's pin lines before a refusal in the other entry
 * ({@link ReplayScenarioLedgerOnRefusalTest}), the optional pins, event blocks and competitive
 * league ({@link ReplayScenarioTest}, {@link ReplayScenarioEveryFieldTest}), the excluded
 * evolutions ({@link ReplayScenarioEveryFieldTest}), and a best-of Duel's decks its players may
 * pick in the plan, by a format whose entries may list them ({@link ReplayScenarioBestOfTest}). No
 * test there reaches every deck given to each side by a format whose players' data holds no list.
 */
class PlayerDataReaderTest {

  @TempDir Path folder;

  /** A reader of the given format, on a context of its own. */
  private static PlayerDataReader reader(
      GameTables tables, ReplayFormat format, ReadingContext context) {
    return new PlayerDataReader(tables, format, new ReplayRows(tables, context), context);
  }

  /** A reader of the tables' version's replays, on a context of its own. */
  private static PlayerDataReader reader(GameTables tables, ReadingContext context) {
    return reader(tables, ReplayFormat.orShared(tables.version()), context);
  }

  /** The format of the tables' version's generated cases, which gives no king level. */
  private static ReplayFormat generated(GameTables tables) {
    return ReplayFormat.generated(tables.version()).orElseThrow();
  }

  /** A Ladder battle's header, or a best-of Duel's on the Ladder header. */
  private static BattleHeader header(boolean bestOf, boolean clanWar) {
    return new BattleHeader(ReplayScenario.LADDER_HEADER, 0, bestOf, clanWar);
  }

  /**
   * The every-field replay's ledger entries of its players' data: those written after its battle
   * header's and before its first side's tower selection.
   */
  private static Map<String, String> playerDataEntries() {
    ReplayScenarioLedgerTest.Ledger everyField = ReplayScenarioLedgerTest.everyField();
    List<String> before = everyField.keysBefore("battle.hbd[i]");
    Map<String, String> playerData = new LinkedHashMap<>();
    for (String key : everyField.keysBefore("t")) {
      if (!before.contains(key)) {
        playerData.put(key, everyField.entries().get(key));
      }
    }
    return playerData;
  }

  @Test
  void writesThePlayersDataLinesInOrderAndGivesThePlayersDataBack() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.everyField(tables).get("battle");
    ReadingContext context = new ReadingContext();

    PlayerData data = reader(tables, context).read(battle, header(false, false));

    assertThat(data)
        .isEqualTo(
            new PlayerData(
                List.of(ReplayScenario.NO_EMOTES_CHOICES, ReplayScenario.NO_EMOTES_CHOICES),
                List.of(battle.at("/hbd/0/kt").asInt(), battle.at("/hbd/1/kt").asInt()),
                List.of(List.of(), List.of()),
                List.of()));
    assertThat(context.mapping()).containsExactlyEntriesOf(playerDataEntries());
  }

  @Test
  void givesABestOfDuelsPickableDecksListedAndEveryDeckWhereTheFormatListsNone()
      throws IOException {
    GameTables war = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    JsonNode clanWar = ReaderFixtures.clanWar(war).get("battle");

    PlayerData listed = reader(war, new ReadingContext()).read(clanWar, header(true, true));

    // Side 0's data lists its decks, side 1's lists none.
    assertThat(listed.pickableDecks()).containsExactly(List.of(3, 0, 1), BestOfMatch.ALL_DECKS);

    // A format whose players' data holds no such list: every deck for each side.
    GameTables tables = GameData.tables();
    JsonNode generated = ReaderFixtures.generated(tables).get("battle");

    PlayerData absent =
        reader(tables, generated(tables), new ReadingContext())
            .read(generated, header(true, false));

    assertThat(absent.pickableDecks())
        .containsExactly(BestOfMatch.ALL_DECKS, BestOfMatch.ALL_DECKS);
  }

  @Test
  void givesTheChoicesOfAFormatWithoutKingLevelsInThePlayersData() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.generated(tables).get("battle");
    ReadingContext context = new ReadingContext();

    PlayerData data = reader(tables, generated(tables), context).read(battle, header(false, false));

    assertThat(data)
        .isEqualTo(
            new PlayerData(
                List.of(ReplayScenario.NO_EMOTES_CHOICES, ReplayScenario.NO_EMOTES_CHOICES),
                List.of(),
                List.of(),
                List.of()));
    assertThat(context.mapping()).containsOnlyKeys("battle.hbd[i]");
  }

  @Test
  void refusesAFieldOfAnEntryItDoesNotKnowAtTheEntrysPathBeforeAnyOfItsLines() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.everyField(tables).get("battle");
    ((ObjectNode) battle.at("/hbd/1")).put("unmapped", 1);
    ReadingContext context = new ReadingContext();
    PlayerDataReader reader = reader(tables, context);

    assertThatThrownBy(() -> reader.read(battle, header(false, false)))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("the field unmapped, which has no mapping");
              assertThat(e.input()).isEqualTo("battle.hbd[1].unmapped");
            });
    assertThat(context.mapping()).isEmpty();
  }
}
