/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import lombok.Builder;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that pulls its owner along an arc to a point its cause gives, as the Barbarian King's
 * pull yanks each enemy its claim listed to a ring around the pull's area effect. Its run is the
 * owner's ({@link ActionOwner#arcPull}); only a character with a movement component is pulled.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "The row's columns as its loader reads them; the run's rules are on the run. Refused as"
            + " the row is built: a destination that follows its cause, a pull that faces its"
            + " direction, one that keeps physical interactions or needs no lock, a peak height"
            + " with no cap, and a landing spread other than a ring, which no shipped row sets.")
public final class ArcPullToPosition extends RowAction {

  /**
   * The row's columns besides the shared ones. The expressions are kept as text: the run reads them
   * in its cause's context, not in that of the owner the row is built for.
   *
   * @param timeExpression how long the pull lasts in milliseconds, or null for 0
   * @param xExpression the destination along the width, or null for the owner's start
   * @param yExpression the destination along the length, or null for the owner's start
   * @param spreadRadiusExpression the ring's radius, or null for 0
   * @param targetListKey the key of the context's list that places the owner on the ring, the hash
   *     of TargetListKey; 0 for none
   * @param spreadAngleShift the angle in degrees the ring's first place stands at
   * @param peakHeight the top of the arc; 0 for a pull along the ground
   * @param peakHeightCap the height the arc's pushes let the owner reach
   * @param avoidWater true to move a destination on water to the nearest tile that is not
   * @param avoidBlocked true to move a destination on a blocked tile to the nearest tile that is
   *     not
   * @param onPullStartAction the row scheduled on the owner as the pull starts, or null
   * @param onLandingAction the row scheduled on the owner as it lands, or null
   * @param onPullInterruptedAction the row scheduled on the owner when the pull is cut short, or
   *     null
   */
  @Builder
  public record Columns(
      String timeExpression,
      String xExpression,
      String yExpression,
      String spreadRadiusExpression,
      int targetListKey,
      int spreadAngleShift,
      int peakHeight,
      int peakHeightCap,
      boolean avoidWater,
      boolean avoidBlocked,
      String onPullStartAction,
      String onLandingAction,
      String onPullInterruptedAction) {}

  private final Columns columns;

  /**
   * @param row the row's shared columns
   * @param columns its own columns
   */
  public ArcPullToPosition(ActionRow row, Columns columns) {
    super(row);
    this.columns = columns;
  }

  /** The row's own columns. */
  public Columns columns() {
    return columns;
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
    return holder.getOwner().arcPull(this, instigator, context);
  }
}
