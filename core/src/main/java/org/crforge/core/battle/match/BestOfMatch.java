/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.match;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import lombok.Getter;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleCommand;
import org.crforge.core.battle.BattleMode;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * A best-of Duel: the deck pick that opens each round, the round played as a Ladder match plays,
 * the best-of tiebreaker of a round whose time is up with equal crowns, the round's close and the
 * arena built again for the next round, until a side has won its second round and the series ends.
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
 * moves, the elixir does not regenerate and nothing draws. Each side's pick ends on its own. A
 * player's command picking one of its decks not yet played ({@link DeckPick}) ends the side's pick
 * in the update of the step it runs in; the update that finds the pick's time at its length ends
 * the pick of every side that has not picked, each taking its first unused deck - its first deck
 * for the first round, its second for the second, its third for the third, when it picked none. A
 * player's data may list the decks the player may pick, as a clan war Duel's does: a pick of a deck
 * it does not list is not taken, and the timeout takes the side's first unused deck among those it
 * lists. A list of all four decks, in any order, plays as no list. Ending a side's pick deals its
 * hand again from its deck with one draw and places its princess towers after what stands in the
 * holder; the picks of one update end side 0 first. Once both sides' picks have ended, each king's
 * deck pass over its champion slots runs again over the deck its side was dealt, side 0 first -
 * both slots emptied, then given the deck's champions - and the round's play starts in that same
 * update, as the first step of a Ladder match: the timeline counts from this step, the entities are
 * ticked and the kings regenerate their elixir. Until then the update ticks nothing. From then on
 * the round is played as a Ladder match plays, every play gated on the battle's tick counter as
 * Ladder's.
 *
 * <p>Each deck comes with its own slot flags: a round plays the evolution and hero slots and the
 * champion cards of the deck it dealt as a Ladder match plays its deck's. A play's item is built
 * from the count for its deck index, which starts at 0 with every round, since the arena built
 * again sets the round up anew and nothing is played between that build and the pick's end; for the
 * same reason a Mirror repeats only a card played in its own round, and it is never the first play
 * of a round, being left out of the opening hand. A card may be in more than one of a player's
 * decks, each time with its own level and slot flags: the round deals and plays only its own deck,
 * so a play takes the round's entry, and nothing of the card is carried to the next round.
 *
 * <p>A round is decided as a Ladder match is: a king has fallen, overtime has seen a crown, or the
 * time is up. A round whose time is up with equal crowns goes to the best-of tiebreaker: the step
 * that finds it so runs no close, and from the next step the tiebreaker's step replaces the
 * round's, as a Ladder match's tiebreaker does - 50 more on its time each step, every ordinary hit
 * held from its first, the field cleared over its first 30 steps with an update on each step whose
 * clearing removed or killed anything, then a wait until the step that begins at 3250 ms, every
 * step ending with the damage drain and the cleanup - but with its own drain: every tower of both
 * sides loses the step the lowest tower's hit points pick, as Ladder's drain takes it, and a tie of
 * the two sides' lowest towers does not end it. It ends when a tower falls. Once both sides' lowest
 * towers are tied at 1 hit point the drain waits 50 steps, nothing lost, and the next step draws a
 * side from the battle's random source, a draw of two, and drains that side alone, so its lowest
 * towers fall. The next step's head finds the round decided with the crowns differing and begins
 * its close. The tiebreaker's hold ends with the arena built again; only crown towers stand from
 * its end until then.
 *
 * <p>A best-of round does not end as a Ladder match ends - no end timer, no held attacks, no winner
 * on the match - but is closed by the step's close, which runs at the step's tail on the step that
 * decides the round, and from then at the head and the tail of every step while the round stays
 * decided. Its first run records the round in the series, the side with more crowns winning it, and
 * marks the round over: from then every ordinary hit on a crown tower is refused, as every hit is
 * once a Ladder match has ended. Each run adds 50 to the close's time; while that time is at most
 * 999 before the run, the run clears the field as a Ladder tiebreaker's clearing does and, when the
 * clearing removed or killed anything, runs the update again with its entity tick. So the step that
 * decides the round runs one more update after the clearing has queued its kills: the killed units
 * still act in it - a shot due in the next step is fired, a spawner's death spawns appear - and
 * leave at its cleanup. The clearing runs on the next steps too, about ten in all, and takes what
 * is left, the death spawns and the projectiles a removal skipped among them. The fallen king's
 * circle runs as in a Ladder match and kills its side's princess towers. Its time is the battle's,
 * not the round's: a king that falls in a later round wipes its side at once.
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
 * <p>A round whose record gives a side its second win is closed as any round, until the run that
 * finds the close's time past 5000: that run, in place of the restart, ends the series with the
 * round's end handler - the match ended, which holds every attack timer and refuses every hit, its
 * timeline frozen, its end timer started at 1, the winner the side with two wins - and from then
 * the close runs no more. The elixir is not set back, and no arena is built again. Each update adds
 * 50 to the end timer, and the update that takes it to the best-of stop delay of 1000 ms, or the
 * end screen's delay when that is shorter, ticks no entity and stops the battle: from the next
 * step, nothing runs, not even the tick counter.
 *
 * <p>A battle whose header gives the game mode type {@value #CLAN_WAR_GAME_MODE_TYPE}, a clan war
 * Duel's, draws twice from the battle's random source at the series' end, as the round's end
 * handler runs in the step that ends the series: two draws whose values do not affect the battle.
 * Every other game mode type draws nothing there.
 *
 * <p>Refused: any play run from the step after a round's decision, or from a tiebreaker's first
 * step, until the next round's play has been open for the play delay, which includes every play
 * given while a deck pick runs; every command while a tiebreaker runs; a deck pick run from the
 * round's restart until the step before the arena is built again, or after the series' end; a field
 * that holds anything but crown towers once the clearing has stopped, and a restart that finds a
 * hand not full, a refill under way or a king's elixir production stopped, whose handling through
 * the rest of the close no recorded battle holds; a tiebreaker that drains with a king fallen, and
 * a round recorded with equal crowns, which no recorded battle holds.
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
            + " round. Held by battles recorded for it on Duel_1v1_Party and Duel_1v1_Friendly"
            + " (duel-round-end-v1): the"
            + " close of a round decided by a fallen king, by the time with the crowns differing"
            + " and by a crown in overtime; the extra update in the deciding step, a Princess's"
            + " volley due one step later fired in it and one due a step earlier or in the step"
            + " itself fired once; a hit on a princess tower in that update refused; the"
            + " clearing's kills and removals over the next steps, a Tombstone's death spawns"
            + " among them; the elixir regenerated by every update and set to the starting elixir"
            + " from the 51st step after the decision; the arena built again 80 steps after it"
            + " with the kings only, the character, projectile and area effect ids from the first,"
            + " and the"
            + " hands dealt from the deck just played, before the second and the third round; the"
            + " next pick by its timeout, the next deck dealt, the princess towers placed and the"
            + " round played, through a second and a third round; a fallen king's circle at its"
            + " full radius at once in a later round. Held by battles recorded for it on"
            + " Duel_1v1_Party and Duel_1v1_Friendly (duel-series-end-v1, and duel_series_end and"
            + " duel_round_one_tiebreak of the earlier listings): the series' end after a second"
            + " win in round 2 and in round 3, by a fallen king, by the time with the crowns"
            + " differing and by a crown in overtime, the round closed as any round up to the"
            + " restart's point, with troops, two spawners and a Princess's volley due the step"
            + " before the decision, in it and the step after it; the match ended there for the"
            + " side with two wins, its end timer from 1, the elixir not set back, no arena built"
            + " again, and the stop once the end timer reaches 1000 ms, the update that reaches it"
            + " ticking nothing; the best-of tiebreaker with unequal towers, a volley due at the"
            + " time-up step and one due at the tiebreaker's first step, fired in its clearing's"
            + " update; its wait with no regeneration and no refill; its drain past a tie of the"
            + " lowest towers; with equal towers the wait of 50 steps at 1 hit point and the"
            + " draw of two that drains one side, each side drawn once; the round recorded at the"
            + " next step's head and the close counted from there, also when the tiebreaker gives"
            + " a side its second win; the next round played with its hits landing. Held by"
            + " battles recorded for it on Duel_1v1_Party and Duel_1v1_Friendly"
            + " (duel-deck-pick-v1): a deck picked by a player's command ending that side's pick"
            + " in the step it runs, one draw, its hand dealt from the picked deck and its"
            + " princess towers placed after what stands, while the other side's pick runs on to"
            + " its timeout; both sides picking, the round's play starting in the step of the"
            + " last pick; picks of one step ended side 0 first whatever their order; picks in"
            + " the second and third rounds, the timeout giving the first deck not yet played;"
            + " the picks the game does not take: a second pick of a side, an index outside the"
            + " four decks, a deck already played, a pick in the round's play, while the round"
            + " closes up to its restart and in the step that builds the arena again. Held by"
            + " battles recorded for it on Duel_1v1_Party and Duel_1v1_Friendly"
            + " (duel-deck-contents-v1): each deck's evolution and hero slots and champion cards"
            + " played in the round that deals it; the deck pass over the king's champion slots"
            + " run again over the dealt deck at the pick's end, by a command pick and by the"
            + " timeout, a champion of a later deck and a hero and a champion of the next round's"
            + " deck using their abilities; a champion alive at a round's end cleared with the"
            + " field; a Mirror of a later deck repeating a play of its round; an evolution slot's"
            + " card of round 2 played unevolved, then evolved on its next play. Held by"
            + " battles recorded for it on CW_Duel_1v1 (duel-clan-war-v1): the clan war Duel"
            + " played as the Duels above, its series ended in round 2 and in round 3 and by a"
            + " tiebreaker, picks by command and by the timeout over three rounds, a Duel with"
            + " evolved cards, a hero and champions; the two draws of game mode type 7 at the"
            + " series' end, in the step that ends it; the decks a player's data lists, a pick of"
            + " a deck it does not list not taken, a later pick of a listed deck in that pick"
            + " taken, and the timeout taking the first unused deck it lists, a list of all four in"
            + " any order or none at all playing the same. Held by battles recorded for it on"
            + " Duel_1v1_Party, Duel_1v1_Friendly and CW_Duel_1v1 (duel-shared-card-v1): a card"
            + " held in two of a player's decks, at another index and at the same index of another"
            + " deck, at another level, in the evolution slot of one deck only, a champion in two"
            + " decks, a card of a deck never played then in the deck picked for round 3 and"
            + " repeated by a Mirror, on both sides at once and through the series' end, each"
            + " round playing the entry its play's item names and nothing of the card carried to"
            + " the next round. Not"
            + " modelled, and refused: a deck pick run from the round's restart until the step"
            + " before the arena is built, which the game takes, or after the series' end, a play"
            + " run while a round closes, a tiebreaker runs or a pick runs, a tiebreaker that drains with a king fallen, and a field or hand"
            + " the close meets in a state no recorded battle holds. Not held by a recorded"
            + " battle: whether the entities are ticked between the restart and the build of the"
            + " arena, and when the tiebreaker's hold ends before the arena is built again, since"
            + " nothing but the crown towers stands then; how the player's client counts an"
            + " evolution slot's plays from round to round, since the battle casts a play's item"
            + " as the client gives it; the series' winner, which the game"
            + " takes from the rounds won and which is always the side with more crowns in the"
            + " last round.")
