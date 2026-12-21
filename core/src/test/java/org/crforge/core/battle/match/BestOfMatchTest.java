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
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.BattleRandom;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A best-of Duel up to its first round's decision: the setup with the kings only, the deck pick by
 * its timeout with no entity tick, its end with the hands dealt again from the first decks and the
 * princess towers placed, the round's timeline counted from that step, and the round's decision
 * refused.
 */
class BestOfMatchTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final int WORD0 = 3;

  private static final int WORD1 = 5;

  /** A player's four decks, deck after deck: Knights in the first, Archers in the others. */
  private static List<String> fourDecks() {
    List<String> cards = new ArrayList<>(Collections.nCopies(BestOfMatch.DECK_SIZE, "Knight"));
    cards.addAll(Collections.nCopies(3 * BestOfMatch.DECK_SIZE, "Archer"));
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
    assertThat(round.getSection()).isEqualTo(first.getSection());
    assertThat(round.getRate()).isEqualTo(first.getRate());
    assertThat(duel.getMatch().side(0).getElixir())
        .isEqualTo(ladder.getMatch().side(0).getElixir());
  }

  @Test
  @DisplayName(
      "a step that decides the round is refused: its end and the next round are not modelled")
  void aDecidedRoundIsRefused() {
    GameTables tables = GameData.tables();
    Standard1v1Battle duel = duel(tables);
    steps(duel, BestOfMatch.pickEndTick(duel.getWorld().getRecords()) + 1);
    duel.getWorld().kingTower(1).getHitPoints().setHitPoints(0);

    assertThatThrownBy(() -> duel.getBattle().step())
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("best-of Duel's round");
    assertThat(duel.getMatch().isEnded()).isFalse();
  }

  @Test
  @DisplayName("a best-of Duel is started on a battle built with its kings only")
  void aDuelNeedsABattleWithItsKingsOnly() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL);

    assertThatThrownBy(() -> battle.startBestOfMatch(fourDecks(), fourDecks(), WORD0, WORD1))
        .isInstanceOf(IllegalStateException.class);
  }
}
