/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.WorldEntity;

/**
 * One hit that landed, or one kill, and the object it counts for: the fact {@link CombatStats}
 * records and {@link Tally} sums. A hit and the kill it makes are two credits.
 *
 * @param tick the battle tick of the hit or the kill
 * @param by the object the hit or the kill counts for (see {@link CombatStats} for the rule): a
 *     unit, building or tower, an area effect, or a projectile whose shooter is not known; null for
 *     none, a hit with no source
 * @param cause what the hit came from, the unit, building or tower, the projectile or the area
 *     effect, as the battle told it; for a kill, its killer; null for none. A key that needs more
 *     than the object a credit counts for reads it here: a spell's projectile counts for its side's
 *     king tower, and is the cause.
 * @param target the entity hit or killed
 * @param damage the hit points the target lost to the hit, the overkill left out; 0 for a kill
 * @param shieldDamage the shield hit points it lost to the hit; 0 for a kill
 * @param onCrownTower whether the target is a crown tower, the king tower or a princess tower
 * @param kill true for the kill, false for the hit
 */
public record Credit(
    int tick,
    SpawnHost by,
    SpawnHost cause,
    WorldEntity target,
    int damage,
    int shieldDamage,
    boolean onCrownTower,
    boolean kill) {

  /** True for a hit or a kill with no source: no dealer and no cause. */
  public boolean noSource() {
    return by == null;
  }

  /**
   * True for a hit or a kill that counts for the target itself, as a Kamikaze unit's own kill and
   * drain or a kill action an entity runs on itself: damage it deals to itself, not damage dealt.
   */
  public boolean toItself() {
    return by != null && by == target;
  }
}
