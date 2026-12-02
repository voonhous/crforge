/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

/** Client 17's healing type, used by buffs and actions and queued before damage. */
public record HealType(int base, int tower, int maxHealPercent, boolean levelScaling) {

  /** A crown tower's override, or the base amount when none is set. */
  public int amount(boolean crownTower) {
    return crownTower && tower >= 0 ? tower : base;
  }
}
