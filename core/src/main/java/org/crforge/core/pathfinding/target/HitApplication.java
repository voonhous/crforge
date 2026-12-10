/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.target;

import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * One hit of an attack: what it writes back into the attacker's own targeting component, whether it
 * lands at all, and the damage it carries to its target.
 *
 * <p>In the order the standard game runs it:
 *
 * <ul>
 *   <li>the hit-started flag is raised before any guard, so even a hit that is then refused counts
 *       as started;
 *   <li>a unit that may not attack discards the hit here;
 *   <li>the long-distance cancel: a target that has left the attack range, widened by the published
 *       allowance, during the wind-up is missed, and the hit lands on nothing. A building never
 *       cancels, nor does a dasher that is immune after its dash;
 *   <li>a hit not cancelled for distance tells the owner it was let through, which restarts the
 *       countdown of a row's buff while it is not attacking; a missed hit does not;
 *   <li>the load countdown is reloaded with the load time, unless a wind-up-first unit's hit missed
 *       and the match keeps such a unit loaded;
 *   <li>the special-hit decision, after which a special hit clears the charge and an ordinary hit
 *       of a unit without a charge counts itself in the same field;
 *   <li>the damage of one hit at the owner's level, the special one for a special hit;
 *   <li>a unit with a stop time after its attack has its attack block timer set to it;
 *   <li>the hit itself: the direct hit for a unit without a projectile, and for a unit with one the
 *       launch of its projectiles, which a cancelled hit skips; a special hit fires the special
 *       projectile when the row has one. In an attack sequence of two or more the entry's
 *       projectile decides instead, with no fallback to the row's: an entry without one hits
 *       directly. Before a direct hit, a unit that tracks a charge deals its charged damage when
 *       the charge is complete, and has the charge reset, complete or not, unless its row keeps
 *       charging after an attack. After a direct hit that was not cancelled, the buff the row
 *       applies on damage goes onto the target. An attack sequence entry with an action replaces
 *       both: the action is scheduled on the owner with the target as its cause, cancelled or not,
 *       and the buff on damage follows a hit that was not;
 *   <li>a pending special load is cleared;
 *   <li>a hit not cancelled for distance schedules the action the row runs as it attacks on the
 *       owner, with the target as its cause; a hit with no target schedules nothing. It then
 *       schedules the action the row runs on the owner itself, with the owner as its cause, target
 *       or not;
 *   <li>the end of a single-target attack is told to the owner's listening actions, and then the
 *       last hit of an attack, landed, schedules the additional attack action of the attack
 *       sequence entry it read on the owner, with the target as its cause;
 *   <li>the hit's end, where a Kamikaze owner destroys itself, landed or not; a hit discarded for
 *       distance skips it when the battle's global asks for it (game client 16.635.1, under
 *       LOGIC_SKIP_KAMIKAZE_ON_DISCARDED_HIT), which client 16.402.17 never does.
 * </ul>
 *
 * <p>The damage chosen here reaches the target only through the direct hit. A projectile computes
 * its own damage from its row when it arrives, so for a unit that fires the damage is chosen and
 * not used, as the standard game has it.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_635_1,
    note =
        "Settled: the order above, the component writes, the long-distance cancel, the direct hit"
            + " of a unit without a projectile and the launch for a unit with one. Held by the"
            + " hit cadence of every reference battle, by every hit landing on the reference's"
            + " remaining hit points and by the launch ticks of card_Musketeer and musketeer_s1;"
            + " the charged direct hit and the charge reset after it, by card_Prince and"
            + " card_DarkPrince. Supplied, not settled: the owner may always attack. Not"
            + " modelled: special hits by interval or while hidden and the columns they read, the"
            + " attack sequence step's own damage and projectile, the charged hit of a unit that"
            + " fires, whose rows are refused, the charged-hit byte, which nothing ported reads,"
            + " the projectile a buff substitutes in a hit that would not fire otherwise,"
            + " refused, the targeted hit effect and its pushback, the attacking flag on the"
            + " owner, the buff on damage of a hit every so many or over an area, and the"
            + " notifications it ends with. The action a hit runs on the owner as its own cause,"
            + " after the one with its target as cause, is held by the hero Elite Archer's index"
            + " reset, whose run puts its sequence back on 0 at every hit. The action a hit runs"
            + " on the owner with its target as cause, after a direct hit and at a launch, is"
            + " held by evo_valkyrie_vs_musketeer and evo_royalgiant_vs_musketeer. The buff on"
            + " damage after a direct hit is held by card_ElectroWizard,"
            + " status_ewiz_stuns_darkprince_charge and card_MiniSparkys. An attack sequence"
            + " entry's action in place of the launch and the direct hit, with the target as its"
            + " cause and no end told to the listening actions, is held by card_ThreeMusketeers"
            + " and cg_threemusketeers_bayonet. The direct hit of an entry without a projectile"
            + " on a unit whose row fires, in an order of two or more, is held by"
            + " evo_angrybarbarians, tv_replay_012 and tv_replay_013. The dasher's exception to"
            + " the long-distance cancel is carried and held by no run. The attack counter,"
            + " raised by a hit not cancelled for distance, is held by"
            + " golden-gaps-v1/electro_giant_struck_by_knights and card_ElectroGiant, whose"
            + " reflect keys on it. The additional attack action of an attack sequence entry after"
            + " a landed hit, and the charged damage of the entry it then selects, are held by"
            + " darkprince-charge-ladder-v1/darkprince_hero_charge_ladder, whose evolved Battle"
            + " Ram's first charged hit deals its row's special damage and its next two the"
            + " entry's. Traced on game client 16.635.1, no reference holds it yet: the"
            + " skip of the end of a hit discarded for distance under"
            + " LOGIC_SKIP_KAMIKAZE_ON_DISCARDED_HIT, which keeps a Kamikaze owner alive; the 16.402"
            + " data versions do not publish the global, and their hit always ends.")
