/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import lombok.Getter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that listens for the card plays of the owner's enemy, as the Barbarian King's rage
 * quest does: its run is listed for as long as its owner lives, or until its stop gate holds, and
 * does nothing in its steps.
 *
 * <p>It hears the same plays as the card-play listener of {@link CardDeployListener}, in the same
 * place. A play of the other team is accepted, whatever the card: the row's action for an accepted
 * card is scheduled on the owner, to run in its next pending pass, with the run's own cause as its
 * cause. A play of the owner's own team schedules nothing. Its stop gate is the shared one, asked
 * in each run pass, so a play heard after the gate turns true but before the next run pass still
 * schedules the action.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled line for line: the play heard as the card-play listener hears it, the owner"
            + " test of EnemyOnly (the played side's team against the owner's), the accepted"
            + " card's action scheduled on the owner with the run's cause. Held by the Barbarian"
            + " King reference battles. Refused: the other owner tests (AllPlayers, SelfOnly,"
            + " FriendlyOnly) and an action for a rejected card, which no shipped row sets.")
public final class RunOnCardDeploy extends RowAction {

  /** The action an accepted play schedules on the owner, or null for none. */
  @Getter private final String acceptedAction;

  /**
   * @param row the row's shared columns
   * @param acceptedAction the action an accepted play schedules on the owner, or null for none
   */
  public RunOnCardDeploy(ActionRow row, String acceptedAction) {
    super(row);
    this.acceptedAction = acceptedAction;
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return start(holder, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator) {
    return new Run(instigator);
  }

  /** The listening run: listed, nothing in its steps. */
  public final class Run extends ActionInstance {

    /** The run's cause, handed on as the cause of each action it schedules; null for none. */
    @Getter private final ActionHolder instigator;

    private Run(ActionHolder instigator) {
      super(RunOnCardDeploy.this);
      this.instigator = instigator;
    }

    @Override
    protected void update(ActionHolder holder) {}

    /**
     * Hears a card play.
     *
     * @param ownerSide the owner's side
     * @param side the side that played
     * @return the action to schedule on the owner, or null for none
     */
    public String hear(int ownerSide, int side) {
      // EnemyOnly: a play of the owner's own team is rejected, and a rejected card runs nothing.
      if ((side & 1) == (ownerSide & 1)) {
        return null;
      }
      return acceptedAction;
    }
  }
}
