/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.spawn.SpawnHost;

/**
 * The few facts an analysis of a battle needs about combat, apart from the events of {@link
 * WorldObserver}: every hit that lands, with who dealt it, and every death a hit causes, with who
 * made the kill. Attached with {@link BattleWorld#addCombatObserver}, it watches from outside the
 * tick and takes no part in it: nothing the battle does reads it. A battle with no combat observer
 * builds none of these records.
 *
 * <p>Each fact is told once, as it happens: a hit as the entity's hit points have taken it, before
 * the battle runs the death it may cause; a death as the battle starts to run it, before the
 * death's own damage, spawns and actions. So a killing hit is told first, then its death.
 */
public interface CombatObserver {

  /**
   * A hit landed on an entity.
   *
   * @param hit what the hit was and what it took
   */
  default void hit(Hit hit) {}

  /**
   * An entity died of a hit.
   *
   * @param death who died, and of what
   */
  default void died(Death death) {}

  /**
   * One hit that landed on an arena entity: one that reached its shield or its hit points. A hit a
   * guard turned away - on an entity that is immune, hidden, untouchable, forbids damage, or
   * already took the same source's hit, or once the battle has ended - takes nothing and is not
   * told. A hit on an entity already at 0 hit points lands, takes nothing and is told.
   *
   * <p>Who dealt it, as the battle hands it to the entity's hit points:
   *
   * <ul>
   *   <li>a unit's, a building's or a tower's own hit, and its area: the dealer and the cause are
   *       that entity;
   *   <li>a projectile's impact: the dealer is its shooter, while the shooter is in the battle, and
   *       null once it has left; the cause is the projectile;
   *   <li>an area effect's hit, a tether's included: no dealer; the cause is the area effect;
   *   <li>a buff's damage over time: the buff's source, the dealer only when it is a unit, a
   *       building or a tower, and the cause whatever it is; both null for a buff with no source or
   *       whose source has left the battle;
   *   <li>a reflected attack: the dealer and the cause are the reflecting unit;
   *   <li>a typed hit: the dealer and the cause are its source, both null once the source has left
   *       the battle; one an area effect queued has no dealer and the area effect as its cause;
   *   <li>a damage-taking action's hit: the dealer is the unit, building or tower that caused the
   *       action, the cause the area effect, projectile or entity it came from; null for one that
   *       has left the battle;
   *   <li>a kill action's kill: no dealer; the cause is the entity that caused it, the target
   *       itself for an entity that kills itself, or null;
   *   <li>a Kamikaze unit's own kill and the steps of its drain: the dealer and the cause are the
   *       unit itself, the target;
   *   <li>a damage run's hit, a fallen king's circle, a tiebreaker's clearing and its drain on a
   *       tower: neither a dealer nor a cause.
   * </ul>
   *
   * @param tick the battle tick the hit landed on
   * @param target the entity hit
   * @param dealer the unit, building or tower the hit counts for, or null for none (see above)
   * @param cause what the hit came from - a unit, building or tower, a projectile, an area effect -
   *     or null for none (see above)
   * @param asked the amount the hit came with, before the target's own reduction and its shield:
   *     what the source dealt (for a typed hit, after its type's pipeline), or for a kill the hit
   *     points it was queued with
   * @param reached the amount as it reached the target's shield and hit points: {@code asked} after
   *     the target's damage reduction, the source's damage percent, on a crown tower the source's
   *     crown tower percent, and the target's own runs changed it, the overkill of a killing hit
   *     included. It is {@code asked} when nothing changed it. On a target already at 0 hit points
   *     the whole of it, though {@code hitPointsLost} and {@code shieldLost} are 0; the game counts
   *     that amount as the hit's damage in its per-play statistics
   * @param hitPointsLost the hit points the target lost to it, the overkill of a killing hit left
   *     out; 0 for a hit its shield took
   * @param shieldLost the shield hit points it lost to it
   */
  record Hit(
      int tick,
      WorldEntity target,
      WorldEntity dealer,
      SpawnHost cause,
      int asked,
      int reached,
      int hitPointsLost,
      int shieldLost) {}

  /**
   * The death of an arena entity whose hit points a hit took to zero, told once. A death outside a
   * hit is not told here: a lifetime's last step, the removal at the end of a bomb's deploy, and a
   * rider let go as its carrier leaves (see {@link WorldObserver#decayDied}, {@link
   * WorldObserver#diedAtRemoval} and {@link WorldObserver#parentLeft}).
   *
   * @param tick the battle tick of the death
   * @param dying the entity that died
   * @param killer what killed it: the unit, building or tower of a direct hit or its area, the
   *     projectile of an impact, the area effect of an area effect's hit, the reflecting unit of a
   *     reflected attack, the source of a typed hit or a buff's damage, the cause of a
   *     damage-taking action's hit, the entity that caused a kill; the entity itself for a Kamikaze
   *     unit's own kill; null for none: a typed hit's or a buff's source that has left the battle,
   *     a damage run's hit, a fallen king's circle, a tiebreaker's clearing and drain, a kill with
   *     no killer
   * @param killingSide the side the kill counts for, or -1 for none: the killer's side; for a
   *     buff's damage the side the buff was applied for, with a killer or without; for a damage
   *     run's hit, which has no killer, the side it was dealt for before client 17 and none since
   */
  record Death(int tick, WorldEntity dying, BattleEntity killer, int killingSide) {}
}
