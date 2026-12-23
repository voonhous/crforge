/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.SideAndName;

/**
 * One hit that landed, or one kill, and the object it counts for: the fact {@link CombatStats}
 * records and {@link Tally} sums. A hit and the kill it makes are two credits.
 *
 * <p>A credit holds the objects themselves, and an object can change after the hit: a hero
 * Barbarian turned over stands on the other side and carries no play, a deflected projectile
 * carries the deflector's play. So the side, the name and the card play a credit counts for are
 * read as it is recorded and kept here ({@link #sideAndName}, {@link #cardPlay}): what an object
 * did before such a change stays with the side and the play it had then.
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
 * @param sideAndName the side and the row name of the object it counts for, as they stood at the
 *     hit or the kill; null for no source
 * @param cardPlay the card play it counts for, read at the hit or the kill from the object {@link
 *     Groupings#identifiedBy} names; null for no source
 */
public record Credit(
    int tick,
    SpawnHost by,
    SpawnHost cause,
    WorldEntity target,
    int damage,
    int shieldDamage,
    boolean onCrownTower,
    boolean kill,
    SideAndName sideAndName,
    CardPlay cardPlay) {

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