public final class HitApplication {

  private HitApplication() {
    // Utility class
  }

  /**
   * Applies one hit of a single-target attack.
   *
   * @see #apply(TargetingState, TargetView, int, HitQueries)
   */
  public static boolean apply(TargetingState t, TargetView target, HitQueries queries) {
    return apply(t, target, -1, queries);
  }

  /**
   * Applies one hit.
   *
   * <p>Of the sink's other arguments, the extra targets the owner's buffs add and whether this is
   * the last hit are read only by the notifications, which are not modelled, so they are not taken
   * here.
   *
   * @param t the attacker's targeting component
   * @param target what the hit is aimed at, or null when the attacker has given it up
   * @param sequenceIndex which hit of the attack this is: -1 for a single-target attack, otherwise
   *     the index within the burst or the multi-target list, which only the projectile placement
   *     reads
   * @param queries the damage at the owner's level, the battle's hit ids and where damage goes
   * @return true when <b>nothing landed</b>, which is what the visit's sink answers
   */
  public static boolean apply(
      TargetingState t, TargetView target, int sequenceIndex, HitQueries queries) {
    return apply(t, target, sequenceIndex, true, queries);
  }

  /**
   * Applies one hit, knowing whether it is the last of its attack: the end of a single-target
   * attack's hit that landed is told to the owner's listening actions.
   *
   * @param t the attacker's targeting component
   * @param target what the hit is aimed at, or null when the attacker has given it up
   * @param sequenceIndex which hit of the attack this is, -1 for a single-target attack
   * @param last true for the last hit of its attack, which a single-target attack's always is
   * @param queries the damage at the owner's level, the battle's hit ids and where damage goes
   * @return true when <b>nothing landed</b>, which is what the visit's sink answers
   */
  public static boolean apply(
      TargetingState t, TargetView target, int sequenceIndex, boolean last, HitQueries queries) {
    TargetingConfig cfg = t.getConfig();
    TargetingGlobals globals = t.getGlobals();
    t.setHitStarted(true);
    if (queries.attackForbidden()) {
      return true;
    }
    boolean missed = cancelledForDistance(t, target, cfg, globals);
    // Only a hit not cancelled for distance tells the owner it was let through: a row with a buff
    // while it is not attacking restarts that countdown here, so a missed hit leaves it as it was.
    if (!missed) {
      queries.hitAllowed();
    }
    if (!(cfg.loadFirstHit() && globals.loadFirstHitKeepLoadedAfterDiscard() && missed)) {
      t.setLoadTimerMs(cfg.loadTime());
    }
    boolean special = specialDue(t, cfg);
    if (special) {
      t.setSpecialChargeTimerMs(0);
    } else if (cfg.specialChargeTime() <= 0) {
      // Without a special charge the field counts hits instead.
      t.setSpecialChargeTimerMs(t.getSpecialChargeTimerMs() + 1);
    }
    int damage = special ? queries.specialDamage() : queries.damage();
    if (!missed) {
      queries.attackCounted();
    }
    if (cfg.stopTimeAfterAttack() >= 1) {
      t.setAttackBlockTimerMs(cfg.stopTimeAfterAttack());
    }
    // A special hit fires the special projectile when there is one, any other hit the row's own.
    // In an attack sequence of two or more the entry's projectile replaces both, none included:
    // an entry without one hits directly, even on a unit whose row fires.
    boolean fires =
        queries.entryDecidesProjectile()
            ? queries.entryFires()
            : cfg.hasProjectile() || (special && cfg.hasSpecialProjectile());
    // An attack sequence entry with an action runs it in place of the launch and the direct hit,
    // even for a hit cancelled for distance; the buff on damage follows one that landed, as the
    // entry has no projectile.
    boolean entryAction = queries.entryAction();
    // A buff's projectile makes a hit fire, in place of a direct hit or beside an entry's action;
    // only its place in a hit that already fires is modelled.
    if (queries.projectileOverridden() && (!fires || entryAction)) {
      throw new UnsupportedOperationException(
          "a buff's projectile in place of a direct hit or an attack sequence entry's action is"
              + " not modelled");
    }
    if (entryAction) {
      queries.runEntryAction(target);
      if (!missed) {
        queries.buffOnDamage(target);
      }
    } else if (!fires) {
      damage = charged(cfg, damage, queries);
      DirectHit.resolve(t, target, damage, missed, queries);
      // The buff on damage follows its own direct hit; a unit that fires never reaches it.
      if (!missed) {
        queries.buffOnDamage(target);
      }
    } else if (!missed) {
      queries.launchProjectiles(t, target, sequenceIndex, special);
    }
    boolean specialLoad = t.isSpecialLoadPending();
    t.setSpecialLoadPending(false);
    // A hit not cancelled for distance runs the row's attack action after its action, direct hit or
    // launch: once for each hit, at the launch for a unit that fires and never at the impact.
    if (!missed) {
      queries.runAttackAction(target);
      // Then the action the row runs on the owner itself, its own cause, target or not.
      queries.runAttackSelfAction();
    }
    // A landed hit that ends a single-target attack, not a special one and not an entry's action,
    // is counted by the owner's listening actions.
    if (!missed && !entryAction && !specialLoad && last && queries.hitListeners()) {
      queries.attackEnded();
    }
    // Then, after the last hit of an attack that landed, the additional attack action of the attack
    // sequence entry the hit read, with the target as its cause.
    if (!missed && last) {
      queries.runAdditionalAttackAction(target);
    }
    // Last, the hit's end, where a Kamikaze owner destroys itself: skipped for a hit discarded for
    // distance when the battle's global asks for it, so that owner lives on.
    if (!missed || !queries.skipsEndOfDiscardedHit()) {
      queries.hitEnded();
    }
    return missed;
  }

