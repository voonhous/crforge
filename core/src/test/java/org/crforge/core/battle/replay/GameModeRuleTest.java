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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.replay.GameModeRule.BestOfDuel;
import org.crforge.core.battle.replay.GameModeRule.Ladder;
import org.crforge.core.battle.replay.GameModeRule.PlayedAsLadder;
import org.crforge.core.battle.replay.GameModeRule.UnderAnEvent;
import org.crforge.core.battle.replay.GameModeRule.Unmodelled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The kind of a game mode row alone ({@link GameModeRule#of}): each of the five kinds from the
 * tables' own rows, found by the rule that makes them that kind, with the kind's data, and the
 * order of the row's reads. A kind of which the tables hold no row is read from a row written from
 * the Ladder row's columns. The checks each kind's row must pass are the reader's, held through
 * {@link ReplayScenario#translate} by the reader's other tests.
 */
class GameModeRuleTest {

  /** The name of a game mode row written for a test, which the tables do not hold. */
  private static final String WRITTEN = "TestGameMode";

  @TempDir Path folder;

  private static GameTable modes(GameTables tables) {
    return tables.table(ReplayScenario.GAME_MODES);
  }

  /**
   * The tables copied into a folder of their own under the test's, with one more game mode row, a
   * copy of the Ladder row's columns named {@code name}, then edited.
   */
  private GameTables withRow(String copy, String name, Consumer<ObjectNode> edit)
      throws IOException {
    return GameData.altered(
        Files.createDirectories(folder.resolve(copy)),
        ReplayScenario.GAME_MODES,
        rows -> {
          JsonNode ladder = rows.get(LadderMatch.GAME_MODE).get("columns");
          ObjectNode columns = WrittenRows.row(rows, name, "GameMode");
          columns.setAll((ObjectNode) ladder.deepCopy());
          columns.put("Name", name);
          edit.accept(columns);
        });
  }

  /** The row of a mode the code names: the tables' own, or one written when they hold none. */
  private GameRow named(String name) throws IOException {
    GameTables tables = GameData.tables();
    if (modes(tables).has(name)) {
      return modes(tables).row(name);
    }
    return modes(withRow(name, name, columns -> {})).row(name);
  }

  /** Whether a row is one of the modes the code names, the Ladder row included. */
  private static boolean namedByTheCode(GameRow row) {
    return row.name().equals(LadderMatch.GAME_MODE)
        || GameModeRule.PLAYED_AS_LADDER.containsKey(row.name())
        || GameModeRule.PLAYED_UNDER_AN_EVENT.containsKey(row.name());
  }

  @Test
  void theLadderRowIsLadderWithoutAColumnRead() {
    GameRow ladder = modes(GameData.tables()).row(LadderMatch.GAME_MODE).tracking();

    assertThat(GameModeRule.of(ladder)).isEqualTo(new Ladder());
    assertThat(ladder.read()).isEmpty();
  }

  @Test
  void eachModePlayedAsLadderIsPlayedAsLadderWithItsHeader() throws IOException {
    for (Map.Entry<String, Map<String, String>> mode : GameModeRule.PLAYED_AS_LADDER.entrySet()) {
      GameRow row = named(mode.getKey()).tracking();

      assertThat(GameModeRule.of(row))
          .as(mode.getKey())
          .isEqualTo(new PlayedAsLadder(mode.getValue()));
      assertThat(row.read()).as(mode.getKey()).containsExactly(ReplayScenario.BEST_OF_GAME);
    }
  }

  @Test
  void eachModeUnderAnEventIsUnderAnEventWithItsTpsAndColumns() throws IOException {
    for (Map.Entry<String, UnderAnEvent> mode : GameModeRule.PLAYED_UNDER_AN_EVENT.entrySet()) {
      GameRow row = named(mode.getKey()).tracking();

      assertThat(GameModeRule.of(row)).as(mode.getKey()).isEqualTo(mode.getValue());
      assertThat(row.read()).as(mode.getKey()).containsExactly(ReplayScenario.BEST_OF_GAME);
    }
  }

  @Test
  void eachBestOfRowTheTablesHoldIsABestOfDuelWithItsDeckSelection() {
    List<GameRow> bestOf =
        modes(GameData.tables()).rows().stream()
            .filter(row -> !row.name().equals(LadderMatch.GAME_MODE))
            .filter(row -> row.bool(ReplayScenario.BEST_OF_GAME))
            .toList();
    assertThat(bestOf).isNotEmpty();
    for (GameRow row : bestOf) {
      GameRow tracked = row.tracking();

      assertThat(GameModeRule.of(tracked))
          .as(row.name())
          .isEqualTo(new BestOfDuel(row.string(ReplayScenario.DECK_SELECTION)));
      assertThat(tracked.read())
          .as(row.name())
          .containsExactlyInAnyOrder(ReplayScenario.BEST_OF_GAME, ReplayScenario.DECK_SELECTION);
    }
  }

  @Test
  void aBestOfRowOfEachDeckSelectionIsABestOfDuelWhetherTheDuelModelsItOrNot() throws IOException {
    String ladderSelection =
        modes(GameData.tables()).row(LadderMatch.GAME_MODE).string(ReplayScenario.DECK_SELECTION);
    for (String selection :
        List.of(ReplayScenario.QUAD_DECK_PICK, ReplayScenario.WAR_DECK_PICK, ladderSelection)) {
      GameTables tables =
          withRow(
              "selection " + selection,
              WRITTEN,
              columns -> {
                columns.put(ReplayScenario.BEST_OF_GAME, true);
                columns.put(ReplayScenario.DECK_SELECTION, selection);
              });

      assertThat(GameModeRule.of(modes(tables).row(WRITTEN)))
          .as(selection)
          .isEqualTo(new BestOfDuel(selection));
    }
  }

  @Test
  void everyOtherRowIsUnmodelled() {
    List<GameRow> others =
        modes(GameData.tables()).rows().stream()
            .filter(row -> !namedByTheCode(row))
            .filter(row -> !row.bool(ReplayScenario.BEST_OF_GAME))
            .toList();
    assertThat(others).isNotEmpty();
    for (GameRow row : others) {
      assertThat(GameModeRule.of(row)).as(row.name()).isEqualTo(new Unmodelled());
    }
  }

  @Test
  void readsTheBestOfColumnOnlyOfARowNotNamedAsTheLadderMode() throws IOException {
    Consumer<ObjectNode> mistyped = columns -> columns.put(ReplayScenario.BEST_OF_GAME, WRITTEN);
    withRow(WRITTEN, WRITTEN, mistyped);
    Path copy = folder.resolve(WRITTEN);
    GameData.alterLoaded(
        copy,
        ReplayScenario.GAME_MODES,
        rows -> mistyped.accept((ObjectNode) rows.get(LadderMatch.GAME_MODE).get("columns")));
    GameTables tables = GameTables.load(copy);

    assertThat(GameModeRule.of(modes(tables).row(LadderMatch.GAME_MODE))).isEqualTo(new Ladder());
    GameRow written = modes(tables).row(WRITTEN);
    assertThatThrownBy(() -> GameModeRule.of(written))
        .isExactlyInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining(ReplayScenario.BEST_OF_GAME);
  }

  @Test
  void readsTheDeckSelectionOnlyOfABestOfRow() throws IOException {
    String played = new TreeSet<>(GameModeRule.PLAYED_AS_LADDER.keySet()).first();
    withRow(
        WRITTEN,
        WRITTEN,
        columns -> {
          columns.put(ReplayScenario.BEST_OF_GAME, true);
          columns.put(ReplayScenario.DECK_SELECTION, 1);
        });
    Path copy = folder.resolve(WRITTEN);
    GameData.alterLoaded(
        copy,
        ReplayScenario.GAME_MODES,
        rows -> {
          ObjectNode columns =
              rows.has(played)
                  ? (ObjectNode) rows.get(played).get("columns")
                  : WrittenRows.row(rows, played, "GameMode");
          columns.put("Name", played);
          columns.put(ReplayScenario.DECK_SELECTION, 1);
        });
    GameTables tables = GameTables.load(copy);

    assertThat(GameModeRule.of(modes(tables).row(played)))
        .isEqualTo(new PlayedAsLadder(GameModeRule.PLAYED_AS_LADDER.get(played)));
    GameRow written = modes(tables).row(WRITTEN);
    assertThatThrownBy(() -> GameModeRule.of(written))
        .isExactlyInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining(ReplayScenario.DECK_SELECTION);
  }
}
