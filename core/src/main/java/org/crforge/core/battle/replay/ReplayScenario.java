/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.match.SpellVariant;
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
 * checked as the play runs, against the item the simulator builds ({@link ReplayBattle#checkItem}).
 * A Mirror's item also names the card it repeats ({@code fs}); that card, the level field and the
 * cost depend on the battle, and are checked against the Mirror item the simulator builds ({@link
 * ReplayBattle#checkMirrorItem}). A variant card's item names the option it is played as in the
 * option field and carries that option's cost; the player's client picks the option from an elixir
 * reading the replay does not time, and the play runs as the option the item names, as the game's
 * battle plays it, its item checked against the variant item the simulator builds ({@link
 * ReplayBattle#checkVariantItem}).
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
   * The ids a clan war Duel's {@code wmap} is read with: the 25 map items with rewards, rows 3 to
   * 6, 8 to 14, 16 to 19, 21 to 29 and 31 of table 111. Each is held by a recorded clan war Duel,
   * ended by a second win or through a tiebreaker, that plays step for step as on any other of
   * them: the map id does not change the battle. The table is not among those crforge reads, so the
   * ids are pinned here; a data version that changes the table needs them checked again.
   */
  static final Set<Integer> CLAN_WAR_MAP_IDS =
      Set.of(
          111000003, 111000004, 111000005, 111000006, 111000008, 111000009, 111000010, 111000011,
          111000012, 111000013, 111000014, 111000016, 111000017, 111000018, 111000019, 111000021,
          111000022, 111000023, 111000024, 111000025, 111000026, 111000027, 111000028, 111000029,
          111000031);

  /**
   * The ids of the 7 map items with no rewards, rows 0, 1, 2, 7, 15, 20 and 30 of table 111. A clan
   * war Duel's {@code wmap} naming one is refused: the game does not play such a Duel to the
   * series' end.
   */
  static final Set<Integer> CLAN_WAR_MAP_IDS_WITHOUT_REWARDS =
      Set.of(111000000, 111000001, 111000002, 111000007, 111000015, 111000020, 111000030);

  /** The table whose rows a clan war Duel's {@code cwl} and {@code cwl2} name. */
  static final int CLAN_WAR_LEAGUE_TABLE = 93;

  /**
   * The player data field that lists, in a clan war Duel, the decks the player may pick, by index
   * among its four.
   */
  static final String PICKABLE_DECKS_FIELD = "di";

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

  /** The slot flags the simulator models: the evolution slot and the hero slot. */
  private static final int MODELLED_SLOT_FLAGS = MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT;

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

  /** The reading's ledger and survey refusals, and the checks that feed them. */
  private final ReadingContext context = new ReadingContext();

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping = context.mapping();

  /** The rows the scenario's data ids name ({@link ReplayRows}). */
  private final ReplayRows replayRows;

  /**
   * The reader of the replay's root ({@link RootReader}): the capture block, the root fields and
   * pins and the events first, the input summary after both sides' accounts.
   */
  private final RootReader rootReader;

  /**
   * The reader of the battle's header ({@link BattleHeaderReader}): the known fields, the game
   * mode, the location, the event and the header pins first, the card level minimum after both
   * sides' decks and avatars.
   */
  private final BattleHeaderReader headerReader;

  /**
   * The reader of the players' data ({@link PlayerDataReader}): each side's entry, read right after
   * the battle header.
   */
  private final PlayerDataReader playerDataReader;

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
   * else empty. Set from the players' data as it was read ({@link PlayerData#kingLevels}).
   */
  private List<Integer> kingLevels = List.of();

  /**
   * The level the scenario's kings and towers stand at under the {@value #FRIENDLY} card level
   * adjustment ({@link BattleHeaderReader#friendlyLevel()}), or 0 under any other.
   */
  private int friendlyLevel;

  /** Whether the scenario's game mode is a best-of Duel ({@link BattleHeaderReader#bestOfMode}). */
  private boolean bestOf;

  /**
   * Whether the scenario's game mode is a clan war Duel, a best-of Duel of {@value #WAR_DECK_PICK}.
   */
  private boolean clanWar;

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
    this.replayRows = new ReplayRows(tables, context);
    this.records = new BattleRecords(tables);
    this.commandTypes = commandTypes;
    this.shape = shape;
    this.format =
        shape == ScenarioShape.GENERATED
            ? ReplayFormat.generated(tables.version()).orElse(null)
            : ReplayFormat.orShared(tables.version());
    // A null format is never read: translate refuses the scenario before it calls the readers.
    this.rootReader = new RootReader(tables, format, context);
    this.headerReader = new BattleHeaderReader(tables, records, format, replayRows, context);
    this.playerDataReader = new PlayerDataReader(tables, format, replayRows, context);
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
    int seed = rootReader.read(scenario);
    JsonNode battle = required(scenario, "battle");
    BattleHeader header = headerReader.read(battle);
    // The game mode's state, which the sides and the commands still read from these fields, set
    // from the header as it was read.
    friendlyLevel = header.friendlyLevel();
    bestOf = header.bestOf();
    clanWar = header.clanWar();
    PlayerData playerData = playerDataReader.read(battle, header);
    List<Integer> playerDataChoices = playerData.choices();
    // The players' data as it was read: the towers still read the king levels from this field,
    // the plan the other lists from these locals.
    kingLevels = playerData.kingLevels();
    List<List<String>> excludedEvolutions = playerData.excludedEvolutions();
    List<List<Integer>> pickableDecks = playerData.pickableDecks();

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
        GameRow card =
            replayRows.cardRow(required(entry, "d").asInt(), "battle.deck" + side + ".sp");
        names.add(card.name());
        levels.add(
            level(friendlyLevel > 0 ? tournamentLevelIndex(card) : deckLevelIndex(entry), card));
        slots.add(slotFlags(entry, "battle.deck" + side + ".sp[" + slots.size() + "]"));
        context.onlyFields(
            entry, "battle.deck" + side + ".sp", with(format.cardCarried(), "d", "l", "el"));
      }
      // A best-of Duel's commands are read against all four decks: a play's card is in the deck of
      // the round it is played in.
      decks.add(List.copyOf(names));
      deckLevels.add(levels.stream().mapToInt(Integer::intValue).toArray());
      slotFlags.add(slots.stream().mapToInt(Integer::intValue).toArray());
      towers.add(towers(deck, side));
      context.onlyFields(deck, "battle.deck" + side, with(format.deckCarried(), "sp", "sc"));
      accounts.add(avatar(required(battle, "avatar" + side), side, arenas));
    }
    int minimum = 0;
    if (friendlyLevel > 0) {
      // Under the Friendly adjustment the game sets every card's level, so only no minimum is
      // established.
      context.pin(battle, ReplayFormat.CARD_LEVEL_MIN_FIELD, "0");
    } else if (format.ladderEvents()) {
      minimum = headerReader.cardLevelMinimum(battle);
    }
    if (minimum >= 1) {
      // No recording holds how the game raises a negative tower level index to a minimum.
      for (int side = 0; side < 2; side++) {
        int levelIndex = battle.path("deck" + side).path("sc").path(0).path("l").asInt();
        if (levelIndex < 0) {
          context.refuse(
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
      context.refuse(
          "two sides of one account, whose commands name no side", "battle.avatarN.accountID");
    }
    if (format.inputSummary()) {
      rootReader.inputSummary(scenario, accounts);
    }
    List<ScenarioPlan.Play> plays = new ArrayList<>();
    List<ScenarioPlan.Ability> abilities = new ArrayList<>();
    List<ScenarioPlan.Pick> picks = new ArrayList<>();
    int index = 0;
    for (JsonNode command : required(scenario, "cmd")) {
      context.readCommand(
          index,
          i ->
              command(
                  command,
                  i,
                  decks,
                  deckLevels,
                  raisedLevels,
                  slotFlags,
                  accounts,
                  plays,
                  abilities,
                  picks));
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
        bestOf
            ? Integer.parseInt(header.modeHeader().get("gmt"))
            : BestOfMatch.LADDER_GAME_MODE_TYPE,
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
    return context.survey(() -> translate(scenario));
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
      context.refuse(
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
   * A best-of Duel's deck: four decks of eight cards, deck after deck. Each card's slot flags and
   * level are read as a Ladder deck's are; each deck comes with its own evolution and hero slots
   * and champion cards, which the round that deals it plays. A card may be in more than one of the
   * four decks, each time with its own level and slot flags: a play names its deck card by its
   * item's deck index ({@link #deckIndex}).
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
    for (JsonNode entry : cards) {
      names.add(replayRows.cardRow(required(entry, "d").asInt(), field).name());
    }
    mapping.put(
        "battle.deckN.sp (best-of)",
        "consumed: four decks of eight cards, deck after deck, each card with its level and slot"
            + " flags; each round plays the deck its side picks, or else the first deck not yet"
            + " played; a card may be in more than one of the four, and a play is read against its"
            + " card's entry at the deck index its item carries, where two decks hold the card"
            + " there the one whose level and slot flags the item carries");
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
    context.onlyFields(command, field, "ct", "c");
    context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "didx");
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
        context.refuse(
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
    GameRow card = replayRows.row(id, field + "[0].d");
    if (bestOf && !BEST_OF_TOWER_SELECTION.equals(card.name())) {
      context.refuse(
          "the tower selection " + card.name() + " in a best-of Duel, which no recorded Duel holds",
          field + "[0].d=" + id);
    }
    if (!BUILT_TOWER_SELECTIONS.contains(card.name())) {
      context.refuse(
          "the tower selection "
              + card.name()
              + ", "
              + UNBUILT_TOWER_SELECTIONS.getOrDefault(card.name(), "which is not modelled"),
          field + "[0].d=" + id);
    }
    format.selectionPins().forEach((name, value) -> context.pin(selection, name, value));
    context.onlyFields(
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
      context.refuse(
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
    format.avatarPins().forEach((name, value) -> context.pin(avatar, name, value));
    arenas.add(replayRows.arena(required(avatar, "arena").asInt(), field + ".arena"));
    context.onlyFields(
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
    context.onlyFields(command, field, "ct", "c");
    if (GameVersions.CLIENT_17_456_DATA.contains(tables.version())) {
      context.onlyFields(
          body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel", "drag");
      // 17.456 command 153 writes this optional input-style flag, but its battle
      // executor does not read it. It does not change a card's play: the game played 200 of its
      // 17.456.261206 replays to the same trace with every drag turned.
      if (body.has("drag") && !body.get("drag").isBoolean()) {
        throw new IllegalArgumentException(field + ".c.drag must be a boolean");
      }
    } else {
      context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel");
    }
    context.pin(body, "sid", "-1");
    int side = side(body, field, accounts);
    JsonNode item = required(body, "sel");
    context.onlyFields(item, field + ".c.sel", "os", "fs", "pd");
    GameRow card = replayRows.cardRow(required(item, "os").asInt(), field + ".c.sel.os");
    int deckIndex =
        deckIndex(
            decks.get(side),
            deckLevels.get(side),
            raisedLevels.get(side),
            slotFlags.get(side),
            card,
            item);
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
    PackedItem packedItem = new PackedItem(packed);
    int packedField = packedItem.evolutionField();
    int packedOption = packedItem.optionField();
    int packedCount = packedItem.countField();
    int packedLevel = packedItem.levelField();
    int packedCosmetic = packedItem.cosmeticField();
    int packedFlags = packedItem.slotFlagsField();
    int packedIndex = packedItem.deckIndexField();
    int packedCost = packedItem.cost();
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
              + packedItem.describe()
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
   * The deck card a play names, by its index among the side's cards as the scenario lists them. A
   * Ladder deck holds each card once. A best-of Duel's player may hold a card in more than one of
   * its four decks, and the game's play takes the card at its item's deck index in the deck its
   * side was dealt for the round: the entry is the card's at that index, and where two decks hold
   * the card there, the one whose level and slot flags the item carries. An item that names no
   * entry of its card, or none that fits, is read against the card's first entry, which the play's
   * checks then refuse.
   *
   * @param deck the side's cards by row name
   * @param levels the cards' levels as the scenario gives them
   * @param raised the cards' levels raised by the card level minimum
   * @param flags the cards' slot flags
   * @param card the card the play names
   * @param selection the play's {@code sel}, whose {@code pd} is its packed item
   * @return the entry's index among the side's cards, or -1 when the side holds no such card
   */
  private int deckIndex(
      List<String> deck,
      int[] levels,
      int[] raised,
      int[] flags,
      GameRow card,
      JsonNode selection) {
    int first = deck.indexOf(card.name());
    if (!bestOf || first < 0) {
      return first;
    }
    PackedItem item = new PackedItem(required(selection, "pd").asInt());
    int named = item.deckIndexField() - 1;
    if (named < 0 || named >= BestOfMatch.DECK_SIZE) {
      return first;
    }
    // The card's first entry at the item's index, unless one there fits the item.
    int atIndex = -1;
    int level = item.levelField() + 1;
    for (int index = named; index < deck.size(); index += BestOfMatch.DECK_SIZE) {
      if (!deck.get(index).equals(card.name())) {
        continue;
      }
      // A Mirror's item carries its level plus the level offset, which its run checks.
      if (flags[index] == item.slotFlagsField()
          && (card.bool(MIRROR_COLUMN) || levels[index] == level || raised[index] == level)) {
        return index;
      }
      if (atIndex < 0) {
        atIndex = index;
      }
    }
    return atIndex >= 0 ? atIndex : first;
  }

  /**
   * The index a play's packed item carries for a deck card: its index in the battle's deck, or, in
   * a best-of Duel, in the one of the player's four decks the entry is in.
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
   * simulator builds ({@link ReplayBattle#checkVariantItem}).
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
    PackedItem packedItem = new PackedItem(packed);
    int optionField = packedItem.optionField();
    if (optionField < 1 || optionField > variant.options().size()) {
      throw new UnsupportedScenarioException(
          "a variant play whose option field names none of its card's options",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
              + ") for "
              + card.name()
              + ", which has "
              + variant.options().size()
              + " options");
    }
    SpellVariant.Option option = variant.options().get(optionField - 1);
    if (packedItem.evolutionField() != 0
        || packedItem.countField() != 0
        || packedItem.levelField() != level - 1
        || (packedItem.cosmeticField() != 0 && !format.cosmeticCarried())
        || packedItem.slotFlagsField() != 0
        || packedItem.deckIndexField() != itemIndex(deckIndex) + 1
        || packedItem.cost() != option.cost()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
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
   * ReplayBattle#checkMirrorItem}); the parts the deck decides are checked here: the deck index,
   * the slot flags, and no option or cosmetic field. A Mirror in no slot carries no evolution or
   * count field; one in the evolution slot carries its count plus 1 and is evolved or not, as any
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
    GameRow repeated = replayRows.row(repeats.asInt(), field + ".c.sel.fs");
    PackedItem packedItem = new PackedItem(packed);
    int packedField = packedItem.evolutionField();
    int packedCount = packedItem.countField();
    // An evolution slot's Mirror carries its count plus 1 and is evolved or not, which the run
    // checks; a hero slot's carries the hero form field and no count, as any hero slot card's
    // play; any other Mirror carries neither.
    boolean fieldAllowed =
        (slots & MatchSide.EVOLUTION_SLOT) != 0
            ? (packedField == 0 || packedField == EvolutionItem.EVOLVED) && packedCount >= 1
            : packedField == ((slots & MatchSide.HERO_SLOT) != 0 ? EvolutionItem.HERO : 0)
                && packedCount == 0;
    if (!fieldAllowed
        || packedItem.optionField() != 0
        || (packedItem.cosmeticField() != 0 && !format.cosmeticCarried())
        || packedItem.slotFlagsField() != slots
        || packedItem.deckIndexField() != itemIndex(deckIndex) + 1) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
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
    context.onlyFields(command, field, "ct", "c");
    context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "cgid");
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
  static int side(JsonNode body, String field, List<int[]> accounts) {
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

  /** A card's level index under the {@value #FRIENDLY} adjustment: its rarity's tournament one. */
  private int tournamentLevelIndex(GameRow card) {
    return tables.table("rarities").row(card.string("Rarity")).intValue(TOURNAMENT_LEVEL_INDEX);
  }

  /** A card's level counted from 1 across all rarities, from its own level index. */
  private int level(int levelIndex, GameRow card) {
    GameRow rarity = tables.table("rarities").row(card.string("Rarity"));
    return levelIndex + rarity.intValue("RelativeLevel") + 1;
  }

  /** The row a replay data ID names, including retained and hashed location IDs. */
  public Optional<GameRow> find(int id) {
    return replayRows.find(id);
  }
}
