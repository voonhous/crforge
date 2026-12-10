/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import java.util.List;
import lombok.Getter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that runs another on each object its context lists under a key, as the Barbarian King's
 * pull runs its yank on every enemy its claim listed.
 *
 * <p>It does not last. When it starts with a context whose board (the main one, or the scratch one
 * under UseScratch) holds a list under Key, each id of the list in order whose object is still in
 * the battle's live list gets ActionToExecute, built for it and scheduled on it with the owner as
 * its cause and the start's context, its own delay and not at once. An id whose object has left is
 * skipped. Without a context or a list it does nothing.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled line for line: nothing without a context or a list, each listed object still in"
            + " the live list in the list's order, the action scheduled on it with the owner as"
            + " its cause and the start's context. Held by the Barbarian King's pull reference"
            + " battles.")
public final class RunActionOnObjectsInContext extends RowAction {

  /** What the action asks of the battle about its owner. */
  public interface Host {

    /**
     * Schedules a row on the object with an id when it is still in the battle's live list, built
     * for it, with a cause and a context: its own delay, not at once. Nothing for an id whose
     * object has left.
     *
     * @param id the object's id
     * @param action the row's name
     * @param cause the holder of its cause
     * @param context the context
     */
    void scheduleOn(int id, String action, ActionHolder cause, ActionContext context);
  }

  /** The key of the list: the hash of Key. */
  @Getter private final int key;

  /** True to read the scratch board, false for the main board. */
  @Getter private final boolean useScratch;

  /** The row scheduled on each object listed. */
  @Getter private final String actionToExecute;

  /**
   * @param row the row's shared columns
   * @param key the key of the list
   * @param useScratch true to read the scratch board
   * @param actionToExecute the row scheduled on each object listed
   */
  public RunActionOnObjectsInContext(
      ActionRow row, int key, boolean useScratch, String actionToExecute) {
    super(row);
    this.key = key;
    this.useScratch = useScratch;
    this.actionToExecute = actionToExecute;
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return start(holder, null, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator) {
    return start(holder, instigator, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator, ActionContext context) {
    if (context == null) {
      return null;
    }
    List<Integer> ids = context.readObjects(useScratch, key);
    if (ids == null || ids.isEmpty()) {
      return null;
    }
    Host host = holder.getOwner().objectsInContextHost(this);
    // A copy: an action scheduled here runs later, but the list stays the claim's to change.
    for (int id : List.copyOf(ids)) {
      host.scheduleOn(id, actionToExecute, holder, context);
    }
    return null;
  }
}
