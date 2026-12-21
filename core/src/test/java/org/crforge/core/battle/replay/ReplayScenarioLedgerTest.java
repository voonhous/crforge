/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The reader's ledger ({@link ReplayScenario#mapping()}) after a successful read of each fixture of
 * {@link ReaderFixtures}: every key in the order it is first written, and every text. The texts are
 * the reader's own, held here word for word; a text the reader keeps as a constant is taken from
 * it, and the command type numbers from the tables' data version's {@link CommandTypes}, so the
 * tests hold on every data version of the client.
 *
 * <p>The every-field replay's ledger is written out in full ({@link #everyField()}); each other
 * fixture's is that ledger with the entries it reads differently, at the position the reader writes
 * them.
 */
class ReplayScenarioLedgerTest {

  private static GameTables tables;

  @TempDir Path folder;

  @BeforeAll
  static void loadTables() {
    tables = GameData.tables();
  }

  /**
   * An expected ledger: the entries in the order the reader first writes their keys. Putting an
   * entry whose key is already there replaces its text in place, as the reader's map does.
   */
  static final class Ledger {

    private final List<String> keys = new ArrayList<>();
    private final Map<String, String> texts = new LinkedHashMap<>();

    /** Adds an entry at the end, or replaces the text of a key already there, in place. */
    Ledger put(String key, String text) {
      if (!texts.containsKey(key)) {
        keys.add(key);
      }
      texts.put(key, text);
      return this;
    }

    /** Adds an entry just before another key. */
    Ledger putBefore(String next, String key, String text) {
      assertThat(keys).as("the ledger holds %s", next).contains(next).doesNotContain(key);
      keys.add(keys.indexOf(next), key);
      texts.put(key, text);
      return this;
    }

    /** Replaces the text of a key already there, in place. */
    Ledger replace(String key, String text) {
      assertThat(keys).as("the ledger holds %s", key).contains(key);
      texts.put(key, text);
      return this;
    }

    /** Removes an entry. */
    Ledger remove(String key) {
      assertThat(keys).as("the ledger holds %s", key).contains(key);
      keys.remove(key);
      texts.remove(key);
      return this;
    }

    /** The keys in order. */
    List<String> keys() {
      return List.copyOf(keys);
    }

    /** The keys written before a key, in order. */
    List<String> keysBefore(String key) {
      assertThat(keys).as("the ledger holds %s", key).contains(key);
      return List.copyOf(keys.subList(0, keys.indexOf(key)));
    }

    /** The entries in order. */
    Map<String, String> entries() {
      Map<String, String> entries = new LinkedHashMap<>();
      keys.forEach(key -> entries.put(key, texts.get(key)));
      return entries;
    }
  }

  /** Asserts a reader's ledger: first its keys in order, then every entry's text. */
  static void assertLedger(ReplayScenario reader, Ledger expected) {
    assertThat(List.copyOf(reader.mapping().keySet())).containsExactlyElementsOf(expected.keys());
    assertThat(reader.mapping()).containsExactlyEntriesOf(expected.entries());
  }

  /** The command types of the configured tables' data version. */
  private static CommandTypes commandTypes() {
    return CommandTypes.of(GameData.tables().version()).orElseThrow();
  }

  /** How the command type is read: a play or an ability command, and in a Duel a deck pick. */
  private static String commandTypeRead(boolean bestOf) {
    return "consumed: "
        + commandTypes().play()
        + ", a card play, or "
        + commandTypes().ability()
        + ", an ability command"
        + (bestOf ? ", or in a best-of Duel " + commandTypes().deckPick() + ", a deck pick" : "")
        + "; any other is unsupported. Every kind runs in the scenario's order within a tick";
  }

  /** How a deck card's tower selection rows are read, the card level minimum's part aside. */
  private static final String TOWER_LEVEL_INDEX_READ =
      "consumed: the towers' level index, minus the support rarity's RelativeLevel to its"
          + " LevelCount less 1; the princess slots' rows at the index plus the support rarity's"
          + " RelativeLevel plus 1";

