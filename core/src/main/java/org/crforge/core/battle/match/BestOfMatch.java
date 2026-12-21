/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.match;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleMode;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * A best-of Duel: the deck pick that opens each round, the round played as a Ladder match plays,
 * the round's close and the arena built again for the next round, until a side would win its second
 * round.
 *
 * <p>The game plays every round of a best-of game on one battle: the battle's tick counter and its
 * random source run on from round to round. Each player brings four decks of eight cards and,
 * before a round, picks one of the decks not yet played. The battle is set up with the kings only:
 * no princess tower stands while the pick runs. Each side's hand is dealt at the setup from its
 * first deck, side 0 first, one draw of the battle's random source each, as a Ladder match deals
 * ({@link LadderMatch}); the kings hold the game mode's starting elixir.
 *
 * <p>The pick lasts the global DECK_PICK_TOTAL_TIME_SECONDS when nobody picks. While it runs, each
 * step's update adds 50 to the pick's time and ticks no entity: the tick counter runs, nothing else
 * moves, the elixir does not regenerate and nothing draws. The update that finds the pick's time at
 * its length ends the pick: each side takes its first unused deck - its first deck for the first
 * round, its second for the second, its third for the third - and its hand is dealt again from that
 * deck, side 0 first, one draw each; then each side's princess towers are placed, side 0 first,
 * after the kings in the holder; and the round's play starts in that same update, as the first step
 * of a Ladder match: the timeline counts from this step, the entities are ticked and the kings
 * regenerate their elixir. From then on the round is played as a Ladder match plays, every play
 * gated on the battle's tick counter as Ladder's.
 *
 * <p>A round is decided as a Ladder match is: a king has fallen, overtime has seen a crown, or the
 * time is up. A best-of round does not end as a Ladder match ends - no end timer, no held attacks,
 * no winner on the match - but is closed by the step's close, which runs at the step's tail on the
 * step that decides the round, and from then at the head and the tail of every step while the round
 * stays decided. Its first run records the round in the series, the side with more crowns winning
 * it, and marks the round over: from then every ordinary hit on a crown tower is refused, as every
 * hit is once a Ladder match has ended. Each run adds 50 to the close's time; while that time is at
 * most 999 before the run, the run clears the field as a Ladder tiebreaker's clearing does and,
 * when the clearing removed or killed anything, runs the update again with its entity tick. So the
 * step that decides the round runs one more update after the clearing has queued its kills: the
 * killed units still act in it - a shot due in the next step is fired, a spawner's death spawns
 * appear - and leave at its cleanup. The clearing runs on the next steps too, about ten in all, and
 * takes what is left, the death spawns and the projectiles a removal skipped among them. The fallen
 * king's circle runs as in a Ladder match and kills its side's princess towers. Its time is the
 * battle's, not the round's: a king that falls in a later round wipes its side at once.
 *
 * <p>From the run that finds the close's time past 5000, at the head of the 51st step after the
 * decision, every run restarts the round's sides - each king's elixir set to the starting elixir -
 * and the first one sets the restart's countdown to 1500. Each step counts it down by 50 after its
 * commands; the step that takes it to 0 builds the arena again before its update, 80 steps after
 * the decision: every object leaves, every kind's id count starts again from its first id, each
 * side's king stands again at full hit points, the timeline and the hands are set up anew, and each
 * side's hand is dealt from the deck it played, side 0 first, one draw each. The round is no longer
 * over. The next round's deck pick then runs from that step's update, as the first round's runs,
 * and the round is played.
 *
 * <p>Refused: a round decided with equal crowns, which goes to the best-of tiebreaker; a round
 * whose record gives a side its second win, which ends the series; any command run from the step
 * after a round's decision until the next round's play has been open for the play delay, which
 * includes every command given while a deck pick runs; a field that holds anything but crown towers
 * once the clearing has stopped, and a restart that finds a hand not full, a refill under way or a
 * king's elixir production stopped, whose handling through the rest of the close no recorded battle
 * holds.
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
            + " round. Held by battles recorded for it on Duel_1v1_Party (duel-round-end-v1): the"
            + " close of a round decided by a fallen king, by the time with the crowns differing"
            + " and by a crown in overtime; the extra update in the deciding step, a Princess's"
            + " volley due one step later fired in it and one due a step earlier or in the step"
            + " itself fired once; a hit on a princess tower in that update refused; the"
            + " clearing's kills and removals over the next steps, a Tombstone's death spawns"
            + " among them; the elixir regenerated by every update and set to the starting elixir"
            + " from the 51st step after the decision; the arena built again 80 steps after it"
            + " with the kings only, the character and projectile ids from the first, and the"
            + " hands dealt from the deck just played, before the second and the third round; the"
            + " next pick by its timeout, the next deck dealt, the princess towers placed and the"
            + " round played, through a second and a third round; a fallen king's circle at its"
            + " full radius at once in a later round. Held by battles recorded for it and"
            + " refused: a round decided at the end of its overtime with equal crowns, and a"
            + " side's second win. Not modelled, and refused: the best-of tiebreaker, the series'"
            + " end, a deck picked by a player's command, a pick of any deck but the first unused"
            + " one, a command run while a round closes or a pick runs, and a field or hand the"
            + " close meets in a state no recorded battle holds. Not held by a recorded battle:"
            + " whether the entities are ticked between the restart and the build of the arena,"
            + " since nothing but the crown towers stands then, and the area effects' id count,"
            + " which a trace does not show.")
