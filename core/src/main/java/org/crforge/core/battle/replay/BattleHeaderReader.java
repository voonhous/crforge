/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;
import static org.crforge.core.battle.replay.ReplayScenario.ARENA_CARRIED;
import static org.crforge.core.battle.replay.ReplayScenario.BEST_OF_GAME;
import static org.crforge.core.battle.replay.ReplayScenario.CARD_LEVEL_MIN_READ;
import static org.crforge.core.battle.replay.ReplayScenario.CLAN_WAR_LEAGUE_TABLE;
import static org.crforge.core.battle.replay.ReplayScenario.CLAN_WAR_MAP_IDS;
import static org.crforge.core.battle.replay.ReplayScenario.COLLECTION;
import static org.crforge.core.battle.replay.ReplayScenario.DECK_SELECTION;
import static org.crforge.core.battle.replay.ReplayScenario.EVENT_CARRIED;
import static org.crforge.core.battle.replay.ReplayScenario.EVENT_DECK;
import static org.crforge.core.battle.replay.ReplayScenario.FRIENDLY;
import static org.crforge.core.battle.replay.ReplayScenario.GAME_MODES;
import static org.crforge.core.battle.replay.ReplayScenario.IDS_PER_TABLE;
import static org.crforge.core.battle.replay.ReplayScenario.LADDER_HEADER;
import static org.crforge.core.battle.replay.ReplayScenario.QUAD_DECK_PICK;
import static org.crforge.core.battle.replay.ReplayScenario.RARITIES;
import static org.crforge.core.battle.replay.ReplayScenario.STANDARD_TILE_MAP;
import static org.crforge.core.battle.replay.ReplayScenario.SUPPORT_RARITIES;
import static org.crforge.core.battle.replay.ReplayScenario.TOURNAMENT_MAX_EXP_LEVEL;
import static org.crforge.core.battle.replay.ReplayScenario.TRAIL_UNDER_EVENT;
import static org.crforge.core.battle.replay.ReplayScenario.WAR_DECK_PICK;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.LadderMatch;

/**
 * The reader of a replay's battle header, for a {@link ReplayScenario}: everything of {@code
 * battle} that is not the players' data, a deck or an avatar. That is the check of the battle's
 * known fields, first, then the game mode, the clan war fields, the location, the event, the header
 * fields the mode pins, the trail and the event id, the trophy arena, the format's battle pins and
 * carried fields, and the card level minimum. It gives back what the rest of the reading needs of
 * the header ({@link BattleHeader}). It holds the tables, the battle's reading of them (the
 * Friendly level reads a global through it), the replay format, the rows the data ids name and the
 * reading's context, which its ledger lines and refusals go to.
 *
 * <p>It is called at two points of {@link ReplayScenario#translate}: {@link #read} first, right
 * after the root, and {@link #cardLevelMinimum} later, after both sides' decks and avatars are
 * read, so that the minimum's ledger line and refusals come after the sides', as they always have.
 * The translation decides when each runs, and whether the minimum is read at all: not under the
 * {@value ReplayScenario#FRIENDLY} adjustment, which pins it, and only in a format that reads
 * Ladder battles under an event.
 */
final class BattleHeaderReader {

  /** The Path of Legends header: game mode type 13, level cap 16, trail -1. */
  private static final Map<String, String> PATH_OF_LEGENDS_HEADER =
      Map.of("gmt", "13", "lvlcap", "16", "trail", "-1");

  /**
   * The game modes other than Ladder whose battles the Ladder match plays, by row name, each with
   * the battle header values it is established on.
   *
   * <p>Ranked1v1_NewArena, Path of Legends: recorded battles of a Ladder replay with the Path of
   * Legends header (game mode type 13, level cap 16, trail -1) play the same as the Ladder replay,
   * cards, princess towers and kings at levels below and at the highest, 16. Its row differs from
   * the Ladder row in the card level adjustment (Tournament), the fixed arena and whether it is a
   * Ladder mode only. The three header values are battle inputs all the same, so each is pinned: in
   * the recordings a level cap of 11 brings the princess towers and, under Tournament, the kings
   * down to level 11, and game mode type 1 with trail 170000000 brings a Tournament king down to
   * level 11.
   *
   * <p>Ranked1v1_NewArena2, Path of Legends on the new arena from the season of 2026-11-03: its row
   * differs from Ranked1v1_NewArena's in the fixed arena only, whose look the battle does not read,
   * and its replays write the same Path of Legends header. It is pinned to the same values.
   */
  private static final Map<String, Map<String, String>> PLAYED_AS_LADDER =
      Map.of(
          "Ranked1v1_NewArena", PATH_OF_LEGENDS_HEADER,
          "Ranked1v1_NewArena2", PATH_OF_LEGENDS_HEADER);