  /** How a deck card's level is read, the card level minimum's part aside. */
  private static final String DECK_LEVEL_READ =
      "consumed: the card's level index, plus its rarity's RelativeLevel, plus 1; absent is level"
          + " index 0, as the game reads it";

  /** How a play's packed item is checked: the level, deck index and slot flags fields. */
  private static final String ITEM_LEVEL_CHECKED =
      "checked: the packed item's level field (bits 10..16) against the deck card's level index"
          + " plus its rarity's RelativeLevel";

  /** How a play's packed item is checked: the fields after the option and cosmetic fields. */
  private static final String ITEM_CHECKED_AS_THE_PLAY_RUNS =
      " evolution field (bits 0..3), count field (bits 7..9) and cost field (bits 28..31) against"
          + " the item the simulator builds as the play runs, and as the scenario is read for a"
          + " card outside the evolution slot: the evolution field 2 for a hero slot's card, else"
          + " 0, no count, and a plain play's cost the card row's ManaCost. A Mirror's: its deck"
          + " index and slot flags fields as above, its option and cosmetic fields 0, its"
          + " evolution and count fields as any card's of its slot (in the evolution slot its"
          + " count plus 1, in the hero slot the evolution field 2), and its level field (the"
          + " Mirror's plus the level offset) and cost (the Mirror's plus the repeated card's)"
          + " against the Mirror item the simulator builds as the play runs. A variant card's: its"
          + " deck index and level fields as above, its slot flags, evolution, count and cosmetic"
          + " fields 0, its option field one of the card's options plus 1 and its cost that"
          + " option's cost; the play runs as that option, as the game's battle plays it"
          + " (Standard1v1Battle.playVariant), and its option field, deck index field and cost"
          + " against the variant item the simulator builds as the play runs";

