/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.LadderMatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How a best-of Duel's scenario is read: a game mode row written for the test, the Ladder row's
 * columns with the best-of switch and a deck selection; four decks of eight cards and four tower
 * selections a side; the first deck the battle's deck; and the refusals.
 */
class ReplayScenarioBestOfTest {

  /** The game modes table's id: a row's data id is it times a million plus the row's index. */
  private static final int GAME_MODE_TABLE = 72;

  private static final String DUEL = "TestBestOfDuel";

  @TempDir Path folder;

  /** The tables with a best-of row written from the Ladder row's columns, edited. */
  private GameTables withDuelRow(Consumer<ObjectNode> edit) throws IOException {
    return GameData.altered(
        folder,
        ReplayScenario.GAME_MODES,
        rows -> {
          JsonNode ladder = rows.get(LadderMatch.GAME_MODE).get("columns");
          ObjectNode columns = WrittenRows.row(rows, DUEL, "GameMode");
          columns.setAll((ObjectNode) ladder.deepCopy());
          columns.put("Name", DUEL);
          columns.put(ReplayScenario.BEST_OF_GAME, true);
          columns.put(ReplayScenario.DECK_SELECTION, ReplayScenario.QUAD_DECK_PICK);
          edit.accept(columns);
        });
  }

  /**
   * The Knight scenario as a Duel on the written row: each side's deck and tower selection four
   * times over, the play given just after the deck pick's end.
   */
  private static ObjectNode duel(GameTables tables) {
    ObjectNode scenario = ScenarioItems.fitted(Scenarios.knight(), tables);
    ObjectNode battle = (ObjectNode) scenario.get("battle");
    battle.put(
        "gamemode",
        GAME_MODE_TABLE * ReplayScenario.IDS_PER_TABLE
            + tables.table(ReplayScenario.GAME_MODES).row(DUEL).index());
    for (int side = 0; side < 2; side++) {
      ObjectNode deck = (ObjectNode) battle.get("deck" + side);
      for (String field : List.of("sp", "sc")) {
        ArrayNode one = (ArrayNode) deck.get(field);
        ArrayNode four = deck.putArray(field);
        for (int copy = 0; copy < BestOfMatch.DECKS; copy++) {
          one.forEach(entry -> four.add(entry.deepCopy()));
        }
      }
    }
    putGiven(scenario, BestOfMatch.pickEndTick(new BattleRecords(tables)) + 1);
    return scenario;
  }

  /** Gives the scenario's first command on a tick, to run the game's delay later. */
  private static void putGiven(ObjectNode scenario, int given) {
    ObjectNode command = (ObjectNode) scenario.get("cmd").get(0).get("c");
    int delay = command.get("t2").asInt() - command.get("t").asInt();
    command.put("t", given);
    command.put("t2", given + delay);
  }

  @Test
  @DisplayName(
      "a best-of row of the quad deck pick is read with four decks a side; the battle's deck is"
          + " each side's first")
  void readsFourDecksAndPlaysTheFirst() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.bestOf()).isTrue();
    List<String> cards = new ArrayList<>();
    for (JsonNode entry : scenario.at("/battle/deck0/sp")) {
      cards.add(ScenarioItems.row(tables, entry.get("d").asInt()).name());
    }
    assertThat(plan.pickDecks().get(0)).containsExactlyElementsOf(cards);
    assertThat(plan.decks().get(0))
        .containsExactlyElementsOf(cards.subList(0, BestOfMatch.DECK_SIZE));
    assertThat(plan.deckLevels().get(0)).hasSize(BestOfMatch.DECK_SIZE);
    assertThat(plan.plays()).hasSize(1);
  }

  @Test
  @DisplayName(
      "a Duel's scenario is not written as a replay, no replay of a Duel being established")
  void doesNotWriteADuel() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ScenarioPlan plan = new ReplayScenario(tables).translate(duel(tables));

    assertThatThrownBy(() -> new ScenarioWriter(tables).write(plan))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("best-of Duel");
  }

  @Test
  @DisplayName("a Ladder scenario has no pick decks")
  void aLadderScenarioIsNoDuel() {
    GameTables tables = GameData.tables();
    ScenarioPlan plan =
        new ReplayScenario(tables).translate(ScenarioItems.fitted(Scenarios.knight(), tables));

    assertThat(plan.bestOf()).isFalse();
    assertThat(plan.pickDecks()).isEmpty();
  }

  @Test
  @DisplayName("a best-of row of another deck selection is refused, naming it")
  void refusesAnotherDeckSelection() throws IOException {
    GameTables tables =
        withDuelRow(columns -> columns.put(ReplayScenario.DECK_SELECTION, "WarDeckPick"));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("deck selection WarDeckPick");
  }

  @Test
  @DisplayName("a best-of row that sets a battle column of its own is refused, naming the column")
  void refusesABattleColumnOfItsOwn() throws IOException {
    GameTables tables = withDuelRow(columns -> columns.put("TripleElixir", true));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("TripleElixir");
  }

  @Test
  @DisplayName("a best-of row under a card level adjustment of its own is refused")
  void refusesAnotherLevelAdjustment() throws IOException {
    GameTables tables = withDuelRow(columns -> columns.put("CardLevelAdjustment", "Tournament"));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("card level adjustment Tournament");
  }

  @Test
  @DisplayName("a Duel's deck of one deck of eight cards is refused")
  void refusesADeckOfEightCards() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ArrayNode cards = (ArrayNode) scenario.at("/battle/deck1/sp");
    while (cards.size() > BestOfMatch.DECK_SIZE) {
      cards.remove(cards.size() - 1);
    }

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("not four decks of eight");
  }

  @Test
  @DisplayName("a Duel's tower selections that differ from deck to deck are refused")
  void refusesSelectionsThatDiffer() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ObjectNode second = (ObjectNode) scenario.at("/battle/deck0/sc").get(1);
    second.put("l", second.get("l").asInt() + 1);

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("tower selections that differ");
  }

  @Test
  @DisplayName("a Duel's command given before the step that ends the deck pick is refused")
  void refusesACommandGivenWhileThePickMayRun() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    putGiven(scenario, BestOfMatch.pickEndTick(new BattleRecords(tables)));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("ends its deck pick");
  }
}
