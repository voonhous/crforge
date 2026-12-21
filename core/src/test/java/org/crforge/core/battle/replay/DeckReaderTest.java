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
 * The reader of a replay's decks alone: a side's deck and its lines for the every-field replay, a
 * best-of Duel's four decks as the deck pick reads them, the levels raised by a card level minimum
 * with the deck cards' lines written after the minimum's, and a field of a deck card it does not
 * know refused at its path before any of the deck's lines. Each side's deck is held to what {@link
 * ReplayScenario#translate} gives for it. What the reader's other tests hold through {@link
 * ReplayScenario#translate} and {@link ReplayScenario#survey} is not repeated here: the order of
 * the decks' refusals and side 0's before side 1's ({@link ReplayScenarioRefusalOrderTest}), the
 * lines before a refused tower level ({@link ReplayScenarioLedgerOnRefusalTest}), the Friendly
 * levels and their lines ({@link ReplayScenarioLedgerTest}, {@link ReplayScenarioEveryFieldTest}),
 * the minimum's refusals and the raise of the towers ({@link ReplayScenarioEveryFieldTest}), and a
 * best-of Duel's decks, slot flags and tower selections in the plan ({@link
 * ReplayScenarioBestOfTest}).
 */
class DeckReaderTest {

  @TempDir Path folder;

  /** A reader of the tables' version's replays, on a context of its own. */
  private static DeckReader reader(GameTables tables, ReadingContext context) {
    return new DeckReader(
        tables,
        ReplayFormat.orShared(tables.version()),
        ScenarioShape.REPLAY,
        new ReplayRows(tables, context),
        context);
  }

  /** A Ladder battle's header, or a best-of Duel's on the Ladder header. */
  private static BattleHeader header(boolean bestOf) {
    return new BattleHeader(ReplayScenario.LADDER_HEADER, 0, bestOf, false);
  }

  /** The players' data of a battle whose entries give each side's king level. */
  private static PlayerData playerData(JsonNode battle) {
    return new PlayerData(
        List.of(ReplayScenario.NO_EMOTES_CHOICES, ReplayScenario.NO_EMOTES_CHOICES),
        List.of(battle.at("/hbd/0/kt").asInt(), battle.at("/hbd/1/kt").asInt()),
        List.of(List.of(), List.of()),
        List.of());
  }

  /** The every-field replay's ledger entries from one key up to, not including, another. */
  private static Map<String, String> everyFieldEntries(String first, String next) {
    ReplayScenarioLedgerTest.Ledger everyField = ReplayScenarioLedgerTest.everyField();
    List<String> before = everyField.keysBefore(first);
    Map<String, String> entries = new LinkedHashMap<>();
    for (String key : everyField.keysBefore(next)) {
      if (!before.contains(key)) {
        entries.put(key, everyField.entries().get(key));
      }
    }
    return entries;
  }

  @Test
  void readsASidesDeckAsTheTranslationDoesAndWritesItsTowerLines() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    JsonNode battle = scenario.get("battle");
    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
    ReadingContext context = new ReadingContext();

    Deck deck = reader(tables, context).read(battle, 0, header(false), playerData(battle));

    assertThat(deck.cards()).isEqualTo(plan.decks().get(0));
    assertThat(deck.levels()).isEqualTo(plan.deckLevels().get(0));
    assertThat(deck.slotFlags()).isEqualTo(plan.slotFlags().get(0));
    assertThat(deck.towers()).isEqualTo(plan.towers().get(0));
    assertThat(deck.pickDeck()).isEmpty();
    // The tower selection's lines, written as the towers are read; the cards' come later.
    assertThat(context.mapping()).containsExactlyEntriesOf(everyFieldEntries("t", "npc"));
  }

  @Test
  void readsABestOfDuelsFourDecksAsTheDeckPickReadsThem() throws IOException {
    GameTables tables = ReaderFixtures.withDuelRow(folder, ReplayScenario.QUAD_DECK_PICK);
    JsonNode battle = ReaderFixtures.duel(tables).get("battle");
    ReadingContext context = new ReadingContext();

    Deck deck = reader(tables, context).read(battle, 1, header(true), playerData(battle));

    assertThat(deck.cards()).hasSize(BestOfMatch.DECKS * BestOfMatch.DECK_SIZE);
    assertThat(deck.pickDeck()).isEqualTo(deck.cards());
    assertThat(deck.levels()).hasSize(deck.cards().size());
    assertThat(deck.slotFlags()).hasSize(deck.cards().size());
    // The four decks' line comes before the tower selection's.
    assertThat(context.mapping().keySet()).first().isEqualTo("battle.deckN.sp (best-of)");
  }

  @Test
  void raisesTheLevelsToACardLevelMinimumAndWritesTheDeckCardsLinesAfterIt() {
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
    DeckReader reader = reader(tables, context);
    BattleHeaderReader headerReader =
        new BattleHeaderReader(
            tables,
            new BattleRecords(tables),
            ReplayFormat.orShared(tables.version()),
            new ReplayRows(tables, context),
            context);
    List<int[]> deckLevels =
        List.of(
            reader.read(battle, 0, header(false), playerData(battle)).levels(),
            reader.read(battle, 1, header(false), playerData(battle)).levels());

    int minimum = reader.minimum(battle, headerReader);
    List<int[]> raised = DeckReader.raise(deckLevels, minimum);
    reader.writeLedger();

    assertThat(minimum).isEqualTo(highest);
    for (int side = 0; side < 2; side++) {
      int[] given = deckLevels.get(side);
      assertThat(raised.get(side)).hasSameSizeAs(given);
      for (int i = 0; i < given.length; i++) {
        assertThat(raised.get(side)[i]).isEqualTo(Math.max(given[i], minimum));
      }
    }
    // Both sides' tower lines, then the minimum's line, then the deck cards' lines.
    List<String> keys = List.copyOf(context.mapping().keySet());
    int at = keys.indexOf(ReplayFormat.CARD_LEVEL_MIN_FIELD);
    assertThat(keys.subList(0, at))
        .containsExactlyElementsOf(everyFieldEntries("t", "npc").keySet());
    Map<String, String> last = new LinkedHashMap<>();
    keys.subList(at, keys.size()).forEach(key -> last.put(key, context.mapping().get(key)));
    assertThat(last)
        .containsExactlyEntriesOf(everyFieldEntries(ReplayFormat.CARD_LEVEL_MIN_FIELD, "sid"));
  }

  @Test
  void refusesAFieldOfADeckCardItDoesNotKnowAtItsPathBeforeAnyOfTheDecksLines() {
    GameTables tables = GameData.tables();
    JsonNode battle = ReaderFixtures.everyField(tables).get("battle");
    ((ObjectNode) battle.at("/deck0/sp/1")).put("zz", 1);
    ReadingContext context = new ReadingContext();
    DeckReader reader = reader(tables, context);

    assertThatThrownBy(() -> reader.read(battle, 0, header(false), playerData(battle)))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("the field zz, which has no mapping");
              assertThat(e.input()).isEqualTo("battle.deck0.sp.zz");
            });
    assertThat(context.mapping()).isEmpty();
  }
}