  /**
   * The ledger of the every-field replay ({@link Scenarios#knightWithEveryField()}): the root
   * fields, the battle header, the players' data, each side's tower selection and avatar, the card
   * level minimum, the deck cards and the commands.
   */
  static Ledger everyField() {
    return new Ledger()
        // The root fields.
        .put("rndSeed", "consumed: BattleWorld.seed, the battle stream's seed")
        .put("time", "carried: the replay's wall clock, no battle input")
        .put("endTick", "carried: the replay's last tick, where a viewer stops; no battle input")
        .put(
            "evt",
            "carried: the replay's events, each of type [1, 3, 5, 10] with the fields [coords,"
                + " id_hi, id_lo, params, ticks, type]; no battle input, any other type"
                + " unsupported")
        .put("srq", "pinned: []")
        .put("srs", "pinned: []")
        // The battle header.
        .put(
            "battle.gamemode",
            "consumed: the game mode row, Ladder or a mode played as it: Ranked1v1_NewArena,"
                + " Ranked1v1_NewArena2, each pinning gmt, lvlcap and trail to its own values, or"
                + " under an event Challenge_AllCards_EventDeck_NoSet, Showdown_Friendly, each"
                + " pinning tps to its own value")
        .put(
            "battle.location",
            "consumed: the location row, whose map must be tilemaps/tilemap.csv, the bundled"
                + " standard arena")
        .put("gmt", "pinned: 1")
        .put("plt", "pinned: 1")
        .put("tps", "pinned: 1")
        .put("t1s", "pinned: 0")
        .put("t2s", "pinned: 0")
        .put("lvlcap", "pinned: 0")
        .put("stp", "pinned: 0")
        .put("hm", "pinned: false")
        .put("trail", "pinned: 170000000")
        .put("te", "pinned: -1")
        .put("battle.arena", ReplayScenario.ARENA_CARRIED)
        .put("rrb", "pinned: false")
        .put(
            "battle.rkd",
            "carried: the Path of Legends header of a Ranked1v1_NewArena replay, matchmaking and"
                + " presentation: the battle plays the same with it as a Ladder battle")
        .put(
            "battle.seb",
            "carried: a header switch the game stores and writes back with the header, never read"
                + " in a battle; true in a challenge's replays")
        // The players' data.
        .put(
            "battle.hbd[i]",
            "consumed: Standard1v1Battle.addPlayerData, one entry per side in order, each handed"
                + " over as data that lists 1 choice, as one with no emotes listed; the fields"
                + " other than kt are carried, the emotes, skins, banner and profile, no battle"
                + " input")
        .put(
            "battle.hbd[i].kt",
            "consumed: the side's king level, counted from 1, 1 to the Common rarity's LevelCount:"
                + " the level its king row is created at")
        .put(
            "battle.hbd[i].cpl",
            "carried: the player's competitive league, a signed data id of a competitive leagues"
                + " row (labels, rank and icons), profile presentation; it may be negative and sets"
                + " no card or tower level")
        .put(
            "battle.hbd[i].non",
            "carried: the player's state in a seasonal event whose gift pick follows the battle"
                + " (counters, switches, the event's id, title key and end time), shown on the"
                + " battle's end screens; no battle input")
        .put(
            "battle.hbd[i].wsd",
            "carried: the player's state in a win streak event (the event's id, its title and a"
                + " second text, its button's file, counters and a switch); no battle input")
        .put(
            "battle.hbd[i].es",
            "consumed: the evolutions excluded from the battle, each a data id of a row the tables"
                + " hold, carried per side into the match (ScenarioPlan.excludedEvolutions): an"
                + " evolved Mirror repeats a card whose evolved row its side lists as the card"
                + " itself, as a Mirror that is not evolved repeats it; no other play reads it, a"
                + " card's own plays in an evolution slot, the Mirror's included, among them")
        // Each side's tower selection, then its avatar: side 0's, then side 1's, under the same
        // keys.
        .put("t", "pinned: 0")
        .put("battle.deckN.sc[0].c", "carried: the tower card's count and flags, no battle input")
        .put(
            "battle.deckN.sc[0].newu", "carried: the tower card's count and flags, no battle input")
        .put(
            "battle.deckN.sc[0].newf", "carried: the tower card's count and flags, no battle input")
        .put(
            "battle.deckN.sc[0].d",
            "consumed: the tower selection, a support card (table 159), whose spawn group places"
                + " the side's towers; only King_CannonTowers and King_ChefTowers and"
                + " King_KnifeTowers and King_PrincessTowers, the others unsupported")
        .put(
            "battle.deckN.sc[0].l",
            TOWER_LEVEL_INDEX_READ
                + ", or at the card level minimum when below it (a negative index under a minimum"
                + " is unsupported); the king row does not use it")
        .put("npc", "pinned: false")
        .put(
            "battle.avatarN.accountID.hi/lo",
            "consumed: names the side of a command; the low word is the player's word that joins"
                + " its deck shuffle's draw; a high word left out is 0, as the side's commands give"
                + " it")
        .put("battle.avatarN.name", "carried: presentation")
        .put("battle.avatarN.arena", ReplayScenario.AVATAR_ARENA_CARRIED)
        .put(
            "battle.avatarN.expLevel",
            "carried: the player's experience level, no battle input: the king's level is its"
                + " player data's kt")
        .put("battle.avatarN.expPoints", "carried: presentation")
        .put("battle.avatarN.totalExpPoints", "carried: presentation")
        .put("battle.avatarN.clan_name", "carried: presentation")
        .put("battle.avatarN.clan_id_hi", "carried: presentation")
        .put("battle.avatarN.clan_id_lo", "carried: presentation")
        .put("battle.avatarN.badge", "carried: presentation")
        .put("battle.avatarN.welo", "carried: presentation")
        .put("battle.avatarN.scr", "carried: presentation")
        .put("battle.avatarN.spi", "carried: presentation")
        .put("battle.avatarN.spt", "carried: presentation")
        .put("battle.avatarN.lti", "carried: presentation")
        .put("battle.avatarN.birth_date", "carried: presentation")
        .put(
            "battle.avatarN.rnk_sc",
            "carried: the player's Path of Legends score, presentation: the battle plays the same"
                + " with it as a Ladder battle")
        // The card level minimum and the deck cards, after both sides.
        .put("cardlvlmin", ReplayScenario.CARD_LEVEL_MIN_READ)
        .put(
            "battle.deckN.sp[i].d",
            "consumed: the card row, table id times a million plus row index; the deck's order"
                + " kept")
        .put(
            "battle.deckN.sp[i].l",
            DECK_LEVEL_READ
                + "; below the card level minimum the battle's deck holds it at the"
                + " minimum")
        .put(
            "battle.deckN.sp[i].el",
            "consumed: the deck card's slot flags, bit 0 the deck's evolution slot and bit 1 its"
                + " hero slot, Standard1v1Battle.startLadderMatch's slots; absent is 0, and any"
                + " other bit is unsupported")
        .put("battle.deckN.sp[i].pr", "carried: the card's cosmetics, no battle input")
        .put("battle.deckN.sp[i].sc", "carried: the card's cosmetics, no battle input")
        .put("battle.deckN.sp[i].hsc", "carried: the card's cosmetics, no battle input")
        .put("battle.deckN.hdr", "carried: no battle input")
        // The play's own pin, written as the command is read, then the commands' ledger.
        .put("sid", "pinned: -1")
        .put("cmd[i].ct", commandTypeRead(false))
        .put(
            "cmd[i].c.t",
            "consumed: the tick the command was given on, Standard1v1Battle.play's or"
                + " useAbility's given tick, which the battle builds a play's item from as the"
                + " player's client built it; one before tick 1, which a client never stamps, is"
                + " unsupported")
        .put(
            "cmd[i].c.t2",
            "consumed: the tick the command runs on, Standard1v1Battle.play's or useAbility's"
                + " tick; one other than "
                + Standard1v1Battle.PLAY_DELAY_TICKS
                + " ticks after the given tick, the delay the game runs every command at, is"
                + " unsupported")
        .put(
            "cmd[i].c.idHi/idLo",
            "consumed: the commanding side, the side whose avatar has this account id")
        .put(
            "cmd[i].c.cgid",
            "consumed (ability command only): the game object id of the unit the command names,"
                + " Standard1v1Battle.useAbility's object id; the command names no row and no play")
        .put("cmd[i].c.px/py", "consumed: the requested point in game units, as given")
        .put("cmd[i].c.sid", "pinned: -1")
        .put("cmd[i].c.sel.os", "consumed: the card row played, which must be in the deck")
        .put(
            "cmd[i].c.sel.pd",
            ITEM_LEVEL_CHECKED
                + " or, for a card below the card level minimum, against the minimum less 1, the"
                + " play running at the level field plus 1, its deck index field (bits 22..27)"
                + " against the card's deck index plus 1, its slot flags field (bits 19..21)"
                + " against the deck card's, and its option field (bits 4..6) 0, its cosmetic field"
                + " (bits 17..18) carried, the card's cosmetic, no battle input, on every play; its"
                + ITEM_CHECKED_AS_THE_PLAY_RUNS)
        .put(
            "cmd[i].c.sel.fs",
            "checked (a Mirror's play only, where it is required): the card row the item repeats,"
                + " against the card the simulator's Mirror repeats as the play runs, its side's"
                + " last card; the play runs as Standard1v1Battle.playMirror. On any other play it"
                + " is unsupported");
  }

