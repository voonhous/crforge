/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle;

/**
 * Something a player or the match does to the battle from outside the entity tick: a deployment, an
 * ability press, a scripted spawn.
 *
 * <p>A command is stamped with the battle tick it is due on. It never runs in the middle of an
 * entity tick: the battle executes due commands at the head of the step, before any entity is
 * visited, so what a command creates takes part in the entity tick of that same step. A command
 * whose tick has passed runs at the next step.
 */
public interface BattleCommand {

  /** The battle tick this command is due on, the same for as long as it is queued. */
  int tick();

  /** Applies the command. */
  void execute(Battle battle);
}