public final class BestOfMatch implements BattleMode {

  /** The global that sets how long a deck pick lasts when nobody picks, in seconds. */
  public static final String DECK_PICK_TOTAL_TIME_SECONDS = "DECK_PICK_TOTAL_TIME_SECONDS";

  /** How many decks each player brings. */
  public static final int DECKS = 4;

  /** How many cards a deck holds. */
  public static final int DECK_SIZE = 8;

  /** How many round wins end the series. */
  public static final int WINS = 2;

  /** The close clears the field on a run whose time before it is at most this. */
  private static final int CLEARING_UNTIL_MS = 999;

  /** The close restarts the round's sides on a run whose time before it is past this. */
  private static final int RESTART_AFTER_MS = 5000;

  /** The countdown from the first restart to the arena built for the next round. */
  private static final int REBUILD_COUNTDOWN_MS = 1500;

  /** The countdown when no restart has set it: it never reaches 0. */
  private static final int NO_COUNTDOWN = -1;

  /**
   * The arena a best-of match is played on: what the battle does when a pick ends and when the
   * arena is built for the next round.
   */
  public interface Arena {

    /** Places each side's princess towers, side 0 first, after the kings in the holder. */
    void placePrincessTowers();

    /**
     * Builds the arena for the next round: every object leaves, every kind's id count starts again,
     * each side's king is placed at full hit points, and a round is set up on the given decks, each
     * side's hand dealt from its deck, side 0 first, one draw each.
     *
     * @param decks each side's deck, by card row name
     * @return the next round
     */
    LadderMatch rebuild(List<List<String>> decks);
  }

  /** The round in play, or closing: played as a Ladder match plays from its deck pick's end. */
  @Getter private LadderMatch round;

  /** Each side's four decks of eight cards, by card row name, deck after deck. */
  private final List<List<String>> pickDecks;

  /** What the battle does as a pick ends and as the arena is built again. */
  private final Arena arena;

  /** How long the deck pick lasts when nobody picks, in milliseconds. */
  @Getter private final int pickLengthMs;

  /** The deck pick's time: 50 more each update while it runs. */
  @Getter private int pickMs;

  /** Whether the round's deck pick has ended and its play has started. */
  @Getter private boolean picked;

  /** The battle tick of the step the round's deck pick ended on, or -1 before. */
  @Getter private int pickEndTick = -1;

  /** How many rounds have been recorded in the series. */
  @Getter private int roundsPlayed;

  /** Each side's round wins. */
  private final int[] wins = new int[2];

  /** Each recorded round's winner, in order. */
  private final List<Integer> roundWinners = new ArrayList<>();

