/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.match;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import lombok.Getter;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleMode;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * A best-of Duel up to its first round's decision: the deck pick that opens the round, and the
 * round itself, played as a Ladder match plays.
 *
 * <p>The game plays every round of a best-of game on one battle. Each player brings four decks of
 * eight cards and, before a round, picks one of the decks not yet played. The battle is set up with
 * the kings only: no princess tower stands while the pick runs. Each side's hand is dealt at the
 * setup from its first deck, side 0 first, one draw of the battle's random source each, as a Ladder
 * match deals ({@link LadderMatch}); the kings hold the game mode's starting elixir.
 *
 * <p>The pick lasts the global DECK_PICK_TOTAL_TIME_SECONDS when nobody picks. While it runs, each
 * step's update adds 50 to the pick's time and ticks no entity: the tick counter runs, nothing else
 * moves, the elixir does not regenerate and nothing draws. The update that finds the pick's time at
 * its length ends the pick: each side takes its first unused deck, which for the first round is its
 * first deck, and its hand is dealt again from that deck, side 0 first, one draw each; then each
 * side's princess towers are placed, side 0 first, after the kings in the holder; and the round's
 * play starts in that same update, as the first step of a Ladder match: the timeline counts from
 * this step, the entities are ticked and the kings regenerate their elixir. From then on the round
 * is played as a Ladder match plays, every play gated on the battle's tick counter as Ladder's.
 *
 * <p>Refused: the round's decision. A best-of round does not end as a Ladder match ends; the battle
 * goes on to the next round, and none of it is modelled here, so the step that would end the round
 * or start its tiebreaker is refused.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Held by battles recorded for it on Duel_1v1_Party and Duel_1v1_Friendly"
            + " (duel-round-one-v1): the setup with the kings only and the hands dealt from each"
            + " side's first deck, a card left out of an opening hand telling the deck apart; the"
            + " pick by its timeout with no entity tick, no regeneration and no draw; its end"
            + " with the hands dealt again from the first deck, the princess towers placed after"
            + " the kings, and the round's first update in the same step; the timeline counted"
            + " from that step (the faster elixir from two minutes after it); a play run 20 steps"
            + " after the pick, placed under the start cooldown counted on the battle's tick"
            + " counter; plays of both sides, a Princess's volleys and two spawners through the"
            + " round. Held by a battle recorded for it and refused: a round decided at the end of"
            + " its overtime. Not modelled, and refused: every round's decision and what follows"
            + " it, a deck picked by a player's command, and a pick of any deck but the first.")
public final class BestOfMatch implements BattleMode {

  /** The global that sets how long a deck pick lasts when nobody picks, in seconds. */
  public static final String DECK_PICK_TOTAL_TIME_SECONDS = "DECK_PICK_TOTAL_TIME_SECONDS";

  /** How many decks each player brings. */
  public static final int DECKS = 4;

  /** How many cards a deck holds. */
  public static final int DECK_SIZE = 8;

  /** The round, played as a Ladder match plays from its deck pick's end. */
  @Getter private final LadderMatch round;

  /** Places each side's princess towers, side 0 first, as the pick ends. */
  private final Runnable placePrincessTowers;

  /** How long the deck pick lasts when nobody picks, in milliseconds. */
  @Getter private final int pickLengthMs;

  /** The deck pick's time: 50 more each update while it runs. */
  @Getter private int pickMs;

  /** Whether the deck pick has ended and the round's play has started. */
  @Getter private boolean picked;

  /**
   * A best-of match on a battle whose kings stand and whose hands were dealt from each side's first
   * deck.
   *
   * @param records the battle's records, whose global gives the pick's length
   * @param round the round, set up on each side's first deck
   * @param placePrincessTowers places each side's princess towers, side 0 first
   */
  public BestOfMatch(BattleRecords records, LadderMatch round, Runnable placePrincessTowers) {
    this.round = round;
    this.placePrincessTowers = placePrincessTowers;
    this.pickLengthMs = records.globalNumber(DECK_PICK_TOTAL_TIME_SECONDS) * 1000;
    checkArgument(pickLengthMs >= 1, () -> "a deck pick of " + pickLengthMs + " ms");
  }

  /**
   * The battle tick of the step the deck pick ends on when nobody picks: the update of every step
   * before it adds 50 to the pick's time.
   *
   * @param records the battle's records
   */
  public static int pickEndTick(BattleRecords records) {
    return records.globalNumber(DECK_PICK_TOTAL_TIME_SECONDS) * 1000 / Battle.STEP_MS;
  }

  @Override
  public boolean isOver() {
    return round.isOver();
  }

  /** The head of a step: once the round plays, a round decided since the last step is refused. */
  @Override
  public void beforeCommands(Battle battle) {
    if (picked) {
      refuseDecided(battle);
      round.beforeCommands(battle);
    }
  }

  /**
   * The update: while the pick runs, 50 more on its time and no entity tick; the update that finds
   * its time at its length ends it - the hands dealt again from the first decks, the princess
   * towers placed, the round's play started at this tick - and goes on as the round's update.
   */
  @Override
  public boolean update(Battle battle) {
    if (!picked) {
      if (pickMs < pickLengthMs) {
        pickMs += Battle.STEP_MS;
        return false;
      }
      picked = true;
      round.dealAgain();
      placePrincessTowers.run();
      round.startRound(battle.getTick());
    }
    return round.update(battle);
  }

  /** The tail of a step: once the round plays, a round the tick decided is refused. */
  @Override
  public void afterTick(Battle battle, boolean ticked) {
    if (picked) {
      refuseDecided(battle);
      round.afterTick(battle, ticked);
    }
  }

  /**
   * Refuses the round's decision: a best-of round decided by a fallen king, by overtime's crown or
   * by the time goes on to the next round, which is not modelled.
   */
  private void refuseDecided(Battle battle) {
    if (round.isDecided()) {
      throw new UnsupportedOperationException(
          "the end of a best-of Duel's round, decided at battle tick "
              + battle.getTick()
              + ": the round's close, the next round and the series are not modelled");
    }
  }
}