  /** The ledger of a Ladder battle under an event: the every-field ledger with its event read. */
  static Ledger underAnEvent() {
    return everyField()
        .putBefore("gmt", "battle.event", ReplayScenario.EVENT_CARRIED)
        .replace("gmt", "pinned: " + ReplayFormat.EVENT_GAME_MODE_TYPE)
        .replace("trail", ReplayScenario.TRAIL_UNDER_EVENT)
        .replace("te", "pinned: " + ReaderFixtures.EVENT_ID);
  }

  /** The text of the battle.gamemode entry of a best-of Duel. */
  private static String bestOfGameModeRead() {
    return "consumed: a best-of Duel's row, BestOfGame with the deck selection QuadDeckPick or"
        + " WarDeckPick, which plays as it, the Ladder row's in every battle column, under the"
        + " Ladder card level adjustment or Friendly; the header read as a Ladder battle's, or a"
        + " clan war Duel's as gmt "
        + BestOfMatch.CLAN_WAR_GAME_MODE_TYPE
        + ", lvlcap 0 and trail -1";
  }

  /**
   * The ledger of a best-of Duel on the Ladder header: the Ladder replay's with the Duel's game
   * mode, its four decks and its deck pick.
   */
  static Ledger duel() {
    return everyField()
        .remove("endTick")
        .replace("battle.gamemode", bestOfGameModeRead())
        .putBefore(
            "t",
            "battle.deckN.sp (best-of)",
            "consumed: four decks of eight cards, deck after deck, each card with its level and"
                + " slot flags; each round plays the deck its side picks, or else the first deck"
                + " not yet played; a card may be in more than one of the four, and a play is read"
                + " against its card's entry at the deck index its item carries, where two decks"
                + " hold the card there the one whose level and slot flags the item carries")
        .replace("cmd[i].ct", commandTypeRead(true))
        .putBefore(
            "cmd[i].c.t",
            "cmd[i].c.didx",
            "consumed (deck pick only): the index of the deck picked among the side's four,"
                + " Standard1v1Battle.pickDeck's index, run as given: one outside the four, or one"
                + " its player's data does not list, is taken by nothing, as the game takes it");
  }