  /**
   * The charged branch of a direct hit: an owner that tracks a charge deals its charged damage when
   * the charge is complete, and then has the charge reset, complete or not, unless its row keeps
   * charging after an attack.
   */
  private static int charged(TargetingConfig cfg, int damage, HitQueries queries) {
    int progress = queries.chargeProgress();
    if (progress == HitQueries.NO_CHARGE) {
      return damage;
    }
    int dealt = progress >= HitQueries.CHARGE_COMPLETE ? queries.chargedDamage() : damage;
    if (!cfg.keepChargingAfterAttack()) {
      queries.resetCharge();
    }
    return dealt;
  }

  /**
   * Whether the hit is cancelled because its target has walked out of reach during the wind-up: the
   * target must still pass the range test with the attack range widened by the published allowance,
   * and with the minimum range left out of it.
   */
  private static boolean cancelledForDistance(
      TargetingState t, TargetView target, TargetingConfig cfg, TargetingGlobals globals) {
    // A dasher that is immune to damage after its dash is the other exception to the cancel.
    if (!globals.cancelHitFromLongDistance()
        || cfg.isBuilding()
        || (cfg.dashCooldown() > 0 && cfg.dashImmuneToDamageTime() > 0)
        || target == null) {
      return false;
    }
    int range = AttackRange.attackRange(t) + globals.cancelHitFromLongDistanceRange();
    return !RangeTest.rangeTest(target, t.getOwner().getX(), t.getOwner().getY(), range, 0, false);
  }

  /**
   * Whether this hit is the special one: a loaded special attack is, and so is a charged one once
   * its charge is full. The two other routes to a special hit - every so many hits, and a unit that
   * is hidden - read columns this data does not carry.
   */
  private static boolean specialDue(TargetingState t, TargetingConfig cfg) {
    if (t.isSpecialLoadPending()) {
      return true;
    }
    if (cfg.specialChargeTime() < 1) {
      return false;
    }
    return t.getSpecialChargeTimerMs() >= cfg.specialChargeTime();
  }
}
