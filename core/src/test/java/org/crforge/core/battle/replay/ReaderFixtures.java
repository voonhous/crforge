/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * The replays the tests of the reader's ledger order and refusal order read: each built from {@link
 * Scenarios} the way the reader's other tests build it, its plays' items fitted to the tables. A
 * game mode is named by its row, its data id read from the tables.
 */
final class ReaderFixtures {

  /** The Path of Legends game mode, played as Ladder. */
  static final String RANKED = "Ranked1v1_NewArena";

  /** The challenge game mode, played under an event at the Friendly card level adjustment. */
  static final String CHALLENGE = "Challenge_AllCards_EventDeck_NoSet";

  /** The event id of {@link #underAnEvent}. */
  static final int EVENT_ID = 4321;

  /** The best-of row written into the tables for a Duel ({@link #withDuelRow}). */
  static final String DUEL = "TestBestOfDuel";

  /** The game modes table's id: a row's data id is it times a million plus the row's index. */
  private static final int GAME_MODE_TABLE = 72;

  private ReaderFixtures() {
    // Utility class
  }

  /** A scenario with its plays' items fitted to the tables: the costs and levels of their rows. */
  static ObjectNode fit(ObjectNode scenario, GameTables tables) {
    return ScenarioItems.fitted(scenario, tables);
  }

  /** The Ladder replay of the configured version with the least it must hold. */
  static ObjectNode ladder(GameTables tables) {
    return fit(Scenarios.knight(), tables);
  }

  /** The Ladder replay with every field the configured version's client writes. */
  static ObjectNode everyField(GameTables tables) {
    return fit(Scenarios.knightWithEveryField(), tables);
  }

  /** The case generated in the shared replay shape, read as {@link ScenarioShape#GENERATED}. */
  static ObjectNode generated(GameTables tables) {
    return fit(Scenarios.generatedKnight(), tables);
  }

  /** The data id of a game mode row, by name. */
  static int gameMode(GameTables tables, String mode) {
    return GAME_MODE_TABLE * ReplayScenario.IDS_PER_TABLE
        + tables.table(ReplayScenario.GAME_MODES).row(mode).index();
  }

  /**
   * The every-field replay as a Path of Legends battle: the {@value #RANKED} game mode with the
   * header its replays write (game mode type 13, level cap 16, trail -1, the ranked header {@code
   * rkd}), each player's data naming the battle's arena ({@code sa}) and each avatar its ranked
   * score ({@code rnk_sc}).
   */
  static ObjectNode pathOfLegends(GameTables tables) {
    ObjectNode scenario = everyField(tables);
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    battle.put("gamemode", gameMode(tables, RANKED));
    battle.put("gmt", 13);
    battle.put("lvlcap", 16);
    battle.put("trail", -1);
    battle.putObject("rkd").put("t", 46).put("d", 22);
    for (int side = 0; side < 2; side++) {
      ((ObjectNode) battle.path("hbd").get(side)).put("sa", battle.path("arena").asInt());
      ((ObjectNode) battle.path("avatar" + side)).put("rnk_sc", 3000 + side);
    }
    return scenario;
  }

  /**
   * The every-field replay as a Ladder battle played under an event, as such replays write it: game
   * mode type 16, the event's trail and id ({@code te}), the event block and each player's progress
   * on the event's trail.
   */
  static ObjectNode underAnEvent(GameTables tables) {
    return putEvent(everyField(tables));
  }

  /** Puts {@link #underAnEvent}'s event and the header and player data that go with it. */
  static ObjectNode putEvent(ObjectNode scenario) {
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    battle.put("gmt", 16);
    battle.put("trail", 170_000_007);
    battle.put("te", EVENT_ID);
    ObjectNode event = battle.putObject(ReplayFormat.EVENT_FIELD);
    event.put("id", EVENT_ID);
    event.put("version_id", 1);
    event.put("name", "an event");
    event.put("category", 39);
    event.put("json", "{}");
    event.put("enabled", true);
    for (JsonNode data : battle.path("hbd")) {
      ObjectNode progress = ((ObjectNode) data).putObject(ReplayFormat.TRAIL_PROGRESS_FIELD);
      progress.put("prt", "TrophyRoad");
      progress.put("arena", 168_000_001);
      progress.put("pbl", 10);
    }
    return scenario;
  }

  /**
   * The every-field replay as a challenge under an event, at the Friendly card level adjustment:
   * the challenge game mode, tps 2 and seb true, each deck card at its rarity's tournament level
   * index.
   */
  static ObjectNode challenge(GameTables tables) {
    ObjectNode scenario = putEvent(Scenarios.knightWithEveryField());
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    battle.put("gamemode", gameMode(tables, CHALLENGE));
    battle.put("tps", 2);
    battle.put(ReplayFormat.SEB_FIELD, true);
    for (int side = 0; side < 2; side++) {
      for (JsonNode entry : battle.path("deck" + side).path("sp")) {
        GameRow card = ScenarioItems.row(tables, entry.path("d").asInt());
        GameRow rarity = tables.table(ReplayScenario.RARITIES).row(card.string("Rarity"));
        ((ObjectNode) entry).put("l", rarity.intValue(ReplayScenario.TOURNAMENT_LEVEL_INDEX));
      }
    }
    return fit(scenario, tables);
  }