  @Test
  void writesTheEveryFieldReplaysLedgerInReadingOrder() {
    ReplayScenario reader = new ReplayScenario(tables);
    reader.translate(ReaderFixtures.everyField(tables));

    assertLedger(reader, everyField());
  }

  @Test
  void writesTheLadderReplaysLedgerAsTheEveryFieldOnesWithoutTheLastTick() {
    ReplayScenario reader = new ReplayScenario(tables);
    reader.translate(ReaderFixtures.ladder(tables));

    assertLedger(reader, everyField().remove("endTick"));
  }

  @Test
  void writesAPathOfLegendsReplaysLedgerWithItsHeaderPins() {
    ReplayScenario reader = new ReplayScenario(tables);
    reader.translate(ReaderFixtures.pathOfLegends(tables));

    assertLedger(
        reader,
        everyField()
            .replace("gmt", "pinned: 13")
            .replace("lvlcap", "pinned: 16")
            .replace("trail", "pinned: -1"));
  }

  @Test
  void writesTheEventBeforeTheHeaderPinsUnderAnEvent() {
    ReplayScenario reader = new ReplayScenario(tables);
    reader.translate(ReaderFixtures.underAnEvent(tables));

    assertLedger(reader, underAnEvent());
  }

  @Test
  void writesAChallengesLevelsAsTheFriendlyAdjustmentSetsThem() {
    ReplayScenario reader = new ReplayScenario(tables);
    reader.translate(ReaderFixtures.challenge(tables));

    assertLedger(
        reader,
        underAnEvent()
            .replace("tps", "pinned: 2")
            .replace("battle.hbd[i].kt", ReplayScenario.TOWER_LEVEL_UNDER_FRIENDLY)
            .replace("battle.deckN.sc[0].l", ReplayScenario.TOWER_LEVEL_UNDER_FRIENDLY)
            .replace("cardlvlmin", "pinned: 0")
            .replace("battle.deckN.sp[i].l", ReplayScenario.DECK_LEVEL_UNDER_FRIENDLY));
  }

