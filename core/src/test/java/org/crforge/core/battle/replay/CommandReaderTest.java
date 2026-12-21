/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The readers of a replay's commands alone: the commands' ledger lines in their order from {@link
 * CommandReader#writeLedger} for a Ladder battle and for a best-of Duel, a command type it does not
 * know refused at the type, and a play, an ability command and a deck pick each read against a
 * record of the decks put together by hand, held to what {@link ReplayScenario#translate} gives for
 * them. What the reader's other tests hold through {@link ReplayScenario#translate} and {@link
 * ReplayScenario#survey} is not repeated here: the commands' lines after a whole reading ({@link
 * ReplayScenarioLedgerTest}), the play's pin before them and the lines of a reading that stops at a
 * command ({@link ReplayScenarioLedgerOnRefusalTest}), the order of the commands' refusals ({@link
 * ReplayScenarioRefusalOrderTest}), each kind of play's checks ({@link ReplayScenarioTest}, {@link
 * ReplayScenarioEveryFieldTest}) and the deck pick's in a Duel ({@link ReplayScenarioBestOfTest}).
 */
class CommandReaderTest {

  @TempDir Path folder;

  /** The command types of the tables' data version. */
  private static CommandTypes commandTypes(GameTables tables) {
    return CommandTypes.of(tables.version()).orElseThrow();
  }

  /** A reader of the tables' version's commands, on a context of its own. */
  private static CommandReader reader(GameTables tables, ReadingContext context) {
    return new CommandReader(
        tables,
        new BattleRecords(tables),
        ReplayFormat.orShared(tables.version()),
        commandTypes(tables),
        new ReplayRows(tables, context),
        context);
  }

  /** The decks of a translated Ladder battle as the commands read them, put together by hand. */
  private static Decks decks(ScenarioPlan plan) {
    return new Decks(
        plan.decks(),
        plan.deckLevels(),
        plan.raisedDeckLevels(),
        plan.slotFlags(),
        plan.accounts(),
        false);
  }

  /** An expected ledger's entries from the command type's line on. */
  private static Map<String, String> commandLines(ReplayScenarioLedgerTest.Ledger ledger) {
    List<String> before = ledger.keysBefore("cmd[i].ct");
    Map<String, String> entries = new LinkedHashMap<>();
    ledger
        .entries()
        .forEach(
            (key, text) -> {
              if (!before.contains(key)) {
                entries.put(key, text);
              }
            });
    return entries;
  }

  @Test
  void writesTheCommandsLinesOfALadderBattleInTheirOrder() {
    GameTables tables = GameData.tables();
    ReadingContext context = new ReadingContext();

    reader(tables, context).writeLedger(false);

    assertThat(context.mapping())
        .containsExactlyEntriesOf(commandLines(ReplayScenarioLedgerTest.everyField()));
  }

  @Test
  void writesTheCommandsLinesOfABestOfDuelWithTheDeckPicksAfterTheType() {
    GameTables tables = GameData.tables();
    ReadingContext context = new ReadingContext();

    reader(tables, context).writeLedger(true);

    assertThat(context.mapping())
        .containsExactlyEntriesOf(commandLines(ReplayScenarioLedgerTest.duel()));
  }

  @Test
  void refusesACommandTypeItDoesNotKnowAtTheTypeAndReadsNothingOfIt() {
    GameTables tables = GameData.tables();
    CommandTypes types = commandTypes(tables);
    int unknown = Math.max(types.play(), Math.max(types.ability(), types.deckPick())) + 1;
    ObjectNode scenario = ReaderFixtures.ladder(tables);
    Decks decks = decks(new ReplayScenario(tables).translate(scenario.deepCopy()));
    JsonNode command = ((ObjectNode) scenario.at("/cmd/0")).put("ct", unknown);
    ReadingContext context = new ReadingContext();
    List<ScenarioPlan.Play> plays = new ArrayList<>();
    List<ScenarioPlan.Ability> abilities = new ArrayList<>();
    List<ScenarioPlan.Pick> picks = new ArrayList<>();

    assertThatThrownBy(
            () -> reader(tables, context).command(command, 0, decks, plays, abilities, picks))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("the command type " + unknown);
              assertThat(e.input()).isEqualTo("cmd[0].ct");
            });
    assertThat(plays).isEmpty();
    assertThat(abilities).isEmpty();
    assertThat(picks).isEmpty();
    assertThat(context.mapping()).isEmpty();
  }

  @Test
  void readsAPlayAgainstTheDecksAsTheTranslationDoesWritingItsPinAsItIsRead() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ReaderFixtures.ladder(tables);
    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario.deepCopy());
    ReadingContext context = new ReadingContext();
    PlayReader reader =
        new PlayReader(
            tables,
            new BattleRecords(tables),
            ReplayFormat.orShared(tables.version()),
            new ReplayRows(tables, context),
            context);

    ScenarioPlan.Play play = reader.play(scenario.at("/cmd/0"), 0, decks(plan));

    assertThat(play).isEqualTo(plan.plays().get(0));
    assertThat(context.mapping()).containsExactly(entry("sid", "pinned: -1"));
  }

  @Test
  void readsAnAbilityCommandAgainstTheDecksAsTheTranslationDoes() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ReaderFixtures.fit(Scenarios.archerQueenAbility(), tables);
    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario.deepCopy());
    ReadingContext context = new ReadingContext();

    ScenarioPlan.Ability ability =
        new AbilityReader(context).ability(scenario.at("/cmd/1"), 1, decks(plan));

    assertThat(ability).isEqualTo(plan.abilities().get(0));
    assertThat(context.mapping()).isEmpty();
  }

  @Test
  void readsADeckPickAgainstTheAccountsAloneAsTheTranslationDoes() throws IOException {
    GameTables tables = ReaderFixtures.withDuelRow(folder, ReplayScenario.QUAD_DECK_PICK);
    ObjectNode scenario = ReaderFixtures.duel(tables);
    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario.deepCopy());
    // A pick reads no card of the decks: only the accounts name its side.
    Decks accountsOnly =
        new Decks(
            List.of(List.of(), List.of()), List.of(), List.of(), List.of(), plan.accounts(), true);
    ReadingContext context = new ReadingContext();

    ScenarioPlan.Pick pick =
        new PickReader(commandTypes(tables), context).pick(scenario.at("/cmd/0"), 0, accountsOnly);

    assertThat(pick).isEqualTo(plan.picks().get(0));
    assertThat(context.mapping()).isEmpty();
  }
}