  /** Each recorded round's crowns, side 0's then side 1's, in order. */
  private final List<int[]> roundCrowns = new ArrayList<>();

  /** The close's time: 0 until the round is decided, then 50 more each run up to past 5000. */
  @Getter private int closeMs;

  /** The countdown to the arena built for the next round, 50 less each step. */
  @Getter private int rebuildCountdownMs = NO_COUNTDOWN;

  /**
   * A best-of match on a battle whose kings stand and whose hands were dealt from each side's first
   * deck.
   *
   * @param records the battle's records, whose global gives the pick's length
   * @param round the first round, set up on each side's first deck
   * @param pickDecks each side's four decks of eight cards, by card row name, deck after deck
   * @param arena what the battle does as a pick ends and as the arena is built again
   */
  public BestOfMatch(
      BattleRecords records, LadderMatch round, List<List<String>> pickDecks, Arena arena) {
    checkArgument(pickDecks.size() == 2, () -> "a best-of match has two players' decks");
    for (List<String> decks : pickDecks) {
      checkArgument(
          decks.size() == DECKS * DECK_SIZE,
          () -> "a best-of player brings " + DECKS * DECK_SIZE + " cards, not " + decks.size());
    }
    this.round = round;
    this.pickDecks = List.of(List.copyOf(pickDecks.get(0)), List.copyOf(pickDecks.get(1)));
    this.arena = arena;
    this.pickLengthMs = records.globalNumber(DECK_PICK_TOTAL_TIME_SECONDS) * 1000;
    checkArgument(pickLengthMs >= 1, () -> "a deck pick of " + pickLengthMs + " ms");
  }

  /**
   * The battle tick of the step the first round's deck pick ends on when nobody picks: the update
   * of every step before it adds 50 to the pick's time.
   *
   * @param records the battle's records
   */
  public static int pickEndTick(BattleRecords records) {
    return records.globalNumber(DECK_PICK_TOTAL_TIME_SECONDS) * 1000 / Battle.STEP_MS;
  }

  /** A side's round wins so far. */
  public int wins(int side) {
    return wins[side];
  }

  /** Each recorded round's winning side, in order. */
  public List<Integer> roundWinners() {
    return List.copyOf(roundWinners);
  }

  /**
   * A recorded round's crowns.
   *
   * @param index the round, from 0 in the order they were recorded
   * @param side 0 or 1
   */
  public int roundCrowns(int index, int side) {
    return roundCrowns.get(index)[side];
  }

  /** Whether the round in play is over: decided and closing until the arena is built again. */
  public boolean isRoundOver() {
    return closeMs > 0;
  }

  /** The battle never stops: the series' end, the one stop, is refused. */
  @Override
  public boolean isOver() {
    return false;
  }

  /**
   * The step, in the battle's place: the close at its head while the round stays decided, the
   * commands, the countdown to the next arena and the arena built when it runs out, the update with
   * its entity tick, then the close at its tail while the round is decided.
   */
  @Override
  public boolean replacesStep(Battle battle) {
    if (picked && round.isDecided()) {
      close(battle);
    }
    if (battle.hasDueCommands() && !commandsOpen(battle.getTick())) {
      throw new UnsupportedOperationException(
          "a command run at battle tick "
              + battle.getTick()
              + " of a best-of Duel, while "
              + (isRoundOver() || !picked ? "a round closes or a deck pick runs" : "a pick's play")
              + " opens: a deck picked by a player's command and a play given while a round closes"
              + " or a deck pick runs are not modelled");
    }
    battle.runCommands();
    rebuildCountdownMs -= Battle.STEP_MS;
    if (rebuildCountdownMs == 0) {
      rebuild();
    }
    boolean ticked = battle.runUpdate();
    if (picked) {
      round.afterUpdate(ticked);
      if (round.isDecided()) {
        close(battle);
      }
    }
    return true;
  }

