/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.Test;

/**
 * The row lookups alone: a data id to the row it names, the required row and its two failures, a
 * deck card's row of another table, and a player's arena. Every id is built from the tables, never
 * typed here: a row's own id ({@link ReplayDataIds#of}), the id one past a table's last row, and
 * one of a table id the tables do not hold.
 */
class ReplayRowsTest {

  /** The field the lookups are asked for, as a reader names the field it read the id from. */
  private static final String FIELD = "battle.test";

  private static GameTable arenas() {
    return GameData.tables().table(ScenarioWriter.ARENAS);
  }

  /** The arenas table's rows, in index order. */
  private static List<GameRow> arenaRows() {
    return List.copyOf(arenas().rows());
  }

  /** The id one past the arenas table's last row: of a held table, naming no row of it. */
  private static int pastTheArenas() {
    return Integer.parseInt(arenas().id()) * ReplayScenario.IDS_PER_TABLE + arenas().rows().size();
  }

  /** A table id the tables do not hold: one past the highest they hold. */
  private static int unheldTableId() {
    GameTables tables = GameData.tables();
    return tables.tableNames().stream()
            .map(name -> tables.table(name).id())
            .filter(id -> id.matches("[0-9]+"))
            .mapToInt(Integer::parseInt)
            .max()
            .orElseThrow()
        + 1;
  }

  private static ReplayRows rows(ReadingContext context) {
    return new ReplayRows(GameData.tables(), context);
  }

  @Test
  void findGivesTheRowOfItsIdAndNothingPastATablesRowsOrOfATableNotHeld() {
    ReplayRows rows = rows(new ReadingContext());
    GameRow last = arenaRows().get(arenaRows().size() - 1);

    assertThat(rows.find(ReplayDataIds.of(arenas(), last))).contains(last);
    assertThat(rows.find(pastTheArenas())).isEmpty();
    assertThat(rows.find(unheldTableId() * ReplayScenario.IDS_PER_TABLE)).isEmpty();
  }

  @Test
  void rowThrowsForNoRowOfAHeldTableAndRefusesATableTheTablesDoNotHold() {
    ReplayRows rows = rows(new ReadingContext());
    GameRow first = arenaRows().get(0);
    assertThat(rows.row(ReplayDataIds.of(arenas(), first), FIELD)).isEqualTo(first);

    int past = pastTheArenas();
    assertThatThrownBy(() -> rows.row(past, FIELD))
        .isExactlyInstanceOf(IllegalArgumentException.class)
        .hasMessage(FIELD + "=" + past + " names no row of " + ScenarioWriter.ARENAS);

    int tableId = unheldTableId();
    int unheld = tableId * ReplayScenario.IDS_PER_TABLE;
    assertThatThrownBy(() -> rows.row(unheld, FIELD))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature())
                  .isEqualTo("a row of table " + tableId + ", which the game tables do not hold");
              assertThat(e.input()).isEqualTo(FIELD + "=" + unheld);
            });
  }

  @Test
  void cardRowRefusesARowOfAnotherTableNamingTheTableAndTheRow() {
    ReadingContext context = new ReadingContext();
    ReplayRows rows = rows(context);
    GameRow arena = arenaRows().get(0);
    int id = ReplayDataIds.of(arenas(), arena);
    ReplayScenario.Refusal expected =
        new ReplayScenario.Refusal(
            "a deck card of table " + arenas().id() + " (" + arena.name() + ")", FIELD + "=" + id);

    assertThatThrownBy(() -> rows.cardRow(id, FIELD))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo(expected.feature());
              assertThat(e.input()).isEqualTo(expected.input());
            });

    // In a survey it is listed, and the row is still given.
    GameRow[] given = new GameRow[1];
    assertThat(context.survey(() -> given[0] = rows.cardRow(id, FIELD))).containsExactly(expected);
    assertThat(given[0]).isEqualTo(arena);
  }

  @Test
  void arenaGivesTheRowsName() {
    ReplayRows rows = rows(new ReadingContext());
    GameRow last = arenaRows().get(arenaRows().size() - 1);

    assertThat(rows.arena(ReplayDataIds.of(arenas(), last), FIELD)).isEqualTo(last.name());
  }

  @Test
  void arenaRefusesAnIdOfNoArenasRowThrownOutsideASurveyAndListedInOne() {
    ReadingContext context = new ReadingContext();
    ReplayRows rows = rows(context);
    int past = pastTheArenas();
    // The first arena's index under a table id the tables do not hold.
    int ofAnotherTable =
        unheldTableId() * ReplayScenario.IDS_PER_TABLE + arenaRows().get(0).index();
    String feature = "a player's arena that is no row of the " + ScenarioWriter.ARENAS + " table";

    assertThatThrownBy(() -> rows.arena(past, FIELD))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo(feature);
              assertThat(e.input()).isEqualTo(FIELD + "=" + past);
            });

    String[] given = {"not read"};
    assertThat(
            context.survey(
                () -> {
                  given[0] = rows.arena(past, FIELD);
                  rows.arena(ofAnotherTable, FIELD);
                }))
        .containsExactly(
            new ReplayScenario.Refusal(feature, FIELD + "=" + past),
            new ReplayScenario.Refusal(feature, FIELD + "=" + ofAnotherTable));
    assertThat(given[0]).isNull();
  }
}
