/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

/**
 * Client 17's damage per buff hit. Tower and building amounts below zero fall back to the base
 * amount; a tower takes precedence over a building. The amount is settled when the hit is queued,
 * and the damage drain does not apply its protection and amplification a second time.
 */
public record BuffDamage(int base, int building, int tower, boolean damagesHidden) {

  /** The amount before level scaling and the source's and target's buffs. */
  public int amount(boolean crownTower, boolean buildingTarget) {
    if (crownTower && tower >= 0) {
      return tower;
    }
    return buildingTarget && building >= 0 ? building : base;
  }
}
