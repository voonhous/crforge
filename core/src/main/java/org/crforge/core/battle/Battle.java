/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import lombok.Getter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * One match as the simulation steps it: an integer millisecond clock, a tick counter, the entity
 * holder, the mode and the command queue.
 *
 * <p>One {@link #step()} is 50 ms of game time and runs, in order:
 *
 * <ol>
 *   <li>nothing at all when the mode says the match is over, not even the tick counter;
 *   <li>the clock advances by {@link #STEP_MS};
 *   <li>the mode's head: where a match just decided is ended;
 *   <li>the mode's own step in place of the rest, when its rules replace the step - the tiebreaker
 *       of a Ladder match - which then asks for the commands and the update itself;
 *   <li>the due commands, before any entity is visited;
 *   <li>the mode update, and inside it the entity tick, which is handed the current tick;
 *   <li>the mode's tail: where a match the tick decided is ended;
 *   <li>the tick counter advances.
 * </ol>
 *
 * <p>So what a command creates is handed to the holder before the entity tick of its own step,
 * whose opening cleanup admits it: a unit placed on tick {@code n} is first visited on tick {@code
 * n}.
 *
 * <p>Time is never a float here. Every duration in the simulation is whole milliseconds, stepped by
 * exactly 50, so a duration of {@code ms} lasts {@code ceil(ms / 50)} steps with no rounding drift.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_14_593_1,
    note =
        "Settled: 50 ms per step as an integer, one command pass before the entity tick, over"
            + " one queue in the order the commands arrived, a late command running at once, the"
            + " tick counter advancing after both, and a finished match skipping the step and the"
            + " counter; a mode set before the first step, a Ladder match owning the clock, and"
            + " the mode's own step in place of the rest. Not modelled: the replay regime that"
            + " drops a late command.")
public class Battle {

  /** Game time one step advances, in milliseconds. */
  public static final int STEP_MS = 50;

  /** Steps per second of game time. */
  public static final int STEPS_PER_SECOND = 1000 / STEP_MS;

  @Getter private final EntityHolder holder;
  @Getter private BattleMode mode;

  /** Queued commands in the order they were queued. */
  private final List<BattleCommand> commands = new ArrayList<>();

  /**
   * No queued command is due before this tick, so a step before it need not look at the queue, a
   * speed choice only: the commands of a replay are all queued before it starts. A command taken
   * off the queue leaves it as it was, which costs one look at the queue and no more.
   */
  private int nextDue = Integer.MAX_VALUE;

  /** Number of completed steps; the tick handed to the entity tick of the step in progress. */
  @Getter private int tick;

  /** Game time in milliseconds. */
  @Getter private int clockMs;

  public Battle(EntityHolder holder, BattleMode mode) {
    this.holder = holder;
    this.mode = mode;
  }

  /**
   * Sets the rules of the match, before the first step: a match set up on a battle whose towers
   * already stand.
   *
   * @param mode the match's rules
   */
  public void setMode(BattleMode mode) {
    checkArgument(tick == 0, () -> "the mode is set before the first step, not on tick " + tick);
    this.mode = mode;
  }

  /**
   * Queues a command. A command may not be stamped with a tick that has already completed: it would
   * have had to run in a step that is over.
   */
  public void queue(BattleCommand command) {
    checkArgument(
        command.tick() >= tick,
        () -> "command is due on tick " + command.tick() + " but the battle is on tick " + tick);
    commands.add(command);
    nextDue = Math.min(nextDue, command.tick());
  }

  /**
   * Takes a queued command off the queue before it runs.
   *
   * @param command the command, as it was queued
   * @return whether it was queued and not yet run
   */
  public boolean unqueue(BattleCommand command) {
    for (int i = 0; i < commands.size(); i++) {
      if (commands.get(i) == command) {
        commands.remove(i);
        return true;
      }
    }
    return false;
  }

  /** Advances the battle by one 50 ms step. */
  public void step() {
    if (mode.isOver()) {
      return;
    }
    clockMs += STEP_MS;
    mode.beforeCommands(this);
    if (mode.replacesStep(this)) {
      tick++;
      return;
    }
    executeDueCommands();
    boolean ticked = runUpdate();
    mode.afterTick(this, ticked);
    tick++;
  }

  /**
   * Runs the due commands, as a mode that replaces the step asks for them.
   *
   * <p>A step the battle runs itself runs them before the update.
   */
  public void runCommands() {
    executeDueCommands();
  }

  /**
   * Whether a queued command is due at the battle's tick, so that {@link #runCommands()} would run
   * it now. Changes nothing.
   */
  public boolean hasDueCommands() {
    return hasDueCommands(command -> true);
  }

  /**
   * Whether a queued command of a kind is due at the battle's tick, so that {@link #runCommands()}
   * would run it now. Changes nothing.
   *
   * @param kind which commands count
   */
  public boolean hasDueCommands(Predicate<BattleCommand> kind) {
    for (BattleCommand command : commands) {
      if (command.tick() <= tick && kind.test(command)) {
        return true;
      }
    }
    return false;
  }

  /**
   * Runs the mode update and then the entity tick, or only the holder's cleanup when the update
   * says the entities are not ticked this step.
   *
   * @return true when the entities were ticked
   */
  public boolean runUpdate() {
    boolean ticked = mode.update(this);
    if (ticked) {
      holder.tick(tick);
    } else {
      holder.cleanup();
    }
    return ticked;
  }

  /**
   * Runs every queued command that is due, in the order they were queued. A command queued by
   * another command during the pass is looked at in the same pass.
   */
  private void executeDueCommands() {
    if (tick < nextDue) {
      return;
    }
    // Indexed rather than iterated, so that a command may queue another while the pass runs: the
    // newcomer lands at the end of the list and the loop reaches it.
    int i = 0;
    while (i < commands.size()) {
      BattleCommand command = commands.get(i);
      if (command.tick() <= tick) {
        commands.remove(i);
        command.execute(this);
      } else {
        i++;
      }
    }
    // Worked out again only once the pass is through: a command that queues another lowers it.
    nextDue = Integer.MAX_VALUE;
    for (int c = 0, n = commands.size(); c < n; c++) {
      nextDue = Math.min(nextDue, commands.get(c).tick());
    }
  }
}
