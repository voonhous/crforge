/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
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
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How a best-of Duel's scenario is read: a game mode row written for the test, the Ladder row's
 * columns with the best-of switch and a deck selection; four decks of eight cards and four tower
 * selections a side; the first deck the battle's deck; and the refusals.
 */
class ReplayScenarioBestOfTest {

  /** The game modes table's id: a row's data id is it times a million plus the row's index. */
  private static final int GAME_MODE_TABLE = 72;

  private static final String DUEL = "TestBestOfDuel";

  @TempDir Path folder;

  /** The tables with a best-of row written from the Ladder row's columns, edited. */
  private GameTables withDuelRow(Consumer<ObjectNode> edit) throws IOException {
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
   * The Knight scenario as a Duel on the written row: each side's deck and tower selection four
   * times over, each deck after the first of cards of its own ({@link #ownCards}), the play given
   * just after the deck pick's end.
   */
  private static ObjectNode duel(GameTables tables) {
    ObjectNode scenario = ScenarioItems.fitted(Scenarios.knight(), tables);
    ObjectNode battle = (ObjectNode) scenario.get("battle");
    battle.put(
        "gamemode",
        GAME_MODE_TABLE * ReplayScenario.IDS_PER_TABLE
            + tables.table(ReplayScenario.GAME_MODES).row(DUEL).index());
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
    putGiven(scenario, BestOfMatch.pickEndTick(new BattleRecords(tables)) + 1);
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
      GameTable table = cardTable(tables, id);
      String rarity = ScenarioItems.row(tables, id).string("Rarity");
      int next = id;
      for (GameRow row : table.rows()) {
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

  /** Gives the scenario's first command on a tick, to run the game's delay later. */
  private static void putGiven(ObjectNode scenario, int given) {
    ObjectNode command = (ObjectNode) scenario.get("cmd").get(0).get("c");
    int delay = command.get("t2").asInt() - command.get("t").asInt();
    command.put("t", given);
    command.put("t2", given + delay);
  }

  @Test
  @DisplayName(
      "a best-of row of the quad deck pick is read with four decks a side; the battle's deck is"
          + " each side's first")
  void readsFourDecksAndPlaysTheFirst() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.bestOf()).isTrue();
    List<String> cards = new ArrayList<>();
    for (JsonNode entry : scenario.at("/battle/deck0/sp")) {
      cards.add(ScenarioItems.row(tables, entry.get("d").asInt()).name());
    }
    assertThat(plan.pickDecks().get(0)).containsExactlyElementsOf(cards);
    assertThat(plan.decks().get(0))
        .containsExactlyElementsOf(cards.subList(0, BestOfMatch.DECK_SIZE));
    assertThat(plan.deckLevels().get(0)).hasSize(BestOfMatch.DECK_SIZE);
    assertThat(plan.plays()).hasSize(1);
  }

  @Test
  @DisplayName(
      "a Duel's scenario is not written as a replay, no replay of a Duel being established")
  void doesNotWriteADuel() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ScenarioPlan plan = new ReplayScenario(tables).translate(duel(tables));

    assertThatThrownBy(() -> new ScenarioWriter(tables).write(plan))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("best-of Duel");
  }

  @Test
  @DisplayName("a Ladder scenario has no pick decks")
  void aLadderScenarioIsNoDuel() {
    GameTables tables = GameData.tables();
    ScenarioPlan plan =
        new ReplayScenario(tables).translate(ScenarioItems.fitted(Scenarios.knight(), tables));

    assertThat(plan.bestOf()).isFalse();
    assertThat(plan.pickDecks()).isEmpty();
  }

  @Test
  @DisplayName("a best-of row of another deck selection is refused, naming it")
  void refusesAnotherDeckSelection() throws IOException {
    GameTables tables = withDuelRow(columns -> columns.put(ReplayScenario.DECK_SELECTION, "Pick"));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("deck selection Pick");
  }

  /** The tables with the written best-of row on a clan war's deck selection. */
  private GameTables withClanWarRow() throws IOException {
    return withDuelRow(
        columns -> columns.put(ReplayScenario.DECK_SELECTION, ReplayScenario.WAR_DECK_PICK));
  }

  /**
   * The Duel scenario with a clan war Duel's header: its game mode type, trail -1 and the clan war
   * fields, a valid id in each.
   */
  private static ObjectNode clanWar(GameTables tables) {
    ObjectNode scenario = duel(tables);
    ObjectNode battle = (ObjectNode) scenario.get("battle");
    battle.put("gmt", BestOfMatch.CLAN_WAR_GAME_MODE_TYPE);
    battle.put("trail", -1);
    battle.putObject("cw").put("prep", false);
    battle.put("wmap", ReplayScenario.CLAN_WAR_MAP_IDS.iterator().next());
    int league = ReplayScenario.CLAN_WAR_LEAGUE_TABLE * ReplayScenario.IDS_PER_TABLE;
    battle.put("cwl", league);
    battle.put("cwl2", league + 1);
    return scenario;
  }

  /** Gives a side's player data the decks it may pick. */
  private static void putPickable(ObjectNode scenario, int side, int... decks) {
    ArrayNode list = ((ObjectNode) scenario.at("/battle/hbd/" + side)).putArray("di");
    for (int deck : decks) {
      list.add(deck);
    }
  }

  @Test
  @DisplayName(
      "a clan war Duel is read as a best-of Duel on its header's game mode type, with the clan war"
          + " fields carried, or left out, and the decks each player's data lists as the ones it may"
          + " pick, all four where it lists none")
  void readsAClanWarDuel() throws IOException {
    GameTables tables = withClanWarRow();
    ObjectNode scenario = clanWar(tables);
    putPickable(scenario, 0, 3, 0, 1);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.bestOf()).isTrue();
    assertThat(plan.gameModeType()).isEqualTo(BestOfMatch.CLAN_WAR_GAME_MODE_TYPE);
    assertThat(plan.pickableDecks()).containsExactly(List.of(3, 0, 1), BestOfMatch.ALL_DECKS);
    assertThat(new ReplayScenario(tables).survey(scenario)).isEmpty();
    for (String field : List.of("cw", "wmap", "cwl", "cwl2")) {
      ((ObjectNode) scenario.get("battle")).remove(field);
    }
    assertThat(new ReplayScenario(tables).survey(scenario)).isEmpty();
  }

  @Test
  @DisplayName("a Duel on the Ladder header is read on its game mode type with every deck pickable")
  void readsTheHeadersGameModeType() throws IOException {
    GameTables tables = withDuelRow(columns -> {});

    ScenarioPlan plan = new ReplayScenario(tables).translate(duel(tables));

    assertThat(plan.gameModeType()).isEqualTo(BestOfMatch.LADDER_GAME_MODE_TYPE);
    assertThat(plan.pickableDecks()).containsExactly(BestOfMatch.ALL_DECKS, BestOfMatch.ALL_DECKS);
  }

  /** The refusals' features a survey of a scenario lists, joined. */
  private static String refusals(GameTables tables, ObjectNode scenario) {
    return new ReplayScenario(tables)
        .survey(scenario).stream()
            .map(ReplayScenario.Refusal::feature)
            .reduce("", (a, b) -> a + "; " + b);
  }

  @Test
  @DisplayName(
      "a clan war Duel on the Ladder header's game mode type is refused, naming the type its row is"
          + " established on")
  void refusesAClanWarDuelOnTheLadderType() throws IOException {
    GameTables tables = withClanWarRow();
    ObjectNode scenario = clanWar(tables);
    ((ObjectNode) scenario.get("battle")).put("gmt", BestOfMatch.LADDER_GAME_MODE_TYPE);

    assertThat(refusals(tables, scenario))
        .contains("gmt other than " + BestOfMatch.CLAN_WAR_GAME_MODE_TYPE);
  }

  @Test
  @DisplayName(
      "a Duel of the quad deck pick on the clan war Duel's game mode type is refused, naming the"
          + " type its row is established on")
  void refusesADuelOnTheClanWarType() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ((ObjectNode) scenario.get("battle")).put("gmt", BestOfMatch.CLAN_WAR_GAME_MODE_TYPE);

    assertThat(refusals(tables, scenario))
        .contains("gmt other than " + BestOfMatch.LADDER_GAME_MODE_TYPE);
  }