  @Test
  void writesAGeneratedCasesLedgerByTheSharedShapesFields() {
    ReplayScenario reader = new ReplayScenario(tables, ScenarioShape.GENERATED);
    reader.translate(ReaderFixtures.generated(tables));

    Ledger everyField = everyField();
    Ledger expected =
        new Ledger()
            .put("rndSeed", "consumed: BattleWorld.seed, the battle stream's seed")
            .put("time", "carried: the replay's wall clock, no battle input")
            .put("evt", "pinned: []");
    for (String key :
        List.of(
            "battle.gamemode",
            "battle.location",
            "gmt",
            "plt",
            "tps",
            "t1s",
            "t2s",
            "lvlcap",
            "stp",
            "hm",
            "trail",
            "te",
            "battle.arena")) {
      expected.put(key, everyField.entries().get(key));
    }
    expected
        .put(
            "battle.hbd[i]",
            "consumed: Standard1v1Battle.addPlayerData, one entry each in order; only "
                + ReplayScenario.NO_EMOTES
                + ", whose data lists 1 choice")
        .put("t", "pinned: 0")
        .put("c", "pinned: 1")
        .put("battle.deckN.sc[0].d", everyField.entries().get("battle.deckN.sc[0].d"))
        .put("battle.deckN.sc[0].l", TOWER_LEVEL_INDEX_READ + "; the king row does not use it")
        .put("expLevel", "pinned: 1")
        .put("npc", "pinned: false")
        .put(
            "battle.avatarN.accountID.hi/lo",
            "consumed: names the side of a command; the low word is the player's word that joins"
                + " its deck shuffle's draw")
        .put("battle.avatarN.name", "carried: presentation")
        .put("battle.avatarN.arena", ReplayScenario.AVATAR_ARENA_CARRIED)
        .put("battle.deckN.sp[i].d", everyField.entries().get("battle.deckN.sp[i].d"))
        .put("battle.deckN.sp[i].l", DECK_LEVEL_READ)
        .put("battle.deckN.sp[i].el", everyField.entries().get("battle.deckN.sp[i].el"));
    for (String key :
        List.of(
            "sid",
            "cmd[i].ct",
            "cmd[i].c.t",
            "cmd[i].c.t2",
            "cmd[i].c.idHi/idLo",
            "cmd[i].c.cgid",
            "cmd[i].c.px/py",
            "cmd[i].c.sid",
            "cmd[i].c.sel.os")) {
      expected.put(key, everyField.entries().get(key));
    }
    expected
        .put(
            "cmd[i].c.sel.pd",
            ITEM_LEVEL_CHECKED
                + ", its deck index field (bits 22..27) against the card's deck index plus 1, its"
                + " slot flags field (bits 19..21) against the deck card's, and its option (bits"
                + " 4..6) and cosmetic (bits 17..18) fields 0; its"
                + ITEM_CHECKED_AS_THE_PLAY_RUNS)
        .put("cmd[i].c.sel.fs", everyField.entries().get("cmd[i].c.sel.fs"));

    assertLedger(reader, expected);
  }

  @Test
  void writesADuelsLedgerWithItsFourDecksAndItsDeckPick() throws IOException {
    GameTables duel = ReaderFixtures.withDuelRow(folder, ReplayScenario.QUAD_DECK_PICK);
    ReplayScenario reader = new ReplayScenario(duel);
    reader.translate(ReaderFixtures.duel(duel));

    assertLedger(reader, duel());
  }

