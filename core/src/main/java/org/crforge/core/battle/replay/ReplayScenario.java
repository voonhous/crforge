/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.match.MirrorItem;
import org.crforge.core.battle.match.SpellVariant;
import org.crforge.core.battle.match.VariantItem;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * Translates a replay scenario into the production simulator's inputs.
 *
 * <p>Every field of the scenario is one of three things, and {@link #mapping()} lists which:
 *
 * <ul>
 *   <li><b>consumed</b>: translated into a production input, by the rule the entry states;
 *   <li><b>pinned</b>: the production simulator has no input for it, so only the one value the
 *       mapping was established on is accepted, and any other value is reported unsupported rather
 *       than ignored;
 *   <li><b>carried</b>: presentation or identity only, kept in the run's artifacts.
 * </ul>
 *
 * <p>A data id is its table's id times a million plus the row's index in the table: 26000000 is row
 * 0 of table 26. A level in the scenario is the card's own level index, counted from 0 on its
 * rarity's first level; the simulator counts levels from 1 across all rarities, so a level is the
 * index plus the rarity's RelativeLevel plus 1.
 *
 * <p>A play's packed item ({@code pd}) is the word the player's client builds for it: the evolution
 * field in bits 0..3 (1 evolved, 2 the hero form), the option plus 1 in bits 4..6, the count plus 1
 * in bits 7..9 for a card in the deck's evolution slot, the level in bits 10..16, a cosmetic value
 * in bits 17..18, the deck card's slot flags in bits 19..21, the deck index plus 1 in bits 22..27
 * and the cost from bit 28. The parts the deck alone decides are checked as the scenario is read;
 * the evolution field, the count and the cost of a play whose item depends on the battle are
 * checked as the play runs, against the item the simulator builds ({@link #checkItem}). A Mirror's
 * item also names the card it repeats ({@code fs}); that card, the level field and the cost depend
 * on the battle, and are checked against the Mirror item the simulator builds ({@link
 * #checkMirrorItem}). A variant card's item names the option it is played as in the option field
 * and carries that option's cost; the player's client picks the option from an elixir reading the
 * replay does not time, and the play runs as the option the item names, as the game's battle plays
 * it, its item checked against the variant item the simulator builds ({@link #checkVariantItem}).
 *
 * <p>The command type numbers are the data version's ({@link CommandTypes}): a scenario read
 * against tables of a version whose command types are not established has every command refused.
 * The fields a later version's replays write beyond 14.593.1's, and the values a version pins, are
 * the data version's too ({@link ReplayFormat}): a replay of a version whose fields are not decided
 * is read by 14.593.1's. In 16.402.18's replays each side's king level is its player data's {@code
 * kt}, and the players' profiles, the cards' cosmetics and the replay's events are carried.
 *
 * <p>A replay may carry a capture block ({@link ReplayCapture}), written by the tool that saved it:
 * the client version, data version and content sha it was recorded on. It is no battle input, in
 * every version's format; a replay whose block names data other than the tables' is refused, naming
 * both.
 *
 * <p>The caller names the kind of scenario ({@link ScenarioShape}). A replay is read as above. A
 * generated case is read by the fields of the version's generated cases ({@link
 * ReplayFormat#generated}), which for a data version of client 16.402.17 are 14.593.1's, with the
 * version's command types; a version whose generated cases' fields are not established has the
 * whole case refused.
 *
 * <p>{@link #translate} stops at the first input it cannot map. {@link #survey} reads the same
 * scenario the same way and lists every refusal it meets instead: each field and pinned value it
 * refuses, and each command it cannot read, going on to the next. A refusal that leaves nothing to
 * read on with, such as a row the tables do not hold, ends the survey and is listed last.
 */
public final class ReplayScenario {

  /** Ids per table. */
  static final int IDS_PER_TABLE = 1_000_000;

  /** The table of the tower selections, the support cards. */
  private static final int SUPPORT_CARD_TABLE = 159;

  /** The table of the support cards' rarities, which set a tower selection's levels. */
  static final String SUPPORT_RARITIES = "support_rarities";

  /** The table of the deck cards' rarities, which set a deck card's levels. */
  static final String RARITIES = "rarities";

  /**
   * The tower selections the simulator builds, by support card: the princess towers, the cannoneer
   * towers, the Dagger Duchess's towers and the Royal Chef's towers, each placed from the card's
   * spawn group. A Ladder environment's side setup names one of these too.
   */
  public static final Set<String> BUILT_TOWER_SELECTIONS =
      Set.of("King_PrincessTowers", "King_CannonTowers", "King_KnifeTowers", "King_ChefTowers");

  /** What the simulator does not model of each other tower selection, by support card. */
  private static final Map<String, String> UNBUILT_TOWER_SELECTIONS =
      Map.of(
          "GoblinQueen_SpawnAbility",
          "the Goblin Queen's towers, a selection the game data marks not in use");

  /**
   * The only avatar exp level the adapter accepts. The exp level table is one of the game tables
   * only from client 16.635.1 on, whose replays give each king's level in the player data, so
   * another exp level has no production input.
   */
  private static final int EXP_LEVEL = 1;

  /**
   * The level a side's king row is created at, counted from 1, in a replay read by 14.593.1's
   * fields, which give no king level: the summoner level of the avatar's exp level, which for
   * {@link #EXP_LEVEL} is the first. It does not depend on the side's tower selection or its level
   * index.
   */
  static final int KING_LEVEL = 1;

  /**
   * The level a side's king row is created at in a generated case, which leaves the players' king
   * levels out: the game reads the missing king level as 0 and creates the king one step below its
   * rarity's first level, on client 16.402.17 as on 16.635.1, whatever the avatar's exp level, the
   * tower selection or its level index. The king's hit points and hits there are the first level's
   * (the king's scaling adds nothing below one step), so only a change of the king's level shows
   * it: a level-up brings such a king to its first level, its hit points unchanged.
   */
  static final int GENERATED_KING_LEVEL = 0;

  /** The table of the game modes. */
  static final String GAME_MODES = "game_modes";

  /**
   * The battle header values a Ladder replay is established on: the game mode type ({@code gmt}),
   * the level cap ({@code lvlcap}) and {@code trail}.
   */
  static final Map<String, String> LADDER_HEADER =
      Map.of("gmt", "1", "lvlcap", "0", "trail", "170000000");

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

  /** The client 17 replay's root field summarizing each player's input (inputSummary). */
  private static final String INPUT_SUMMARY = "input_summary";

  /**
   * The card level adjustment of a friendly battle and a challenge. Under it the game sets the
   * levels itself and reads none of the replay's: each side's king and towers stand at {@link
   * #friendlyLevel}, and each deck card at its rarity's {@value #TOURNAMENT_LEVEL_INDEX}.
   */
  static final String FRIENDLY = "Friendly";

  /**
   * The global naming the exp level whose summoner level a {@link #FRIENDLY} battle's towers take.
   */
  static final String TOURNAMENT_MAX_EXP_LEVEL = "TOURNAMENT_MAX_EXP_LEVEL";

  /** The table of the exp levels, one row per level from the first, in order. */
  static final String EXP_LEVELS = "exp_levels";

  /** The rarity column of the level index a deck card stands at under {@link #FRIENDLY}. */
  static final String TOURNAMENT_LEVEL_INDEX = "TournamentLevelIndex";

  /** The deck selection of a mode whose players bring a deck built for the event. */
  static final String EVENT_DECK = "EventDeck";

  /**
   * How a deck card's level is read under {@link #FRIENDLY}: the game puts every deck card at its
   * rarity's level index for tournaments, whatever level the replay writes.
   */
  static final String DECK_LEVEL_UNDER_FRIENDLY =
      "carried: under the "
          + FRIENDLY
          + " card level adjustment the game puts every deck card at its rarity's "
          + TOURNAMENT_LEVEL_INDEX
          + ", plus its RelativeLevel, plus 1, and reads none of the replay's levels";

  /**
   * How a side's king level and tower level index are read under {@link #FRIENDLY}: the game sets
   * the king and the towers to the summoner level of the exp level {@value
   * #TOURNAMENT_MAX_EXP_LEVEL} names.
   */
  static final String TOWER_LEVEL_UNDER_FRIENDLY =
      "carried: under the "
          + FRIENDLY
          + " card level adjustment the game puts the king and the towers at the SummonerLevel of"
          + " the exp level the global "
          + TOURNAMENT_MAX_EXP_LEVEL
          + " names, and reads none of the replay's levels";

  /** The game mode column that names how the players' decks are chosen. */
  static final String DECK_SELECTION = "DeckSelection";

  /**
   * The deck selection of a mode whose players bring their own decks: the only one whose battle
   * reads nothing of the event it is played under.
   */
  static final String COLLECTION = "Collection";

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
   * differs from the Ladder row in the card level adjustment, {@value #FRIENDLY}, and in columns
   * the battle reads nothing of: the deck selection, {@value #EVENT_DECK}, which every battle rule
   * that reads the deck selection answers as it answers {@value #COLLECTION} (they tell apart only
   * a draft, a pick and predefined decks); the icon, the text id and whether trophies are shown,
   * which are presentation; and whether it is a challenge mode, which is matchmaking. The game
   * reads tps only to ask whether it is 0, so 2 plays as Ladder's 1.
   *
   * <p>Showdown_Friendly, the classic 1v1 battle of an event: its battles are written under an
   * event with game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}, level cap 0 and tps 0.
   * Its row differs from the Ladder row in the card level adjustment, {@value #FRIENDLY}, and in
   * columns the battle reads nothing of: the icon, the three text ids and whether trophies are
   * shown, which are presentation; and whether it is a challenge mode, which is matchmaking. Its
   * deck selection is the Ladder row's. A tps of 0 is the one value the game tells apart: with it
   * the players' scores stay as they are when the battle ends, where any other value changes them
   * by the result. No rule of the battle reads a score, so the recorded battles play the same step
   * for step at tps 0, 1 and 2.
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

  /** The game mode column that makes a mode a best-of game: one battle of up to three rounds. */
  static final String BEST_OF_GAME = "BestOfGame";

  /**
   * The deck selection of a best-of Duel whose players each bring four decks and pick one before
   * each round.
   */
  static final String QUAD_DECK_PICK = "QuadDeckPick";

  /**
   * The deck selection of a clan war's best-of Duel, CW_Duel_1v1's, whose battle plays the pick as
   * {@value #QUAD_DECK_PICK}'s, as the recorded clan war Duels hold.
   */
  static final String WAR_DECK_PICK = "WarDeckPick";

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
   * The ids a clan war Duel's {@code wmap} is read with, the two its recorded battles hold. Any
   * other is refused: the game does not play every map id to the series' end.
   */
  static final Set<Integer> CLAN_WAR_MAP_IDS = Set.of(111000005, 111000018);

  /** The table whose rows a clan war Duel's {@code cwl} and {@code cwl2} name. */
  static final int CLAN_WAR_LEAGUE_TABLE = 93;

  /**
   * How many rows of {@link #CLAN_WAR_LEAGUE_TABLE} a clan war Duel's {@code cwl} and {@code cwl2}
   * are read from, from index 0: the recorded battles hold the first and the last.
   */
  private static final int CLAN_WAR_LEAGUES = 12;

  /**
   * The player data field that lists, in a clan war Duel, the decks the player may pick, by index
   * among its four.
   */
  static final String PICKABLE_DECKS_FIELD = "di";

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

  /** The tower selection a best-of Duel is read with, the only one recorded in a Duel. */
  private static final String BEST_OF_TOWER_SELECTION = "King_PrincessTowers";

  /**
   * How a Ladder battle's event block is read: the game reads an event's category and settings only
   * to choose the cards of a draft, which a mode whose decks are the players' own does not run.
   */
  static final String EVENT_CARRIED =
      "carried: the event the Ladder battle is played under, its id equal to te; the game reads an"
          + " event only for a draft's cards, which a mode of the "
          + COLLECTION
          + " or "
          + EVENT_DECK
          + " deck selection does not run";

  /**
   * How a Ladder battle's trail is read under an event: the trail row of the players' event road,
   * which no battle rule of game mode type 1 or {@value ReplayFormat#EVENT_GAME_MODE_TYPE} reads.
   */
  static final String TRAIL_UNDER_EVENT =
      "carried: under an event, the trail the battle counts for, presentation and progress; no"
          + " battle rule of game mode type 1 or "
          + ReplayFormat.EVENT_GAME_MODE_TYPE
          + " reads it";

  /**
   * How the card level minimum is read: the game raises each deck card's level and each side's
   * tower selection's level (the princess towers', not the king's) to it as the battle is set up,
   * and runs each play at the level its item carries.
   */
  static final String CARD_LEVEL_MIN_READ =
      "consumed: the card level minimum, 0 for none, at most the top level of every rarity of"
          + " rarities and support_rarities; each deck card and each side's tower selection below"
          + " it is raised to it (ScenarioPlan.raisedDeckLevels, raisedTowers: the princess towers"
          + " at the minimum), never lowered, and the king (its player data's level) is not"
          + " raised; a play runs at its item's level, its deck card's as given or as raised; a"
          + " Mirror's or a variant card's play of a raised card is unsupported";

  /** The map file of the standard arena, which {@link Standard1v1Battle} is built on. */
  static final String STANDARD_TILE_MAP = "tilemaps/tilemap.csv";

  /**
   * How the battle header's {@code arena} is read: the players' trophy arena, whose row holds
   * trophy, chest, matchmaking and presentation columns only and is not among the tables the battle
   * reads. The battle's map is the location's.
   */
  static final String ARENA_CARRIED =
      "carried: the players' trophy arena, presentation; the map is the location's";

  /**
   * How each avatar's {@code arena} is read: the player's arena, a row of the arenas table, which
   * the plan keeps and a written replay gives back as read. The battle does not read it.
   */
  static final String AVATAR_ARENA_CARRIED =
      "carried: the player's arena, a row of the arenas table (its table id times a million plus"
          + " its index), kept in the plan and written back as read; any other id is unsupported;"
          + " no battle input";

  /** The evolution field of a play's packed item: bits 0..3. */
  private static final int ITEM_FIELD_MASK = 0xf;

  /** The option field of a play's packed item, the option plus 1: three bits from bit 4. */
  static final int ITEM_OPTION_SHIFT = 4;

  private static final int ITEM_OPTION_MASK = 0x7;

  /**
   * The count field of a play's packed item, an evolution slot's count plus 1: three bits from bit
   * 7.
   */
  static final int ITEM_COUNT_SHIFT = 7;

  private static final int ITEM_COUNT_MASK = 0x7;

  /** The level field of a play's packed item: seven bits from bit 10. */
  static final int ITEM_LEVEL_SHIFT = 10;

  private static final int ITEM_LEVEL_MASK = 0x7f;

  /** The cosmetic field of a play's packed item: two bits from bit 17. */
  private static final int ITEM_COSMETIC_SHIFT = 17;

  private static final int ITEM_COSMETIC_MASK = 0x3;

  /** The slot flags field of a play's packed item, the deck card's: three bits from bit 19. */
  static final int ITEM_FLAGS_SHIFT = 19;

  private static final int ITEM_FLAGS_MASK = 0x7;

  /** The slot flags the simulator models: the evolution slot and the hero slot. */
  private static final int MODELLED_SLOT_FLAGS = MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT;

  /** The deck index field of a play's packed item, the index plus 1: six bits from bit 22. */
  static final int ITEM_INDEX_SHIFT = 22;

  private static final int ITEM_INDEX_MASK = 0x3f;

  /** The cost field of a play's packed item: the bits from bit 28. */
  static final int ITEM_COST_SHIFT = 28;

  /** The card row column that marks the Mirror, whose play repeats its side's last card. */
  private static final String MIRROR_COLUMN = "Mirror";

  /**
   * The card row column that names a card's custom class: a variant card's, played as one of its
   * options, is the only one a match models.
   */
  private static final String CUSTOM_CLASS_COLUMN = "CustomClassType";

  /** A player's data with no emotes listed. */
  static final String NO_EMOTES = "{\"em\":{\"oe\":[],\"de\":[]}}";

  /** How many choices the game builds such data with. */
  static final int NO_EMOTES_CHOICES = 1;

  private final GameTables tables;

  /** The battle's reading of the tables, which a variant card's options are read through. */
  private final BattleRecords records;

  private final Map<String, String> mapping = new LinkedHashMap<>();

  /** The command types of the tables' data version, or null when they are not established. */
  private final CommandTypes commandTypes;

  /**
   * The fields of the tables' data version's replays that differ from version to version ({@link
   * ReplayFormat#orShared}), or of its generated cases ({@link ReplayFormat#generated}); null for a
   * generated case of a version whose generated cases' fields are not established.
   */
  private final ReplayFormat format;

  /** The kind of scenario read: a replay or a generated case. */
  private final ScenarioShape shape;

  /**
   * Each side's king level, counted from 1, from its player data, in a format that gives it there;
   * else empty.
   */
  private final List<Integer> kingLevels = new ArrayList<>();

  /**
   * The level the scenario's kings and towers stand at under the {@value #FRIENDLY} card level
   * adjustment ({@link #friendlyLevel()}), or 0 under any other.
   */
  private int friendlyLevel;

  /**
   * Each side's evolutions excluded from the battle, by row name in the order its player's data
   * lists them, in a format that reads them ({@link ReplayFormat#excludedEvolutions}); else empty.
   */
  private final List<List<String>> excludedEvolutions = new ArrayList<>();

  /** Whether the scenario's game mode is a best-of Duel ({@link #bestOfMode}). */
  private boolean bestOf;

  /**
   * Whether the scenario's game mode is a clan war Duel, a best-of Duel of {@value #WAR_DECK_PICK}.
   */
  private boolean clanWar;

  /**
   * In a best-of Duel, each side's decks it may pick, by index, as its player's data lists them
   * ({@link #pickableDecks}); else empty.
   */
  private final List<List<Integer>> pickableDecks = new ArrayList<>();

  /** The refusals a survey has met, or null outside a survey, when a refusal is thrown. */
  private List<Refusal> refusals;

  /**
   * One input a survey refused.
   *
   * @param feature the production feature the input needs, or why it cannot be read
   * @param input the scenario field and value
   */
  public record Refusal(String feature, String input) {}

  /**
   * A translator with the command types of the tables' data version ({@link CommandTypes#of}).
   *
   * @param tables the game tables the ids are resolved against
   */
  public ReplayScenario(GameTables tables) {
    this(tables, ScenarioShape.REPLAY);
  }

  /**
   * A translator of a kind of scenario, with the command types of the tables' data version ({@link
   * CommandTypes#of}).
   *
   * @param tables the game tables the ids are resolved against
   * @param shape the kind of scenario read, as the caller names it
   */
  public ReplayScenario(GameTables tables, ScenarioShape shape) {
    this(tables, CommandTypes.of(tables.version()).orElse(null), shape);
  }

  /**
   * A translator of replays.
   *
   * @param tables the game tables the ids are resolved against
   * @param commandTypes the command types the commands are read by, or null for none established
   */
  public ReplayScenario(GameTables tables, CommandTypes commandTypes) {
    this(tables, commandTypes, ScenarioShape.REPLAY);
  }

  /**
   * @param tables the game tables the ids are resolved against
   * @param commandTypes the command types the commands are read by, or null for none established
   * @param shape the kind of scenario read: a replay is read by the fields of the tables' data
   *     version's replays, a generated case by those of its generated cases
   */
  public ReplayScenario(GameTables tables, CommandTypes commandTypes, ScenarioShape shape) {
    this.tables = tables;
    this.records = new BattleRecords(tables);
    this.commandTypes = commandTypes;
    this.shape = shape;
    this.format =
        shape == ScenarioShape.GENERATED
            ? ReplayFormat.generated(tables.version()).orElse(null)
            : ReplayFormat.orShared(tables.version());
  }

  /** What became of each scenario field, in the order they were read. */
  public Map<String, String> mapping() {
    return mapping;
  }

  /**
   * Translates a scenario.
   *
   * @param scenario the scenario document
   * @return the production inputs
   * @throws UnsupportedScenarioException for an input the production simulator has no mapping for
   */
  public ScenarioPlan translate(JsonNode scenario) {
    if (format == null) {
      // Nothing to read the scenario by: this ends a survey too.
      throw new UnsupportedScenarioException(
          "a generated case of data version "
              + tables.version()
              + ", whose generated cases' fields no recorded battle has established",
          "the scenario shape " + shape.id());
    }
    capture(scenario);
    int seed = required(scenario, "rndSeed").asInt();
    mapping.put("rndSeed", "consumed: BattleWorld.seed, the battle stream's seed");
    mapping.put("time", "carried: the replay's wall clock, no battle input");
    if (scenario.has("endTick")) {
      mapping.put(
          "endTick", "carried: the replay's last tick, where a viewer stops; no battle input");
    }
    if (format.events()) {
      events(scenario);
    } else {
      pin(scenario, "evt", "[]");
    }
    format.rootPins().forEach((field, value) -> pin(scenario, field, value));
    onlyFields(
        scenario,
        "$",
        with(
            format.rootPins().keySet(),
            with(
                format.inputSummary() ? List.of(INPUT_SUMMARY) : List.of(),
                "rndSeed",
                "time",
                "endTick",
                "battle",
                "cmd",
                "evt",
                ReplayCapture.FIELD)));
    JsonNode battle = required(scenario, "battle");
    onlyFields(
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
      pin(battle, field, modeHeader.getOrDefault(field, "1"));
    }
    for (String field : List.of("t1s", "t2s", "lvlcap", "stp")) {
      pin(battle, field, modeHeader.getOrDefault(field, "0"));
    }
    pin(battle, "hm", "false");
    if (event == null) {
      pin(battle, "trail", modeHeader.get("trail"));
      pin(battle, "te", "-1");
    } else {
      required(battle, "trail");
      mapping.put("trail", TRAIL_UNDER_EVENT);
      pin(battle, "te", modeHeader.get("te"));
    }
    required(battle, "arena");
    mapping.put("battle.arena", ARENA_CARRIED);
    format.battlePins().forEach((field, value) -> pin(battle, field, value));
    format
        .battleCarried()
        .forEach((field, what) -> mapping.put("battle." + field, "carried: " + what));
    pickableDecks.clear();
    List<Integer> playerDataChoices = playerData(battle);
    if (bestOf && pickableDecks.isEmpty()) {
      // A format whose player data holds no list: every deck may be picked.
      pickableDecks.addAll(List.of(BestOfMatch.ALL_DECKS, BestOfMatch.ALL_DECKS));
    }

    List<List<String>> decks = new ArrayList<>();
    List<int[]> deckLevels = new ArrayList<>();
    List<int[]> slotFlags = new ArrayList<>();
    List<int[]> accounts = new ArrayList<>();
    List<String> arenas = new ArrayList<>();
    List<Standard1v1Battle.Towers> towers = new ArrayList<>();
    List<List<String>> pickDecks = new ArrayList<>();
    for (int side = 0; side < 2; side++) {
      JsonNode deck = required(battle, "deck" + side);
      if (bestOf) {
        pickDecks.add(bestOfDeck(deck, side));
      }
      List<String> names = new ArrayList<>();
      List<Integer> levels = new ArrayList<>();
      List<Integer> slots = new ArrayList<>();
      for (JsonNode entry : required(deck, "sp")) {
        GameRow card = cardRow(required(entry, "d").asInt(), "battle.deck" + side + ".sp");
        names.add(card.name());
        levels.add(
            level(friendlyLevel > 0 ? tournamentLevelIndex(card) : deckLevelIndex(entry), card));
        slots.add(slotFlags(entry, "battle.deck" + side + ".sp[" + slots.size() + "]"));
        onlyFields(entry, "battle.deck" + side + ".sp", with(format.cardCarried(), "d", "l", "el"));
      }
      // A best-of Duel's commands are read against all four decks: a play's card is in the deck of
      // the round it is played in.
      decks.add(List.copyOf(names));
      deckLevels.add(levels.stream().mapToInt(Integer::intValue).toArray());
      slotFlags.add(slots.stream().mapToInt(Integer::intValue).toArray());
      towers.add(towers(deck, side));
      onlyFields(deck, "battle.deck" + side, with(format.deckCarried(), "sp", "sc"));
      accounts.add(avatar(required(battle, "avatar" + side), side, arenas));
    }
    int minimum = 0;
    if (friendlyLevel > 0) {
      // Under the Friendly adjustment the game sets every card's level, so only no minimum is
      // established.
      pin(battle, ReplayFormat.CARD_LEVEL_MIN_FIELD, "0");
    } else if (format.ladderEvents()) {
      minimum = cardLevelMinimum(battle);
    }
    if (minimum >= 1) {
      // No recording holds how the game raises a negative tower level index to a minimum.
      for (int side = 0; side < 2; side++) {
        int levelIndex = battle.path("deck" + side).path("sc").path(0).path("l").asInt();
        if (levelIndex < 0) {
          refuse(
              "a negative tower level index under a card level minimum",
              "battle.deck" + side + ".sc[0].l=" + levelIndex);
        }
      }
    }
    // The levels the battle's deck holds: each deck card's raised by the minimum. A play is checked
    // against them and the levels as given.
    List<int[]> raisedLevels = new ArrayList<>();
    for (int[] levels : deckLevels) {
      int[] raised = levels.clone();
      for (int i = 0; i < raised.length; i++) {
        raised[i] = minimum >= 1 ? Math.max(raised[i], minimum) : raised[i];
      }
      raisedLevels.add(raised);
    }
    mapping.put(
        "battle.deckN.sp[i].d",
        "consumed: the card row, table id times a million plus row index; the deck's order kept");
    mapping.put(
        "battle.deckN.sp[i].l",
        friendlyLevel > 0
            ? DECK_LEVEL_UNDER_FRIENDLY
            : "consumed: the card's level index, plus its rarity's RelativeLevel, plus 1; absent is"
                + " level index 0, as the game reads it"
                + (format.ladderEvents()
                    ? "; below the card level minimum the battle's deck holds it at the minimum"
                    : ""));
    mapping.put(
        "battle.deckN.sp[i].el",
        "consumed: the deck card's slot flags, bit 0 the deck's evolution slot and bit 1 its hero"
            + " slot, Standard1v1Battle.startLadderMatch's slots; absent is 0, and any other bit is"
            + " unsupported");
    for (String field : format.cardCarried()) {
      mapping.put("battle.deckN.sp[i]." + field, "carried: the card's cosmetics, no battle input");
    }
    for (String field : format.deckCarried()) {
      mapping.put("battle.deckN." + field, "carried: no battle input");
    }
    if (accounts.get(0)[0] == accounts.get(1)[0] && accounts.get(0)[1] == accounts.get(1)[1]) {
      refuse("two sides of one account, whose commands name no side", "battle.avatarN.accountID");
    }
    if (format.inputSummary()) {
      inputSummary(scenario, accounts);
    }
    List<ScenarioPlan.Play> plays = new ArrayList<>();
    List<ScenarioPlan.Ability> abilities = new ArrayList<>();
    List<ScenarioPlan.Pick> picks = new ArrayList<>();
    int index = 0;
    for (JsonNode command : required(scenario, "cmd")) {
      try {
        command(
            command,
            index,
            decks,
            deckLevels,
            raisedLevels,
            slotFlags,
            accounts,
            plays,
            abilities,
            picks);
      } catch (UnsupportedScenarioException e) {
        // A survey lists a command it cannot read and goes on to the next one.
        if (refusals == null) {
          throw e;
        }
        refusals.add(new Refusal(e.feature(), e.input()));
      } catch (IllegalArgumentException e) {
        if (refusals == null) {
          throw e;
        }
        refusals.add(new Refusal(e.getMessage(), "cmd[" + index + "]"));
      }
      index++;
    }
    int play = commandTypes == null ? -1 : commandTypes.play();
    int ability = commandTypes == null ? -1 : commandTypes.ability();
    int deckPick = commandTypes == null ? CommandTypes.NONE : commandTypes.deckPick();
    mapping.put(
        "cmd[i].ct",
        "consumed: "
            + play
            + ", a card play, or "
            + ability
            + ", an ability command"
            + (bestOf && deckPick != CommandTypes.NONE
                ? ", or in a best-of Duel " + deckPick + ", a deck pick"
                : "")
            + "; any other is unsupported. Every kind runs in the scenario's order within a tick");
    if (bestOf && deckPick != CommandTypes.NONE) {
      mapping.put(
          "cmd[i].c.didx",
          "consumed (deck pick only): the index of the deck picked among the side's four,"
              + " Standard1v1Battle.pickDeck's index, run as given: one outside the four, or one"
              + " its player's data does not list, is taken by nothing, as the game takes it");
    }
    mapping.put(
        "cmd[i].c.t",
        "consumed: the tick the command was given on, Standard1v1Battle.play's or useAbility's"
            + " given tick, which the battle builds a play's item from as the player's client"
            + " built it; one before tick 1, which a client never stamps, is unsupported");
    mapping.put(
        "cmd[i].c.t2",
        "consumed: the tick the command runs on, Standard1v1Battle.play's or useAbility's tick;"
            + " one other than "
            + Standard1v1Battle.PLAY_DELAY_TICKS
            + " ticks after the given tick, the delay the game runs every command at, is"
            + " unsupported");
    mapping.put(
        "cmd[i].c.idHi/idLo",
        "consumed: the commanding side, the side whose avatar has this account id");
    mapping.put(
        "cmd[i].c.cgid",
        "consumed (ability command only): the game object id of the unit the command names,"
            + " Standard1v1Battle.useAbility's object id; the command names no row and no play");
    mapping.put("cmd[i].c.px/py", "consumed: the requested point in game units, as given");
    mapping.put("cmd[i].c.sid", "pinned: -1");
    mapping.put("cmd[i].c.sel.os", "consumed: the card row played, which must be in the deck");
    mapping.put(
        "cmd[i].c.sel.pd",
        "checked: the packed item's level field (bits 10..16) against the deck card's level index"
            + " plus its rarity's RelativeLevel"
            + (format.ladderEvents()
                ? " or, for a card below the card level minimum, against the minimum less 1, the"
                    + " play running at the level field plus 1"
                : "")
            + ", its deck index field (bits 22..27) against the"
            + " card's deck index plus 1, its slot flags field (bits 19..21) against the deck"
            + (format.cosmeticCarried()
                ? " card's, and its option field (bits 4..6) 0, its cosmetic field (bits 17..18)"
                    + " carried, the card's cosmetic, no battle input, on every play; its"
                : " card's, and its option (bits 4..6) and cosmetic (bits 17..18) fields 0; its")
            + " evolution field (bits 0..3), count field (bits 7..9) and cost field (bits 28..31)"
            + " against the item the simulator builds as the play runs, and as the scenario is"
            + " read for a card outside the evolution slot: the evolution field 2 for a hero"
            + " slot's card, else 0, no count, and a plain play's cost the card row's ManaCost. A"
            + " Mirror's: its deck index and slot flags fields as above, its option and"
            + " cosmetic fields 0, its evolution and count fields as any card's of its slot"
            + " (in the evolution slot its count plus 1, in the hero slot the evolution field 2),"
            + " and its level field (the Mirror's plus the level offset)"
            + " and cost (the Mirror's plus the repeated card's) against the Mirror item the"
            + " simulator builds as the play runs. A variant card's: its deck index and level"
            + " fields as above, its slot flags, evolution, count and cosmetic fields 0, its"
            + " option field one of the card's options plus 1 and its cost that option's"
            + " cost; the play runs as that option, as the game's battle plays it"
            + " (Standard1v1Battle.playVariant), and its option field, deck index field and cost"
            + " against the variant item the simulator builds as the play runs");
    mapping.put(
        "cmd[i].c.sel.fs",
        "checked (a Mirror's play only, where it is required): the card row the item repeats,"
            + " against the card the simulator's Mirror repeats as the play runs, its side's last"
            + " card; the play runs as Standard1v1Battle.playMirror. On any other play it is"
            + " unsupported");
    List<int[]> pickSlotFlags = new ArrayList<>();
    if (bestOf) {
      // A best-of Duel's battle deck is each side's first deck, which its first round plays; each
      // of its four decks keeps its own slot flags.
      for (int side = 0; side < 2; side++) {
        pickSlotFlags.add(slotFlags.get(side).clone());
        decks.set(side, List.copyOf(decks.get(side).subList(0, BestOfMatch.DECK_SIZE)));
        deckLevels.set(side, Arrays.copyOf(deckLevels.get(side), BestOfMatch.DECK_SIZE));
        slotFlags.set(side, Arrays.copyOf(slotFlags.get(side), BestOfMatch.DECK_SIZE));
      }
    }
    return new ScenarioPlan(
        seed,
        towers,
        decks,
        deckLevels,
        slotFlags,
        accounts,
        arenas,
        playerDataChoices,
        plays,
        abilities,
        minimum,
        excludedEvolutions.isEmpty() ? ScenarioPlan.NONE_EXCLUDED : List.copyOf(excludedEvolutions),
        pickDecks,
        pickSlotFlags,
        picks,
        bestOf ? Integer.parseInt(modeHeader.get("gmt")) : BestOfMatch.LADDER_GAME_MODE_TYPE,
        List.copyOf(pickableDecks));
  }

  /**
   * Reads a scenario as {@link #translate} does, listing every refusal instead of stopping at the
   * first: each refused field and pinned value, and each command that cannot be read, going on to
   * the next. A refusal that leaves nothing to read on with ends the survey and is listed last.
   *
   * @param scenario the scenario document
   * @return the refusals in the order they were met; empty when {@link #translate} maps it all
   */
  public List<Refusal> survey(JsonNode scenario) {
    refusals = new ArrayList<>();
    try {
      translate(scenario);
    } catch (UnsupportedScenarioException e) {
      refusals.add(new Refusal(e.feature(), e.input()));
    } catch (RuntimeException e) {
      refusals.add(new Refusal(String.valueOf(e.getMessage()), "the reading stops here"));
    }
    List<Refusal> found = refusals;
    refusals = null;
    return found;
  }

  /**
   * Refuses an input: thrown as {@link UnsupportedScenarioException}, or in a survey listed, the
   * reading going on.
   */
  private void refuse(String feature, String input) {
    if (refusals == null) {
      throw new UnsupportedScenarioException(feature, input);
    }
    refusals.add(new Refusal(feature, input));
  }

  /**
   * One command, read by its type: a play or an ability command, any other type refused.
   *
   * @param deckLevels each side's card levels by deck index as the scenario gives them
   * @param raisedLevels each side's card levels by deck index raised by the card level minimum
   */
  private void command(
      JsonNode command,
      int index,
      List<List<String>> decks,
      List<int[]> deckLevels,
      List<int[]> raisedLevels,
      List<int[]> slotFlags,
      List<int[]> accounts,
      List<ScenarioPlan.Play> plays,
      List<ScenarioPlan.Ability> abilities,
      List<ScenarioPlan.Pick> picks) {
    String field = "cmd[" + index + "]";
    int type = required(command, "ct").asInt();
    if (commandTypes == null) {
      throw new UnsupportedScenarioException(
          "the command type "
              + type
              + " of data version "
              + tables.version()
              + ", whose command types are not established",
          field + ".ct");
    }
    if (bestOf) {
      bestOfCommand(field, type);
    }
    if (bestOf && type == commandTypes.deckPick()) {
      picks.add(pick(command, index, accounts));
    } else if (type == commandTypes.play()) {
      plays.add(play(command, index, decks, deckLevels, raisedLevels, slotFlags, accounts));
    } else if (type == commandTypes.ability()) {
      abilities.add(ability(command, index, accounts));
    } else {
      throw new UnsupportedScenarioException("the command type " + type, field + ".ct");
    }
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
        refuse(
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
      onlyFields(
          entry, field, with(format.optionalPlayerPins().keySet(), known.toArray(String[]::new)));
      format
          .optionalPlayerPins()
          .forEach(
              (name, expected) -> {
                if (entry.has(name)) pin(entry, name, expected, field + "." + name);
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
            if (!event.isObject()) refuse("a player's event block that is not an object", where);
            onlyFields(event, where, fields.toArray(String[]::new));
          });
      // The competitive league is carried, never looked up: only its shape is checked.
      JsonNode league = entry.get(ReplayFormat.COMPETITIVE_LEAGUE_FIELD);
      if (league != null && !league.isInt()) {
        refuse(
            "a competitive league reference that is not a signed data id",
            field + "." + ReplayFormat.COMPETITIVE_LEAGUE_FIELD);
      }
      JsonNode level = required(entry, ReplayFormat.KING_LEVEL_FIELD);
      if (!level.isInt() || level.asInt() < 1 || level.asInt() > levelCount) {
        refuse(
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
      refuse("excluded evolutions that are not a list of data ids", where + "=" + listed);
      return rows;
    }
    for (JsonNode id : listed) {
      Optional<GameRow> row = id.isInt() ? find(id.asInt()) : Optional.empty();
      if (row.isEmpty()) {
        refuse("an excluded evolution of no row the tables hold", where + "=" + listed);
        continue;
      }
      rows.add(row.get().name());
    }
    return rows;
  }

  /**
   * A deck card's level index, its {@code l}, counted from 0 on its rarity's first level. A replay
   * may leave the field out when the index is 0 (the game's own writer skips an int field of value
   * 0), and the game reads a deck card without it at level index 0, the same as a written 0.
   */
  private static int deckLevelIndex(JsonNode entry) {
    JsonNode value = entry.get("l");
    return value == null ? 0 : value.asInt();
  }

  /**
   * A deck card's slot flags, its {@code el}: 0 when absent, and only the evolution and hero slots'
   * bits, which the simulator models.
   */
  private int slotFlags(JsonNode entry, String field) {
    JsonNode value = entry.get("el");
    if (value == null) {
      return 0;
    }
    if (!value.isInt() || (value.asInt() & ~MODELLED_SLOT_FLAGS) != 0) {
      refuse(
          "slot flags other than the evolution slot ("
              + MatchSide.EVOLUTION_SLOT
              + ") and the hero slot ("
              + MatchSide.HERO_SLOT
              + "), which the simulator has no input for",
          field + ".el=" + value);
      // A survey reads on with the bits the simulator models.
      return value.asInt() & MODELLED_SLOT_FLAGS;
    }
    return value.asInt();
  }

  /**
   * The game mode: a Ladder match, played under the Ladder row, under a mode of {@link
   * #PLAYED_AS_LADDER}, or under an event, a mode of {@link #PLAYED_UNDER_AN_EVENT}, whose row the
   * tables must hold equal to the Ladder row in every column but those of {@link
   * #OUTSIDE_THE_MATCH} and the mode's own. A mode under the {@value #FRIENDLY} card level
   * adjustment sets {@link #friendlyLevel}.
   *
   * @return the header fields pinned for the mode, by field
   */
  private Map<String, String> gameMode(JsonNode battle) {
    friendlyLevel = 0;
    bestOf = false;
    clanWar = false;
    GameRow mode = row(required(battle, "gamemode").asInt(), "battle.gamemode");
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
      refuse("the game mode " + mode.name(), "battle.gamemode=" + battle.get("gamemode"));
      // A survey reads on with the Ladder header.
      return LADDER_HEADER;
    }
    if (!format.ladderEvents() || !battle.has(ReplayFormat.EVENT_FIELD)) {
      refuse(
          "the game mode " + mode.name() + " without an event, whose header is not established",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    Set<String> outside = new TreeSet<>(OUTSIDE_THE_MATCH);
    outside.addAll(eventMode.outsideTheMatch());
    sameAsLadder(mode, outside, battle);
    String adjustment = mode.string(CARD_LEVEL_ADJUSTMENT);
    if (!FRIENDLY.equals(adjustment)) {
      refuse(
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
        refuse(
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
   * A best-of Duel's game mode ({@link BestOfMatch}): a row with {@value #BEST_OF_GAME} whose deck
   * selection is {@value #QUAD_DECK_PICK} or a clan war's {@value #WAR_DECK_PICK}, which plays as
   * it, and whose every other column is the Ladder row's but those of {@link #OUTSIDE_THE_MATCH}
   * and {@link #BEST_OF_OUTSIDE_THE_MATCH}, under the Ladder row's card level adjustment or {@value
   * #FRIENDLY}, which sets {@link #friendlyLevel}. A best-of row of another deck selection is
   * refused, and so is a column the Duel does not model.
   *
   * <p>A {@value #QUAD_DECK_PICK} Duel's header is read as a Ladder battle's, which is what its
   * recorded battles were given; a clan war Duel's as {@link #CLAN_WAR_HEADER}, with the clan war
   * fields carried ({@link #clanWarFields}) and the decks each player's data lists ({@link
   * #pickableDecks}). An event block is refused.
   *
   * @return the header fields pinned for the mode, by field
   */
  private Map<String, String> bestOfMode(GameRow mode, JsonNode battle) {
    String input = "battle.gamemode=" + battle.get("gamemode");
    String selection = mode.string(DECK_SELECTION);
    clanWar = WAR_DECK_PICK.equals(selection);
    if (!QUAD_DECK_PICK.equals(selection) && !clanWar) {
      refuse(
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
      refuse(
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
      refuse("the best-of game mode " + mode.name() + " under an event", input);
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
   * The decks a best-of Duel's player may pick ({@value #PICKABLE_DECKS_FIELD}), by index among its
   * four: all four when its data lists none. Only a clan war Duel's data may list them, each deck
   * once and at least as many as a series has rounds: a shorter list, which leaves a later round no
   * deck, and a list on another game mode are held by no recorded battle.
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
      refuse("a list of the decks a player may pick that is not a list", where);
      return BestOfMatch.ALL_DECKS;
    }
    if (!clanWar) {
      refuse(
          "the decks a player may pick in a best-of Duel other than a clan war Duel, which no"
              + " recorded battle holds",
          where);
      return BestOfMatch.ALL_DECKS;
    }
    List<Integer> decks = new ArrayList<>();
    for (JsonNode index : list) {
      if (!index.isInt() || index.asInt() < 0 || index.asInt() >= BestOfMatch.DECKS) {
        refuse("a deck a player may pick that is not one of its four decks", where);
        return BestOfMatch.ALL_DECKS;
      }
      if (decks.contains(index.asInt())) {
        refuse("a deck listed twice among those a player may pick", where);
        return BestOfMatch.ALL_DECKS;
      }
      decks.add(index.asInt());
    }
    if (decks.size() < BestOfMatch.ROUNDS) {
      refuse(
          "fewer decks a player may pick than a series' "
              + BestOfMatch.ROUNDS
              + " rounds, which no recorded battle holds",
          where);
      return BestOfMatch.ALL_DECKS;
    }
    return List.copyOf(decks);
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
        refuse(
            "the clan war field "
                + name
                + " on a game mode other than a clan war Duel, which no recorded battle holds",
            where);
      } else if (name.equals("cw")
          ? !value.isObject() || !value.path("prep").isBoolean() || value.size() != 1
          : !value.isInt()) {
        refuse("the clan war field " + name + " in a shape no recorded clan war Duel holds", where);
      } else if (name.equals("wmap") && !CLAN_WAR_MAP_IDS.contains(value.asInt())) {
        refuse("a clan war Duel's map id other than " + new TreeSet<>(CLAN_WAR_MAP_IDS), where);
      } else if (!name.equals("cw")
          && !name.equals("wmap")
          && (value.asInt() / IDS_PER_TABLE != CLAN_WAR_LEAGUE_TABLE
              || value.asInt() % IDS_PER_TABLE >= CLAN_WAR_LEAGUES)) {
        refuse(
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
   * A best-of Duel's deck: four decks of eight cards, deck after deck, no card in two of them. Each
   * card's slot flags and level are read as a Ladder deck's are; each deck comes with its own
   * evolution and hero slots and champion cards, which the round that deals it plays.
   *
   * @return the deck's cards, by row name
   */
  private List<String> bestOfDeck(JsonNode deck, int side) {
    String field = "battle.deck" + side + ".sp";
    JsonNode cards = required(deck, "sp");
    int expected = BestOfMatch.DECKS * BestOfMatch.DECK_SIZE;
    if (cards.size() != expected) {
      throw new UnsupportedScenarioException(
          "a best-of Duel's deck of " + cards.size() + " cards, not four decks of eight", field);
    }
    List<String> names = new ArrayList<>();
    for (int i = 0; i < cards.size(); i++) {
      JsonNode entry = cards.get(i);
      GameRow card = cardRow(required(entry, "d").asInt(), field);
      if (names.contains(card.name())) {
        refuse(
            "the card "
                + card.name()
                + " twice among a best-of Duel's four decks, whose plays name no deck",
            field + "[" + i + "].d=" + entry.get("d"));
      }
      names.add(card.name());
    }
    mapping.put(
        "battle.deckN.sp (best-of)",
        "consumed: four decks of eight cards, deck after deck, each card with its level and slot"
            + " flags; each round plays the deck its side picks, or else the first deck not yet"
            + " played, and a play is read against the deck that holds its card");
    return names;
  }

  /**
   * A command type of a best-of Duel: a play, an ability command or a deck pick, the last only
   * where the version's replays have established it. Whether a play runs while a deck pick runs is
   * the battle's to refuse ({@link BestOfMatch}), as the pick's end depends on the picks.
   */
  private void bestOfCommand(String field, int type) {
    if (type != commandTypes.play()
        && type != commandTypes.ability()
        && (commandTypes.deckPick() == CommandTypes.NONE || type != commandTypes.deckPick())) {
      throw new UnsupportedScenarioException(
          "the command type "
              + type
              + " in a best-of Duel of data version "
              + tables.version()
              + ", which is neither a play, an ability command nor an established deck pick",
          field + ".ct");
    }
  }

  /**
   * A best-of Duel's deck pick: the side, by its account id, and the index of the deck it picks
   * ({@code didx}), run as given, an index outside the four decks too ({@link
   * BestOfMatch#pickDeck}).
   */
  private ScenarioPlan.Pick pick(JsonNode command, int index, List<int[]> accounts) {
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    onlyFields(command, field, "ct", "c");
    onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "didx");
    JsonNode deck = required(body, "didx");
    if (!deck.isInt()) {
      throw new IllegalArgumentException(field + ".c.didx must be an integer");
    }
    return new ScenarioPlan.Pick(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side(body, field, accounts),
        deck.asInt());
  }

  /**
   * The level a {@value #FRIENDLY} battle's kings and towers stand at: the SummonerLevel of the exp
   * level the global {@value #TOURNAMENT_MAX_EXP_LEVEL} names, the game's exp level of that number,
   * its row at index the number less 1.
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
   * ({@value #COLLECTION}) or a deck built for the event ({@value #EVENT_DECK}) runs no draft.
   *
   * <p>A mode of {@link #PLAYED_UNDER_AN_EVENT} is read the same way, with its own tps; under its
   * {@value #FRIENDLY} card level adjustment the game type sets no tower level either, the cap
   * being 0. Any other mode under an event is unsupported.
   *
   * @return the header fields pinned for the battle, by field
   */
  private Map<String, String> eventHeader(JsonNode battle, JsonNode event) {
    GameRow mode = row(required(battle, "gamemode").asInt(), "battle.gamemode");
    EventMode eventMode = PLAYED_UNDER_AN_EVENT.get(mode.name());
    if (!mode.name().equals(LadderMatch.GAME_MODE) && eventMode == null) {
      refuse(
          "the game mode " + mode.name() + " under an event, whose header there is not established",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    String deckSelection = mode.string(DECK_SELECTION);
    if (!COLLECTION.equals(deckSelection) && !EVENT_DECK.equals(deckSelection)) {
      refuse(
          "an event on a game mode whose deck selection is "
              + deckSelection
              + ", whose draft reads the event",
          "battle.gamemode=" + battle.get("gamemode"));
    }
    JsonNode id = event.get("id");
    if (!event.isObject() || id == null || !id.isInt()) {
      refuse("an event with no id", "battle." + ReplayFormat.EVENT_FIELD + "=" + event);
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
   * #play}).
   *
   * <p>A minimum that is not a level, or one above the top level of a rarity of the deck cards or
   * the tower selections (its LevelCount plus its RelativeLevel), which would raise a level index
   * past that rarity's levels, is unsupported.
   *
   * @return the minimum, counted from 1 across all rarities; 0 for none or when refused
   */
  private int cardLevelMinimum(JsonNode battle) {
    JsonNode minimum = required(battle, ReplayFormat.CARD_LEVEL_MIN_FIELD);
    String input = ReplayFormat.CARD_LEVEL_MIN_FIELD + "=" + minimum;
    mapping.put(ReplayFormat.CARD_LEVEL_MIN_FIELD, CARD_LEVEL_MIN_READ);
    if (!minimum.isInt() || minimum.asInt() < 0) {
      refuse("a card level minimum that is not a level", input);
      return 0;
    }
    for (String table : List.of(RARITIES, SUPPORT_RARITIES)) {
      for (GameRow rarity : tables.table(table).rows()) {
        int top = rarity.intValue("LevelCount") + rarity.intValue("RelativeLevel");
        if (minimum.asInt() > top) {
          refuse(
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
    GameRow location = row(required(battle, "location").asInt(), "battle.location");
    String tileMap = location.string("TileDataFileName");
    if (!STANDARD_TILE_MAP.equals(tileMap)) {
      refuse(
          "the map " + tileMap + " of location " + location.name(),
          "battle.location=" + battle.get("location"));
    }
    mapping.put(
        "battle.location",
        "consumed: the location row, whose map must be "
            + STANDARD_TILE_MAP
            + ", the bundled standard arena");
  }

  /**
   * A best-of Duel's tower selections: one for each of the player's four decks. The pick takes the
   * selection of the deck it takes; only four equal selections are read, as the first one, since
   * which a pick takes is not held by a recording.
   */
  private void bestOfSelections(JsonNode selections, String field) {
    if (selections.size() != BestOfMatch.DECKS) {
      throw new UnsupportedScenarioException(
          "a best-of Duel's deck with "
              + selections.size()
              + " tower selections, not one for each of four decks",
          field);
    }
    for (int i = 1; i < selections.size(); i++) {
      if (!selections.get(i).equals(selections.get(0))) {
        refuse(
            "a best-of Duel's tower selections that differ from deck to deck, whose pick no"
                + " recorded Duel holds",
            field + "[" + i + "]=" + selections.get(i));
      }
    }
  }

  /**
   * A deck's tower selection: a support card, whose spawn group places the side's towers, at a
   * level index counted from 0 on the card's rarity's first level.
   *
   * <p>The rows in the princess slots stand at the level index plus the support rarity's
   * RelativeLevel plus 1, as a Common row. A negative index is read the same way down to minus the
   * RelativeLevel, the first level of all, which stands a tower card of a rarity above Common below
   * its rarity's first level. Below that, and from the rarity's LevelCount on, the index is
   * unsupported. The king row stands at the side's king level from its player data where the format
   * gives one, else in a generated case at {@link #GENERATED_KING_LEVEL}, one below its first
   * level, and in a replay read by 14.593.1's fields at the avatar's level, {@link #KING_LEVEL},
   * whatever the selection and its level index are.
   *
   * @return the side's towers
   */
  private Standard1v1Battle.Towers towers(JsonNode deck, int side) {
    JsonNode selections = required(deck, "sc");
    String field = "battle.deck" + side + ".sc";
    if (bestOf) {
      bestOfSelections(selections, field);
    } else if (selections.size() != 1) {
      throw new UnsupportedScenarioException(
          "a deck with " + selections.size() + " tower selections", field);
    }
    JsonNode selection = selections.get(0);
    int id = required(selection, "d").asInt();
    if (id / IDS_PER_TABLE != SUPPORT_CARD_TABLE) {
      throw new UnsupportedScenarioException(
          "a tower selection of table " + id / IDS_PER_TABLE, field + "[0].d=" + id);
    }
    GameRow card = row(id, field + "[0].d");
    if (bestOf && !BEST_OF_TOWER_SELECTION.equals(card.name())) {
      refuse(
          "the tower selection " + card.name() + " in a best-of Duel, which no recorded Duel holds",
          field + "[0].d=" + id);
    }
    if (!BUILT_TOWER_SELECTIONS.contains(card.name())) {
      refuse(
          "the tower selection "
              + card.name()
              + ", "
              + UNBUILT_TOWER_SELECTIONS.getOrDefault(card.name(), "which is not modelled"),
          field + "[0].d=" + id);
    }
    format.selectionPins().forEach((name, value) -> pin(selection, name, value));
    onlyFields(
        selection,
        field + "[0]",
        with(format.selectionCarried(), with(format.selectionPins().keySet(), "d", "l")));
    for (String name : format.selectionCarried()) {
      mapping.put(
          "battle.deckN.sc[0]." + name,
          "carried: the tower card's count and flags, no battle input");
    }
    GameRow rarity = tables.table(SUPPORT_RARITIES).row(card.string("Rarity"));
    int levelIndex = required(selection, "l").asInt();
    int levelCount = rarity.intValue("LevelCount");
    int relativeLevel = rarity.intValue("RelativeLevel");
    // The game adds the level index to the rarity's RelativeLevel as it is, so a negative index
    // down to minus the RelativeLevel stands the princess slots at a level from the first. Below
    // it the game stands them at the side's own level instead, and from LevelCount on they pass
    // the rarity's levels; neither is modelled.
    if (levelIndex < -relativeLevel || levelIndex >= levelCount) {
      refuse(
          "a tower level index outside "
              + -relativeLevel
              + " to "
              + (levelCount - 1)
              + ", the levels from the first of the selection's rarity "
              + rarity.name(),
          field + "[0].l=" + levelIndex);
    }
    mapping.put(
        "battle.deckN.sc[0].d",
        "consumed: the tower selection, a support card (table "
            + SUPPORT_CARD_TABLE
            + "), whose spawn group places the side's towers; only "
            + String.join(" and ", BUILT_TOWER_SELECTIONS.stream().sorted().toList())
            + ", the others unsupported");
    mapping.put(
        "battle.deckN.sc[0].l",
        "consumed: the towers' level index, minus the support rarity's RelativeLevel to its"
            + " LevelCount less 1; the princess slots' rows at the index plus the support rarity's"
            + " RelativeLevel plus 1"
            + (format.ladderEvents()
                ? ", or at the card level minimum when below it (a negative index under a"
                    + " minimum is unsupported)"
                : "")
            + "; the king row does not use it");
    // The king row stands at the side's own king level from its player data where the format gives
    // one; a generated case leaves it out and stands the king one below its first level; a replay
    // read by 14.593.1's fields stands it at the avatar's level.
    int kingLevel =
        !kingLevels.isEmpty()
            ? kingLevels.get(side)
            : shape == ScenarioShape.GENERATED ? GENERATED_KING_LEVEL : KING_LEVEL;
    if (friendlyLevel > 0) {
      // Under the Friendly adjustment the game puts the king and the towers at one level of its
      // own, whatever the replay's.
      mapping.put("battle.deckN.sc[0].l", TOWER_LEVEL_UNDER_FRIENDLY);
      mapping.put("battle.hbd[i]." + ReplayFormat.KING_LEVEL_FIELD, TOWER_LEVEL_UNDER_FRIENDLY);
      return new Standard1v1Battle.Towers(card.string("SpawnGroup"), friendlyLevel, friendlyLevel);
    }
    return new Standard1v1Battle.Towers(
        card.string("SpawnGroup"), kingLevel, levelIndex + rarity.intValue("RelativeLevel") + 1);
  }

  /**
   * An avatar.
   *
   * @param arenas the sides' arenas read so far, to which this avatar's is added
   * @return its account id, high word then low word
   */
  private int[] avatar(JsonNode avatar, int side, List<String> arenas) {
    String field = "battle.avatar" + side;
    // In a replay read by 14.593.1's fields the king tower is created at the summoner level of the
    // avatar's exp level; only the first exp level, whose king level is KING_LEVEL, has a
    // production input. A generated case's king does not follow the exp level
    // (GENERATED_KING_LEVEL). A format whose king level is in the player data has no exp level
    // pinned.
    format.avatarPins().forEach((name, value) -> pin(avatar, name, value));
    arenas.add(arena(required(avatar, "arena").asInt(), field + ".arena"));
    onlyFields(
        avatar,
        field,
        with(
            format.avatarCarried().keySet(),
            "accountID.hi",
            "accountID.lo",
            "expLevel",
            "name",
            "arena",
            "npc"));
    mapping.put(
        "battle.avatarN.accountID.hi/lo",
        "consumed: names the side of a command; the low word is the player's word that joins its"
            + " deck shuffle's draw"
            + (format.accountHighOptional()
                ? "; a high word left out is 0, as the side's commands give it"
                : ""));
    mapping.put("battle.avatarN.name", "carried: presentation");
    mapping.put("battle.avatarN.arena", AVATAR_ARENA_CARRIED);
    format
        .avatarCarried()
        .forEach((name, what) -> mapping.put("battle.avatarN." + name, "carried: " + what));
    JsonNode high =
        format.accountHighOptional() && !avatar.has("accountID.hi")
            ? IntNode.valueOf(0)
            : required(avatar, "accountID.hi");
    return new int[] {high.asInt(), required(avatar, "accountID.lo").asInt()};
  }

  /**
   * A card play. A plain play runs at the level its item carries (the level field plus 1), which
   * must be its deck card's level as the scenario gives it or, for a card below the card level
   * minimum, as the minimum raises it: the game runs a play at its item's level, whichever of the
   * two it carries. A Mirror's or a variant card's play of a card the minimum raises is
   * unsupported.
   */
  private ScenarioPlan.Play play(
      JsonNode command,
      int index,
      List<List<String>> decks,
      List<int[]> deckLevels,
      List<int[]> raisedLevels,
      List<int[]> slotFlags,
      List<int[]> accounts) {
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    onlyFields(command, field, "ct", "c");
    if (GameVersions.CLIENT_17_456_DATA.contains(tables.version())) {
      onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel", "drag");
      // 17.456 command 153 writes this optional input-style flag, but its battle
      // executor does not read it. It does not change a card's play: the game played 200 of its
      // 17.456.261206 replays to the same trace with every drag turned.
      if (body.has("drag") && !body.get("drag").isBoolean()) {
        throw new IllegalArgumentException(field + ".c.drag must be a boolean");
      }
    } else {
      onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel");
    }
    pin(body, "sid", "-1");
    int side = side(body, field, accounts);
    JsonNode item = required(body, "sel");
    onlyFields(item, field + ".c.sel", "os", "fs", "pd");
    GameRow card = cardRow(required(item, "os").asInt(), field + ".c.sel.os");
    int deckIndex = decks.get(side).indexOf(card.name());
    if (deckIndex < 0) {
      throw new IllegalArgumentException(
          field + " plays " + card.name() + ", which is not in side " + side + "'s deck");
    }
    int level = deckLevels.get(side)[deckIndex];
    int raised = raisedLevels.get(side)[deckIndex];
    int slots = slotFlags.get(side)[deckIndex];
    int packed = required(item, "pd").asInt();
    if (raised != level
        && (card.bool(MIRROR_COLUMN) || !card.string(CUSTOM_CLASS_COLUMN).isEmpty())) {
      throw new UnsupportedScenarioException(
          "a play of "
              + card.name()
              + " at level "
              + level
              + ", which the card level minimum raises to "
              + raised
              + ": a Mirror's or a variant card's item level under the raise is in no reference",
          field + ".c.sel.pd=" + packed);
    }
    if (card.bool(MIRROR_COLUMN)) {
      return mirrorPlay(body, item, index, side, card, deckIndex, level, slots, packed);
    }
    // Only a Mirror's item names a card it repeats.
    if (item.has("fs")) {
      throw new UnsupportedScenarioException(
          "a repeated card on a play of " + card.name() + ", which is not the Mirror",
          field + ".c.sel.fs=" + item.get("fs"));
    }
    // A card of a custom class is a variant card, which the match reads its options from.
    if (!card.string(CUSTOM_CLASS_COLUMN).isEmpty()) {
      SpellVariant variant = records.matchCard(card.name()).variant();
      return variantPlay(body, index, side, card, deckIndex, level, slots, packed, variant);
    }
    int packedField = packed & ITEM_FIELD_MASK;
    int packedOption = (packed >>> ITEM_OPTION_SHIFT) & ITEM_OPTION_MASK;
    int packedCount = (packed >>> ITEM_COUNT_SHIFT) & ITEM_COUNT_MASK;
    int packedLevel = (packed >>> ITEM_LEVEL_SHIFT) & ITEM_LEVEL_MASK;
    int packedCosmetic = (packed >>> ITEM_COSMETIC_SHIFT) & ITEM_COSMETIC_MASK;
    int packedFlags = (packed >>> ITEM_FLAGS_SHIFT) & ITEM_FLAGS_MASK;
    int packedIndex = (packed >>> ITEM_INDEX_SHIFT) & ITEM_INDEX_MASK;
    int packedCost = packed >>> ITEM_COST_SHIFT;
    // A card outside the evolution slot has no count, and its item is the same on every play: the
    // hero form for a hero slot's card, else plain. An evolution slot's card carries its count plus
    // 1 and is evolved once the count reaches its evolved row's cost, which the run checks.
    int formField = (slots & MatchSide.HERO_SLOT) != 0 ? EvolutionItem.HERO : 0;
    boolean evolutionSlot = (slots & MatchSide.EVOLUTION_SLOT) != 0;
    boolean fieldAllowed =
        evolutionSlot
            ? (packedField == formField || packedField == EvolutionItem.EVOLVED) && packedCount >= 1
            : packedField == formField && packedCount == 0;
    // The play runs at its item's level: the deck card's as given or as the minimum raises it.
    int playLevel = packedLevel + 1;
    if ((playLevel != level && playLevel != raised)
        || packedIndex != itemIndex(deckIndex) + 1
        || packedFlags != slots
        || packedOption != 0
        || (packedCosmetic != 0 && !format.cosmeticCarried())
        || !fieldAllowed
        || (packedField == 0 && packedCost != card.intValue("ManaCost"))) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + describe(packed)
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level
              + (raised != level ? " (raised to " + raised + " by the card level minimum)" : ""));
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        playLevel,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        null,
        null);
  }

  /**
   * The index a play's packed item carries for a deck card: its index in the battle's deck, or, in
   * a best-of Duel, in the one of the player's four decks that holds it.
   *
   * @param deckIndex the card's index among the deck's cards as the scenario lists them
   */
  private int itemIndex(int deckIndex) {
    return bestOf ? deckIndex % BestOfMatch.DECK_SIZE : deckIndex;
  }

  /**
   * A variant card's play. Its item is built by the player's client from the option it picks from
   * the king's elixir at a reading the replay does not time: the option field is the option's index
   * plus 1 and the cost is the option row's. The play runs as that option, as the game's battle
   * plays the item it is given. Checked here: the option field names one of the card's options, the
   * cost is that option's, the deck index and level fields are the card's, and there are no slot
   * flags and no evolution, count or cosmetic field; the run checks the item against the one the
   * simulator builds ({@link #checkVariantItem}).
   *
   * <p>A variant card in a deck's evolution or hero slot is in no reference, and is refused.
   */
  private ScenarioPlan.Play variantPlay(
      JsonNode body,
      int index,
      int side,
      GameRow card,
      int deckIndex,
      int level,
      int slots,
      int packed,
      SpellVariant variant) {
    String field = "cmd[" + index + "]";
    if (slots != 0) {
      throw new UnsupportedScenarioException(
          "a variant card in a deck's evolution or hero slot, whose item no reference holds",
          "battle.deck" + side + ".sp[" + deckIndex + "].el=" + slots);
    }
    int optionField = (packed >>> ITEM_OPTION_SHIFT) & ITEM_OPTION_MASK;
    if (optionField < 1 || optionField > variant.options().size()) {
      throw new UnsupportedScenarioException(
          "a variant play whose option field names none of its card's options",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + describe(packed)
              + ") for "
              + card.name()
              + ", which has "
              + variant.options().size()
              + " options");
    }
    SpellVariant.Option option = variant.options().get(optionField - 1);
    if ((packed & ITEM_FIELD_MASK) != 0
        || ((packed >>> ITEM_COUNT_SHIFT) & ITEM_COUNT_MASK) != 0
        || ((packed >>> ITEM_LEVEL_SHIFT) & ITEM_LEVEL_MASK) != level - 1
        || (((packed >>> ITEM_COSMETIC_SHIFT) & ITEM_COSMETIC_MASK) != 0
            && !format.cosmeticCarried())
        || ((packed >>> ITEM_FLAGS_SHIFT) & ITEM_FLAGS_MASK) != 0
        || ((packed >>> ITEM_INDEX_SHIFT) & ITEM_INDEX_MASK) != itemIndex(deckIndex) + 1
        || packed >>> ITEM_COST_SHIFT != option.cost()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + describe(packed)
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level);
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        level,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        null,
        new ScenarioPlan.Option(optionField - 1, option.spell(), option.cost()));
  }

  /**
   * A Mirror's play. Its item is built by the player's client from the side's last card: {@code fs}
   * names the card it repeats, and {@code pd} carries the Mirror's own deck index, its level field
   * plus the level offset and its cost plus the repeated card's. The repeated card, the level field
   * and the cost depend on the battle, so they are checked as the play runs ({@link
   * #checkMirrorItem}); the parts the deck decides are checked here: the deck index, the slot
   * flags, and no option or cosmetic field. A Mirror in no slot carries no evolution or count
   * field; one in the evolution slot carries its count plus 1 and is evolved or not, as any
   * evolution slot card's play, which the run checks; one in the hero slot carries the hero form
   * field and no count, as any hero slot card's play.
   *
   * <p>A Mirror item that names no repeated card, as one with nothing to repeat would be, and a
   * Mirror in a slot that is both the evolution and the hero slot are in no reference, and are
   * refused.
   */
  private ScenarioPlan.Play mirrorPlay(
      JsonNode body,
      JsonNode item,
      int index,
      int side,
      GameRow card,
      int deckIndex,
      int level,
      int slots,
      int packed) {
    String field = "cmd[" + index + "]";
    if (slots == (MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT)) {
      throw new UnsupportedScenarioException(
          "a Mirror in a slot that is both the evolution and the hero slot, whose item no"
              + " reference holds",
          "battle.deck" + side + ".sp[" + deckIndex + "].el=" + slots);
    }
    JsonNode repeats = item.get("fs");
    if (repeats == null) {
      throw new UnsupportedScenarioException(
          "a Mirror play whose item names no repeated card, which no reference holds",
          field + ".c.sel");
    }
    GameRow repeated = row(repeats.asInt(), field + ".c.sel.fs");
    int packedField = packed & ITEM_FIELD_MASK;
    int packedCount = (packed >>> ITEM_COUNT_SHIFT) & ITEM_COUNT_MASK;
    // An evolution slot's Mirror carries its count plus 1 and is evolved or not, which the run
    // checks; a hero slot's carries the hero form field and no count, as any hero slot card's
    // play; any other Mirror carries neither.
    boolean fieldAllowed =
        (slots & MatchSide.EVOLUTION_SLOT) != 0
            ? (packedField == 0 || packedField == EvolutionItem.EVOLVED) && packedCount >= 1
            : packedField == ((slots & MatchSide.HERO_SLOT) != 0 ? EvolutionItem.HERO : 0)
                && packedCount == 0;
    if (!fieldAllowed
        || ((packed >>> ITEM_OPTION_SHIFT) & ITEM_OPTION_MASK) != 0
        || (((packed >>> ITEM_COSMETIC_SHIFT) & ITEM_COSMETIC_MASK) != 0
            && !format.cosmeticCarried())
        || ((packed >>> ITEM_FLAGS_SHIFT) & ITEM_FLAGS_MASK) != slots
        || ((packed >>> ITEM_INDEX_SHIFT) & ITEM_INDEX_MASK) != itemIndex(deckIndex) + 1) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + describe(packed)
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level);
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        level,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        new ScenarioPlan.Repeated(repeats.asInt(), repeated.name()),
        null);
  }

  /**
   * One ability command: the tap on a champion's button. Its fields name the commanding side, by
   * account, and one unit, by its game object id ({@code cgid}); the command carries no row and no
   * play of the unit, so only the live unit with that id answers it.
   */
  private ScenarioPlan.Ability ability(JsonNode command, int index, List<int[]> accounts) {
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    onlyFields(command, field, "ct", "c");
    onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "cgid");
    return new ScenarioPlan.Ability(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side(body, field, accounts),
        required(body, "cgid").asInt());
  }

  /**
   * The tick a command was given on ({@code t}), checked against the tick it runs on ({@code t2}).
   * A player's client stamps a command with the battle's tick counter, or 1 before the first step,
   * and the game runs every command {@link Standard1v1Battle#PLAY_DELAY_TICKS} ticks after that
   * stamp: one heard late runs in a history replayed from before its run tick, or, later still, is
   * stamped anew that many ticks before the tick it runs on. So no battle of the game holds a
   * command given before tick 1 or run at another delay, and the battle, which builds a play's item
   * as the player's client built it at the giving, refuses one.
   */
  private static int givenTick(JsonNode body, int index) {
    String field = "cmd[" + index + "].c";
    int given = required(body, "t").asInt();
    int run = required(body, "t2").asInt();
    if (given < 1) {
      throw new UnsupportedScenarioException(
          "a command given before tick 1, which a player's client never stamps",
          field + ".t=" + given);
    }
    if (run - given != Standard1v1Battle.PLAY_DELAY_TICKS) {
      throw new UnsupportedScenarioException(
          "a command run "
              + (run - given)
              + " ticks after it was given, where the game runs every command "
              + Standard1v1Battle.PLAY_DELAY_TICKS
              + " ticks after, which no battle of the game holds",
          field + ".t=" + given + ", " + field + ".t2=" + run);
    }
    return given;
  }

  /** The side a command's account id names: the side whose avatar has it. */
  private static int side(JsonNode body, String field, List<int[]> accounts) {
    int hi = required(body, "idHi").asInt();
    int lo = required(body, "idLo").asInt();
    int side = -1;
    for (int s = 0; s < 2; s++) {
      if (accounts.get(s)[0] == hi && accounts.get(s)[1] == lo) {
        side = s;
      }
    }
    if (side < 0) {
      throw new IllegalArgumentException(field + " names the account " + hi + "/" + lo);
    }
    return side;
  }

  /**
   * Checks a play's packed item against the item the simulator built as the play ran: the evolution
   * field, the count field (the count plus 1 for an evolution slot's card, else 0) and the cost
   * must be the built item's. The simulator builds the item from its own count, so a play given
   * with another item is one it does not model.
   *
   * @param play the play as the scenario gives it
   * @param slotFlags the slot flags of the play's deck card
   * @param built the item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  public static void checkItem(ScenarioPlan.Play play, int slotFlags, EvolutionItem built) {
    String field = "cmd[" + play.index() + "].c.sel.pd=" + play.item();
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a play the simulator ran without building its deck card's item", field);
    }
    // The count field holds three bits of the count plus 1, as the client packs it.
    int count = (slotFlags & MatchSide.EVOLUTION_SLOT) != 0 ? built.count() + 1 : 0;
    // The parts the deck decides are as given, checked as the scenario was read.
    int fromDeck =
        play.item()
            & ~(ITEM_FIELD_MASK | (ITEM_COUNT_MASK << ITEM_COUNT_SHIFT) | (-1 << ITEM_COST_SHIFT));
    int expected =
        fromDeck
            | (built.field() & ITEM_FIELD_MASK)
            | ((count & ITEM_COUNT_MASK) << ITEM_COUNT_SHIFT)
            | (built.cost() << ITEM_COST_SHIFT);
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + " ("
              + describe(play.item())
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + describe(expected)
              + ")");
    }
  }

  /**
   * Checks a Mirror play's item against the Mirror item the simulator built as the play ran: the
   * card it repeats ({@code fs}) must be the one the simulator's Mirror repeats, and the packed
   * item's level field, deck index and cost the built item's, and so must its evolution field and
   * count field (the count plus 1 for a Mirror in the evolution slot, else 0). The simulator builds
   * the item from its side's last card and count, so a play given with another item is one it does
   * not model.
   *
   * @param play the Mirror play as the scenario gives it
   * @param built the Mirror item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  public static void checkMirrorItem(ScenarioPlan.Play play, MirrorItem built) {
    String field = "cmd[" + play.index() + "].c.sel";
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a Mirror play the simulator ran without building its item",
          field + ".pd=" + play.item());
    }
    String repeated = built.repeats() == null ? null : built.repeats().name();
    if (!play.repeats().name().equals(repeated)) {
      throw new UnsupportedScenarioException(
          "a Mirror play whose repeated card is not the one the simulator's Mirror repeats",
          field
              + ".fs="
              + play.repeats().id()
              + " ("
              + play.repeats().name()
              + "), where the simulator "
              + (repeated == null ? "has nothing to repeat" : "repeats " + repeated));
    }
    // The slot flags were checked as the scenario was read; the count field holds an evolution
    // slot's count plus 1, as the client packs it.
    int slotFlags = (play.item() >>> ITEM_FLAGS_SHIFT) & ITEM_FLAGS_MASK;
    int count = (slotFlags & MatchSide.EVOLUTION_SLOT) != 0 ? built.count() + 1 : 0;
    // The parts the deck decides are as given, checked as the scenario was read.
    int fromDeck =
        play.item()
            & ~(ITEM_FIELD_MASK
                | (ITEM_COUNT_MASK << ITEM_COUNT_SHIFT)
                | (ITEM_LEVEL_MASK << ITEM_LEVEL_SHIFT)
                | (ITEM_INDEX_MASK << ITEM_INDEX_SHIFT)
                | (-1 << ITEM_COST_SHIFT));
    int expected =
        fromDeck
            | (built.field() & ITEM_FIELD_MASK)
            | ((count & ITEM_COUNT_MASK) << ITEM_COUNT_SHIFT)
            | ((built.levelField() & ITEM_LEVEL_MASK) << ITEM_LEVEL_SHIFT)
            | (((built.index() + 1) & ITEM_INDEX_MASK) << ITEM_INDEX_SHIFT)
            | (built.cost() << ITEM_COST_SHIFT);
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + ".pd="
              + play.item()
              + " ("
              + describe(play.item())
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + describe(expected)
              + ")");
    }
  }

  /**
   * Checks a variant card's play item against the variant item the simulator built as the play ran:
   * the packed item's option field must be the option the simulator played plus 1, and its deck
   * index and cost the built item's. The simulator plays the option the item names, so the check
   * holds the deck index and the cost to the ones the battle builds for it.
   *
   * @param play the variant card's play as the scenario gives it
   * @param built the variant item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  public static void checkVariantItem(ScenarioPlan.Play play, VariantItem built) {
    String field = "cmd[" + play.index() + "].c.sel";
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a variant play the simulator ran without building its item",
          field + ".pd=" + play.item());
    }
    // The parts the deck decides are as given, checked as the scenario was read.
    int fromDeck =
        play.item()
            & ~((ITEM_OPTION_MASK << ITEM_OPTION_SHIFT)
                | (ITEM_INDEX_MASK << ITEM_INDEX_SHIFT)
                | (-1 << ITEM_COST_SHIFT));
    int expected =
        fromDeck
            | (((built.option() + 1) & ITEM_OPTION_MASK) << ITEM_OPTION_SHIFT)
            | (((built.index() + 1) & ITEM_INDEX_MASK) << ITEM_INDEX_SHIFT)
            | (built.cost() << ITEM_COST_SHIFT);
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + ".pd="
              + play.item()
              + " ("
              + describe(play.item())
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + describe(expected)
              + ")");
    }
  }

  /**
   * Whether a play's item depends on the battle, so that only the run can check its evolution
   * field, count and cost: a Mirror's play, a variant card's, a play of an evolution slot's card,
   * or one with an evolution field.
   *
   * @param play the play as the scenario gives it
   * @param slotFlags the slot flags of the play's deck card
   */
  public static boolean dependsOnBattle(ScenarioPlan.Play play, int slotFlags) {
    return play.repeats() != null
        || play.option() != null
        || (slotFlags & MatchSide.EVOLUTION_SLOT) != 0
        || (play.item() & ITEM_FIELD_MASK) != 0;
  }

  /** A packed item's fields, by name. */
  private static String describe(int packed) {
    return "evolution field "
        + (packed & ITEM_FIELD_MASK)
        + ", option field "
        + ((packed >>> ITEM_OPTION_SHIFT) & ITEM_OPTION_MASK)
        + ", count field "
        + ((packed >>> ITEM_COUNT_SHIFT) & ITEM_COUNT_MASK)
        + ", level field "
        + ((packed >>> ITEM_LEVEL_SHIFT) & ITEM_LEVEL_MASK)
        + ", cosmetic field "
        + ((packed >>> ITEM_COSMETIC_SHIFT) & ITEM_COSMETIC_MASK)
        + ", slot flags field "
        + ((packed >>> ITEM_FLAGS_SHIFT) & ITEM_FLAGS_MASK)
        + ", deck index field "
        + ((packed >>> ITEM_INDEX_SHIFT) & ITEM_INDEX_MASK)
        + ", cost "
        + (packed >>> ITEM_COST_SHIFT);
  }

  /**
   * The arena an avatar names: the row of the arenas table its data id names, by name; refused when
   * it names no row of that table, or the tables hold none.
   *
   * @return the row's name, or null when refused in a survey
   */
  private String arena(int id, String field) {
    if (!tables.tableNames().contains(ScenarioWriter.ARENAS)) {
      refuse(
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
    refuse(
        "a player's arena that is no row of the " + ScenarioWriter.ARENAS + " table",
        field + "=" + id);
    return null;
  }

  /** A card's level index under the {@value #FRIENDLY} adjustment: its rarity's tournament one. */
  private int tournamentLevelIndex(GameRow card) {
    return tables.table("rarities").row(card.string("Rarity")).intValue(TOURNAMENT_LEVEL_INDEX);
  }

  /** A card's level counted from 1 across all rarities, from its own level index. */
  private int level(int levelIndex, GameRow card) {
    GameRow rarity = tables.table("rarities").row(card.string("Rarity"));
    return levelIndex + rarity.intValue("RelativeLevel") + 1;
  }

  /** The card row of a data id, which must be of one of the three card tables. */
  private GameRow cardRow(int id, String field) {
    GameRow row = row(id, field);
    int tableId = id / IDS_PER_TABLE;
    if (tableId != 26 && tableId != 27 && tableId != 28) {
      refuse("a deck card of table " + tableId + " (" + row.name() + ")", field + "=" + id);
    }
    return row;
  }

  /** The row a replay data ID names, including retained and hashed location IDs. */
  public Optional<GameRow> find(int id) {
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
  private GameRow row(int id, String field) {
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

  /**
   * The replay's capture block ({@link ReplayCapture}), in any format: an object of its fields
   * only, each a string, the client version and the content sha always given. It is no battle
   * input, but it names the data the replay was recorded on: a content sha other than the tables',
   * or a data version other than theirs, is refused, naming both.
   */
  private void capture(JsonNode scenario) {
    JsonNode block = scenario.get(ReplayCapture.FIELD);
    if (block == null) {
      return;
    }
    mapping.put(
        ReplayCapture.FIELD,
        "checked: the data the replay was recorded on, as the tool that saved it names it (client"
            + " version, data version, content sha, capture time); its content sha and data version"
            + " must be the tables', and it is no battle input");
    if (!block.isObject()) {
      refuse("a capture block that is not an object", ReplayCapture.FIELD + "=" + block);
      return;
    }
    onlyFields(block, ReplayCapture.FIELD, ReplayCapture.FIELDS.toArray(String[]::new));
    for (String field : ReplayCapture.FIELDS) {
      JsonNode value = block.get(field);
      if (value != null && !value.isTextual()) {
        refuse(
            "a capture block field that is not a string",
            ReplayCapture.FIELD + "." + field + "=" + value);
      }
    }
    for (String field : List.of(ReplayCapture.CLIENT_VERSION, ReplayCapture.CONTENT_SHA)) {
      if (block.get(field) == null) {
        refuse("a capture block that names no " + field, ReplayCapture.FIELD + "." + field);
      }
    }
    Optional<ReplayCapture> named = ReplayCapture.of(scenario);
    if (named.isEmpty()) {
      return;
    }
    ReplayCapture capture = named.get();
    String input;
    if (!capture.contentSha().equals(tables.contentSha())) {
      input = ReplayCapture.CONTENT_SHA + "=" + capture.contentSha();
    } else if (capture.contentVersion() != null
        && !capture.contentVersion().equals(tables.version())) {
      input = ReplayCapture.CONTENT_VERSION + "=" + capture.contentVersion();
    } else {
      return;
    }
    refuse(
        "a replay recorded on "
            + capture.recordedOn()
            + ", read against the game tables of data version "
            + tables.version()
            + " (content sha "
            + tables.contentSha()
            + ")",
        ReplayCapture.FIELD + "." + input);
  }

  /** Accepts only the value the mapping was established on. */
  /**
   * Reads the client 17 input summary, when the replay carries one: a list with at most one entry
   * per side, each naming the side's account ({@code idHi}, {@code idLo}) and, optionally, whether
   * the player dragged a card during the battle ({@code had_any_drags}). Generated battles carry it
   * empty, the game's replays one entry per player (one entry only in 32 of 19,505 replays of
   * 17.456.261206). It is the client's account of how a player gave input, not a command, so the
   * battle takes nothing from it: the game played 200 of those replays to the same trace with the
   * list emptied, and with every entry's {@code had_any_drags} turned and the two entries swapped.
   * Any other shape or field is refused.
   *
   * @param scenario the replay
   * @param accounts each side's account, high and low word
   */
  private void inputSummary(JsonNode scenario, List<int[]> accounts) {
    JsonNode summary = scenario.get(INPUT_SUMMARY);
    if (summary == null) {
      return;
    }
    if (!summary.isArray()) {
      refuse("an input summary that is not a list", INPUT_SUMMARY + "=" + summary);
      return;
    }
    boolean[] named = new boolean[2];
    for (int i = 0; i < summary.size(); i++) {
      String field = INPUT_SUMMARY + "[" + i + "]";
      JsonNode entry = summary.get(i);
      if (!entry.isObject() || !entry.has("idHi") || !entry.has("idLo")) {
        refuse("an input summary entry that names no account", field + "=" + entry);
        continue;
      }
      onlyFields(entry, field, "idHi", "idLo", "had_any_drags");
      if (entry.has("had_any_drags") && !entry.get("had_any_drags").isBoolean()) {
        refuse(
            "an input summary entry whose had_any_drags is no boolean", field + ".had_any_drags");
      }
      int side;
      try {
        side = side(entry, field, accounts);
      } catch (IllegalArgumentException e) {
        refuse("an input summary entry naming neither side's account", field);
        continue;
      }
      if (named[side]) {
        refuse("two input summary entries of one side", field);
      }
      named[side] = true;
    }
    mapping.put(
        INPUT_SUMMARY,
        "carried: each player's account and had_any_drags, at most one entry per side; how the"
            + " player gave input, no battle input");
  }

  private void pin(JsonNode node, String field, String expected) {
    pin(node, field, expected, field);
  }

  private void pin(JsonNode node, String field, String expected, String where) {
    JsonNode value = required(node, field);
    if (!value.toString().equals(expected)) {
      refuse(
          "a value of " + where + " other than " + expected + ", which has no production input",
          where + "=" + value);
    }
    mapping.put(where, "pinned: " + expected);
  }

  /**
   * The replay's events, in a format that carries them: each of a known event type, with only an
   * event's fields. They are what the players' clients showed, not commands, and give the battle no
   * input.
   */
  private void events(JsonNode scenario) {
    int index = 0;
    for (JsonNode event : required(scenario, "evt")) {
      String field = "evt[" + index + "]";
      onlyFields(event, field, ReplayFormat.EVENT_FIELDS.toArray(String[]::new));
      JsonNode type = required(event, "type");
      if (!type.isInt() || !ReplayFormat.EVENT_TYPES.contains(type.asInt())) {
        refuse(
            "an event of a type other than "
                + ReplayFormat.EVENT_TYPES.stream().sorted().toList()
                + ", whose effect on the battle is not established",
            field + ".type=" + type);
      }
      index++;
    }
    mapping.put(
        "evt",
        "carried: the replay's events, each of type "
            + ReplayFormat.EVENT_TYPES.stream().sorted().toList()
            + " with the fields "
            + ReplayFormat.EVENT_FIELDS.stream().sorted().toList()
            + "; no battle input, any other type unsupported");
  }

  /** Known field names: some named in a collection and more. */
  private static String[] with(Collection<String> names, String... more) {
    List<String> all = new ArrayList<>(List.of(more));
    all.addAll(names);
    return all.toArray(String[]::new);
  }

  /** Refuses a field the mapping does not know. */
  private void onlyFields(JsonNode node, String where, String... known) {
    List<String> names = List.of(known);
    for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
      String name = it.next();
      if (!names.contains(name)) {
        refuse("the field " + name + ", which has no mapping", where + "." + name);
      }
    }
  }

  private static JsonNode required(JsonNode node, String field) {
    JsonNode value = node.get(field);
    if (value == null) {
      throw new IllegalArgumentException("the scenario has no " + field);
    }
    return value;
  }
}