  /**
   * Whether a command may run at a tick: in a round's play, from the first step after its pick's
   * end plus the play delay - a command given before the pick ended, while the pick ran, is not -
   * until the round is decided.
   */
  private boolean commandsOpen(int tick) {
    return picked && !isRoundOver() && tick > pickEndTick + Standard1v1Battle.PLAY_DELAY_TICKS;
  }

  /**
   * The update: while the pick runs, 50 more on its time and no entity tick; the update that finds
   * its time at its length ends it - the hands dealt again from each side's first unused deck, the
   * princess towers placed, the round's play started at this tick - and goes on as the round's
   * update.
   */
  @Override
  public boolean update(Battle battle) {
    if (!picked) {
      if (pickMs < pickLengthMs) {
        pickMs += Battle.STEP_MS;
        return false;
      }
      picked = true;
      pickEndTick = battle.getTick();
      round.dealAgain(List.of(deck(0, roundsPlayed), deck(1, roundsPlayed)));
      arena.placePrincessTowers();
      round.startRound(battle.getTick());
    }
    return round.update(battle);
  }

  /** One of a side's four decks, by card row name. */
  private List<String> deck(int side, int index) {
    return pickDecks.get(side).subList(index * DECK_SIZE, (index + 1) * DECK_SIZE);
  }

  /**
   * One run of the round's close: on the first, the round refused when its crowns are equal or its
   * record ends the series, else recorded and marked over; while its time before the run is at most
   * 999, the clearing and an update when it removed or killed anything; then 50 more on its time,
   * or, once that is past 5000, the sides' restart and the countdown to the next arena set.
   */
  private void close(Battle battle) {
    if (closeMs == 0) {
      record(battle);
    }
    if (closeMs <= CLEARING_UNTIL_MS) {
      if (round.clearField() >= 1) {
        round.afterUpdate(battle.runUpdate());
      }
    } else if (!round.onlyTowersStand()) {
      throw new UnsupportedOperationException(
          "an object on the field at battle tick "
              + battle.getTick()
              + " of a best-of Duel, after its round's clearing has stopped: what the close and the"
              + " next arena do with it is not modelled");
    }
    if (closeMs <= RESTART_AFTER_MS) {
      closeMs += Battle.STEP_MS;
      return;
    }
    if (!round.handsSettled()) {
      throw new UnsupportedOperationException(
          "a hand not full, a refill under way or a king's elixir production stopped at the"
              + " restart of a best-of Duel's round, at battle tick "
              + battle.getTick()
              + ": what the restart does with them is not modelled");
    }
    round.restartElixir();
    if (rebuildCountdownMs < 0) {
      rebuildCountdownMs = REBUILD_COUNTDOWN_MS;
    }
  }

  /** The round's record: refused for equal crowns or a second win, else recorded and over. */
  private void record(Battle battle) {
    int crowns0 = round.crowns(0);
    int crowns1 = round.crowns(1);
    if (crowns0 == crowns1) {
      throw new UnsupportedOperationException(
          "the best-of tiebreaker of a Duel's round, decided with equal crowns at battle tick "
              + battle.getTick()
              + ": the tiebreaker and its close are not modelled");
    }
    int winner = crowns0 > crowns1 ? 0 : 1;
    if (wins[winner] + 1 >= WINS) {
      throw new UnsupportedOperationException(
          "the end of a best-of Duel's series, side "
              + winner
              + "'s second round won at battle tick "
              + battle.getTick()
              + ": the series' end and its stop are not modelled");
    }
    wins[winner]++;
    roundWinners.add(winner);
    roundCrowns.add(new int[] {crowns0, crowns1});
    roundsPlayed++;
    round.markRoundOver(true);
  }

  /**
   * The arena built for the next round: the round set up again on the deck each side played, the
   * close and its countdown reset, and the next deck pick started.
   */
  private void rebuild() {
    int played = roundsPlayed - 1;
    int circleMs = round.circleMs();
    round = arena.rebuild(List.of(deck(0, played), deck(1, played)));
    round.carryCircle(circleMs);
    closeMs = 0;
    rebuildCountdownMs = NO_COUNTDOWN;
    pickMs = 0;
    picked = false;
    pickEndTick = -1;
  }
}