  @Test
  void writesAClanWarDuelsFieldsAfterItsGameModeAndItsPickableDecksAmongThePlayersData()
      throws IOException {
    GameTables war = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    ReplayScenario reader = new ReplayScenario(war);
    reader.translate(ReaderFixtures.clanWar(war));

    String league =
        "carried (clan war Duel only): a data id of one of the first 12 rows of table "
            + ReplayScenario.CLAN_WAR_LEAGUE_TABLE
            + ", or none; no battle input";
    assertLedger(
        reader,
        duel()
            .putBefore(
                "battle.location",
                "battle.cw",
                "carried (clan war Duel only): a block with its prep switch, true or false, or no"
                    + " block; no battle input")
            .putBefore(
                "battle.location",
                "battle.wmap",
                "carried (clan war Duel only): the id of one of the 25 map items with rewards"
                    + " (ReplayScenario.CLAN_WAR_MAP_IDS), or none; no battle input")
            .putBefore("battle.location", "battle.cwl", league)
            .putBefore("battle.location", "battle.cwl2", league)
            .replace("gmt", "pinned: " + BestOfMatch.CLAN_WAR_GAME_MODE_TYPE)
            .replace("trail", "pinned: -1")
            .putBefore(
                "battle.hbd[i].es",
                "battle.hbd[i].di",
                "consumed (clan war Duel only): the decks the player may pick, by index among its"
                    + " four, each once, at least "
                    + BestOfMatch.ROUNDS
                    + ", in any order; absent is all four (BestOfMatch: a pick of a deck not"
                    + " listed is not taken, the timeout takes the first unused deck listed)"));
  }

  @Test
  void keepsAKeyWrittenTwiceAtItsFirstPositionWithItsLastText() throws IOException {
    // A Duel's game mode is written first as any mode's, then as the Duel's: the key stays before
    // the location and holds the Duel's text.
    GameTables duel = ReaderFixtures.withDuelRow(folder, ReplayScenario.QUAD_DECK_PICK);
    ReplayScenario reader = new ReplayScenario(duel);
    reader.translate(ReaderFixtures.duel(duel));
    List<String> keys = List.copyOf(reader.mapping().keySet());

    assertThat(keys.indexOf("battle.gamemode")).isEqualTo(keys.indexOf("battle.location") - 1);
    assertThat(reader.mapping().get("battle.gamemode")).isEqualTo(bestOfGameModeRead());

    // Under the Friendly adjustment the king level is written with the players' data and again
    // with each side's towers, and the towers' level index once per side and again under it:
    // each stays where it was first written and holds the Friendly text.
    ReplayScenario friendly = new ReplayScenario(tables);
    friendly.translate(ReaderFixtures.challenge(tables));
    keys = List.copyOf(friendly.mapping().keySet());

    assertThat(keys.indexOf("battle.hbd[i].kt")).isEqualTo(keys.indexOf("battle.hbd[i]") + 1);
    assertThat(keys.indexOf("battle.deckN.sc[0].l"))
        .isEqualTo(keys.indexOf("battle.deckN.sc[0].d") + 1);
    assertThat(friendly.mapping())
        .containsEntry("battle.hbd[i].kt", ReplayScenario.TOWER_LEVEL_UNDER_FRIENDLY)
        .containsEntry("battle.deckN.sc[0].l", ReplayScenario.TOWER_LEVEL_UNDER_FRIENDLY);
  }

  @Test
  void hasTheLedgerTakenBeforeAReadShowItsEntriesAfterIt() {
    ReplayScenario reader = new ReplayScenario(tables);
    Map<String, String> ledger = reader.mapping();

    assertThat(ledger).isEmpty();
    reader.translate(ReaderFixtures.everyField(tables));

    assertThat(ledger).containsExactlyEntriesOf(everyField().entries());
  }

  @Test
  void addsASecondReadOnTheSameReaderToTheFirstsLedger() {
    ReplayScenario reader = new ReplayScenario(tables);
    Map<String, String> ledger = reader.mapping();
    reader.translate(ReaderFixtures.ladder(tables));
    ObjectNode event = ReaderFixtures.underAnEvent(tables);
    reader.translate(event);

    // The keys the first read wrote keep their places and take the second read's texts; the keys
    // only the second read writes come after them, in its order.
    Ledger expected = underAnEvent().remove("endTick").remove("battle.event");
    expected
        .put("endTick", "carried: the replay's last tick, where a viewer stops; no battle input")
        .put("battle.event", ReplayScenario.EVENT_CARRIED);
    assertThat(ledger).containsExactlyEntriesOf(expected.entries());
  }
}