  /**
   * The game mode columns a mode played as Ladder may set differently from the Ladder row: its
   * name, the card level adjustment, which with the mode's level cap leaves every legal level as it
   * is, the fixed arena, whose look the battle does not read, and whether it is a Ladder mode,
   * which is matchmaking.
   */
  private static final Set<String> OUTSIDE_THE_MATCH =
      Set.of("Name", "CardLevelAdjustment", "FixedArena", "ValidLadderMode");

  /** The game mode column of the card level adjustment. */
  private static final String CARD_LEVEL_ADJUSTMENT = "CardLevelAdjustment";

  /** The table of the exp levels, one row per level from the first, in order. */
  static final String EXP_LEVELS = "exp_levels";

  /**
   * A game mode whose battles the Ladder match plays only under an event: the battle header's
   * {@code tps} it is established on, and the columns its row may set differently from the Ladder
   * row beyond {@link #OUTSIDE_THE_MATCH}.
   */
  private record EventMode(String tps, Set<String> outsideTheMatch) {}

  /**
   * The game modes other than Ladder whose battles the Ladder match plays under an event, by row
   * name.
   *
   * <p>Challenge_AllCards_EventDeck_NoSet, a challenge: its battles are written under an event with
   * game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}, level cap 0 and tps 2. Its row
   * differs from the Ladder row in the card level adjustment, {@value ReplayScenario#FRIENDLY}, and
   * in columns the battle reads nothing of: the deck selection, {@value ReplayScenario#EVENT_DECK},
   * which every battle rule that reads the deck selection answers as it answers {@value
   * ReplayScenario#COLLECTION} (they tell apart only a draft, a pick and predefined decks); the
   * icon, the text id and whether trophies are shown, which are presentation; and whether it is a
   * challenge mode, which is matchmaking. The game reads tps only to ask whether it is 0, so 2
   * plays as Ladder's 1.
   *
   * <p>Showdown_Friendly, the classic 1v1 battle of an event: its battles are written under an
   * event with game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}, level cap 0 and tps 0.
   * Its row differs from the Ladder row in the card level adjustment, {@value
   * ReplayScenario#FRIENDLY}, and in columns the battle reads nothing of: the icon, the three text
   * ids and whether trophies are shown, which are presentation; and whether it is a challenge mode,
   * which is matchmaking. Its deck selection is the Ladder row's. A tps of 0 is the one value the
   * game tells apart: with it the players' scores stay as they are when the battle ends, where any
   * other value changes them by the result. No rule of the battle reads a score, so the recorded
   * battles play the same step for step at tps 0, 1 and 2.
   */
  private static final Map<String, EventMode> PLAYED_UNDER_AN_EVENT =
      Map.of(
          "Challenge_AllCards_EventDeck_NoSet",
          new EventMode(
              "2", Set.of(DECK_SELECTION, "Icon", "TID", "ShowTrophies", "ValidChallengeMode")),
          "Showdown_Friendly",
          new EventMode(
              "0",
              Set.of(
                  "ClanWarDescription",
                  "DescriptionTID",
                  "Icon",
                  "TID",
                  "ShowTrophies",
                  "ValidChallengeMode")));

  /**
   * The battle header a clan war Duel is established on: game mode type {@value
   * BestOfMatch#CLAN_WAR_GAME_MODE_TYPE}, whose battle draws twice at the series' end, level cap 0
   * and trail -1.
   */
  private static final Map<String, String> CLAN_WAR_HEADER =
      Map.of(
          "gmt", String.valueOf(BestOfMatch.CLAN_WAR_GAME_MODE_TYPE), "lvlcap", "0", "trail", "-1");

