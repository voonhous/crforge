/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import java.util.function.IntSupplier;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.unit.HealType;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.combat.Healing;
import org.crforge.core.pathfinding.combat.HitPoints;

/** An action that heals its owner by its value, with its over-heal percentage. */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Version 16 applies the expression immediately with the over-heal percentage. Version 17"
            + " queues HealData plus BaseValue, scaled together at the instigator's level when"
            + " requested, and drains healing before damage. Owners without hit points do nothing."
            + " Version 16 flat level-scaled healing remains unmodelled.")
public final class Heal extends RowAction {

  private final IntSupplier value;
  private final int maxOverHealPercent;
  private final HealType type;

  /**
   * @param row the row's shared columns
   * @param value the heal's expression
   * @param maxOverHealPercent the share of the maximum the heal may reach; 0 for none
   */
  public Heal(ActionRow row, IntSupplier value, int maxOverHealPercent) {
    super(row);
    this.value = value;
    this.maxOverHealPercent = maxOverHealPercent;
    this.type = null;
  }

  /** Client 17 queues a typed heal; its expression is an addition to the per-hit base amount. */
  public Heal(ActionRow row, IntSupplier value, HealType type) {
    super(row);
    this.value = value;
    this.type = type;
    this.maxOverHealPercent = type.maxHealPercent();
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return start(holder, null, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator, ActionContext context) {
    ActionOwner owner = holder.getOwner();
    HitPoints hp = owner == null ? null : owner.actionHitPoints();
    if (hp != null) {
      if (type == null) {
        Healing.heal(hp, value.getAsInt(), maxOverHealPercent, owner.kingTower());
      } else {
        owner.queueHeal(instigator == null ? null : instigator.getOwner(), type, value.getAsInt());
      }
    }
    return null;
  }
}