public final class BestOfMatch implements BattleMode {

  /** The global that sets how long a deck pick lasts when nobody picks, in seconds. */
  public static final String DECK_PICK_TOTAL_TIME_SECONDS = "DECK_PICK_TOTAL_TIME_SECONDS";

  /** How many decks each player brings. */
  public static final int DECKS = 4;

  /** How many cards a deck holds. */
  public static final int DECK_SIZE = 8;

  /** How many round wins end the series. */
  public static final int WINS = 2;

  /** How long the battle goes on after the series' end, at most, in milliseconds. */
  public static final int STOP_DELAY_MS = 1000;

  /** How many rounds a series lasts at most: each side may win one before the last. */
  public static final int ROUNDS = 2 * WINS - 1;

  /**
   * The game mode type ({@code gmt}) of a Ladder battle's header, which the replays of the Duels
   * played on the Ladder header carry: their battles draw nothing at the series' end.
   */
  public static final int LADDER_GAME_MODE_TYPE = 1;

  /**
   * The game mode type ({@code gmt}) of a clan war Duel's header: its battle draws twice from the
   * battle's random source at the series' end ({@link LadderMatch#endSeries(int, int)}).
   */
  public static final int CLAN_WAR_GAME_MODE_TYPE = 7;

  /** Every deck a player brings, by index: what a player whose data lists none may pick. */
  public static final List<Integer> ALL_DECKS = List.of(0, 1, 2, 3);

