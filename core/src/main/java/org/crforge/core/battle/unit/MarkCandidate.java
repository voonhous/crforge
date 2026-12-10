/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.SetIndicatorOnTarget;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.combat.HitPoints;

/**
 * A character or building a mark's resolver collects, read live: its id, row, position and action
 * holder, the maximum hit points plus maximum shield the lowest-maximum strategy compares and the
 * current hit points plus current shield the highest-current one compares.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "The maximum is the hit points' maximum at a growth of 100 percent plus the shield's"
            + " maximum; no unit that grows is modelled. An object without hit points is refused"
            + " as the strategy reads it.")
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
final class MarkCandidate implements SetIndicatorOnTarget.Candidate {

  /** The object. */
  private final WorldEntity entity;

  /** The name of the action that resolves it, for a refusal. */
  private final String action;

  /** The object itself. */
  WorldEntity entity() {
    return entity;
  }

  @Override
  public int id() {
    return entity.getId();
  }

  @Override
  public String rowName() {
    return entity.getData().name();
  }

  @Override
  public int maxHitPoints() {
    HitPoints hitPoints = entity.getHitPoints();
    if (hitPoints == null) {
      throw new UnsupportedOperationException(
          action + " compares the maximum hit points of " + rowName() + ", which has none");
    }
    return hitPoints.getMaximum() + hitPoints.getShieldMaximum();
  }

  @Override
  public int currentHitPoints() {
    HitPoints hitPoints = entity.getHitPoints();
    if (hitPoints == null) {
      throw new UnsupportedOperationException(
          action + " compares the current hit points of " + rowName() + ", which has none");
    }
    return hitPoints.getHitPoints() + hitPoints.getShield();
  }

  @Override
  public int x() {
    return entity.getView().getX();
  }

  @Override
  public int y() {
    return entity.getView().getY();
  }

  @Override
  public ActionHolder holder() {
    return entity.actionHolder();
  }
}
