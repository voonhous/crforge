/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;
import static org.crforge.core.battle.replay.ReplayScenario.BUILT_TOWER_SELECTIONS;
import static org.crforge.core.battle.replay.ReplayScenario.DECK_LEVEL_UNDER_FRIENDLY;
import static org.crforge.core.battle.replay.ReplayScenario.GENERATED_KING_LEVEL;
import static org.crforge.core.battle.replay.ReplayScenario.IDS_PER_TABLE;
import static org.crforge.core.battle.replay.ReplayScenario.KING_LEVEL;
import static org.crforge.core.battle.replay.ReplayScenario.SUPPORT_RARITIES;
import static org.crforge.core.battle.replay.ReplayScenario.TOURNAMENT_LEVEL_INDEX;
import static org.crforge.core.battle.replay.ReplayScenario.TOWER_LEVEL_UNDER_FRIENDLY;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * The reader of a replay's decks ({@code battle.deckN}), for a {@link ReplayScenario}: each side's
 * cards with their levels and slot flags, its tower selection, and in a best-of Duel its four
 * decks. It gives back each side's deck ({@link Deck}). After both sides it decides whether the
 * card level minimum is read and refuses a negative tower level index under one ({@link #minimum}),
 * raises the cards' levels to it ({@link #raise}) and writes the deck cards' ledger lines ({@link
 * #writeLedger}); the tower selection's lines are written as each side's towers are read. It holds
 * the tables (a level is read against the rarities), the replay format, the kind of scenario (a
 * generated case's king level), the rows the data ids name and the reading's context, which its
 * ledger lines and refusals go to.
 *
 * <p>It is called at two points of {@link ReplayScenario#translate}: {@link #read} for each side,
 * right before that side's avatar, side 0 first; then, after both sides' decks and avatars, {@link
 * #minimum}, {@link #raise} and {@link #writeLedger}, in that order, so that the minimum's ledger
 * line and refusals come after the sides' lines and the deck cards' lines after the minimum's, as
 * they always have.
 */
final class DeckReader {

  /** The table of the tower selections, the support cards. */
  private static final int SUPPORT_CARD_TABLE = 159;

  /** What the simulator does not model of each other tower selection, by support card. */
  private static final Map<String, String> UNBUILT_TOWER_SELECTIONS =
      Map.of(
          "GoblinQueen_SpawnAbility",
          "the Goblin Queen's towers, a selection the game data marks not in use");

  /** The tower selection a best-of Duel is read with, the only one recorded in a Duel. */
  private static final String BEST_OF_TOWER_SELECTION = "King_PrincessTowers";

  /** The slot flags the simulator models: the evolution slot and the hero slot. */
  private static final int MODELLED_SLOT_FLAGS = MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT;

  /** The game tables: the rarities and the support rarities. */
  private final GameTables tables;

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it calls this reader.
   */
  private final ReplayFormat format;

  /** The kind of scenario read: a replay or a generated case, whose king levels differ. */
  private final ScenarioShape shape;

  /** The rows the scenario's data ids name ({@link ReplayRows}): the cards' and the towers'. */
  private final ReplayRows replayRows;

  /** The reading's context, which the decks' ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * Each side's king level, counted from 1, from its player data, in a format that gives it there;
   * else empty. Set from the players' data as it was read ({@link PlayerData#kingLevels}) at the
   * start of each read.
   */
  private List<Integer> kingLevels = List.of();

  /**
   * The level the scenario's kings and towers stand at under the {@value ReplayScenario#FRIENDLY}
   * card level adjustment ({@link BattleHeaderReader#friendlyLevel()}), or 0 under any other. Set
   * from the battle header at the start of each read ({@link BattleHeader#friendlyLevel}).
   */
  private int friendlyLevel;

  /**
   * Whether the scenario's game mode is a best-of Duel ({@link BattleHeader#bestOf}), set from the
   * battle header at the start of each read.
   */
  private boolean bestOf;

  /**
   * @param tables the game tables the replay is read against
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param shape the kind of scenario read
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the decks' ledger lines and refusals go to
   */
  DeckReader(
      GameTables tables,
      ReplayFormat format,
      ScenarioShape shape,
      ReplayRows replayRows,
      ReadingContext context) {
    this.tables = tables;
    this.format = format;
    this.shape = shape;
    this.replayRows = replayRows;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * Reads one side's deck: in a best-of Duel its four decks first ({@link #bestOfDeck}), then each
   * card with its level and slot flags, the towers ({@link #towers}) and the deck's known fields.
   *
   * @param battle the scenario's {@code battle}
   * @param side the side, 0 or 1
   * @param header the battle header as it was read: the Friendly level and whether the game mode is
   *     a best-of Duel
   * @param playerData the players' data as it was read: the king levels
   * @return the side's deck
   */
  Deck read(JsonNode battle, int side, BattleHeader header, PlayerData playerData) {
    friendlyLevel = header.friendlyLevel();
    bestOf = header.bestOf();
    kingLevels = playerData.kingLevels();
    JsonNode deck = required(battle, "deck" + side);
    List<String> pickDeck = List.of();
    if (bestOf) {
      pickDeck = bestOfDeck(deck, side);
    }
    List<String> names = new ArrayList<>();
    List<Integer> levels = new ArrayList<>();
    List<Integer> slots = new ArrayList<>();
    for (JsonNode entry : required(deck, "sp")) {
      GameRow card = replayRows.cardRow(required(entry, "d").asInt(), "battle.deck" + side + ".sp");
      names.add(card.name());
      levels.add(
          level(friendlyLevel > 0 ? tournamentLevelIndex(card) : deckLevelIndex(entry), card));
      slots.add(slotFlags(entry, "battle.deck" + side + ".sp[" + slots.size() + "]"));
      context.onlyFields(
          entry, "battle.deck" + side + ".sp", with(format.cardCarried(), "d", "l", "el"));
    }
    // A best-of Duel's commands are read against all four decks: a play's card is in the deck of
    // the round it is played in.
    List<String> cards = List.copyOf(names);
    int[] cardLevels = levels.stream().mapToInt(Integer::intValue).toArray();
    int[] cardSlotFlags = slots.stream().mapToInt(Integer::intValue).toArray();
    Standard1v1Battle.Towers sideTowers = towers(deck, side);
    context.onlyFields(deck, "battle.deck" + side, with(format.deckCarried(), "sp", "sc"));
    return new Deck(cards, cardLevels, cardSlotFlags, sideTowers, pickDeck);
  }

  /**
   * The card level minimum, read after both sides' decks and avatars: under the {@value
   * ReplayScenario#FRIENDLY} adjustment only none is established, in a format that reads Ladder
   * battles under an event the battle header's reader reads it ({@link
   * BattleHeaderReader#cardLevelMinimum}), and in any other format there is none. A negative tower
   * level index under a minimum is refused.
   *
   * @param battle the scenario's {@code battle}
   * @param headerReader the battle header's reader, which reads the minimum
   * @return the minimum, 0 for none
   */
  int minimum(JsonNode battle, BattleHeaderReader headerReader) {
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
    return minimum;
  }

  /**
   * Each side's card levels raised by the card level minimum, never lowered.
   *
   * @param deckLevels each side's card levels as the scenario gives them
   * @param minimum the card level minimum, 0 for none
   * @return each side's card levels as the battle's deck holds them
   */
  static List<int[]> raise(List<int[]> deckLevels, int minimum) {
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
    return raisedLevels;
  }

  /**
   * Writes the deck cards' ledger lines, after the card level minimum's: the card, its level, its
   * slot flags and the format's carried fields of a card and of a deck.
   */
  void writeLedger() {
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
      GameRow card = replayRows.cardRow(required(entry, "d").asInt(), field);
      if (names.contains(card.name())) {
        context.refuse(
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
   * gives one, else in a generated case at {@link ReplayScenario#GENERATED_KING_LEVEL}, one below
   * its first level, and in a replay read by 14.593.1's fields at the avatar's level, {@link
   * ReplayScenario#KING_LEVEL}, whatever the selection and its level index are.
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
   * A card's level index under the {@value ReplayScenario#FRIENDLY} adjustment: its rarity's
   * tournament one.
   */
  private int tournamentLevelIndex(GameRow card) {
    return tables.table("rarities").row(card.string("Rarity")).intValue(TOURNAMENT_LEVEL_INDEX);
  }

  /** A card's level counted from 1 across all rarities, from its own level index. */
  private int level(int levelIndex, GameRow card) {
    GameRow rarity = tables.table("rarities").row(card.string("Rarity"));
    return levelIndex + rarity.intValue("RelativeLevel") + 1;
  }
}
