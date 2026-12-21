/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The order of the reader's checks: one survey ({@link ReplayScenario#survey}) of a replay with
 * many things wrong lists every refusal, feature and input, in the order the reader meets them.
 * Each case holds one section's order (the root fields, the battle header, the game mode, the
 * players' data, the two sides, the commands) or the order of the sections; the refusals' words are
 * the reader's own, and a number they take from the tables is read from the tables.
 */
class ReplayScenarioRefusalOrderTest {

  private static GameTables tables;

  @TempDir Path folder;

  @BeforeAll
  static void loadTables() {
    tables = GameData.tables();
  }

  /** A refusal of a value other than the one a field is pinned to. */
  private static ReplayScenario.Refusal pinned(String field, String expected, String value) {
    return new ReplayScenario.Refusal(
        "a value of " + field + " other than " + expected + ", which has no production input",
        field + "=" + value);
  }

  /** A refusal of a field the mapping does not know. */
  private static ReplayScenario.Refusal unknown(String where, String name) {
    return new ReplayScenario.Refusal(
        "the field " + name + ", which has no mapping", where + "." + name);
  }

  /** A command type that is none of the tables' data version's. */
  private static int noCommandType() {
    CommandTypes types = CommandTypes.of(tables.version()).orElseThrow();
    return Math.max(types.play(), Math.max(types.ability(), types.deckPick())) + 1;
  }

  @Test
  void readsTheRootFieldsCaptureBlockFirstThenEventsPinsAndUnknownFields() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    scenario.put("zz", 1);
    scenario.putArray("srq").add(1);
    scenario.putArray("srs").add(2);
    ObjectNode event = (ObjectNode) scenario.path("evt").get(0);
    event.put("zz", 1);
    event.put("type", 2);
    scenario.putObject(ReplayCapture.FIELD).put("zz", 1).put(ReplayCapture.CONTENT_SHA, 5);

