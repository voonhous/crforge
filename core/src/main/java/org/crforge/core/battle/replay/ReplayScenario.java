/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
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
   * DeckReader#friendlyLevel}, and each deck card at its rarity's {@value #TOURNAMENT_LEVEL_INDEX}.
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

  /** A player's data with no emotes listed. */
  static final String NO_EMOTES = "{\"em\":{\"oe\":[],\"de\":[]}}";

  /** How many choices the game builds such data with. */
  static final int NO_EMOTES_CHOICES = 1;

  private final GameTables tables;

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

  /**
   * The reader of the decks ({@link DeckReader}): each side's deck, read right before its avatar,
   * then after both sides the card level minimum, the raised levels and the deck cards' ledger
   * lines.
   */
  private final DeckReader deckReader;

  /** The reader of the avatars ({@link AvatarReader}): each side's, read right after its deck. */
  private final AvatarReader avatarReader;

  /**
   * The reader of the commands ({@link CommandReader}): each command, read after both sides' decks
   * and avatars, then after the last the commands' ledger lines.
   */
  private final CommandReader commandReader;

  /**
   * The fields of the tables' data version's replays that differ from version to version ({@link
   * ReplayFormat#orShared}), or of its generated cases ({@link ReplayFormat#generated}); null for a
   * generated case of a version whose generated cases' fields are not established.
   */
  private final ReplayFormat format;

  /** The kind of scenario read: a replay or a generated case. */
  private final ScenarioShape shape;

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
    BattleRecords records = new BattleRecords(tables);
    this.shape = shape;
    this.format =
        shape == ScenarioShape.GENERATED
            ? ReplayFormat.generated(tables.version()).orElse(null)
            : ReplayFormat.orShared(tables.version());
    // A null format is never read: translate refuses the scenario before it calls the readers.
    this.rootReader = new RootReader(tables, format, context);
    this.headerReader = new BattleHeaderReader(tables, records, format, replayRows, context);
    this.playerDataReader = new PlayerDataReader(tables, format, replayRows, context);
    this.deckReader = new DeckReader(tables, format, shape, replayRows, context);
    this.avatarReader = new AvatarReader(format, replayRows, context);
    this.commandReader =
        new CommandReader(tables, records, format, commandTypes, replayRows, context);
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
    // Whether the game mode is a best-of Duel, as the header was read: the side loop, the commands
    // and the plan read it.
    boolean bestOf = header.bestOf();
    PlayerData playerData = playerDataReader.read(battle, header);
    List<Integer> playerDataChoices = playerData.choices();
    // The players' data as it was read: the decks read the king levels from it, the plan the
    // other lists from these locals.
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
      // The side's deck, then its avatar: side 0 fully before side 1.
      Deck deck = deckReader.read(battle, side, header, playerData);
      if (bestOf) {
        pickDecks.add(deck.pickDeck());
      }
      decks.add(deck.cards());
      deckLevels.add(deck.levels());
      slotFlags.add(deck.slotFlags());
      towers.add(deck.towers());
      accounts.add(avatarReader.read(battle, side, arenas));
    }
    // After both sides: the card level minimum, the levels it raises, then the deck cards' lines.
    int minimum = deckReader.minimum(battle, headerReader);
    List<int[]> raisedLevels = DeckReader.raise(deckLevels, minimum);
    deckReader.writeLedger();
    if (accounts.get(0)[0] == accounts.get(1)[0] && accounts.get(0)[1] == accounts.get(1)[1]) {
      context.refuse(
          "two sides of one account, whose commands name no side", "battle.avatarN.accountID");
    }
    if (format.inputSummary()) {
      rootReader.inputSummary(scenario, accounts);
    }
    // Both sides' decks as the commands read them.
    Decks bothDecks = new Decks(decks, deckLevels, raisedLevels, slotFlags, accounts, bestOf);
    List<ScenarioPlan.Play> plays = new ArrayList<>();
    List<ScenarioPlan.Ability> abilities = new ArrayList<>();
    List<ScenarioPlan.Pick> picks = new ArrayList<>();
    int index = 0;
    for (JsonNode command : required(scenario, "cmd")) {
      context.readCommand(
          index, i -> commandReader.command(command, i, bothDecks, plays, abilities, picks));
      index++;
    }
    commandReader.writeLedger(bestOf);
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

  /** The row a replay data ID names, including retained and hashed location IDs. */
  public Optional<GameRow> find(int id) {
    return replayRows.find(id);
  }
}
