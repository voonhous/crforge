/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.match;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.BattleRandom;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.unit.ChampionController;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A best-of Duel through its rounds: the setup with the kings only, the deck pick by its timeout
 * with no entity tick, its end with the hands dealt again from the first decks and the princess
 * towers placed, the round's timeline counted from that step; the round's close, the arena built
 * again and the next round's pick; the series' end after a second win and its stop; the best-of
 * tiebreaker's drain with equal and with unequal towers; and the refusal of a command while the
 * tiebreaker runs.
 */
class BestOfMatchTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final int WORD0 = 3;

  private static final int WORD1 = 5;

  /** The table of the character cards. */
  private static final String CHARACTER_CARDS = "spells_characters";

  /**
   * A player's four decks, deck after deck: Arrows in the first, Fireballs in the second, Archers
   * in the others.
   */
  private static List<String> fourDecks() {
    List<String> cards = new ArrayList<>(Collections.nCopies(BestOfMatch.DECK_SIZE, "Arrows"));
    cards.addAll(Collections.nCopies(BestOfMatch.DECK_SIZE, "Fireball"));
    cards.addAll(Collections.nCopies(2 * BestOfMatch.DECK_SIZE, "Archer"));
    return cards;
  }

  private static Standard1v1Battle duel(GameTables tables) {
    Standard1v1Battle.Towers towers =
        new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
    Standard1v1Battle battle = new Standard1v1Battle(tables, List.of(towers, towers), true, true);
    battle.getWorld().seed(1);
    battle.startBestOfMatch(fourDecks(), fourDecks(), WORD0, WORD1);
    return battle;
  }

  private static Standard1v1Battle ladder(GameTables tables) {
    Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL);
    battle.getWorld().seed(1);
    List<String> deck = fourDecks().subList(0, BestOfMatch.DECK_SIZE);
    battle.startLadderMatch(deck, deck, WORD0, WORD1);
    return battle;
  }

  private static List<TowerEntity> towers(Standard1v1Battle battle) {
    List<TowerEntity> towers = new ArrayList<>();
    for (BattleEntity entity : battle.getBattle().getHolder().entities()) {
      if (entity instanceof TowerEntity tower) {
        towers.add(tower);
      }
    }
    return towers;
  }

  private static void steps(Standard1v1Battle battle, int count) {
    for (int i = 0; i < count; i++) {
      battle.getBattle().step();
    }
  }

  @Test
  @DisplayName(
      "the battle starts with the kings only and the hands dealt from each side's first deck, one"
          + " draw each, side 0 first, as a Ladder match deals")
  void theSetupStandsTheKingsAndDealsTheFirstDecks() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = duel(tables);
    Standard1v1Battle ladder = ladder(tables);

    assertThat(towers(duel)).allMatch(tower -> tower.getData().king()).hasSize(2);
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1);
    for (int side = 0; side < 2; side++) {
      assertThat(duel.getMatch().side(side).deck()).isEqualTo(ladder.getMatch().side(side).deck());
      assertThat(duel.getMatch().side(side).getHand().toString())
          .isEqualTo(ladder.getMatch().side(side).getHand().toString());
      assertThat(duel.getMatch().shuffleDraw(side)).isEqualTo(ladder.getMatch().shuffleDraw(side));
    }
    assertThat(duel.getWorld().getRandom().getState())
        .isEqualTo(ladder.getWorld().getRandom().getState());
  }

  @Test
  @DisplayName(
      "while the deck pick runs, its DECK_PICK_TOTAL_TIME_SECONDS, no entity is ticked: the"
          + " tick counter runs, the elixir, the hands and the random source stand")
  void thePickTicksNoEntity() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = duel(tables);
    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    int elixir = duel.getMatch().side(0).getElixir();
    String hand = duel.getMatch().side(0).getHand().toString();
    int state = duel.getWorld().getRandom().getState();

    steps(duel, pickEnd);

    assertThat(duel.getBattle().getTick()).isEqualTo(pickEnd);
    BestOfMatch mode = (BestOfMatch) duel.getBattle().getMode();
    assertThat(mode.isPicked()).isFalse();
    assertThat(mode.getPickMs()).isEqualTo(mode.getPickLengthMs());
    assertThat(towers(duel)).hasSize(2);
    assertThat(duel.getMatch().side(0).getElixir()).isEqualTo(elixir);
    assertThat(duel.getMatch().side(0).getHand().toString()).isEqualTo(hand);
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(state);
    assertThat(duel.getMatch().getTimeline().getTimeMs()).isZero();
  }

  @Test
  @DisplayName(
      "the step that ends the pick deals each side's first deck again, one draw each, side 0"
          + " first, places the princess towers after the kings and plays the round's first"
          + " update, as a Ladder match's first step")
  void thePickEndDealsAgainPlacesTheTowersAndPlays() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = duel(tables);
    Standard1v1Battle ladder = ladder(tables);
    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    steps(duel, pickEnd);
    BattleRandom expected = new BattleRandom(duel.getWorld().getRandom().getState());
    int draw0 = expected.next(LadderMatch.SHUFFLE_BOUND);
    int draw1 = expected.next(LadderMatch.SHUFFLE_BOUND);

    steps(duel, 1);
    steps(ladder, 1);

    assertThat(((BestOfMatch) duel.getBattle().getMode()).isPicked()).isTrue();
    assertThat(duel.getMatch().shuffleDraw(0)).isEqualTo(draw0);
    assertThat(duel.getMatch().shuffleDraw(1)).isEqualTo(draw1);
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(expected.getState());
    int[] words = {WORD0, WORD1};
    int[] draws = {draw0, draw1};
    for (int side = 0; side < 2; side++) {
      List<Integer> order =
          DeckShuffle.order(duel.getMatch().side(side).deck(), draws[side] + words[side]);
      assertThat(duel.getMatch().side(side).getHand().slots())
          .containsExactly(order.get(0), order.get(1), order.get(2), order.get(3));
      // The round's first update regenerates the elixir as a Ladder match's first step does.
      assertThat(duel.getMatch().side(side).getElixir())
          .isEqualTo(ladder.getMatch().side(side).getElixir());
    }
    List<TowerEntity> towers = towers(duel);
    assertThat(towers).hasSize(towers(ladder).size());
    assertThat(towers.subList(0, 2)).allMatch(tower -> tower.getData().king());
    assertThat(towers.subList(2, towers.size()))
        .noneMatch(tower -> tower.getData().king())
        .extracting(TowerEntity::side)
        .containsExactly(0, 0, 1, 1);
    assertThat(towers).extracting(BattleEntity::getId).isSorted();
  }

  @Test
  @DisplayName("the round's timeline counts from the step that ends the pick")
  void theTimelineCountsFromThePickEnd() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = duel(tables);
    Standard1v1Battle ladder = ladder(tables);
    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    steps(duel, pickEnd);
    int played = 3 * pickEnd;

    steps(duel, played);
    steps(ladder, played);

    Timeline round = duel.getMatch().getTimeline();
    Timeline first = ladder.getMatch().getTimeline();
    assertThat(round.getTimeMs()).isEqualTo(first.getTimeMs());
    var world = duel.getWorld();
    assertThat(world.binding(world.kingTower(0)).expression("timeline_total_ms").getAsInt())
        .isEqualTo(first.getTimeMs());
    assertThat(round.getSection()).isEqualTo(first.getSection());
    assertThat(round.getRate()).isEqualTo(first.getRate());
    assertThat(duel.getMatch().side(0).getElixir())
        .isEqualTo(ladder.getMatch().side(0).getElixir());
  }

  private static BestOfMatch mode(Standard1v1Battle battle) {
    return (BestOfMatch) battle.getBattle().getMode();
  }

  /**
   * Plays the round's pick to its end, leaves a side's king one hit point and gives the other
   * side's spell of the round on it at the first tick a play may run: the step it hits decides.
   */
  private static void fellKingAfterThePick(Standard1v1Battle duel, int side) {
    while (!mode(duel).isPicked() || mode(duel).isRoundOver()) {
      duel.getBattle().step();
    }
    TowerEntity king = duel.getWorld().kingTower(side);
    king.getHitPoints().setHitPoints(1);
    int run = mode(duel).getPickEndTick() + Standard1v1Battle.PLAY_DELAY_TICKS + 1;
    String spell = duel.getMatch().side(1 - side).deck().get(0).name();
    duel.play(run, GameData.card(spell), LEVEL, 1 - side, king.x(), king.y(), "volley");
  }

  /**
   * Steps until the round is over and returns the deciding step's tick: the battle's tick after it
   * is the next step's.
   */
  private static int stepToTheDecision(Standard1v1Battle duel) {
    while (!mode(duel).isRoundOver()) {
      duel.getBattle().step();
    }
    return duel.getBattle().getTick() - 1;
  }

  /** Steps until the step at the given tick is the next to run. */
  private static void stepTo(Standard1v1Battle duel, int tick) {
    steps(duel, tick - duel.getBattle().getTick());
  }

  @Test
  @DisplayName(
      "the step that decides a round records it for the side with more crowns, marks it over and"
          + " goes on: no end timer, no winner on the match")
  void theDecidingStepRecordsTheRound() {
    Standard1v1Battle duel = duel(GameData.tables());
    fellKingAfterThePick(duel, 1);

    stepToTheDecision(duel);

    BestOfMatch mode = mode(duel);
    assertThat(mode.isRoundOver()).isTrue();
    assertThat(mode.roundWinners()).containsExactly(0);
    assertThat(mode.wins(0)).isEqualTo(1);
    assertThat(mode.roundCrowns(0, 0)).isGreaterThan(mode.roundCrowns(0, 1));
    assertThat(duel.getWorld().isRoundOver()).isTrue();
    assertThat(duel.getMatch().isEnded()).isFalse();
    assertThat(mode.getCloseMs()).isEqualTo(Battle.STEP_MS);
  }

  @Test
  @DisplayName(
      "from 50 steps after the decision each king's elixir is the starting elixir, and 80 steps"
          + " after it the arena is built again: the kings only, from the first ids, at full hit"
          + " points, the hands dealt from the deck just played")
  void theGapRestartsAndBuildsTheArenaAgain() {
    Standard1v1Battle duel = duel(GameData.tables());
    int starting = duel.getMatch().side(0).getElixir();
    List<Integer> kingIds = towers(duel).stream().map(BattleEntity::getId).toList();
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);

    // The step 50 after the decision still regenerates; the next sets the starting elixir.
    stepTo(duel, decision + 51);
    assertThat(duel.getMatch().side(0).getElixir()).isNotEqualTo(starting);
    assertThat(mode(duel).getRebuildCountdownMs()).isNegative();
    steps(duel, 1);
    assertThat(duel.getMatch().side(0).getElixir()).isEqualTo(starting);
    assertThat(duel.getMatch().side(1).getElixir()).isEqualTo(starting);
    assertThat(mode(duel).getRebuildCountdownMs()).isPositive();

    stepTo(duel, decision + 80);
    assertThat(mode(duel).isRoundOver()).isTrue();
    LadderMatch closed = duel.getMatch();
    steps(duel, 1);

    BestOfMatch mode = mode(duel);
    assertThat(mode.isRoundOver()).isFalse();
    assertThat(mode.isPicked()).isFalse();
    assertThat(mode.getRound()).isNotSameAs(closed).isSameAs(duel.getMatch());
    assertThat(duel.getWorld().isRoundOver()).isFalse();
    assertThat(towers(duel)).allMatch(tower -> tower.getData().king()).hasSize(2);
    assertThat(towers(duel)).extracting(BattleEntity::getId).isEqualTo(kingIds);
    assertThat(towers(duel))
        .allMatch(
            tower -> tower.getHitPoints().getHitPoints() == tower.getHitPoints().getMaximum());
    assertThat(duel.getBattle().getHolder().entities()).hasSize(2);
    for (int side = 0; side < 2; side++) {
      assertThat(duel.getMatch().side(side).deck())
          .extracting(MatchCard::name)
          .containsOnly("Arrows");
      assertThat(duel.getMatch().side(side).getElixir()).isEqualTo(starting);
    }
  }

  @Test
  @DisplayName(
      "the next round's pick ends by its timeout 300 steps after the arena is built, dealing each"
          + " side's second deck and placing the princess towers")
  void theNextPickDealsTheSecondDeck() {
    Standard1v1Battle duel = duel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);
    int pickLength = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, decision + 80 + pickLength);
    assertThat(mode(duel).isPicked()).isFalse();
    assertThat(towers(duel)).hasSize(2);

    steps(duel, 1);

    BestOfMatch mode = mode(duel);
    assertThat(mode.isPicked()).isTrue();
    assertThat(mode.getPickEndTick()).isEqualTo(decision + 80 + pickLength);
    assertThat(towers(duel)).hasSize(6);
    for (int side = 0; side < 2; side++) {
      assertThat(duel.getMatch().side(side).deck())
          .extracting(MatchCard::name)
          .containsOnly("Fireball");
    }
  }

  @Test
  @DisplayName(
      "a round that gives a side its second win is closed as any round, and 51 steps after its"
          + " decision the series ends: the match ended for the side with two wins, its end timer"
          + " started, the elixir not set back and no next arena")
  void theSecondWinEndsTheSeries() {
    Standard1v1Battle duel = duel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    stepToTheDecision(duel);
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);

    BestOfMatch mode = mode(duel);
    assertThat(mode.roundWinners()).containsExactly(0, 0);
    assertThat(mode.wins(0)).isEqualTo(BestOfMatch.WINS);
    assertThat(duel.getWorld().isRoundOver()).isTrue();
    stepTo(duel, decision + 51);
    assertThat(duel.getMatch().isEnded()).isFalse();
    assertThat(mode.isSeriesOver()).isFalse();
    int elixir = duel.getMatch().side(1).getElixir();

    steps(duel, 1);

    assertThat(mode.isSeriesOver()).isTrue();
    assertThat(duel.getMatch().isEnded()).isTrue();
    assertThat(duel.getMatch().getWinner()).isZero();
    // Started at 1 at the step's head, 50 more in its update.
    assertThat(duel.getMatch().getEndTimerMs()).isEqualTo(1 + Battle.STEP_MS);
    assertThat(duel.getMatch().side(1).getElixir()).isGreaterThanOrEqualTo(elixir);
    assertThat(duel.getWorld().isMatchEnded()).isTrue();
    assertThat(mode.getRebuildCountdownMs()).isNegative();
    assertThat(mode.isOver()).isFalse();
  }

  @Test
  @DisplayName(
      "the series' end stops the battle once its end timer reaches the best-of stop delay, the"
          + " update that reaches it ticking nothing")
  void theSeriesEndStopsAfterItsDelay() {
    Standard1v1Battle duel = duel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    stepToTheDecision(duel);
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);
    int delay =
        Math.min(duel.getWorld().getRecords().endScreenDelayMs(), BestOfMatch.STOP_DELAY_MS);
    // The end timer is 51 after step decision + 51 (1 at its head, 50 more in its update), then 50
    // more an update: the last step runs the update that takes it to the delay.
    int first = 1 + Battle.STEP_MS;
    int stop = decision + 51 + (delay - first + Battle.STEP_MS - 1) / Battle.STEP_MS;
    stepTo(duel, stop);
    assertThat(mode(duel).isOver()).isFalse();
    int elixir = duel.getMatch().side(1).getElixir();

    steps(duel, 1);

    assertThat(mode(duel).isOver()).isTrue();
    assertThat(duel.getMatch().getEndTimerMs()).isGreaterThanOrEqualTo(delay);
    assertThat(duel.getMatch().isLastTicked()).isFalse();
    assertThat(duel.getMatch().side(1).getElixir()).isEqualTo(elixir);
    int tick = duel.getBattle().getTick();
    steps(duel, 5);
    assertThat(duel.getBattle().getTick()).isEqualTo(tick);
  }

  /** Plays the round's pick to its end and then steps until the round is decided. */
  private static int stepToTheTimeUp(Standard1v1Battle duel) {
    while (!mode(duel).isPicked() || !duel.getMatch().isDecided()) {
      duel.getBattle().step();
    }
    return duel.getBattle().getTick() - 1;
  }

  /** Every princess tower's hit points, side 0's then side 1's. */
  private static List<Integer> princessHitPoints(Standard1v1Battle duel) {
    return towers(duel).stream()
        .filter(tower -> !tower.getData().king())
        .map(tower -> tower.getHitPoints().getHitPoints())
        .toList();
  }

  @Test
  @DisplayName(
      "a round whose time is up with equal crowns and equal towers goes to the best-of"
          + " tiebreaker: both sides drained alike past the tie, a wait of 50 steps once the"
          + " lowest tower is at 1, then one draw of two that drains the drawn side alone, and"
          + " the round recorded for the other side at the next step's head")
  void theTiebreakerDrawsTheSideThatFallsWhenTheTowersAreEqual() {
    Standard1v1Battle duel = duel(GameData.tables());
    stepToTheTimeUp(duel);
    assertThat(duel.getMatch().crowns(0)).isEqualTo(duel.getMatch().crowns(1));
    while (princessHitPoints(duel).get(0) > 1) {
      duel.getBattle().step();
      List<Integer> hitPoints = princessHitPoints(duel);
      assertThat(hitPoints).containsOnly(hitPoints.get(0));
    }
    assertThat(mode(duel).isRoundOver()).isFalse();
    int state = duel.getWorld().getRandom().getState();
    steps(duel, 50);
    assertThat(princessHitPoints(duel)).containsOnly(1);
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(state);
    BattleRandom expected = new BattleRandom(state);
    int drawn = expected.next(2);

    steps(duel, 1);

    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(expected.getState());
    assertThat(duel.getWorld().princessTowerCount(drawn)).isZero();
    assertThat(duel.getWorld().princessTowerCount(1 - drawn)).isEqualTo(2);
    assertThat(mode(duel).isRoundOver()).isFalse();

    steps(duel, 1);

    assertThat(mode(duel).isRoundOver()).isTrue();
    assertThat(mode(duel).roundWinners()).containsExactly(1 - drawn);
    assertThat(mode(duel).roundCrowns(0, 1 - drawn)).isEqualTo(2);
  }

  @Test
  @DisplayName(
      "with unequal towers the best-of tiebreaker drains both sides until a tower falls, with no"
          + " draw, and the next round's pick follows its close")
  void theTiebreakerDrainsUntilATowerFalls() {
    Standard1v1Battle duel = duel(GameData.tables());
    TowerEntity weak = null;
    while (!mode(duel).isPicked()) {
      duel.getBattle().step();
    }
    for (TowerEntity tower : towers(duel)) {
      if (!tower.getData().king() && tower.side() == 1) {
        weak = tower;
      }
    }
    weak.getHitPoints().setHitPoints(weak.getHitPoints().getHitPoints() - 100);
    int timeUp = stepToTheTimeUp(duel);
    int state = duel.getWorld().getRandom().getState();
    while (!mode(duel).isRoundOver()) {
      duel.getBattle().step();
    }

    int recorded = duel.getBattle().getTick() - 1;
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(state);
    assertThat(mode(duel).roundWinners()).containsExactly(0);
    assertThat(duel.getWorld().princessTowerCount(1)).isEqualTo(1);
    assertThat(recorded).isGreaterThan(timeUp + 65);

    stepTo(duel, recorded + 80 + BestOfMatch.pickEndTick(duel.getWorld().getRecords()) + 1);
    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(towers(duel)).hasSize(6);
  }

  @Test
  @DisplayName("a command run while the best-of tiebreaker runs is refused")
  void aCommandWhileTheTiebreakerRunsIsRefused() {
    Standard1v1Battle duel = duel(GameData.tables());
    int timeUp = stepToTheTimeUp(duel);
    TowerEntity king = duel.getWorld().kingTower(1);
    duel.play(timeUp + 10, GameData.card("Arrows"), LEVEL, 0, king.x(), king.y(), "late");

    assertThatThrownBy(() -> steps(duel, 10))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("tiebreaker");
  }

  @Test
  @DisplayName("a command run while a round closes is refused")
  void aCommandWhileTheRoundClosesIsRefused() {
    Standard1v1Battle duel = duel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);
    TowerEntity king = duel.getWorld().kingTower(1);
    duel.play(decision + 10, GameData.card("Arrows"), LEVEL, 0, king.x(), king.y(), "late");

    assertThatThrownBy(() -> steps(duel, 10))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("while a round closes or a deck pick runs");
  }

  @Test
  @DisplayName("a best-of Duel is started on a battle built with its kings only")
  void aDuelNeedsABattleWithItsKingsOnly() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL);

    assertThatThrownBy(() -> battle.startBestOfMatch(fourDecks(), fourDecks(), WORD0, WORD1))
        .isInstanceOf(IllegalStateException.class);
  }

  /**
   * A player's four decks, deck after deck, each of one card of its own: Arrows, Fireball, Archer
   * and Knight, so a side's held deck names which of the four it is.
   */
  private static List<String> fourDistinctDecks() {
    List<String> cards = new ArrayList<>();
    for (String card : List.of("Arrows", "Fireball", "Archer", "Knight")) {
      cards.addAll(Collections.nCopies(BestOfMatch.DECK_SIZE, card));
    }
    return cards;
  }

  /** The card of the deck a side holds: which of {@link #fourDistinctDecks()} it is. */
  private static String held(Standard1v1Battle duel, int side) {
    return duel.getMatch().side(side).deck().get(0).name();
  }

  private static Standard1v1Battle distinctDuel(GameTables tables) {
    Standard1v1Battle.Towers towers =
        new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
    Standard1v1Battle battle = new Standard1v1Battle(tables, List.of(towers, towers), true, true);
    battle.getWorld().seed(1);
    battle.startBestOfMatch(fourDistinctDecks(), fourDistinctDecks(), WORD0, WORD1);
    return battle;
  }

  /** Queues a side's deck pick given at a tick, to run the play delay later. */
  private static void pick(Standard1v1Battle duel, int given, int side, int index) {
    duel.pickDeck(
        given,
        given + Standard1v1Battle.PLAY_DELAY_TICKS,
        side,
        index,
        "pick" + side + "_" + given + "_" + index);
  }

  @Test
  @DisplayName(
      "a deck picked by a side's command ends that side's pick in the step it runs: its hand dealt"
          + " from the picked deck with one draw and its princess towers placed after what stands,"
          + " nothing ticked until the other side's pick ends by the timeout")
  void aPickEndsThatSidesPickAtOnce() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = distinctDuel(tables);
    pick(duel, 10, 1, 2);
    int run = 10 + Standard1v1Battle.PLAY_DELAY_TICKS;
    stepTo(duel, run);
    int elixir = duel.getMatch().side(1).getElixir();
    String hand = duel.getMatch().side(0).getHand().toString();
    BattleRandom expected = new BattleRandom(duel.getWorld().getRandom().getState());
    int draw = expected.next(LadderMatch.SHUFFLE_BOUND);

    steps(duel, 1);

    assertThat(mode(duel).isPicked()).isFalse();
    assertThat(held(duel, 1)).isEqualTo("Archer");
    assertThat(held(duel, 0)).isEqualTo("Arrows");
    assertThat(duel.getMatch().shuffleDraw(1)).isEqualTo(draw);
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(expected.getState());
    assertThat(duel.getMatch().side(0).getHand().toString()).isEqualTo(hand);
    assertThat(duel.getMatch().side(1).getElixir()).isEqualTo(elixir);
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1, 1, 1);
    assertThat(towers(duel)).extracting(BattleEntity::getId).isSorted();

    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, pickEnd);
    assertThat(mode(duel).isPicked()).isFalse();
    steps(duel, 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(mode(duel).getPickEndTick()).isEqualTo(pickEnd);
    assertThat(held(duel, 0)).isEqualTo("Arrows");
    assertThat(held(duel, 1)).isEqualTo("Archer");
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1, 1, 1, 0, 0);
  }

  @Test
  @DisplayName(
      "once both sides have picked, the round's play starts in the step of the last pick, as a"
          + " Ladder match's first step")
  void thePlayStartsInTheStepOfTheLastPick() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = distinctDuel(tables);
    Standard1v1Battle ladder = ladder(tables);
    pick(duel, 1, 0, 3);
    pick(duel, 40, 1, 1);
    int last = 40 + Standard1v1Battle.PLAY_DELAY_TICKS;
    stepTo(duel, last);
    assertThat(mode(duel).isPicked()).isFalse();
    assertThat(towers(duel)).hasSize(4);

    steps(duel, 1);
    steps(ladder, 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(mode(duel).getPickEndTick()).isEqualTo(last);
    assertThat(held(duel, 0)).isEqualTo("Knight");
    assertThat(held(duel, 1)).isEqualTo("Fireball");
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1, 0, 0, 1, 1);
    for (int side = 0; side < 2; side++) {
      assertThat(duel.getMatch().side(side).getElixir())
          .isEqualTo(ladder.getMatch().side(side).getElixir());
    }
  }

  @Test
  @DisplayName(
      "picks run in one step end side 0's pick first, whatever their order: side 0's draw first"
          + " and its towers placed first")
  void picksOfOneStepEndSideZeroFirst() {
    Standard1v1Battle duel = distinctDuel(GameData.tables());
    pick(duel, 5, 1, 1);
    pick(duel, 5, 0, 2);
    stepTo(duel, 5 + Standard1v1Battle.PLAY_DELAY_TICKS);
    BattleRandom expected = new BattleRandom(duel.getWorld().getRandom().getState());
    int draw0 = expected.next(LadderMatch.SHUFFLE_BOUND);
    int draw1 = expected.next(LadderMatch.SHUFFLE_BOUND);

    steps(duel, 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(duel.getMatch().shuffleDraw(0)).isEqualTo(draw0);
    assertThat(duel.getMatch().shuffleDraw(1)).isEqualTo(draw1);
    assertThat(held(duel, 0)).isEqualTo("Archer");
    assertThat(held(duel, 1)).isEqualTo("Fireball");
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1, 0, 0, 1, 1);
  }

  @Test
  @DisplayName(
      "a pick of an index outside the four decks, a second pick of a side and a pick run in the"
          + " round's play change nothing")
  void picksTheGameDoesNotTakeChangeNothing() {
    Standard1v1Battle duel = distinctDuel(GameData.tables());
    pick(duel, 1, 0, BestOfMatch.DECKS);
    pick(duel, 2, 0, -1);
    pick(duel, 3, 1, 3);
    pick(duel, 4, 1, 2);
    stepTo(duel, 3 + Standard1v1Battle.PLAY_DELAY_TICKS);
    int state = duel.getWorld().getRandom().getState();
    steps(duel, 1);
    assertThat(held(duel, 1)).isEqualTo("Knight");
    assertThat(duel.getWorld().getRandom().getState()).isNotEqualTo(state);
    state = duel.getWorld().getRandom().getState();
    steps(duel, 1);
    assertThat(duel.getWorld().getRandom().getState()).isEqualTo(state);
    assertThat(held(duel, 1)).isEqualTo("Knight");
    assertThat(towers(duel)).hasSize(4);

    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, pickEnd + 1);
    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(held(duel, 0)).isEqualTo("Arrows");
    pick(duel, pickEnd + 1, 0, 1);
    steps(duel, Standard1v1Battle.PLAY_DELAY_TICKS + 1);
    assertThat(held(duel, 0)).isEqualTo("Arrows");
    assertThat(towers(duel)).hasSize(6);
  }

  @Test
  @DisplayName(
      "a pick run while a round closes or in the step that builds the arena again changes"
          + " nothing; the arena is built with the hands dealt from the deck each side played, and"
          + " the next pick takes no deck a side has played: its timeout deals the first deck not"
          + " yet played")
  void theNextRoundsPickSkipsThePlayedDecks() {
    Standard1v1Battle duel = distinctDuel(GameData.tables());
    pick(duel, 1, 0, 2);
    fellKingAfterThePick(duel, 0);
    int decision = stepToTheDecision(duel);
    pick(duel, decision + 1, 1, 3);
    pick(duel, decision + 80 - Standard1v1Battle.PLAY_DELAY_TICKS, 0, 3);
    stepTo(duel, decision + 81);
    assertThat(mode(duel).isRoundOver()).isFalse();
    assertThat(mode(duel).isPicked()).isFalse();
    assertThat(towers(duel)).hasSize(2);
    assertThat(held(duel, 0)).isEqualTo("Archer");
    assertThat(held(duel, 1)).isEqualTo("Arrows");

    pick(duel, decision + 81, 0, 2);
    pick(duel, decision + 82, 1, 3);
    stepTo(duel, decision + 103);
    assertThat(held(duel, 0)).isEqualTo("Archer");
    assertThat(held(duel, 1)).isEqualTo("Knight");
    assertThat(towers(duel)).extracting(TowerEntity::side).containsExactly(0, 1, 1, 1);
    int pickLength = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, decision + 80 + pickLength + 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(held(duel, 0)).isEqualTo("Arrows");
    assertThat(held(duel, 1)).isEqualTo("Knight");
  }

  @Test
  @DisplayName(
      "a pick run from a round's restart until the step that builds the arena, which the game"
          + " takes at once, is refused")
  void refusesAPickBetweenTheRestartAndTheBuild() {
    Standard1v1Battle duel = distinctDuel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);
    pick(duel, decision + 51 - Standard1v1Battle.PLAY_DELAY_TICKS, 0, 1);
    stepTo(duel, decision + 51);

    assertThatThrownBy(() -> steps(duel, 1))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("after its round's restart and before the arena is built again");
  }

  /**
   * The first card of the tables' character cards whose play summons a champion: a deck holding it
   * gives the king's champion slots a champion to follow.
   */
  private static String championCard(GameTables tables) {
    BattleRecords records = new BattleRecords(tables);
    for (GameRow row : tables.table(CHARACTER_CARDS).rows()) {
      if (records.cardChampion(row.name()) != null) {
        return row.name();
      }
    }
    throw new IllegalStateException("the tables hold no champion card");
  }

  @Test
  @DisplayName(
      "the step that ends both picks gives each king's champion slots again over the deck its"
          + " side's pick dealt: a champion card of a later deck is followed from the round's"
          + " start, and a deck of none leaves both slots empty")
  void thePickEndGivesTheChampionSlotsOverTheDealtDeck() {
    GameTables tables = GameData.tables();
    String champion = championCard(tables);
    List<String> decks = fourDistinctDecks();
    decks.set(BestOfMatch.DECK_SIZE + 3, champion);
    Standard1v1Battle.Towers towers =
        new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
    Standard1v1Battle duel = new Standard1v1Battle(tables, List.of(towers, towers), true, true);
    duel.getWorld().seed(1);
    duel.startBestOfMatch(decks, fourDistinctDecks(), WORD0, WORD1);
    // The setup's pass went over each side's first deck, which holds no champion card.
    assertThat(duel.getWorld().kingTower(0).championSlot(1).getChampion()).isNull();
    pick(duel, 10, 0, 1);
    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, pickEnd);
    assertThat(mode(duel).isPicked()).isFalse();
    assertThat(duel.getWorld().kingTower(0).championSlot(1).getChampion()).isNull();

    steps(duel, 1);

    assertThat(mode(duel).isPicked()).isTrue();
    ChampionController slot = duel.getWorld().kingTower(0).championSlot(1);
    assertThat(slot.getChampion().name())
        .isEqualTo(duel.getWorld().getRecords().cardChampion(champion).name());
    assertThat(slot.getDeckIndex()).isEqualTo(3);
    assertThat(duel.getWorld().kingTower(0).championSlot(2).getChampion()).isNull();
    for (int number = 1; number <= 2; number++) {
      assertThat(duel.getWorld().kingTower(1).championSlot(number).getChampion()).isNull();
    }
  }

  @Test
  @DisplayName(
      "each deck a pick deals comes with its own slot flags: before the pick's end the side holds"
          + " its first deck's, after it the picked deck's")
  void aPickedDeckComesWithItsOwnSlotFlags() {
    GameTables tables = GameData.tables();
    List<String> decks = fourDistinctDecks();
    int[] flags = new int[decks.size()];
    // The fourth deck: one Knight, in its evolution slot, and Fireballs.
    int fourth = 3 * BestOfMatch.DECK_SIZE;
    for (int index = fourth + 1; index < decks.size(); index++) {
      decks.set(index, "Fireball");
    }
    flags[fourth] = MatchSide.EVOLUTION_SLOT;
    Standard1v1Battle.Towers towers =
        new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
    Standard1v1Battle duel = new Standard1v1Battle(tables, List.of(towers, towers), true, true);
    duel.getWorld().seed(1);
    duel.startBestOfMatch(decks, fourDistinctDecks(), WORD0, WORD1, flags, new int[decks.size()]);
    assertThat(duel.getMatch().side(0).slotFlags(0)).isZero();
    pick(duel, 10, 0, 3);
    stepTo(duel, 10 + Standard1v1Battle.PLAY_DELAY_TICKS);

    steps(duel, 1);

    assertThat(held(duel, 0)).isEqualTo("Knight");
    assertThat(duel.getMatch().side(0).slotFlags(0)).isEqualTo(MatchSide.EVOLUTION_SLOT);
    for (int index = 1; index < BestOfMatch.DECK_SIZE; index++) {
      assertThat(duel.getMatch().side(0).slotFlags(index)).isZero();
    }
    assertThat(duel.getMatch().side(0).evolutionCount(0)).isZero();
  }

  @Test
  @DisplayName(
      "the arena built again for the next round sets the round up anew: every evolution count at"
          + " 0 and no last played card, whatever the round before played")
  void theArenaBuiltAgainStartsTheCountsAndTheLastCardAgain() {
    Standard1v1Battle duel = distinctDuel(GameData.tables());
    fellKingAfterThePick(duel, 1);
    LadderMatch first = duel.getMatch();
    int decision = stepToTheDecision(duel);
    // Side 0's spell that felled the king is its round's last played card.
    assertThat(first.side(0).lastPlayed()).isNotNull();
    stepTo(duel, decision + 81);

    assertThat(duel.getMatch()).isNotSameAs(first);
    for (int side = 0; side < 2; side++) {
      assertThat(duel.getMatch().side(side).lastPlayed()).isNull();
      for (int index = 0; index < BestOfMatch.DECK_SIZE; index++) {
        assertThat(duel.getMatch().side(side).evolutionCount(index)).isZero();
      }
    }
  }

  /** A Duel of {@link #fourDistinctDecks()} on a header's game mode type and pickable decks. */
  private static Standard1v1Battle clanWarDuel(
      GameTables tables, int gameModeType, List<Integer> pickable0, List<Integer> pickable1) {
    Standard1v1Battle.Towers towers =
        new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
    Standard1v1Battle battle = new Standard1v1Battle(tables, List.of(towers, towers), true, true);
    battle.getWorld().seed(1);
    int cards = BestOfMatch.DECKS * BestOfMatch.DECK_SIZE;
    battle.startBestOfMatch(
        fourDistinctDecks(),
        fourDistinctDecks(),
        WORD0,
        WORD1,
        new int[cards],
        new int[cards],
        gameModeType,
        List.of(pickable0, pickable1));
    return battle;
  }

  /** Plays two rounds each won by side 0 by a fallen king; returns the second's deciding step. */
  private static int secondWin(Standard1v1Battle duel) {
    fellKingAfterThePick(duel, 1);
    stepToTheDecision(duel);
    fellKingAfterThePick(duel, 1);
    return stepToTheDecision(duel);
  }

  @Test
  @DisplayName(
      "a battle on the clan war Duel's game mode type draws twice from the battle's random source"
          + " in the step that ends the series, and nowhere else; on the Ladder header's game mode"
          + " type it draws nothing there")
  void theClanWarSeriesEndDrawsTwice() {
    GameTables tables = GameData.tables();
    Standard1v1Battle clanWar =
        clanWarDuel(
            tables,
            BestOfMatch.CLAN_WAR_GAME_MODE_TYPE,
            BestOfMatch.ALL_DECKS,
            BestOfMatch.ALL_DECKS);
    Standard1v1Battle party =
        clanWarDuel(
            tables,
            BestOfMatch.LADDER_GAME_MODE_TYPE,
            BestOfMatch.ALL_DECKS,
            BestOfMatch.ALL_DECKS);
    int decision = secondWin(clanWar);
    assertThat(secondWin(party)).isEqualTo(decision);
    stepTo(clanWar, decision + 51);
    stepTo(party, decision + 51);
    assertThat(clanWar.getWorld().getRandom().getState())
        .isEqualTo(party.getWorld().getRandom().getState());
    assertThat(mode(clanWar).isSeriesOver()).isFalse();

    steps(clanWar, 1);
    steps(party, 1);

    assertThat(mode(clanWar).isSeriesOver()).isTrue();
    assertThat(mode(party).isSeriesOver()).isTrue();
    BattleRandom expected = new BattleRandom(party.getWorld().getRandom().getState());
    expected.next(LadderMatch.FINISH_DRAW_RANGE);
    expected.next(LadderMatch.FINISH_DRAW_RANGE);
    assertThat(clanWar.getWorld().getRandom().getState()).isEqualTo(expected.getState());
    int state = clanWar.getWorld().getRandom().getState();
    steps(clanWar, 5);
    assertThat(clanWar.getWorld().getRandom().getState()).isEqualTo(state);
  }

  @Test
  @DisplayName(
      "a side whose data lists the decks it may pick has a pick of another deck not taken, its"
          + " pick running on to the timeout, which takes the side's first unused deck it lists,"
          + " in this round and the next")
  void aPickOutsideTheListedDecksIsNotTaken() {
    Standard1v1Battle duel =
        clanWarDuel(
            GameData.tables(),
            BestOfMatch.CLAN_WAR_GAME_MODE_TYPE,
            List.of(3, 1, 2),
            List.of(0, 2, 3));
    pick(duel, 5, 0, 0);
    stepTo(duel, 5 + Standard1v1Battle.PLAY_DELAY_TICKS + 1);
    assertThat(towers(duel)).hasSize(2);
    assertThat(held(duel, 0)).isEqualTo("Arrows");

    int pickEnd = BestOfMatch.pickEndTick(duel.getWorld().getRecords());
    stepTo(duel, pickEnd + 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(mode(duel).getPickEndTick()).isEqualTo(pickEnd);
    assertThat(held(duel, 0)).isEqualTo("Fireball");
    assertThat(held(duel, 1)).isEqualTo("Arrows");

    fellKingAfterThePick(duel, 1);
    int decision = stepToTheDecision(duel);
    pick(duel, decision + 81, 1, 1);
    stepTo(duel, decision + 80 + pickEnd + 1);

    assertThat(mode(duel).isPicked()).isTrue();
    assertThat(held(duel, 0)).isEqualTo("Archer");
    assertThat(held(duel, 1)).isEqualTo("Archer");
  }

  @Test
  @DisplayName(
      "pickable decks that name a deck twice, one outside the four or fewer than a series' rounds"
          + " are refused")
  void refusesPickableDecksNoSeriesCanUse() {
    for (List<Integer> pickable : List.of(List.of(0, 1), List.of(0, 0, 1), List.of(0, 1, 4))) {
      Standard1v1Battle.Towers towers =
          new Standard1v1Battle.Towers(Standard1v1Battle.PRINCESS_TOWERS, LEVEL, LEVEL);
      Standard1v1Battle battle =
          new Standard1v1Battle(GameData.tables(), List.of(towers, towers), true, true);
      int cards = BestOfMatch.DECKS * BestOfMatch.DECK_SIZE;

      assertThatThrownBy(
              () ->
                  battle.startBestOfMatch(
                      fourDistinctDecks(),
                      fourDistinctDecks(),
                      WORD0,
                      WORD1,
                      new int[cards],
                      new int[cards],
                      BestOfMatch.CLAN_WAR_GAME_MODE_TYPE,
                      List.of(BestOfMatch.ALL_DECKS, pickable)))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("pickable decks");
    }
  }
}