  /**
   * The header fields only a clan war Duel holds: {@code cw}, a block with a prep switch, and
   * {@code wmap}, {@code cwl} and {@code cwl2}, three data ids. Each is carried: the recorded clan
   * war Duels play the same with the switch true or false, with other ids and with every one of
   * them left out.
   */
  private static final List<String> CLAN_WAR_FIELDS = List.of("cw", "wmap", "cwl", "cwl2");

  /**
   * How many rows of {@link ReplayScenario#CLAN_WAR_LEAGUE_TABLE} a clan war Duel's {@code cwl} and
   * {@code cwl2} are read from, from index 0: the recorded battles hold the first and the last.
   */
  private static final int CLAN_WAR_LEAGUES = 12;

  /**
   * The columns a best-of Duel's row may set differently from the Ladder row beyond {@link
   * #OUTSIDE_THE_MATCH}: the best-of switch and the deck selection, which the Duel plays ({@link
   * BestOfMatch}); the icon, the text ids and whether trophies are shown, which are presentation;
   * and whether the mode is offered in a challenge, a friendly battle, a party or bot practice,
   * which is matchmaking.
   */
  private static final Set<String> BEST_OF_OUTSIDE_THE_MATCH =
      Set.of(
          BEST_OF_GAME,
          DECK_SELECTION,
          "Icon",
          "TID",
          "DescriptionTID",
          "ClanWarDescription",
          "ShowTrophies",
          "AllowBotPractice",
          "ValidChallengeMode",
          "ValidFriendlyMode",
          "ValidPartyMode");

  /** The card level adjustments a best-of Duel is read under: the Ladder row's and Friendly. */
  private static final Set<String> BEST_OF_LEVEL_ADJUSTMENTS = Set.of("Ladder", FRIENDLY);

  /** The game tables: the game modes, the exp levels and the rarities. */
  private final GameTables tables;

  /** The battle's reading of the tables, which the Friendly level's global is read through. */
  private final BattleRecords records;

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it calls this reader.
   */
  private final ReplayFormat format;

  /**
   * The rows the scenario's data ids name ({@link ReplayRows}): the game mode's, the location's.
   */
  private final ReplayRows replayRows;

  /** The reading's context, which the header's ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * The level the scenario's kings and towers stand at under the {@value ReplayScenario#FRIENDLY}
   * card level adjustment ({@link #friendlyLevel()}), or 0 under any other. Reset and set as the
   * game mode is read ({@link #gameMode}).
   */
  private int friendlyLevel;

  /** Whether the scenario's game mode is a best-of Duel ({@link #bestOfMode}). */
  private boolean bestOf;

  /**
   * Whether the scenario's game mode is a clan war Duel, a best-of Duel of {@value
   * ReplayScenario#WAR_DECK_PICK}.
   */
  private boolean clanWar;

