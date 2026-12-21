/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReplayScenario.BEST_OF_GAME;
import static org.crforge.core.battle.replay.ReplayScenario.DECK_SELECTION;

import java.util.Map;
import java.util.Set;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.match.LadderMatch;

/**
 * The kinds of game mode row a replay's battle is read under, each with what the row and the mode
 * tables below say of it, for the {@link BattleHeaderReader}. A kind holds data only: the checks
 * each kind's row must pass, their refusals and ledger lines are the reader's ({@link
 * BattleHeaderReader#gameMode}).
 *
 * <p>{@link #of} says which kind a row is.
 */
sealed interface GameModeRule {

  /** The Path of Legends header: game mode type 13, level cap 16, trail -1. */
  Map<String, String> PATH_OF_LEGENDS_HEADER = Map.of("gmt", "13", "lvlcap", "16", "trail", "-1");

  /**
   * The game modes other than Ladder whose battles the Ladder match plays, by row name, each with
   * the battle header values it is established on.
   *
   * <p>Ranked1v1_NewArena, Path of Legends: recorded battles of a Ladder replay with the Path of
   * Legends header (game mode type 13, level cap 16, trail -1) play the same as the Ladder replay,
   * cards, princess towers and kings at levels below and at the highest, 16. Its row differs from
   * the Ladder row in the card level adjustment (Tournament), the fixed arena and whether it is a
   * Ladder mode only. The three header values are battle inputs all the same, so each is pinned: in
   * the recordings a level cap of 11 brings the princess towers and, under Tournament, the kings
   * down to level 11, and game mode type 1 with trail 170000000 brings a Tournament king down to
   * level 11.
   *
   * <p>Ranked1v1_NewArena2, Path of Legends on the new arena from the season of 2026-11-03: its row
   * differs from Ranked1v1_NewArena's in the fixed arena only, whose look the battle does not read,
   * and its replays write the same Path of Legends header. It is pinned to the same values.
   */
  Map<String, Map<String, String>> PLAYED_AS_LADDER =
      Map.of(
          "Ranked1v1_NewArena", PATH_OF_LEGENDS_HEADER,
          "Ranked1v1_NewArena2", PATH_OF_LEGENDS_HEADER);

  /**
   * The game modes other than Ladder whose battles the Ladder match plays under an event, by row
   * name.
   *
   * <p>Challenge_AllCards_EventDeck_NoSet, a challenge: its battles are written under an event with
   * game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}, level cap 0 and tps 2. Its row
   * differs from the Ladder row in the card level adjustment, {@value ReplayScenario#FRIENDLY}, and
   * in columns the battle reads nothing of: the deck selection, {@value ReplayScenario#EVENT_DECK},
   * which every battle rule that reads the deck selection answers as it answers {@value
   * ReplayScenario#COLLECTION} (they tell apart only a draft, a pick and predefined decks); the
   * icon, the text id and whether trophies are shown, which are presentation; and whether it is a
   * challenge mode, which is matchmaking. The game reads tps only to ask whether it is 0, so 2
   * plays as Ladder's 1.
   *
   * <p>Showdown_Friendly, the classic 1v1 battle of an event: its battles are written under an
   * event with game mode type {@value ReplayFormat#EVENT_GAME_MODE_TYPE}, level cap 0 and tps 0.
   * Its row differs from the Ladder row in the card level adjustment, {@value
   * ReplayScenario#FRIENDLY}, and in columns the battle reads nothing of: the icon, the three text
   * ids and whether trophies are shown, which are presentation; and whether it is a challenge mode,
   * which is matchmaking. Its deck selection is the Ladder row's. A tps of 0 is the one value the
   * game tells apart: with it the players' scores stay as they are when the battle ends, where any
   * other value changes them by the result. No rule of the battle reads a score, so the recorded
   * battles play the same step for step at tps 0, 1 and 2.
   */
  Map<String, UnderAnEvent> PLAYED_UNDER_AN_EVENT =
      Map.of(
          "Challenge_AllCards_EventDeck_NoSet",
          new UnderAnEvent(
              "2", Set.of(DECK_SELECTION, "Icon", "TID", "ShowTrophies", "ValidChallengeMode")),
          "Showdown_Friendly",
          new UnderAnEvent(
              "0",
              Set.of(
                  "ClanWarDescription",
                  "DescriptionTID",
                  "Icon",
                  "TID",
                  "ShowTrophies",
                  "ValidChallengeMode")));

  /** The Ladder row itself, {@value LadderMatch#GAME_MODE}. */
  record Ladder() implements GameModeRule {}

  /**
   * A game mode whose battles the Ladder match plays, a mode of {@link #PLAYED_AS_LADDER}.
   *
   * @param header the battle header values it is established on, by field
   */
  record PlayedAsLadder(Map<String, String> header) implements GameModeRule {}

  /**
   * A game mode whose battles the Ladder match plays only under an event, a mode of {@link
   * #PLAYED_UNDER_AN_EVENT}: the battle header's {@code tps} it is established on, and the columns
   * its row may set differently from the Ladder row beyond {@link
   * BattleHeaderReader#OUTSIDE_THE_MATCH}.
   */
  record UnderAnEvent(String tps, Set<String> outsideTheMatch) implements GameModeRule {}

  /**
   * A best-of Duel's row, one with {@value ReplayScenario#BEST_OF_GAME} set, whatever its deck
   * selection: whether the Duel models that selection is the reader's check.
   *
   * @param deckSelection the row's {@value ReplayScenario#DECK_SELECTION}
   */
  record BestOfDuel(String deckSelection) implements GameModeRule {}

  /** Any other row: a game mode the reader does not model. */
  record Unmodelled() implements GameModeRule {}

  /**
   * The kind of a game mode row, by these tests in this order: the Ladder row by its name, without
   * reading a column; then a row with {@value ReplayScenario#BEST_OF_GAME} set, whose deck
   * selection is read; then a mode of {@link #PLAYED_AS_LADDER}, then one of {@link
   * #PLAYED_UNDER_AN_EVENT}, by name; any other row is {@link Unmodelled}. The columns are read
   * through the row's typed reads, so a column of the wrong type throws, and only for a row that
   * gets as far as that read: the order is the reader's behaviour.
   *
   * @param mode the game mode row
   * @return its kind
   * @throws UnsupportedOperationException when a column read holds a value of the wrong type
   */
  static GameModeRule of(GameRow mode) {
    if (mode.name().equals(LadderMatch.GAME_MODE)) {
      return new Ladder();
    }
    if (mode.bool(BEST_OF_GAME)) {
      return new BestOfDuel(mode.string(DECK_SELECTION));
    }
    Map<String, String> header = PLAYED_AS_LADDER.get(mode.name());
    if (header != null) {
      return new PlayedAsLadder(header);
    }
    UnderAnEvent eventMode = PLAYED_UNDER_AN_EVENT.get(mode.name());
    if (eventMode != null) {
      return eventMode;
    }
    return new Unmodelled();
  }
}
