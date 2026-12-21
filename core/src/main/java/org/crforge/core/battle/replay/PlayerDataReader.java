/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;
import static org.crforge.core.battle.replay.ReplayScenario.NO_EMOTES;
import static org.crforge.core.battle.replay.ReplayScenario.NO_EMOTES_CHOICES;
import static org.crforge.core.battle.replay.ReplayScenario.PICKABLE_DECKS_FIELD;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;

/**
 * The reader of a replay's players' data ({@code battle.hbd}), for a {@link ReplayScenario}: one
 * entry per side. In a format that gives each side's king level there, each entry's known fields,
 * its optional pins, its excluded evolutions, in a best-of Duel the decks its player may pick, its
 * event blocks, its competitive league and its king level; in any other format only the entry with
 * no emotes listed is known. An entry's pins are written as the entry is read, the players' data's
 * other ledger lines after both entries. It gives back what the rest of the reading needs of the
 * players' data ({@link PlayerData}). It holds the tables (a king level is read against the
 * rarities), the replay format, the rows the data ids name (an excluded evolution's) and the
 * reading's context, which its ledger lines and refusals go to.
 *
 * <p>It is called right after the battle header, whose best-of and clan war switches it reads
 * ({@link BattleHeader}).
 */
final class PlayerDataReader {

  /** The game tables: the rarities. */
  private final GameTables tables;

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it calls this reader.
   */
  private final ReplayFormat format;

  /** The rows the scenario's data ids name ({@link ReplayRows}): an excluded evolution's. */
  private final ReplayRows replayRows;

  /** The reading's context, which the players' data's ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * Whether the scenario's game mode is a best-of Duel ({@link BattleHeader#bestOf}), set from the
   * battle header at the start of each read.
   */
  private boolean bestOf;

  /**
   * Whether the scenario's game mode is a clan war Duel ({@link BattleHeader#clanWar}), set from
   * the battle header at the start of each read.
   */
  private boolean clanWar;

  /**
   * Each side's king level, counted from 1, from its player data, in a format that gives it there;
   * else empty.
   */
  private final List<Integer> kingLevels = new ArrayList<>();

  /**
   * Each side's evolutions excluded from the battle, by row name in the order its player's data
   * lists them, in a format that reads them ({@link ReplayFormat#excludedEvolutions}); else empty.
   */
  private final List<List<String>> excludedEvolutions = new ArrayList<>();

  /**
   * In a best-of Duel, each side's decks it may pick, by index, as its player's data lists them
   * ({@link #pickableDecks}); else empty.
   */
  private final List<List<Integer>> pickableDecks = new ArrayList<>();

