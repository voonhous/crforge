/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.CommandReader.givenTick;
import static org.crforge.core.battle.replay.CommandReader.side;
import static org.crforge.core.battle.replay.ReadingContext.required;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.crforge.core.battle.match.BestOfMatch;

/**
 * The reader of a best-of Duel's deck picks, for a {@link CommandReader}: the side, by its account
 * ({@link Decks#accounts}), and the index of the deck it picks. It holds the command types, whose
 * deck pick decides whether its ledger line is written, and the reading's context, which its ledger
 * line and refusals go to.
 */
final class PickReader {

  /** The command types of the tables' data version, or null when they are not established. */
  private final CommandTypes commandTypes;

  /** The reading's context, which the deck picks' ledger line and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * @param commandTypes the command types the commands are read by, or null for none established
   * @param context the reading's context, which the deck picks' ledger line and refusals go to
   */
  PickReader(CommandTypes commandTypes, ReadingContext context) {
    this.commandTypes = commandTypes;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * A best-of Duel's deck pick: the side, by its account id, and the index of the deck it picks
   * ({@code didx}), run as given, an index outside the four decks too ({@link
   * BestOfMatch#pickDeck}).
   */
  ScenarioPlan.Pick pick(JsonNode command, int index, Decks decks) {
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    context.onlyFields(command, field, "ct", "c");
    context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "didx");
    JsonNode deck = required(body, "didx");
    if (!deck.isInt()) {
      throw new IllegalArgumentException(field + ".c.didx must be an integer");
    }
    return new ScenarioPlan.Pick(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side(body, field, decks.accounts()),
        deck.asInt());
  }

  /**
   * Writes the deck pick's ledger line, after the last command: in a best-of Duel of a version
   * whose replays have established the deck pick, the index of the deck picked.
   *
   * @param bestOf whether the scenario's game mode is a best-of Duel ({@link BattleHeader#bestOf})
   */
  void writeLedger(boolean bestOf) {
    int deckPick = commandTypes == null ? CommandTypes.NONE : commandTypes.deckPick();
    if (bestOf && deckPick != CommandTypes.NONE) {
      mapping.put(
          "cmd[i].c.didx",
          "consumed (deck pick only): the index of the deck picked among the side's four,"
              + " Standard1v1Battle.pickDeck's index, run as given: one outside the four, or one"
              + " its player's data does not list, is taken by nothing, as the game takes it");
    }
  }
}
