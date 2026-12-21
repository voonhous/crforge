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

/**
 * The reader of a replay's ability commands, for a {@link CommandReader}: the side, by its account
 * ({@link Decks#accounts}), and the game object id of the unit the command names. It holds only the
 * reading's context, which its ledger line and refusals go to.
 */
final class AbilityReader {

  /** The reading's context, which the ability commands' ledger line and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * @param context the reading's context, which the ability commands' ledger line and refusals go
   *     to
   */
  AbilityReader(ReadingContext context) {
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * One ability command: the tap on a champion's button. Its fields name the commanding side, by
   * account, and one unit, by its game object id ({@code cgid}); the command carries no row and no
   * play of the unit, so only the live unit with that id answers it.
   */
  ScenarioPlan.Ability ability(JsonNode command, int index, Decks decks) {
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    context.onlyFields(command, field, "ct", "c");
    context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "cgid");
    return new ScenarioPlan.Ability(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side(body, field, decks.accounts()),
        required(body, "cgid").asInt());
  }

  /** Writes the ability command's ledger line, after the last command: the unit's object id. */
  void writeLedger() {
    mapping.put(
        "cmd[i].c.cgid",
        "consumed (ability command only): the game object id of the unit the command names,"
            + " Standard1v1Battle.useAbility's object id; the command names no row and no play");
  }
}