  /**
   * @param tables the game tables the replay is read against
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the players' data's ledger lines and refusals go to
   */
  PlayerDataReader(
      GameTables tables, ReplayFormat format, ReplayRows replayRows, ReadingContext context) {
    this.tables = tables;
    this.format = format;
    this.replayRows = replayRows;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * Reads the players' data: each entry by the format's fields ({@link #playerData}), then, in a
   * best-of Duel whose format's player data holds no list of the decks a player may pick, every
   * deck for each side.
   *
   * @param battle the scenario's {@code battle}
   * @param header the battle header as it was read: whether the game mode is a best-of Duel and
   *     whether it is a clan war Duel
   * @return what the rest of the reading needs of the players' data
   */
  PlayerData read(JsonNode battle, BattleHeader header) {
    bestOf = header.bestOf();
    clanWar = header.clanWar();
    pickableDecks.clear();
    List<Integer> playerDataChoices = playerData(battle);
    if (bestOf && pickableDecks.isEmpty()) {
      // A format whose player data holds no list: every deck may be picked.
      pickableDecks.addAll(List.of(BestOfMatch.ALL_DECKS, BestOfMatch.ALL_DECKS));
    }
    // Copies of the lists the next read clears and fills again; the choices are this read's own.
    return new PlayerData(
        playerDataChoices,
        List.copyOf(kingLevels),
        List.copyOf(excludedEvolutions),
        List.copyOf(pickableDecks));
  }

  /**
   * The players' data, one entry each: only the entry with no emotes listed is known, whose data
   * the game builds with one choice.
   *
   * @return how many choices each entry's data lists
   */
  private List<Integer> playerData(JsonNode battle) {
    if (format.kingLevelFromPlayerData()) {
      return playerDataWithKingLevels(battle);
    }
    List<Integer> choices = new ArrayList<>();
    for (JsonNode entry : required(battle, "hbd")) {
      if (!entry.toString().equals(NO_EMOTES)) {
        context.refuse(
            "a player's data other than one with no emotes listed, whose number of choices is not"
                + " established",
            "battle.hbd=" + entry);
      }
      choices.add(NO_EMOTES_CHOICES);
    }
    mapping.put(
        "battle.hbd[i]",
        "consumed: Standard1v1Battle.addPlayerData, one entry each in order; only "
            + NO_EMOTES
            + ", whose data lists "
            + NO_EMOTES_CHOICES
            + " choice");
    return choices;
  }

  /**
   * The players' data of a format that gives each side's king level there ({@link
   * ReplayFormat#KING_LEVEL_FIELD}): one entry per side, each holding only the format's fields. The
   * king level is kept for the side's towers; the other fields are carried, and each entry is
   * handed over as data that lists one choice, as an entry with no emotes listed is.
   *
   * @return how many choices each entry's data lists
   */
  private List<Integer> playerDataWithKingLevels(JsonNode battle) {
    kingLevels.clear();
    excludedEvolutions.clear();
    JsonNode entries = required(battle, "hbd");
    if (entries.size() != 2) {
      throw new UnsupportedScenarioException(
          "players' data of " + entries.size() + " entries, not one per side", "battle.hbd");
    }
    List<Integer> choices = new ArrayList<>();
    int levelCount = tables.table("rarities").row("Common").intValue("LevelCount");
    for (int side = 0; side < 2; side++) {
      JsonNode entry = entries.get(side);
      String field = "battle.hbd[" + side + "]";
      List<String> known = new ArrayList<>(format.playerData());
      if (bestOf) known.add(PICKABLE_DECKS_FIELD);
      if (format.excludedEvolutions()) known.add(ReplayFormat.EXCLUDED_EVOLUTIONS_FIELD);
      if (format.playerEvent()) known.addAll(ReplayFormat.PLAYER_EVENT_BLOCKS.keySet());
      context.onlyFields(
          entry, field, with(format.optionalPlayerPins().keySet(), known.toArray(String[]::new)));
      format
          .optionalPlayerPins()
          .forEach(
              (name, expected) -> {
                if (entry.has(name)) context.pin(entry, name, expected, field + "." + name);
              });
      if (format.excludedEvolutions()) {
        excludedEvolutions.add(excludedEvolutions(entry, field));
      }
      if (bestOf) {
        pickableDecks.add(pickableDecks(entry, field));
      }
      // An event block is carried, never read: only its shape and its fields' names are checked.
      ReplayFormat.PLAYER_EVENT_BLOCKS.forEach(
          (name, fields) -> {
            JsonNode event = entry.get(name);
            if (event == null) return;
            String where = field + "." + name;
            if (!event.isObject())
              context.refuse("a player's event block that is not an object", where);
            context.onlyFields(event, where, fields.toArray(String[]::new));
          });
      // The competitive league is carried, never looked up: only its shape is checked.
      JsonNode league = entry.get(ReplayFormat.COMPETITIVE_LEAGUE_FIELD);
      if (league != null && !league.isInt()) {
        context.refuse(
            "a competitive league reference that is not a signed data id",
            field + "." + ReplayFormat.COMPETITIVE_LEAGUE_FIELD);
      }
      JsonNode level = required(entry, ReplayFormat.KING_LEVEL_FIELD);
      if (!level.isInt() || level.asInt() < 1 || level.asInt() > levelCount) {
        context.refuse(
            "a king level outside the " + levelCount + " levels of the king's Common rarity",
            field + "." + ReplayFormat.KING_LEVEL_FIELD + "=" + level);
      }
      kingLevels.add(level.asInt());
      choices.add(NO_EMOTES_CHOICES);
    }
    mapping.put(
        "battle.hbd[i]",
        "consumed: Standard1v1Battle.addPlayerData, one entry per side in order, each handed over"
            + " as data that lists "
            + NO_EMOTES_CHOICES
            + " choice, as one with no emotes listed; the fields other than "
            + ReplayFormat.KING_LEVEL_FIELD
            + " are carried, the emotes, skins, banner and profile, no battle input");
    mapping.put(
        "battle.hbd[i]." + ReplayFormat.KING_LEVEL_FIELD,
        "consumed: the side's king level, counted from 1, 1 to the Common rarity's LevelCount: the"
            + " level its king row is created at");
    if (format.playerData().contains(ReplayFormat.COMPETITIVE_LEAGUE_FIELD)) {
      mapping.put(
          "battle.hbd[i]." + ReplayFormat.COMPETITIVE_LEAGUE_FIELD,
          "carried: the player's competitive league, a signed data id of a competitive leagues"
              + " row (labels, rank and icons), profile presentation; it may be negative and sets"
              + " no card or tower level");
    }
    if (format.playerEvent()) {
      mapping.put(
          "battle.hbd[i]." + ReplayFormat.PLAYER_EVENT_FIELD,
          "carried: the player's state in a seasonal event whose gift pick follows the battle"
              + " (counters, switches, the event's id, title key and end time), shown on the"
              + " battle's end screens; no battle input");
      mapping.put(
          "battle.hbd[i]." + ReplayFormat.WIN_STREAK_FIELD,
          "carried: the player's state in a win streak event (the event's id, its title and a"
              + " second text, its button's file, counters and a switch); no battle input");
    }
    if (clanWar) {
      mapping.put(
          "battle.hbd[i]." + PICKABLE_DECKS_FIELD,
          "consumed (clan war Duel only): the decks the player may pick, by index among its four,"
              + " each once, at least "
              + BestOfMatch.ROUNDS
              + ", in any order; absent is all four (BestOfMatch: a pick of a deck not listed is"
              + " not taken, the timeout takes the first unused deck listed)");
    }
    if (format.excludedEvolutions()) {
      mapping.put(
          "battle.hbd[i]." + ReplayFormat.EXCLUDED_EVOLUTIONS_FIELD,
          "consumed: the evolutions excluded from the battle, each a data id of a row the tables"
              + " hold, carried per side into the match (ScenarioPlan.excludedEvolutions): an"
              + " evolved Mirror repeats a card whose evolved row its side lists as the card"
              + " itself, as a Mirror that is not evolved repeats it; no other play reads it, a"
              + " card's own plays in an evolution slot, the Mirror's included, among them");
    }
    return choices;
  }

  /**
   * Reads a player data entry's excluded evolutions ({@value
   * ReplayFormat#EXCLUDED_EVOLUTIONS_FIELD}), when it lists any: each a data id of a row the tables
   * hold.
   *
   * <p>The game's client reads the list in every game mode. Only a Mirror's item reads it in a
   * Ladder match: an evolved Mirror repeats the last card in its evolved form unless that evolved
   * row is listed for the Mirror's side, and then repeats the card itself, as a Mirror that is not
   * evolved does. The list also narrows the cards a draft or pick mode deals, which a Ladder match
   * does not run. A card's own plays are built as its evolution slot's count gives them whatever
   * the list says, the Mirror's own too: the replays of client 16.635.1 list the Mirror's evolved
   * row, and an evolved Mirror is still built evolved.
   *
   * @return the rows listed, by name in the order given; empty when the entry lists none
   */
  private List<String> excludedEvolutions(JsonNode entry, String field) {
    JsonNode listed = entry.get(ReplayFormat.EXCLUDED_EVOLUTIONS_FIELD);
    List<String> rows = new ArrayList<>();
    if (listed == null) {
      return rows;
    }
    String where = field + "." + ReplayFormat.EXCLUDED_EVOLUTIONS_FIELD;
    if (!listed.isArray()) {
      context.refuse("excluded evolutions that are not a list of data ids", where + "=" + listed);
      return rows;
    }
    for (JsonNode id : listed) {
      Optional<GameRow> row = id.isInt() ? replayRows.find(id.asInt()) : Optional.empty();
      if (row.isEmpty()) {
        context.refuse("an excluded evolution of no row the tables hold", where + "=" + listed);
        continue;
      }
      rows.add(row.get().name());
    }
    return rows;
  }

  /**
   * The decks a best-of Duel's player may pick ({@value ReplayScenario#PICKABLE_DECKS_FIELD}), by
   * index among its four: all four when its data lists none. Only a clan war Duel's data may list
   * them, each deck once and at least as many as a series has rounds: a shorter list, which leaves
   * a later round no deck, and a list on another game mode are held by no recorded battle.
   *
   * @return the side's decks it may pick, by index, as listed
   */
  private List<Integer> pickableDecks(JsonNode entry, String field) {
    JsonNode list = entry.get(PICKABLE_DECKS_FIELD);
    if (list == null) {
      return BestOfMatch.ALL_DECKS;
    }
    String where = field + "." + PICKABLE_DECKS_FIELD + "=" + list;
    if (!list.isArray()) {
      context.refuse("a list of the decks a player may pick that is not a list", where);
      return BestOfMatch.ALL_DECKS;
    }
    if (!clanWar) {
      context.refuse(
          "the decks a player may pick in a best-of Duel other than a clan war Duel, which no"
              + " recorded battle holds",
          where);
      return BestOfMatch.ALL_DECKS;
    }
    List<Integer> decks = new ArrayList<>();
    for (JsonNode index : list) {
      if (!index.isInt() || index.asInt() < 0 || index.asInt() >= BestOfMatch.DECKS) {
        context.refuse("a deck a player may pick that is not one of its four decks", where);
        return BestOfMatch.ALL_DECKS;
      }
      if (decks.contains(index.asInt())) {
        context.refuse("a deck listed twice among those a player may pick", where);
        return BestOfMatch.ALL_DECKS;
      }
      decks.add(index.asInt());
    }
    if (decks.size() < BestOfMatch.ROUNDS) {
      context.refuse(
          "fewer decks a player may pick than a series' "
              + BestOfMatch.ROUNDS
              + " rounds, which no recorded battle holds",
          where);
      return BestOfMatch.ALL_DECKS;
    }
    return List.copyOf(decks);
  }
}