  /**
   * The tables with a best-of row written from the Ladder row's columns, with the best-of switch
   * and a deck selection, as the best-of Duel's tests write it.
   *
   * @param folder the folder the altered tables are written to
   * @param deckSelection the row's deck selection
   */
  static GameTables withDuelRow(Path folder, String deckSelection) throws IOException {
    return withDuelRow(
        folder, columns -> columns.put(ReplayScenario.DECK_SELECTION, deckSelection));
  }

  /**
   * The tables with a best-of row written from the Ladder row's columns, with the best-of switch
   * and the {@value ReplayScenario#QUAD_DECK_PICK} deck selection, then edited.
   *
   * @param folder the folder the altered tables are written to
   * @param edit what is done to the row's columns
   */
  static GameTables withDuelRow(Path folder, Consumer<ObjectNode> edit) throws IOException {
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
   * The Ladder replay as a Duel on the written row: each side's deck and tower selection four times
   * over, each deck after the first of cards of its own, a deck pick of side 0 first and the play
   * given just after the pick's end.
   */
  static ObjectNode duel(GameTables tables) {
    ObjectNode scenario = ladder(tables);
    ObjectNode battle = (ObjectNode) scenario.get("battle");
    battle.put("gamemode", gameMode(tables, DUEL));
    for (int side = 0; side < 2; side++) {
      ObjectNode deck = (ObjectNode) battle.get("deck" + side);
      for (String field : List.of("sp", "sc")) {
        ArrayNode one = (ArrayNode) deck.get(field);
        ArrayNode four = deck.putArray(field);
        for (int copy = 0; copy < BestOfMatch.DECKS; copy++) {
          one.forEach(entry -> four.add(entry.deepCopy()));
        }
      }
      ownCards(tables, (ArrayNode) deck.get("sp"));
    }
    ObjectNode play = (ObjectNode) scenario.get("cmd").get(0).get("c");
    int given = BestOfMatch.pickEndTick(new BattleRecords(tables)) + 1;
    play.put("t", given);
    play.put("t2", given + Standard1v1Battle.PLAY_DELAY_TICKS);
    ObjectNode pick = ((ArrayNode) scenario.get("cmd")).insertObject(0);
    pick.put("ct", CommandTypes.of(tables.version()).orElseThrow().deckPick());
    ObjectNode body = pick.putObject("c");
    body.put("didx", 2);
    body.put("idHi", play.get("idHi").asInt());
    body.put("idLo", play.get("idLo").asInt());
    body.put("t", 5);
    body.put("t2", 5 + Standard1v1Battle.PLAY_DELAY_TICKS);
    return scenario;
  }

  /**
   * The Duel with a clan war Duel's header, on a row of the clan war's deck selection: its game
   * mode type, trail -1, the clan war fields with a recorded id in each, and side 0's data listing
   * the decks it may pick.
   */
  static ObjectNode clanWar(GameTables tables) {
    ObjectNode scenario = duel(tables);
    ObjectNode battle = (ObjectNode) scenario.get("battle");
    battle.put("gmt", BestOfMatch.CLAN_WAR_GAME_MODE_TYPE);
    battle.put("trail", -1);
    battle.putObject("cw").put("prep", false);
    battle.put("wmap", ReplayScenario.CLAN_WAR_MAP_IDS.iterator().next());
    int league = ReplayScenario.CLAN_WAR_LEAGUE_TABLE * ReplayScenario.IDS_PER_TABLE;
    battle.put("cwl", league);
    battle.put("cwl2", league + 1);
    ((ObjectNode) battle.at("/hbd/0"))
        .putArray(ReplayScenario.PICKABLE_DECKS_FIELD)
        .add(3)
        .add(0)
        .add(1);
    return scenario;
  }

  /**
   * Gives each deck after the first cards of its own, as a player's four decks hold: each card of
   * the copies replaced by the next row of its table, of its rarity, that no deck holds yet.
   */
  private static void ownCards(GameTables tables, ArrayNode cards) {
    Set<Integer> held = new HashSet<>();
    cards.forEach(entry -> held.add(entry.get("d").asInt()));
    for (int i = BestOfMatch.DECK_SIZE; i < cards.size(); i++) {
      ObjectNode entry = (ObjectNode) cards.get(i);
      int id = entry.get("d").asInt();
      String rarity = ScenarioItems.row(tables, id).string("Rarity");
      int next = id;
      for (GameRow row : cardTable(tables, id).rows()) {
        int candidate =
            (id / ReplayScenario.IDS_PER_TABLE) * ReplayScenario.IDS_PER_TABLE + row.index();
        if (!held.contains(candidate) && rarity.equals(row.string("Rarity"))) {
          next = candidate;
          break;
        }
      }
      held.add(next);
      entry.put("d", next);
    }
  }

  /** The table a card's data id names. */
  private static GameTable cardTable(GameTables tables, int id) {
    String tableId = Integer.toString(id / ReplayScenario.IDS_PER_TABLE);
    for (String name : tables.tableNames()) {
      if (tables.table(name).id().equals(tableId)) {
        return tables.table(name);
      }
    }
    throw new IllegalArgumentException("no table of id " + tableId);
  }
}