  @Test
  @DisplayName(
      "the clan war fields and the decks a player may pick are refused on a Duel other than a"
          + " clan war Duel, no recorded battle holding them there")
  void refusesTheClanWarFieldsOnAnotherDuel() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ((ObjectNode) scenario.get("battle")).putObject("cw").put("prep", false);
    putPickable(scenario, 1, 0, 1, 2);

    assertThat(refusals(tables, scenario))
        .contains("the clan war field cw on a game mode other than a clan war Duel")
        .contains("the decks a player may pick in a best-of Duel other than a clan war Duel");
  }

  @Test
  @DisplayName(
      "a clan war Duel's decks a player may pick are refused when they are fewer than a series'"
          + " rounds, name a deck twice or one outside the four")
  void refusesPickableDecksNoRecordingHolds() throws IOException {
    GameTables tables = withClanWarRow();
    for (int[] decks : List.of(new int[] {0, 1}, new int[] {0, 0, 1}, new int[] {0, 1, 4})) {
      ObjectNode scenario = clanWar(tables);
      putPickable(scenario, 1, decks);

      assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
          .isInstanceOf(UnsupportedScenarioException.class)
          .hasMessageContaining("a player may pick");
    }
  }

  @Test
  @DisplayName(
      "a clan war Duel's map id other than those recorded, and a league id outside its table's"
          + " recorded rows, are refused")
  void refusesClanWarIdsNoRecordingHolds() throws IOException {
    GameTables tables = withClanWarRow();
    ObjectNode scenario = clanWar(tables);
    ((ObjectNode) scenario.get("battle"))
        .put("wmap", ReplayScenario.CLAN_WAR_MAP_IDS.iterator().next() + 1000);
    ((ObjectNode) scenario.get("battle"))
        .put("cwl2", (ReplayScenario.CLAN_WAR_LEAGUE_TABLE + 1) * ReplayScenario.IDS_PER_TABLE);

    assertThat(refusals(tables, scenario))
        .contains("a clan war Duel's map id other than")
        .contains("a clan war Duel's cwl2 other than");
  }

  /**
   * The reader's ledger line of a clan war Duel's {@code wmap}. The map items' table is not among
   * the tables crforge reads, so the tests below write its ids as the reader pins them.
   */
  private static final String CLAN_WAR_MAP_READ =
      "carried (clan war Duel only): the id of one of the 25 map items with rewards"
          + " (ReplayScenario.CLAN_WAR_MAP_IDS), or none; no battle input";

  /** The clan war Duel of the reader's fixtures with its {@code wmap} set to the given id. */
  private ObjectNode clanWarOnMap(GameTables tables, int mapId) {
    ObjectNode scenario = ReaderFixtures.clanWar(tables);
    ((ObjectNode) scenario.get("battle")).put("wmap", mapId);
    return scenario;
  }

  @Test
  @DisplayName(
      "a clan war Duel on the map item with rewards of the first and of the last row that has them"
          + " is read without a refusal, the map id carried with its ledger line")
  void readsAClanWarDuelOnAnyMapItemWithRewards() throws IOException {
    GameTables tables = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    for (int mapId : List.of(111000003, 111000031)) {
      ObjectNode scenario = clanWarOnMap(tables, mapId);
      ReplayScenario reader = new ReplayScenario(tables);

      ScenarioPlan plan = reader.translate(scenario);

      assertThat(plan.bestOf()).isTrue();
      assertThat(reader.mapping()).containsEntry("battle.wmap", CLAN_WAR_MAP_READ);
      assertThat(new ReplayScenario(tables).survey(scenario)).isEmpty();
    }
  }

  @Test
  @DisplayName(
      "a clan war Duel on a map item with no rewards is refused, naming the reason: the game does"
          + " not play it to the series' end")
  void refusesAMapItemWithNoRewards() throws IOException {
    GameTables tables = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    ObjectNode scenario = clanWarOnMap(tables, 111000001);
    String reason =
        "a clan war Duel's map id of a map item with no rewards, which the game does not play to"
            + " the series' end";

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo(reason);
              assertThat(e.input()).isEqualTo("battle.wmap=111000001");
            });
    assertThat(refusals(tables, scenario)).isEqualTo("; " + reason);
  }

  @Test
  @DisplayName(
      "a clan war Duel's map id past the map items' last row, or of another table, is refused,"
          + " naming the reason: no recorded clan war Duel holds it")
  void refusesAMapIdOutsideTheMapItems() throws IOException {
    GameTables tables = ReaderFixtures.withDuelRow(folder, ReplayScenario.WAR_DECK_PICK);
    int pastTheLastRow = Collections.max(ReplayScenario.CLAN_WAR_MAP_IDS) + 1;
    int ofAnotherTable = ReplayScenario.CLAN_WAR_LEAGUE_TABLE * ReplayScenario.IDS_PER_TABLE;
    String reason =
        "a clan war Duel's map id other than a map item's, which no recorded clan war Duel holds";
    for (int mapId : List.of(pastTheLastRow, ofAnotherTable)) {
      ObjectNode scenario = clanWarOnMap(tables, mapId);

      assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
          .isInstanceOf(UnsupportedScenarioException.class)
          .hasMessageContaining(reason);
      assertThat(refusals(tables, scenario)).isEqualTo("; " + reason);
    }
  }

  @Test
  @DisplayName("a best-of row that sets a battle column of its own is refused, naming the column")
  void refusesABattleColumnOfItsOwn() throws IOException {
    GameTables tables = withDuelRow(columns -> columns.put("TripleElixir", true));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("TripleElixir");
  }

  @Test
  @DisplayName("a best-of row under a card level adjustment of its own is refused")
  void refusesAnotherLevelAdjustment() throws IOException {
    GameTables tables = withDuelRow(columns -> columns.put("CardLevelAdjustment", "Tournament"));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(duel(tables)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("card level adjustment Tournament");
  }

  @Test
  @DisplayName("a Duel's deck of one deck of eight cards is refused")
  void refusesADeckOfEightCards() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ArrayNode cards = (ArrayNode) scenario.at("/battle/deck1/sp");
    while (cards.size() > BestOfMatch.DECK_SIZE) {
      cards.remove(cards.size() - 1);
    }

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("not four decks of eight");
  }

  @Test
  @DisplayName(
      "a play of a card of a later deck is read against that deck, its item carrying the card's"
          + " index in it")
  void readsAPlayOfALaterDeck() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ObjectNode body = (ObjectNode) scenario.get("cmd").get(0).get("c");
    int accountLo = body.get("idLo").asInt();
    int side = scenario.at("/battle/avatar1").path("accountID.lo").asInt() == accountLo ? 1 : 0;
    // The third card of the side's second deck.
    int deckIndex = BestOfMatch.DECK_SIZE + 2;
    int card = scenario.at("/battle/deck" + side + "/sp").get(deckIndex).get("d").asInt();
    ObjectNode item = (ObjectNode) body.get("sel");
    item.put("os", card);
    item.put(
        "pd",
        ScenarioItems.withDeckIndex(item.get("pd").asInt(), deckIndex % BestOfMatch.DECK_SIZE));
    ScenarioItems.fitted(scenario, tables);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.plays()).hasSize(1);
    assertThat(plan.plays().get(0).card()).isEqualTo(ScenarioItems.row(tables, card).name());
    assertThat(plan.decks().get(side)).doesNotContain(plan.plays().get(0).card());
  }

  @Test
  @DisplayName(
      "each of a player's four decks keeps its own slot flags: a later deck's evolution and hero"
          + " slots are read, and the battle's deck carries the first deck's")
  void readsEachDecksSlotFlags() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ArrayNode cards = (ArrayNode) scenario.at("/battle/deck0/sp");
    int evolution = BestOfMatch.DECK_SIZE + 2;
    int hero = 3 * BestOfMatch.DECK_SIZE + 1;
    ((ObjectNode) cards.get(evolution)).put("el", MatchSide.EVOLUTION_SLOT);
    ((ObjectNode) cards.get(hero)).put("el", MatchSide.HERO_SLOT);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    int[] flags = plan.pickSlotFlags().get(0);
    assertThat(flags).hasSize(BestOfMatch.DECKS * BestOfMatch.DECK_SIZE);
    for (int index = 0; index < flags.length; index++) {
      int expected =
          index == evolution ? MatchSide.EVOLUTION_SLOT : index == hero ? MatchSide.HERO_SLOT : 0;
      assertThat(flags[index]).as("deck card %d", index).isEqualTo(expected);
    }
    assertThat(plan.slotFlags().get(0)).containsOnly(0);
    assertThat(plan.pickSlotFlags().get(1)).containsOnly(0);
  }

  @Test
  @DisplayName(
      "a champion card in a later deck is read: the round that deals that deck gives the king's"
          + " champion slots over it")
  void readsAChampionCardOfALaterDeck() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    BattleRecords records = new BattleRecords(tables);
    ArrayNode cards = (ArrayNode) scenario.at("/battle/deck0/sp");
    Set<Integer> held = new HashSet<>();
    cards.forEach(entry -> held.add(entry.get("d").asInt()));
    GameTable table = cardTable(tables, cards.get(0).get("d").asInt());
    int champion = -1;
    for (GameRow row : table.rows()) {
      int id =
          (cards.get(0).get("d").asInt() / ReplayScenario.IDS_PER_TABLE)
                  * ReplayScenario.IDS_PER_TABLE
              + row.index();
      if (!held.contains(id) && records.cardChampion(row.name()) != null) {
        champion = id;
        break;
      }
    }
    assertThat(champion).as("a champion card of the first card's table").isNotNegative();
    ObjectNode entry = (ObjectNode) cards.get(2 * BestOfMatch.DECK_SIZE + 4);
    entry.put("d", champion);
    entry.put("l", 0);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.pickDecks().get(0).get(2 * BestOfMatch.DECK_SIZE + 4))
        .isEqualTo(ScenarioItems.row(tables, champion).name());
  }

  /** The side of the scenario's play, whose avatar holds the play's account. */
  private static int playSide(ObjectNode scenario, JsonNode body) {
    int accountLo = body.get("idLo").asInt();
    return scenario.at("/battle/avatar1").path("accountID.lo").asInt() == accountLo ? 1 : 0;
  }

  /**
   * Puts the card of the scenario's play into another of its side's decks as well: at a position
   * among the 32 cards, at a level index and with slot flags of its own.
   *
   * @return the entry written
   */
  private static ObjectNode shareCard(
      ObjectNode scenario, int position, int levelIndex, int slotFlags) {
    JsonNode body = scenario.get("cmd").get(0).get("c");
    int side = playSide(scenario, body);
    ObjectNode entry = (ObjectNode) scenario.at("/battle/deck" + side + "/sp").get(position);
    entry.put("d", body.at("/sel/os").asInt());
    entry.put("l", levelIndex);
    if (slotFlags != 0) {
      entry.put("el", slotFlags);
    }
    return entry;
  }

  /** The deck index the scenario's play's item carries: the card's index in its deck. */
  private static int playedIndex(ObjectNode scenario) {
    return new PackedItem(scenario.at("/cmd/0/c/sel/pd").asInt()).deckIndexField() - 1;
  }

  /** The level index of the deck card the scenario's play names in its side's first deck. */
  private static int playedLevelIndex(ObjectNode scenario) {
    JsonNode body = scenario.get("cmd").get(0).get("c");
    return scenario
        .at("/battle/deck" + playSide(scenario, body) + "/sp")
        .get(playedIndex(scenario))
        .path("l")
        .asInt();
  }

  /** Another level index of the same rarity: one below, or one above the lowest. */
  private static int otherLevelIndex(int levelIndex) {
    return levelIndex > 0 ? levelIndex - 1 : levelIndex + 1;
  }

  /** Replaces the scenario's play's item. */
  private static void putItem(ObjectNode scenario, PackedItem item) {
    ((ObjectNode) scenario.at("/cmd/0/c/sel")).put("pd", item.word());
  }

  /** The scenario's play's item as written. */
  private static PackedItem item(ObjectNode scenario) {
    return new PackedItem(scenario.at("/cmd/0/c/sel/pd").asInt());
  }

  /** Runs a translated scenario's battle to a tick, checking each play's item as it runs. */
  private static Standard1v1Battle run(GameTables tables, ScenarioPlan plan, int ticks) {
    Standard1v1Battle battle = ReplayBattle.build(tables, plan);
    int checked = 0;
    for (int tick = 0; tick < ticks; tick++) {
      battle.getBattle().step();
      checked = ReplayBattle.checkItems(battle, plan, checked);
    }
    return battle;
  }

  /** The tick by which the scenario's play has run: its run tick and a step more. */
  private static int afterPlay(ObjectNode scenario) {
    int last = 0;
    for (JsonNode command : scenario.get("cmd")) {
      last = Math.max(last, command.at("/c/t2").asInt());
    }
    return last + 2;
  }

  /**
   * A deck index in the hand of the play's side when the play is given: the scenario's battle run
   * to that tick, with a deck pick by the play's side first when one is given.
   */
  private static int inHandAtPlay(GameTables tables, ObjectNode scenario, int pickedDeck) {
    ObjectNode copy = scenario.deepCopy();
    JsonNode body = copy.get("cmd").get(0).get("c");
    int side = playSide(copy, body);
    int given = body.get("t").asInt();
    if (pickedDeck >= 0) {
      putPick(tables, copy, 5, pickedDeck);
    }
    Standard1v1Battle battle =
        ReplayBattle.build(tables, new ReplayScenario(tables).translate(copy));
    for (int tick = 0; tick < given; tick++) {
      battle.getBattle().step();
    }
    return battle.getMatch().side(side).getHand().slots()[0];
  }

  /**
   * Moves the card of the scenario's play to another index of its side's first deck, the card there
   * taking its place, and gives the play's item that index.
   */
  private static void movePlayedCard(ObjectNode scenario, int index) {
    JsonNode body = scenario.get("cmd").get(0).get("c");
    ArrayNode cards = (ArrayNode) scenario.at("/battle/deck" + playSide(scenario, body) + "/sp");
    int from = playedIndex(scenario);
    JsonNode played = cards.get(from);
    cards.set(from, cards.get(index));
    cards.set(index, played);
    putItem(scenario, item(scenario).withDeckIndexField(index + 1));
  }

  @Test
  @DisplayName(
      "a card held in two of a player's decks is read, and a play names its deck card by its"
          + " item's deck index: the round's deck card at that index is played")
  void readsACardHeldInTwoDecks() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    // The played card at an index its hand holds when the play is given.
    int index = inHandAtPlay(tables, scenario, -1);
    movePlayedCard(scenario, index);
    // The same card at another index of the second deck, at the same level.
    int other = (index + 1) % BestOfMatch.DECK_SIZE;
    shareCard(scenario, BestOfMatch.DECK_SIZE + other, playedLevelIndex(scenario), 0);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
    Standard1v1Battle battle = run(tables, plan, afterPlay(scenario));

    assertThat(battle.getPlays()).hasSize(1);
    assertThat(battle.getPlays().get(0).matchCode()).isZero();
    assertThat(battle.getPlays().get(0).evolution().index()).isEqualTo(index);
  }

  @Test
  @DisplayName(
      "of two decks holding a card at the same index, a play reads the one whose level its item"
          + " carries, and runs at that level")
  void readsTheEntryWhoseLevelTheItemCarries() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    // The played card at an index the hand dealt from the second deck holds, in both decks.
    int index = inHandAtPlay(tables, scenario, 1);
    movePlayedCard(scenario, index);
    int levelIndex = otherLevelIndex(playedLevelIndex(scenario));
    shareCard(scenario, BestOfMatch.DECK_SIZE + index, levelIndex, 0);
    GameRow card = ScenarioItems.row(tables, scenario.at("/cmd/0/c/sel/os").asInt());
    int levelField = ScenarioItems.levelField(tables, card, levelIndex);
    putItem(scenario, item(scenario).withLevelField(levelField));
    // The play's side picks its second deck, whose card the play names.
    putPick(tables, scenario, 5, 1);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
    Standard1v1Battle battle = run(tables, plan, afterPlay(scenario));

    assertThat(plan.plays().get(0).level()).isEqualTo(levelField + 1);
    assertThat(battle.getPlays()).hasSize(1);
    assertThat(battle.getPlays().get(0).matchCode()).isZero();
  }

  @Test
  @DisplayName(
      "of two decks holding a card at the same index, a play reads the one whose slot flags its"
          + " item carries, and the run checks the item against the deck dealt for the round")
  void readsTheEntryWhoseSlotFlagsTheItemCarries() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    int index = inHandAtPlay(tables, scenario, 1);
    movePlayedCard(scenario, index);
    // The same card at the same index and level of the second deck, in its evolution slot: its
    // first play carries the count field 1.
    shareCard(
        scenario,
        BestOfMatch.DECK_SIZE + index,
        playedLevelIndex(scenario),
        MatchSide.EVOLUTION_SLOT);
    // The written item carries no slot flags and no count, which the builder adds to.
    putItem(
        scenario,
        item(scenario).toBuilder().slotFlagsField(MatchSide.EVOLUTION_SLOT).countField(1).build());
    putPick(tables, scenario, 5, 1);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
    Standard1v1Battle battle = run(tables, plan, afterPlay(scenario));

    assertThat(battle.getPlays()).hasSize(1);
    assertThat(battle.getPlays().get(0).matchCode()).isZero();
    assertThat(battle.getMatch().side(plan.plays().get(0).side()).slotFlags(index))
        .isEqualTo(MatchSide.EVOLUTION_SLOT);
  }

  @Test
  @DisplayName(
      "of two decks holding a card at the same index, an item whose level neither carries is"
          + " refused")
  void refusesAnItemNoEntryFits() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    int index = playedIndex(scenario);
    int levelIndex = otherLevelIndex(playedLevelIndex(scenario));
    shareCard(scenario, BestOfMatch.DECK_SIZE + index, levelIndex, 0);
    GameRow card = ScenarioItems.row(tables, scenario.at("/cmd/0/c/sel/os").asInt());
    // A level field one past the second deck's, away from the first deck's.
    int levelField =
        ScenarioItems.levelField(tables, card, levelIndex)
            + (levelIndex < playedLevelIndex(scenario) ? -1 : 1);
    putItem(scenario, item(scenario).withLevelField(levelField));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("a play whose packed item is not one its deck card can carry");
  }

  @Test
  @DisplayName(
      "a play whose item's deck index names another card of the round's deck is refused as it"
          + " runs: the game would cycle the hand slot the index names")
  void refusesAnIndexNamingAnotherCardOfTheRoundsDeck() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    int index = playedIndex(scenario);
    int other = (index + 1) % BestOfMatch.DECK_SIZE;
    shareCard(scenario, BestOfMatch.DECK_SIZE + other, playedLevelIndex(scenario), 0);
    // The first round plays the first deck, whose card at the item's index is another card.
    putItem(scenario, item(scenario).withDeckIndexField(other + 1));

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThatThrownBy(() -> run(tables, plan, afterPlay(scenario)))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("names another card of the deck dealt for the round");
  }

  @Test
  @DisplayName(
      "a Ladder play whose item's deck index is another card's is refused as it was read, before"
          + " the battle runs")
  void aLadderPlayIsReadAsBefore() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ScenarioItems.fitted(Scenarios.knight(), tables);
    int index = playedIndex(scenario);
    putItem(scenario, item(scenario).withDeckIndexField((index + 1) % BestOfMatch.DECK_SIZE + 1));

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("a play whose packed item is not one its deck card can carry");
  }

  @Test
  @DisplayName("a Duel's tower selections that differ from deck to deck are refused")
  void refusesSelectionsThatDiffer() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    ObjectNode second = (ObjectNode) scenario.at("/battle/deck0/sc").get(1);
    second.put("l", second.get("l").asInt() + 1);

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("tower selections that differ");
  }

  /**
   * Puts a deck pick first among the scenario's commands, given by the side of the scenario's play
   * at a tick, in the form a Duel's replay gives it.
   */
  private static ObjectNode putPick(GameTables tables, ObjectNode scenario, int given, int deck) {
    JsonNode play = scenario.get("cmd").get(0).get("c");
    ObjectNode pick = JsonNodeFactory.instance.objectNode();
    pick.put("ct", pickType(tables));
    ObjectNode body = pick.putObject("c");
    body.put("didx", deck);
    body.put("idHi", play.get("idHi").asInt());
    body.put("idLo", play.get("idLo").asInt());
    body.put("t", given);
    body.put("t2", given + Standard1v1Battle.PLAY_DELAY_TICKS);
    ((ArrayNode) scenario.get("cmd")).insert(0, pick);
    return body;
  }

  /** The command type of a deck pick in the tables' data version. */
  private static int pickType(GameTables tables) {
    return CommandTypes.of(tables.version()).orElseThrow().deckPick();
  }

  @Test
  @DisplayName(
      "a Duel's deck pick is read with its side, its ticks and the index it gives, and runs in"
          + " the scenario's order with the plays")
  void readsADeckPick() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    putPick(tables, scenario, 5, 2);

    ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);

    assertThat(plan.picks()).hasSize(1);
    ScenarioPlan.Pick pick = plan.picks().get(0);
    assertThat(pick.index()).isZero();
    assertThat(pick.givenTick()).isEqualTo(5);
    assertThat(pick.runTick()).isEqualTo(5 + Standard1v1Battle.PLAY_DELAY_TICKS);
    assertThat(pick.side()).isEqualTo(plan.plays().get(0).side());
    assertThat(pick.deck()).isEqualTo(2);
    assertThat(plan.plays().get(0).index()).isEqualTo(1);
    Standard1v1Battle battle = ReplayBattle.build(tables, plan);
    for (int tick = 0; tick <= pick.runTick(); tick++) {
      battle.getBattle().step();
    }
    assertThat(battle.getMatch().side(pick.side()).deck().get(0).name())
        .isEqualTo(plan.pickDecks().get(pick.side()).get(2 * BestOfMatch.DECK_SIZE));
  }

  @Test
  @DisplayName("a deck pick with a field of its own is refused")
  void refusesAPickFieldOfItsOwn() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    putPick(tables, scenario, 5, 1).put("sel", 1);

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("sel");
  }

  @Test
  @DisplayName("a deck pick outside a best-of Duel is refused as any command type not mapped")
  void refusesAPickOutsideADuel() {
    GameTables tables = GameData.tables();
    ObjectNode scenario = ScenarioItems.fitted(Scenarios.knight(), tables);
    putPick(tables, scenario, 5, 1);

    assertThatThrownBy(() -> new ReplayScenario(tables).translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageContaining("the command type " + pickType(tables));
  }

  @Test
  @DisplayName(
      "a Duel's play given while the deck pick runs is read, and the battle refuses it as it"
          + " runs")
  void refusesAPlayGivenWhileThePickRuns() throws IOException {
    GameTables tables = withDuelRow(columns -> {});
    ObjectNode scenario = duel(tables);
    int pickEnd = BestOfMatch.pickEndTick(new BattleRecords(tables));
    putGiven(scenario, pickEnd);
    Standard1v1Battle battle =
        ReplayBattle.build(tables, new ReplayScenario(tables).translate(scenario));

    assertThatThrownBy(
            () -> {
              for (int tick = 0; tick <= pickEnd + Standard1v1Battle.PLAY_DELAY_TICKS; tick++) {
                battle.getBattle().step();
              }
            })
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("a play given while a round closes or a deck pick runs");
  }
}