  /** The close clears the field on a run whose time before it is at most this. */
  private static final int CLEARING_UNTIL_MS = 999;

  /** The close restarts the round's sides on a run whose time before it is past this. */
  private static final int RESTART_AFTER_MS = 5000;

  /** The countdown from the first restart to the arena built for the next round. */
  private static final int REBUILD_COUNTDOWN_MS = 1500;

  /** The countdown when no restart has set it: it never reaches 0. */
  private static final int NO_COUNTDOWN = -1;

  /** No deck picked. */
  private static final int NO_DECK = -1;

  /**
   * The arena a best-of match is played on: what the battle does when a pick ends and when the
   * arena is built for the next round.
   */
  public interface Arena {

    /**
     * Places a side's princess towers after the objects already in the holder.
     *
     * @param side 0 or 1
     */
    void placePrincessTowers(int side);

    /**
     * Makes the king's deck pass over its champion slots again, over the deck the side holds now:
     * both slots cleared, then each given a champion of the deck, as the match's setup gives them.
     *
     * @param side 0 or 1
     */
    void championDeckPass(int side);

    /**
     * Builds the arena for the next round: every object leaves, every kind's id count starts again,
     * each side's king is placed at full hit points, and a round is set up on the given decks, each
     * side's hand dealt from its deck, side 0 first, one draw each.
     *
     * @param decks each side's deck, by card row name
     * @param flags each deck's slot flags, by deck index
     * @return the next round
     */
    LadderMatch rebuild(List<List<String>> decks, List<int[]> flags);
  }

