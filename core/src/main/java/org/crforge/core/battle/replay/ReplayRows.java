/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReplayScenario.IDS_PER_TABLE;

import java.util.Optional;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;

/**
 * The rows a replay's data ids name, for a {@link ReplayScenario}: a data id is its table's id
 * times a million ({@link ReplayScenario#IDS_PER_TABLE}) plus the row's index in the table, a
 * location's its retained or hashed id ({@link ReplayDataIds}). It reads a data id to the table row
 * it names and nothing else: no replay format, no command types and no game mode. A lookup that
 * refuses does so through the reading's context.
 */
final class ReplayRows {

  private final GameTables tables;

  /** The reading's context, which the lookups' refusals go to. */
  private final ReadingContext context;

  /**
   * @param tables the game tables the ids are resolved against
   * @param context the reading's context, which the lookups' refusals go to
   */
  ReplayRows(GameTables tables, ReadingContext context) {
    this.tables = tables;
    this.context = context;
  }

  /**
   * The arena an avatar names: the row of the arenas table its data id names, by name; refused when
   * it names no row of that table, or the tables hold none.
   *
   * @return the row's name, or null when refused in a survey
   */
  String arena(int id, String field) {
    if (!tables.tableNames().contains(ScenarioWriter.ARENAS)) {
      context.refuse(
          "a player's arena, which the tables of data version "
              + tables.version()
              + " cannot name: they hold no "
              + ScenarioWriter.ARENAS
              + " table",
          field + "=" + id);
      return null;
    }
    GameTable arenas = tables.table(ScenarioWriter.ARENAS);
    if (Integer.toString(id / IDS_PER_TABLE).equals(arenas.id())) {
      for (GameRow row : arenas.rows()) {
        if (row.index() == id % IDS_PER_TABLE) {
          return row.name();
        }
      }
    }
    context.refuse(
        "a player's arena that is no row of the " + ScenarioWriter.ARENAS + " table",
        field + "=" + id);
    return null;
  }

  /** The card row of a data id, which must be of one of the three card tables. */
  GameRow cardRow(int id, String field) {
    GameRow row = row(id, field);
    int tableId = id / IDS_PER_TABLE;
    if (tableId != 26 && tableId != 27 && tableId != 28) {
      context.refuse("a deck card of table " + tableId + " (" + row.name() + ")", field + "=" + id);
    }
    return row;
  }

  /** The row a replay data ID names, including retained and hashed location IDs. */
  Optional<GameRow> find(int id) {
    String tableId = Integer.toString(id / IDS_PER_TABLE);
    for (String name : tables.tableNames()) {
      GameTable table = tables.table(name);
      if (table.id().equals(tableId) || name.equals("locations")) {
        Optional<GameRow> found =
            table.rows().stream().filter(row -> ReplayDataIds.of(table, row) == id).findFirst();
        if (found.isPresent()) {
          return found;
        }
      }
    }
    return Optional.empty();
  }

  /** The row of an identifier carried by a replay. */
  GameRow row(int id, String field) {
    Optional<GameRow> found = find(id);
    if (found.isPresent()) {
      return found.get();
    }
    String tableId = Integer.toString(id / IDS_PER_TABLE);
    for (String name : tables.tableNames()) {
      if (tables.table(name).id().equals(tableId)) {
        throw new IllegalArgumentException(field + "=" + id + " names no row of " + name);
      }
    }
    throw new UnsupportedScenarioException(
        "a row of table " + tableId + ", which the game tables do not hold", field + "=" + id);
  }
}