    assertThat(new ReplayScenario(tables).survey(scenario))
        .containsExactly(
            unknown(ReplayCapture.FIELD, "zz"),
            new ReplayScenario.Refusal(
                "a capture block field that is not a string",
                ReplayCapture.FIELD + "." + ReplayCapture.CONTENT_SHA + "=5"),
            new ReplayScenario.Refusal(
                "a capture block that names no " + ReplayCapture.CLIENT_VERSION,
                ReplayCapture.FIELD + "." + ReplayCapture.CLIENT_VERSION),
            unknown("evt[0]", "zz"),
            new ReplayScenario.Refusal(
                "an event of a type other than [1, 3, 5, 10], whose effect on the battle is not"
                    + " established",
                "evt[0].type=2"),
            pinned("srq", "[]", "[1]"),
            pinned("srs", "[]", "[2]"),
            unknown("$", "zz"));
  }

  @Test
  void readsTheBattleHeadersUnknownFieldsThenTheClanWarFieldsThenItsPinsInOrder() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    battle.put("rrb", true).put("te", 5).put("trail", 1).put("hm", true).put("stp", 1);
    battle.put("lvlcap", 1).put("t2s", 1).put("t1s", 1).put("tps", 2).put("plt", 2).put("gmt", 2);
    battle.putObject("cw").put("prep", false);
    battle.put("zz", 1);

    assertThat(new ReplayScenario(tables).survey(scenario))
        .containsExactly(
            unknown("battle", "zz"),
            new ReplayScenario.Refusal(
                "the clan war field cw on a game mode other than a clan war Duel, which no recorded"
                    + " battle holds",
                "battle.cw={\"prep\":false}"),
            pinned("gmt", "1", "2"),
            pinned("plt", "1", "2"),
            pinned("tps", "1", "2"),
            pinned("t1s", "0", "1"),
            pinned("t2s", "0", "1"),
            pinned("lvlcap", "0", "1"),
            pinned("stp", "0", "1"),
            pinned("hm", "false", "true"),
            pinned("trail", "170000000", "1"),
            pinned("te", "-1", "5"),
            pinned("rrb", "false", "true"));
  }

  @Test
  void readsAnEventBeforeTheHeaderPinsItSets() {
    ObjectNode scenario = ReaderFixtures.underAnEvent(tables);
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    ((ObjectNode) battle.path(ReplayFormat.EVENT_FIELD)).remove("id");
    battle.put("gmt", 1);

    assertThat(new ReplayScenario(tables).survey(scenario))
        .containsExactly(
            new ReplayScenario.Refusal(
                "an event with no id",
                "battle." + ReplayFormat.EVENT_FIELD + "=" + battle.path(ReplayFormat.EVENT_FIELD)),
            pinned("gmt", ReplayFormat.EVENT_GAME_MODE_TYPE, "1"),
            pinned("te", "an event id", String.valueOf(ReaderFixtures.EVENT_ID)));
  }

  @Test
  void readsABestOfRowsDeckSelectionColumnsAdjustmentAndEventInOrderThenTheEventsHeader()
      throws IOException {
    String selection = "Pick";
    GameTables duel =
        ReaderFixtures.withDuelRow(
            folder,
            columns ->
                columns
                    .put(ReplayScenario.DECK_SELECTION, selection)
                    .put("TripleElixir", true)
                    .put("CardLevelAdjustment", "Tournament"));
    ObjectNode scenario = ReaderFixtures.putEvent(ReaderFixtures.duel(duel));
    String input = "battle.gamemode=" + ReaderFixtures.gameMode(duel, ReaderFixtures.DUEL);
    String mode = ReaderFixtures.DUEL;

    assertThat(new ReplayScenario(duel).survey(scenario))
        .containsExactly(
            new ReplayScenario.Refusal(
                "the best-of game mode "
                    + mode
                    + ", whose deck selection "
                    + selection
                    + " is not modelled: only QuadDeckPick and WarDeckPick",
                input),
            new ReplayScenario.Refusal(
                "the game mode " + mode + ", whose TripleElixir differs from the Ladder row's",
                input),
            new ReplayScenario.Refusal(
                "the best-of game mode "
                    + mode
                    + " under the card level adjustment Tournament, whose levels in a Duel are not"
                    + " established",
                input),
            new ReplayScenario.Refusal("the best-of game mode " + mode + " under an event", input),
            new ReplayScenario.Refusal(
                "the game mode " + mode + " under an event, whose header there is not established",
                input),
            new ReplayScenario.Refusal(
                "an event on a game mode whose deck selection is "
                    + selection
                    + ", whose draft reads the event",
                input));
  }

  @Test
  void readsAnEventModesEventThenItsColumnsThenItsAdjustment() throws IOException {
    GameTables altered =
        GameData.altered(
            folder,
            ReplayScenario.GAME_MODES,
            rows ->
                ((ObjectNode) rows.path(ReaderFixtures.CHALLENGE).path("columns"))
                    .put("TripleElixir", true)
                    .put("CardLevelAdjustment", "Tournament"));
    ObjectNode scenario = ReaderFixtures.challenge(altered);
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    battle.remove(ReplayFormat.EVENT_FIELD);
    battle.put("gmt", 1).put("tps", 1).put("te", -1).put("trail", 170_000_000);
    String input = "battle.gamemode=" + ReaderFixtures.gameMode(altered, ReaderFixtures.CHALLENGE);
    String mode = ReaderFixtures.CHALLENGE;

    assertThat(new ReplayScenario(altered).survey(scenario))
        .containsExactly(
            new ReplayScenario.Refusal(
                "the game mode " + mode + " without an event, whose header is not established",
                input),
            new ReplayScenario.Refusal(
                "the game mode " + mode + ", whose TripleElixir differs from the Ladder row's",
                input),
            new ReplayScenario.Refusal(
                "the game mode "
                    + mode
                    + " under the card level adjustment Tournament, whose levels under an event are"
                    + " not established",
                input));
  }

  @Test
  void readsEachPlayersDataFieldByFieldSide0BeforeSide1() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ObjectNode first = (ObjectNode) scenario.at("/battle/hbd/0");
    first.put("zz", 1);
    // Written in the other order: the reader reads the two pins in its own.
    first.put("rgptwhr", 0).put("rgptwhl", 0);
    first.put(ReplayFormat.EXCLUDED_EVOLUTIONS_FIELD, 5);
    first.put(ReplayFormat.PLAYER_EVENT_FIELD, 5);
    first.putObject(ReplayFormat.WIN_STREAK_FIELD).put("zz", 1);
    first.put(ReplayFormat.COMPETITIVE_LEAGUE_FIELD, "a league");
    first.put(ReplayFormat.KING_LEVEL_FIELD, 0);
    int levelCount = tables.table(ReplayScenario.RARITIES).row("Common").intValue("LevelCount");
    ((ObjectNode) scenario.at("/battle/hbd/1")).put(ReplayFormat.KING_LEVEL_FIELD, levelCount + 1);
    String kingLevel =
        "a king level outside the " + levelCount + " levels of the king's Common rarity";

    assertThat(new ReplayScenario(tables).survey(scenario))
        .containsExactly(
            unknown("battle.hbd[0]", "zz"),
            pinned("battle.hbd[0].rgptwhl", "-1", "0"),
            pinned("battle.hbd[0].rgptwhr", "-1", "0"),
            new ReplayScenario.Refusal(
                "excluded evolutions that are not a list of data ids", "battle.hbd[0].es=5"),
            new ReplayScenario.Refusal(
                "a player's event block that is not an object", "battle.hbd[0].non"),
            unknown("battle.hbd[0].wsd", "zz"),
            new ReplayScenario.Refusal(
                "a competitive league reference that is not a signed data id", "battle.hbd[0].cpl"),
            new ReplayScenario.Refusal(kingLevel, "battle.hbd[0].kt=0"),
            new ReplayScenario.Refusal(kingLevel, "battle.hbd[1].kt=" + (levelCount + 1)));
  }

  @Test
  void readsSide0sDeckCardsTowersDeckAndAvatarBeforeSide1s() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    for (int side = 0; side < 2; side++) {
      ObjectNode deck = (ObjectNode) scenario.at("/battle/deck" + side);
      ((ObjectNode) deck.at("/sp/0")).put("el", 4);
      ((ObjectNode) deck.at("/sp/1")).put("zz", 1);
      ((ObjectNode) deck.at("/sc/0")).put("t", 1).put("zz", 1).put("l", 1000);
      deck.put("zz", 1);
      ((ObjectNode) scenario.at("/battle/avatar" + side))
          .put("npc", true)
          .put("arena", 1)
          .put("zz", 1);
    }
    GameRow rarity =
        tables
            .table(ReplayScenario.SUPPORT_RARITIES)
            .row(tables.table("support_cards").row("King_PrincessTowers").string("Rarity"));
    String towerLevel =
        "a tower level index outside "
            + -rarity.intValue("RelativeLevel")
            + " to "
            + (rarity.intValue("LevelCount") - 1)
            + ", the levels from the first of the selection's rarity "
            + rarity.name();

    List<ReplayScenario.Refusal> expected = new ArrayList<>();
    for (int side = 0; side < 2; side++) {
      String deck = "battle.deck" + side;
      expected.add(
          new ReplayScenario.Refusal(
              "slot flags other than the evolution slot ("
                  + MatchSide.EVOLUTION_SLOT
                  + ") and the hero slot ("
                  + MatchSide.HERO_SLOT
                  + "), which the simulator has no input for",
              deck + ".sp[0].el=4"));
      expected.add(unknown(deck + ".sp", "zz"));
      expected.add(pinned("t", "0", "1"));
      expected.add(unknown(deck + ".sc[0]", "zz"));
      expected.add(new ReplayScenario.Refusal(towerLevel, deck + ".sc[0].l=1000"));
      expected.add(unknown(deck, "zz"));
      expected.add(pinned("npc", "false", "true"));
      expected.add(
          new ReplayScenario.Refusal(
              "a player's arena that is no row of the " + ScenarioWriter.ARENAS + " table",
              "battle.avatar" + side + ".arena=1"));
      expected.add(unknown("battle.avatar" + side, "zz"));
    }
    assertThat(new ReplayScenario(tables).survey(scenario)).containsExactlyElementsOf(expected);
  }

  @Test
  void readsAGeneratedCasesTowerSelectionPinsThenItsAvatarPinsSideBySide() {
    ObjectNode scenario = ReaderFixtures.generated(tables);
    ((ObjectNode) scenario.at("/battle/deck0/sc/0")).put("c", 0);
    ((ObjectNode) scenario.at("/battle/avatar0")).put("npc", true);
    ((ObjectNode) scenario.at("/battle/deck1/sc/0")).put("t", 1);
    ((ObjectNode) scenario.at("/battle/avatar1")).put("expLevel", 2);

    assertThat(new ReplayScenario(tables, ScenarioShape.GENERATED).survey(scenario))
        .containsExactly(
            pinned("c", "1", "0"),
            pinned("npc", "false", "true"),
            pinned("t", "0", "1"),
            pinned("expLevel", "1", "2"));
  }

  @Test
  void readsEachCommandInOrderGoingOnFromOneItCannotRead() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ArrayNode commands = (ArrayNode) scenario.path("cmd");
    ObjectNode play = (ObjectNode) commands.get(0);
    // cmd[0]: a type of no command; cmd[1]: a play with a field of its own and another sid;
    // cmd[2]: a play of a card in no deck; cmd[3]: an ability command given on tick 0 and run on
    // the same tick; cmd[4]: a play run 5 ticks after it was given.
    commands.removeAll();
    ObjectNode noType = play.deepCopy().put("ct", noCommandType());
    commands.add(noType);
    ObjectNode sid = play.deepCopy();
    ((ObjectNode) sid.path("c")).put("zz", 1).put("sid", 0);
    commands.add(sid);
    ObjectNode absent = play.deepCopy();
    ((ObjectNode) absent.at("/c/sel")).put("os", Scenarios.MIRROR);
    commands.add(absent);
    Scenarios.addAbility(commands, 0, 1, 5000006);
    ((ObjectNode) commands.at("/3/c")).put("t", 0).put("t2", 0);
    ObjectNode late = play.deepCopy();
    ((ObjectNode) late.path("c")).put("t2", late.at("/c/t").asInt() + 5);
    commands.add(late);
    int given = late.at("/c/t").asInt();

    assertThat(new ReplayScenario(tables).survey(scenario))
        .containsExactly(
            new ReplayScenario.Refusal("the command type " + noCommandType(), "cmd[0].ct"),
            unknown("cmd[1].c", "zz"),
            pinned("sid", "-1", "0"),
            new ReplayScenario.Refusal(
                "cmd[2] plays "
                    + ScenarioItems.row(tables, Scenarios.MIRROR).name()
                    + ", which is not in side 0's deck",
                "cmd[2]"),
            new ReplayScenario.Refusal(
                "a command given before tick 1, which a player's client never stamps",
                "cmd[3].c.t=0"),
            new ReplayScenario.Refusal(
                "a command run 5 ticks after it was given, where the game runs every command "
                    + Standard1v1Battle.PLAY_DELAY_TICKS
                    + " ticks after, which no battle of the game holds",
                "cmd[4].c.t=" + given + ", cmd[4].c.t2=" + (given + 5)));
  }

  @Test
  void readsTheSectionsInOrderRootHeaderPlayersDataSidesLevelMinimumAccountsSummaryCommands() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ObjectNode battle = (ObjectNode) scenario.path("battle");
    // Written last section first: the reader reads them in its own order.
    ((ObjectNode) scenario.at("/cmd/0")).put("ct", noCommandType());
    scenario.put("input_summary", 5);
    ((ObjectNode) battle.path("avatar1")).put("accountID.lo", 1);
    battle.put(ReplayFormat.CARD_LEVEL_MIN_FIELD, -1);
    ((ObjectNode) battle.path("avatar1")).put("npc", true);
    ((ObjectNode) battle.path("avatar0")).put("npc", true);
    ((ObjectNode) battle.at("/hbd/0")).put(ReplayFormat.KING_LEVEL_FIELD, 0);
    battle.put("gmt", 2);
    scenario.putArray("srq").add(1);
    int levelCount = tables.table(ReplayScenario.RARITIES).row("Common").intValue("LevelCount");

    List<ReplayScenario.Refusal> refusals = new ReplayScenario(tables).survey(scenario);

    assertThat(refusals)
        .containsExactly(
            pinned("srq", "[]", "[1]"),
            pinned("gmt", "1", "2"),
            new ReplayScenario.Refusal(
                "a king level outside the " + levelCount + " levels of the king's Common rarity",
                "battle.hbd[0].kt=0"),
            pinned("npc", "false", "true"),
            pinned("npc", "false", "true"),
            new ReplayScenario.Refusal(
                "a card level minimum that is not a level",
                ReplayFormat.CARD_LEVEL_MIN_FIELD + "=-1"),
            new ReplayScenario.Refusal(
                "two sides of one account, whose commands name no side",
                "battle.avatarN.accountID"),
            new ReplayScenario.Refusal("an input summary that is not a list", "input_summary=5"),
            new ReplayScenario.Refusal("the command type " + noCommandType(), "cmd[0].ct"));
    // Translating the same replay stops at the first.
    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessage(refusals.get(0).feature() + ": " + refusals.get(0).input());
  }

  @Test
  void endsTheSurveyAtARefusalThatLeavesNothingToReadOnWithListingItLast() {
    // A field the reading needs, missing: the reading stops there.
    ObjectNode noLocation = ReaderFixtures.everyField(tables);
    noLocation.putArray("srq").add(1);
    ((ObjectNode) noLocation.path("battle")).remove("location");

    assertThat(new ReplayScenario(tables).survey(noLocation))
        .containsExactly(
            pinned("srq", "[]", "[1]"),
            new ReplayScenario.Refusal("the scenario has no location", "the reading stops here"));

    // Players' data of another shape than one entry a side: thrown, not listed and read on.
    ObjectNode threeEntries = ReaderFixtures.everyField(tables);
    threeEntries.putArray("srq").add(1);
    ArrayNode data = (ArrayNode) threeEntries.at("/battle/hbd");
    data.add(data.get(0).deepCopy());
    ((ObjectNode) threeEntries.at("/battle/avatar0")).put("npc", true);

    assertThat(new ReplayScenario(tables).survey(threeEntries))
        .containsExactly(
            pinned("srq", "[]", "[1]"),
            new ReplayScenario.Refusal(
                "players' data of 3 entries, not one per side", "battle.hbd"));
  }
}