  /**
   * @param tables the game tables the replay is read against
   * @param records the battle's reading of the tables
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the header's ledger lines and refusals go to
   */
  BattleHeaderReader(
      GameTables tables,
      BattleRecords records,
      ReplayFormat format,
      ReplayRows replayRows,
      ReadingContext context) {
    this.tables = tables;
    this.records = records;
    this.format = format;
    this.replayRows = replayRows;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * Reads the battle header: the check of the battle's known fields, the game mode, the clan war
   * fields, the location, the event, the header pins, the trail and the event id, the trophy arena,
   * the format's battle pins and its carried battle fields, in that order.
   *
   * @param battle the scenario's {@code battle}
   * @return what the rest of the reading needs of the header
   */
  BattleHeader read(JsonNode battle) {
    context.onlyFields(
        battle,
        "battle",
        with(
            format.battlePins().keySet(),
            with(
                battleFieldsBeyondThePins(),
                "gmt",
                "plt",
                "t1s",
                "t2s",
                "gamemode",
                "hm",
                "lvlcap",
                "stp",
                "trail",
                "te",
                "tps",
                "arena",
                "deck0",
                "avatar0",
                "deck1",
                "avatar1",
                "location",
                "hbd")));
    Map<String, String> modeHeader = gameMode(battle);
    clanWarFields(battle);
    location(battle);
    JsonNode event = format.ladderEvents() ? battle.get(ReplayFormat.EVENT_FIELD) : null;
    if (event != null) {
      modeHeader = eventHeader(battle, event);
    }
    for (String field : List.of("gmt", "plt", "tps")) {
      context.pin(battle, field, modeHeader.getOrDefault(field, "1"));
    }
    for (String field : List.of("t1s", "t2s", "lvlcap", "stp")) {
      context.pin(battle, field, modeHeader.getOrDefault(field, "0"));
    }
    context.pin(battle, "hm", "false");
    if (event == null) {
      context.pin(battle, "trail", modeHeader.get("trail"));
      context.pin(battle, "te", "-1");
    } else {
      required(battle, "trail");
      mapping.put("trail", TRAIL_UNDER_EVENT);
      context.pin(battle, "te", modeHeader.get("te"));
    }
    required(battle, "arena");
    mapping.put("battle.arena", ARENA_CARRIED);
    format.battlePins().forEach((field, value) -> context.pin(battle, field, value));
    format
        .battleCarried()
        .forEach((field, what) -> mapping.put("battle." + field, "carried: " + what));
    return new BattleHeader(modeHeader, friendlyLevel, bestOf, clanWar);
  }

  /**
   * The game mode: a Ladder match, played under the Ladder row, under a mode of {@link
   * #PLAYED_AS_LADDER}, or under an event, a mode of {@link #PLAYED_UNDER_AN_EVENT}, whose row the
   * tables must hold equal to the Ladder row in every column but those of {@link
   * #OUTSIDE_THE_MATCH} and the mode's own. A mode under the {@value ReplayScenario#FRIENDLY} card
   * level adjustment sets {@link #friendlyLevel}.
   *
   * @return the header fields pinned for the mode, by field
   */
  private Map<String, String> gameMode(JsonNode battle) {
    friendlyLevel = 0;
    bestOf = false;
    clanWar = false;
    GameRow mode = replayRows.row(required(battle, "gamemode").asInt(), "battle.gamemode");
    mapping.put(
        "battle.gamemode",
        "consumed: the game mode row, "
            + LadderMatch.GAME_MODE
            + " or a mode played as it: "
            + String.join(", ", new TreeSet<>(PLAYED_AS_LADDER.keySet()))
            + ", each pinning gmt, lvlcap and trail to its own values, or under an event "
            + String.join(", ", new TreeSet<>(PLAYED_UNDER_AN_EVENT.keySet()))
            + ", each pinning tps to its own value");
    if (mode.name().equals(LadderMatch.GAME_MODE)) {
      return LADDER_HEADER;
    }
    bestOf = mode.bool(BEST_OF_GAME);
    if (bestOf) {
      return bestOfMode(mode, battle);
    }
    Map<String, String> header = PLAYED_AS_LADDER.get(mode.name());
    if (header != null) {
      sameAsLadder(mode, OUTSIDE_THE_MATCH, battle);
      return header;
    }
    EventMode eventMode = PLAYED_UNDER_AN_EVENT.get(mode.name());
    if (eventMode == null) {
      context.refuse("the game mode " + mode.name(), "battle.gamemode=" + battle.get("gamemode"));
      // A survey reads on with the Ladder header.
      return LADDER_HEADER;
    }
    if (!format.ladderEvents() || !battle.has(ReplayFormat.EVENT_FIELD)) {
      context.refuse(
          "the game mode " + mode.name() + " without an event, whose header is not established",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    Set<String> outside = new TreeSet<>(OUTSIDE_THE_MATCH);
    outside.addAll(eventMode.outsideTheMatch());
    sameAsLadder(mode, outside, battle);
    String adjustment = mode.string(CARD_LEVEL_ADJUSTMENT);
    if (!FRIENDLY.equals(adjustment)) {
      context.refuse(
          "the game mode "
              + mode.name()
              + " under the card level adjustment "
              + adjustment
              + ", whose levels under an event are not established",
          "battle.gamemode=" + battle.get("gamemode"));
    } else {
      friendlyLevel = friendlyLevel();
    }
    return LADDER_HEADER;
  }

  /**
   * Refuses a game mode whose row differs from the Ladder row in a column not among {@code
   * outside}, naming each such column.
   */
  private void sameAsLadder(GameRow mode, Set<String> outside, JsonNode battle) {
    GameRow ladder = tables.table(GAME_MODES).row(LadderMatch.GAME_MODE);
    Set<String> columns = new TreeSet<>(ladder.columns().keySet());
    columns.addAll(mode.columns().keySet());
    columns.removeAll(outside);
    for (String column : columns) {
      if (!Objects.equals(ladder.value(column), mode.value(column))) {
        context.refuse(
            "the game mode "
                + mode.name()
                + ", whose "
                + column
                + " differs from the "
                + LadderMatch.GAME_MODE
                + " row's",
            "battle.gamemode=" + battle.get("gamemode"));
      }
    }
  }

  /**
   * A best-of Duel's game mode ({@link BestOfMatch}): a row with {@value
   * ReplayScenario#BEST_OF_GAME} whose deck selection is {@value ReplayScenario#QUAD_DECK_PICK} or
   * a clan war's {@value ReplayScenario#WAR_DECK_PICK}, which plays as it, and whose every other
   * column is the Ladder row's but those of {@link #OUTSIDE_THE_MATCH} and {@link
   * #BEST_OF_OUTSIDE_THE_MATCH}, under the Ladder row's card level adjustment or {@value
   * ReplayScenario#FRIENDLY}, which sets {@link #friendlyLevel}. A best-of row of another deck
   * selection is refused, and so is a column the Duel does not model.
   *
   * <p>A {@value ReplayScenario#QUAD_DECK_PICK} Duel's header is read as a Ladder battle's, which
   * is what its recorded battles were given; a clan war Duel's as {@link #CLAN_WAR_HEADER}, with
   * the clan war fields carried ({@link #clanWarFields}) and the decks each player's data lists
   * ({@link ReplayScenario#pickableDecks}). An event block is refused.
   *
   * @return the header fields pinned for the mode, by field
   */
  private Map<String, String> bestOfMode(GameRow mode, JsonNode battle) {
    String input = "battle.gamemode=" + battle.get("gamemode");
    String selection = mode.string(DECK_SELECTION);
    clanWar = WAR_DECK_PICK.equals(selection);
    if (!QUAD_DECK_PICK.equals(selection) && !clanWar) {
      context.refuse(
          "the best-of game mode "
              + mode.name()
              + ", whose deck selection "
              + selection
              + " is not modelled: only "
              + QUAD_DECK_PICK
              + " and "
              + WAR_DECK_PICK,
          input);
    }
    Set<String> outside = new TreeSet<>(OUTSIDE_THE_MATCH);
    outside.addAll(BEST_OF_OUTSIDE_THE_MATCH);
    sameAsLadder(mode, outside, battle);
    String adjustment = mode.string(CARD_LEVEL_ADJUSTMENT);
    if (!BEST_OF_LEVEL_ADJUSTMENTS.contains(adjustment)) {
      context.refuse(
          "the best-of game mode "
              + mode.name()
              + " under the card level adjustment "
              + adjustment
              + ", whose levels in a Duel are not established",
          input);
    } else if (FRIENDLY.equals(adjustment)) {
      friendlyLevel = friendlyLevel();
    }
    if (format.ladderEvents() && battle.has(ReplayFormat.EVENT_FIELD)) {
      context.refuse("the best-of game mode " + mode.name() + " under an event", input);
    }
    mapping.put(
        "battle.gamemode",
        "consumed: a best-of Duel's row, "
            + BEST_OF_GAME
            + " with the deck selection "
            + QUAD_DECK_PICK
            + " or "
            + WAR_DECK_PICK
            + ", which plays as it, the Ladder row's in every battle column, under the Ladder card"
            + " level adjustment or "
            + FRIENDLY
            + "; the header read as a Ladder battle's, or a clan war Duel's as gmt "
            + BestOfMatch.CLAN_WAR_GAME_MODE_TYPE
            + ", lvlcap 0 and trail -1");
    return clanWar ? CLAN_WAR_HEADER : LADDER_HEADER;
  }

  /**
   * The header fields only a clan war Duel holds ({@link #CLAN_WAR_FIELDS}): in a clan war Duel
   * each is carried, present or not; on any other game mode each is refused, no recorded battle
   * holding it there.
   */
  private void clanWarFields(JsonNode battle) {
    for (String name : CLAN_WAR_FIELDS) {
      JsonNode value = battle.get(name);
      if (value == null) {
        continue;
      }
      String where = "battle." + name + "=" + value;
      if (!clanWar) {
        context.refuse(
            "the clan war field "
                + name
                + " on a game mode other than a clan war Duel, which no recorded battle holds",
            where);
      } else if (name.equals("cw")
          ? !value.isObject() || !value.path("prep").isBoolean() || value.size() != 1
          : !value.isInt()) {
        context.refuse(
            "the clan war field " + name + " in a shape no recorded clan war Duel holds", where);
      } else if (name.equals("wmap") && !CLAN_WAR_MAP_IDS.contains(value.asInt())) {
        context.refuse(
            "a clan war Duel's map id other than " + new TreeSet<>(CLAN_WAR_MAP_IDS), where);
      } else if (!name.equals("cw")
          && !name.equals("wmap")
          && (value.asInt() / IDS_PER_TABLE != CLAN_WAR_LEAGUE_TABLE
              || value.asInt() % IDS_PER_TABLE >= CLAN_WAR_LEAGUES)) {
        context.refuse(
            "a clan war Duel's "
                + name
                + " other than one of the first "
                + CLAN_WAR_LEAGUES
                + " rows of table "
                + CLAN_WAR_LEAGUE_TABLE,
            where);
      }
    }
    if (clanWar) {
      mapping.put(
          "battle.cw",
          "carried (clan war Duel only): a block with its prep switch, true or false, or no block;"
              + " no battle input");
      mapping.put(
          "battle.wmap",
          "carried (clan war Duel only): one of the ids "
              + new TreeSet<>(CLAN_WAR_MAP_IDS)
              + ", or none; no battle input");
      for (String name : List.of("cwl", "cwl2")) {
        mapping.put(
            "battle." + name,
            "carried (clan war Duel only): a data id of one of the first "
                + CLAN_WAR_LEAGUES
                + " rows of table "
                + CLAN_WAR_LEAGUE_TABLE
                + ", or none; no battle input");
      }
    }
  }

  /**
   * The level a {@value ReplayScenario#FRIENDLY} battle's kings and towers stand at: the
   * SummonerLevel of the exp level the global {@value ReplayScenario#TOURNAMENT_MAX_EXP_LEVEL}
   * names, the game's exp level of that number, its row at index the number less 1.
   */
  private int friendlyLevel() {
    int expLevel = records.globalNumber(TOURNAMENT_MAX_EXP_LEVEL);
    for (GameRow row : tables.table(EXP_LEVELS).rows()) {
      if (row.index() == expLevel - 1) {
        return row.intValue("SummonerLevel");
      }
    }
    throw new UnsupportedScenarioException(
        "the exp level " + expLevel + " the global " + TOURNAMENT_MAX_EXP_LEVEL + " names",
        "tables." + EXP_LEVELS);
  }

  /**
   * The format's carried battle header fields, the fields a format that reads Ladder battles under
   * an event adds: the event block and the card level minimum, and the clan war fields, which only
   * a clan war Duel may hold ({@link #clanWarFields}).
   */
  private List<String> battleFieldsBeyondThePins() {
    List<String> fields = new ArrayList<>(format.battleCarried().keySet());
    fields.addAll(CLAN_WAR_FIELDS);
    if (format.ladderEvents()) {
      fields.add(ReplayFormat.EVENT_FIELD);
      fields.add(ReplayFormat.CARD_LEVEL_MIN_FIELD);
    }
    return fields;
  }

  /**
   * The header of a Ladder battle played under an event: the Ladder header with game mode type
   * {@value ReplayFormat#EVENT_GAME_MODE_TYPE} and the event's id as {@code te}.
   *
   * <p>With the Ladder row's card level adjustment and a level cap of 0, every rule the battle
   * reads the game mode type by gives game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}
   * what it gives type 1: the towers' levels (the type sets them by the level cap, and a cap of 0
   * leaves them), and the mode's switches, with one player a side and the header's tps at 1. The
   * event itself is read only for a draft's cards; a mode whose players bring their own decks
   * ({@value ReplayScenario#COLLECTION}) or a deck built for the event ({@value
   * ReplayScenario#EVENT_DECK}) runs no draft.
   *
   * <p>A mode of {@link #PLAYED_UNDER_AN_EVENT} is read the same way, with its own tps; under its
   * {@value ReplayScenario#FRIENDLY} card level adjustment the game type sets no tower level
   * either, the cap being 0. Any other mode under an event is unsupported.
   *
   * @return the header fields pinned for the battle, by field
   */
  private Map<String, String> eventHeader(JsonNode battle, JsonNode event) {
    GameRow mode = replayRows.row(required(battle, "gamemode").asInt(), "battle.gamemode");
    EventMode eventMode = PLAYED_UNDER_AN_EVENT.get(mode.name());
    if (!mode.name().equals(LadderMatch.GAME_MODE) && eventMode == null) {
      context.refuse(
          "the game mode " + mode.name() + " under an event, whose header there is not established",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    String deckSelection = mode.string(DECK_SELECTION);
    if (!COLLECTION.equals(deckSelection) && !EVENT_DECK.equals(deckSelection)) {
      context.refuse(
          "an event on a game mode whose deck selection is "
              + deckSelection
              + ", whose draft reads the event",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    JsonNode id = event.get("id");
    if (!event.isObject() || id == null || !id.isInt()) {
      context.refuse("an event with no id", "battle." + ReplayFormat.EVENT_FIELD + "=" + event);
    }
    mapping.put("battle." + ReplayFormat.EVENT_FIELD, EVENT_CARRIED);
    Map<String, String> header = new LinkedHashMap<>(LADDER_HEADER);
    header.put("gmt", ReplayFormat.EVENT_GAME_MODE_TYPE);
    header.put("te", id == null ? "an event id" : id.toString());
    if (eventMode != null) {
      header.put("tps", eventMode.tps());
    }
    return header;
  }

  /**
   * The card level minimum ({@value ReplayFormat#CARD_LEVEL_MIN_FIELD}), 0 for none. As the battle
   * is set up the game raises each deck card's level index to the minimum less its rarity's
   * RelativeLevel and 1, that is its level to the minimum, and each side's tower selection's level
   * index the same way against the support rarity's RelativeLevel, that is its princess towers'
   * level to the minimum; it never lowers one, and under the Ladder row it does not raise the king.
   * The plan keeps the levels as given with the minimum ({@link ScenarioPlan#raisedDeckLevels},
   * {@link ScenarioPlan#raisedTowers}); each play runs at the level its item carries ({@link
   * ReplayScenario#play}).
   *
   * <p>A minimum that is not a level, or one above the top level of a rarity of the deck cards or
   * the tower selections (its LevelCount plus its RelativeLevel), which would raise a level index
   * past that rarity's levels, is unsupported.
   *
   * @return the minimum, counted from 1 across all rarities; 0 for none or when refused
   */
  int cardLevelMinimum(JsonNode battle) {
    JsonNode minimum = required(battle, ReplayFormat.CARD_LEVEL_MIN_FIELD);
    String input = ReplayFormat.CARD_LEVEL_MIN_FIELD + "=" + minimum;
    mapping.put(ReplayFormat.CARD_LEVEL_MIN_FIELD, CARD_LEVEL_MIN_READ);
    if (!minimum.isInt() || minimum.asInt() < 0) {
      context.refuse("a card level minimum that is not a level", input);
      return 0;
    }
    for (String table : List.of(RARITIES, SUPPORT_RARITIES)) {
      for (GameRow rarity : tables.table(table).rows()) {
        int top = rarity.intValue("LevelCount") + rarity.intValue("RelativeLevel");
        if (minimum.asInt() > top) {
          context.refuse(
              "a card level minimum above level "
                  + top
                  + ", the top level of the rarity "
                  + rarity.name()
                  + " of "
                  + table
                  + ", which would raise a level index past its levels",
              input);
          return 0;
        }
      }
    }
    return minimum.asInt();
  }

  /** The location: only one on the standard map is built. */
  private void location(JsonNode battle) {
    GameRow location = replayRows.row(required(battle, "location").asInt(), "battle.location");
    String tileMap = location.string("TileDataFileName");
    if (!STANDARD_TILE_MAP.equals(tileMap)) {
      context.refuse(
          "the map " + tileMap + " of location " + location.name(),
          "battle.location=" + battle.get("location"));
    }
    mapping.put(
        "battle.location",
        "consumed: the location row, whose map must be "
            + STANDARD_TILE_MAP
            + ", the bundled standard arena");
  }
}