  /** The round in play, or closing: played as a Ladder match plays from its deck pick's end. */
  @Getter private LadderMatch round;

  /** Each side's four decks of eight cards, by card row name, deck after deck. */
  private final List<List<String>> pickDecks;

  /** Whether each side may pick each of its decks, by deck index: the decks its data lists. */
  private final boolean[][] pickable = new boolean[2][DECKS];

  /** The game mode type of the battle's header, which the series' end reads. */
  @Getter private final int gameModeType;

  /** Each side's slot flags over its four decks, by the card's index among the 32. */
  private final List<int[]> pickFlags;

  /** What the battle does as a pick ends and as the arena is built again. */
  private final Arena arena;

  /** How long the deck pick lasts when nobody picks, in milliseconds. */
  @Getter private final int pickLengthMs;

  /** The deck pick's time: 50 more each update while it runs. */
  @Getter private int pickMs;

  /** The deck each side's command picked for the round's pick, or {@link #NO_DECK}. */
  private final int[] selected = {NO_DECK, NO_DECK};

  /** Whether each side's pick has ended this round: its deck taken and its hand dealt. */
  private final boolean[] sidePicked = new boolean[2];

  /** The deck each side holds: the one its last pick took, its first deck before any. */
  private final int[] held = new int[2];

  /** Each side's decks taken by a pick so far, by deck index. */
  private final boolean[][] taken = new boolean[2][DECKS];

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

  /** Whether the series has ended, which the round's end handler marks on the round. */
  private boolean seriesOver;

  /**
   * A best-of match on a battle whose kings stand and whose hands were dealt from each side's first
   * deck.
   *
   * @param records the battle's records, whose global gives the pick's length
   * @param round the first round, set up on each side's first deck
   * @param pickDecks each side's four decks of eight cards, by card row name, deck after deck
   * @param pickFlags each side's slot flags over its four decks, by the card's index among them
   * @param gameModeType the game mode type of the battle's header ({@link
   *     #CLAN_WAR_GAME_MODE_TYPE})
   * @param pickableDecks each side's decks it may pick, by index, in any order: at least as many as
   *     a series has rounds, each once; {@link #ALL_DECKS} for a side whose data lists none
   * @param arena what the battle does as a pick ends and as the arena is built again
   */
  public BestOfMatch(
      BattleRecords records,
      LadderMatch round,
      List<List<String>> pickDecks,
      List<int[]> pickFlags,
      int gameModeType,
      List<List<Integer>> pickableDecks,
      Arena arena) {
    checkArgument(
        pickDecks.size() == 2 && pickFlags.size() == 2 && pickableDecks.size() == 2,
        () -> "a best-of match has two players");
    for (int side = 0; side < 2; side++) {
      int cards = pickDecks.get(side).size();
      int flags = pickFlags.get(side).length;
      checkArgument(
          cards == DECKS * DECK_SIZE && flags == cards,
          () ->
              "a best-of player brings "
                  + DECKS * DECK_SIZE
                  + " cards with their slot flags, not "
                  + cards
                  + " with "
                  + flags);
    }
    for (int side = 0; side < 2; side++) {
      List<Integer> decks = pickableDecks.get(side);
      for (int index : decks) {
        checkArgument(
            index >= 0 && index < DECKS && !pickable[side][index],
            () ->
                "a side's pickable decks " + decks + " name a deck twice or one outside the four");
        pickable[side][index] = true;
      }
      checkArgument(
          decks.size() >= ROUNDS,
          () ->
              "a side's pickable decks " + decks + ", fewer than a series' " + ROUNDS + " rounds");
    }
    this.gameModeType = gameModeType;
    this.round = round;
    this.pickDecks = List.of(List.copyOf(pickDecks.get(0)), List.copyOf(pickDecks.get(1)));
    this.pickFlags = List.of(pickFlags.get(0).clone(), pickFlags.get(1).clone());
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

  /** Whether the series has ended: a side's second win, from the close's restart point on. */
  public boolean isSeriesOver() {
    return seriesOver;
  }

  /** Whether the round in play is over: decided and closing until the arena is built again. */
  public boolean isRoundOver() {
    return closeMs > 0;
  }

  /**
   * Whether the battle has stopped: the series has ended and the round's end timer has reached the
   * best-of stop delay ({@link LadderMatch#endSeries(int)}).
   */
  @Override
  public boolean isOver() {
    return seriesOver && round.isOver();
  }

  /**
   * The step, in the battle's place: the close at its head while the round stays decided, the
   * commands, the countdown to the next arena and the arena built when it runs out, the update with
   * its entity tick, then the close at its tail while the round is decided.
   */
  @Override
  public boolean replacesStep(Battle battle) {
    if (inTiebreaker()) {
      if (battle.hasDueCommands()) {
        throw new UnsupportedOperationException(
            "a command run at battle tick "
                + battle.getTick()
                + " of a best-of Duel, while its round's tiebreaker runs: a play given then is not"
                + " modelled");
      }
      round.bestOfTiebreakStep(battle);
      return true;
    }
    if (picked && round.isDecided()) {
      close(battle);
    }
    if (battle.hasDueCommands(command -> !(command instanceof DeckPick))
        && !commandsOpen(battle.getTick())) {
      throw new UnsupportedOperationException(
          "a command run at battle tick "
              + battle.getTick()
              + " of a best-of Duel, while "
              + (isRoundOver() || !picked ? "a round closes or a deck pick runs" : "a pick's play")
              + " opens: a play given while a round closes or a deck pick runs is not modelled");
    }
    battle.runCommands();
    rebuildCountdownMs -= Battle.STEP_MS;
    if (rebuildCountdownMs == 0) {
      rebuild();
    }
    boolean ticked = battle.runUpdate();
    if (picked) {
      round.afterUpdate(ticked);
      if (round.isDecided() && !inTiebreaker()) {
        close(battle);
      }
    }
    return true;
  }

  /**
   * Whether the round is in its tiebreaker: decided with equal crowns, before the tiebreaker has
   * decided it and before the round is recorded. The step that finds the round decided so runs no
   * close; every step after runs the tiebreaker's step in place of the round's, until the
   * tiebreaker has decided the round, whose close then begins at the next step's head.
   */
  private boolean inTiebreaker() {
    return picked && closeMs == 0 && round.isDecided() && round.tiebreakerArmed();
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
   * The update: while the pick runs, 50 more on its time and no entity tick. Side 0 first, it ends
   * the pick of a side whose command picked a deck, and, once the pick's time is at its length, of
   * every side that has not picked - its hand dealt again from its deck, its princess towers
   * placed. The update that finds both sides' picks ended starts the round's play at this tick and
   * goes on as the round's update.
   */
  @Override
  public boolean update(Battle battle) {
    if (!picked) {
      boolean timeUp = pickMs >= pickLengthMs;
      for (int side = 0; side < 2; side++) {
        if (!sidePicked[side] && (selected[side] != NO_DECK || timeUp)) {
          endPick(side);
        }
      }
      if (!sidePicked[0] || !sidePicked[1]) {
        pickMs += Battle.STEP_MS;
        return false;
      }
      picked = true;
      pickEndTick = battle.getTick();
      // Each king's deck pass is made again over the deck its side's pick dealt, side 0 first,
      // before any play of the round.
      for (int side = 0; side < 2; side++) {
        arena.championDeckPass(side);
      }
      round.startRound(battle.getTick());
    }
    return round.update(battle);
  }

  /**
   * A side's pick ended: it takes the deck its command picked, or else its first deck not yet taken
   * among those it may pick, its hand is dealt again from that deck with one draw, and its princess
   * towers are placed.
   */
  private void endPick(int side) {
    int index = selected[side];
    if (index == NO_DECK) {
      // A side may pick at least as many decks as a series has rounds, and has taken one each
      // round, so one is left.
      index = 0;
      while (taken[side][index] || !pickable[side][index]) {
        index++;
      }
    }
    taken[side][index] = true;
    held[side] = index;
    sidePicked[side] = true;
    round.dealAgain(side, deck(side, index), flags(side, index));
    arena.placePrincessTowers(side);
  }

  /**
   * A side's deck picked by its command ({@link DeckPick}), which ends the side's pick in the
   * update of the step it runs in. The game takes a pick only while the side's pick runs, of a deck
   * among its four it has not played: a pick of a side whose pick has ended, run in the round's
   * play, while the round closes up to its restart or in the step that builds the arena again, a
   * pick of a deck the side has played, of a deck its data does not list and of an index outside
   * the four decks change nothing: the side's pick runs on. Refused: a pick run from the round's
   * restart until the step before the one that builds the arena, which the game takes at once,
   * dealing the side's hand and placing its princess towers among the round's, what it leaves for
   * the next round being held by no recorded battle; and a pick run after the series' end, which no
   * recorded battle holds (one run while a tiebreaker runs is refused with every command then).
   *
   * @param battle the battle
   * @param side the picking side
   * @param index the deck's index among the side's four, as the command gives it
   */
  public void pickDeck(Battle battle, int side, int index) {
    if (seriesOver || rebuildCountdownMs > Battle.STEP_MS) {
      throw new UnsupportedOperationException(
          "a deck picked by a player's command at battle tick "
              + battle.getTick()
              + " of a best-of Duel, "
              + (seriesOver
                  ? "after the series' end, which no recorded battle holds"
                  : "after its round's restart and before the arena is built again, which the game"
                      + " takes: what it leaves for the next round is not modelled"));
    }
    // The round's pick stays ended through its play and its close, up to the build of the arena,
    // which runs after the commands of its step.
    if (picked || sidePicked[side] || index < 0 || index >= DECKS) {
      return;
    }
    if (!taken[side][index] && pickable[side][index]) {
      selected[side] = index;
    }
  }

  /**
   * A player's deck pick, the command a replay gives with the index of one of the side's four decks
   * ({@link #pickDeck}). A best-of Duel runs it at any step: the step's other commands are refused
   * while a deck pick runs.
   *
   * @param tick the battle tick it runs on
   * @param side the picking side
   * @param index the deck's index among the side's four, as given
   */
  public record DeckPick(int tick, int side, int index) implements BattleCommand {

    @Override
    public void execute(Battle battle) {
      if (!(battle.getMode() instanceof BestOfMatch match)) {
        throw new UnsupportedOperationException(
            "a deck picked by a player's command outside a best-of Duel");
      }
      match.pickDeck(battle, side, index);
    }
  }

  /** One of a side's four decks, by card row name. */
  private List<String> deck(int side, int index) {
    return pickDecks.get(side).subList(index * DECK_SIZE, (index + 1) * DECK_SIZE);
  }

  /** The slot flags of one of a side's four decks, by deck index. */
  private int[] flags(int side, int index) {
    return Arrays.copyOfRange(pickFlags.get(side), index * DECK_SIZE, (index + 1) * DECK_SIZE);
  }

  /**
   * One run of the round's close: on the first, the round refused when its crowns are equal, else
   * recorded and marked over; while its time before the run is at most 999, the clearing and an
   * update when it removed or killed anything; then 50 more on its time, or, once that is past
   * 5000, the series' end when the round gave a side its second win, else the sides' restart and
   * the countdown to the next arena set. Once the series has ended it runs nothing.
   */
  private void close(Battle battle) {
    if (seriesOver) {
      // From the series' end the close runs the end handler again, which changes nothing more.
      return;
    }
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
    int last = roundWinners.get(roundWinners.size() - 1);
    if (wins[last] >= WINS) {
      seriesOver = true;
      round.endSeries(last, gameModeType);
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

  /**
   * The round's record, the side with more crowns winning it, and the round marked over. Equal
   * crowns are refused: a round goes to its tiebreaker with them, which ends only once a tower has
   * fallen, so only a battle no recorded battle holds reaches the record with them.
   */
  private void record(Battle battle) {
    int crowns0 = round.crowns(0);
    int crowns1 = round.crowns(1);
    if (crowns0 == crowns1) {
      throw new UnsupportedOperationException(
          "a best-of Duel's round recorded with equal crowns at battle tick "
              + battle.getTick()
              + ", which no recorded battle holds");
    }
    int winner = crowns0 > crowns1 ? 0 : 1;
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
    int circleMs = round.circleMs();
    round =
        arena.rebuild(
            List.of(deck(0, held[0]), deck(1, held[1])),
            List.of(flags(0, held[0]), flags(1, held[1])));
    round.carryCircle(circleMs);
    closeMs = 0;
    rebuildCountdownMs = NO_COUNTDOWN;
    pickMs = 0;
    picked = false;
    pickEndTick = -1;
    for (int side = 0; side < 2; side++) {
      selected[side] = NO_DECK;
      sidePicked[side] = false;
    }
  }
}
