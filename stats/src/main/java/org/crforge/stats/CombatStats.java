/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.BattleWorld;
import org.crforge.core.battle.unit.CombatObserver;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.SideAndName;

/**
 * Records, for one battle, every hit that lands and every kill a hit makes, each with the object it
 * counts for: the credits {@link Tally} sums into damage, shield damage, tower damage and kills per
 * key. Attach it before the battle runs, then run the battle and sum:
 *
 * <pre>{@code
 * CombatStats stats = CombatStats.attach(battle.getWorld());
 * // ... step the battle ...
 * Tally<SideAndName> perTroop = stats.by(Groupings.perSideAndName());
 * long knightDamage = perTroop.of(new SideAndName(0, "Knight")).damage();
 * }</pre>
 *
 * <p>Who a hit counts for, in this order:
 *
 * <ol>
 *   <li>its dealer, when it has one: the unit, building or tower the battle counts the hit for (a
 *       spell's projectile has its side's king tower as its dealer);
 *   <li>else, for a projectile's hit, its shooter, remembered as the projectile was launched: the
 *       unit or tower that launched it, else its root (the first shooter of a projectile another's
 *       impact spawned or a projectile shot), else the area effect that launched it. A projectile
 *       whose launch it was not told of has its shooter read at the hit;
 *   <li>else what the hit came from, its cause: an area effect counts for itself, under its own
 *       name and side, and so does a projectile with no shooter;
 *   <li>else no source.
 * </ol>
 *
 * <p>A kill counts by the same rule, the dealer being its killing hit's (the hit told on the dying
 * entity just before its death, on the same tick) and the cause its killer. A hit or a kill that
 * counts for its own target - a Kamikaze unit's own kill and drain, a kill action an entity runs on
 * itself - is damage the entity dealt to itself and a death by its own hand: it is kept apart and
 * counts for no one. Only deaths a hit causes are kills: a lifetime that runs out, a bomb removed
 * at the end of its deploy and a rider let go are not.
 *
 * <p>A hit or a kill that counts for an object whose card play identity the battle core does not
 * model is refused as it is told ({@link CardPlay#of}): no path of a battle makes such an object,
 * and it is never summed under a guessed key.
 *
 * <p>Nothing in the battle reads it: it watches from outside the tick, as a combat observer and as
 * a world observer, the latter for the projectiles' launches alone.
 */
public final class CombatStats implements CombatObserver, WorldObserver {

  /** The shooter of each projectile, as it was launched. */
  private final Map<ProjectileEntity, SpawnHost> shooters = new IdentityHashMap<>();

  private final List<Credit> credits = new ArrayList<>();

  /** The last hit told, whose dealer a death told right after it on its target takes. */
  private Hit lastHit;

  private CombatStats() {}

  /**
   * Attaches a new recorder to a battle's world, as a combat observer and a world observer, and
   * returns it. Attach it before the battle's first step, or the hits before it are not counted.
   *
   * @param world the battle's world
   * @return the recorder
   */
  public static CombatStats attach(BattleWorld world) {
    CombatStats stats = new CombatStats();
    world.addObserver(stats);
    world.addCombatObserver(stats);
    return stats;
  }

  /** Every hit and kill so far, in the order told. */
  public List<Credit> credits() {
    return Collections.unmodifiableList(credits);
  }

  /**
   * The credits so far summed by a key.
   *
   * @param key the key of a credit, as {@link Groupings} gives them
   * @return the totals by key
   */
  public <K> Tally<K> by(Function<? super Credit, ? extends K> key) {
    return Tally.of(credits, key);
  }

  @Override
  public void projectileLaunched(int tick, ProjectileEntity projectile) {
    SpawnHost shooter = shooterOf(projectile);
    if (shooter != null) {
      shooters.put(projectile, shooter);
    }
  }

  @Override
  public void hit(Hit hit) {
    lastHit = hit;
    credits.add(
        credit(
            hit.tick(),
            countsFor(hit.dealer(), hit.cause()),
            hit.cause(),
            hit.target(),
            hit.hitPointsLost(),
            hit.shieldLost(),
            false));
  }

  @Override
  public void died(Death death) {
    Hit killing = lastHit;
    WorldEntity dealer =
        killing != null && killing.target() == death.dying() && killing.tick() == death.tick()
            ? killing.dealer()
            : null;
    SpawnHost killer = death.killer() instanceof SpawnHost host ? host : null;
    credits.add(credit(death.tick(), countsFor(dealer, killer), killer, death.dying(), 0, 0, true));
  }

  /**
   * A credit, with the side, the name and the card play it counts for read now, as the hit lands or
   * the kill is made: an object's side and identity can change later.
   */
  private static Credit credit(
      int tick,
      SpawnHost by,
      SpawnHost cause,
      WorldEntity target,
      int damage,
      int shieldDamage,
      boolean kill) {
    return new Credit(
        tick,
        by,
        cause,
        target,
        damage,
        shieldDamage,
        crownTower(target),
        kill,
        by == null ? null : SideAndName.of(by),
        by == null ? null : CardPlay.of(cause != null ? cause : by));
  }

  /** Who a hit or a kill counts for, by the rule in the class comment; null for no source. */
  private SpawnHost countsFor(WorldEntity dealer, SpawnHost cause) {
    if (dealer != null) {
      return dealer;
    }
    if (cause instanceof ProjectileEntity projectile) {
      SpawnHost shooter = shooters.get(projectile);
      if (shooter == null) {
        shooter = shooterOf(projectile);
      }
      if (shooter != null) {
        return shooter;
      }
    }
    return cause;
  }

  /** A projectile's shooter as it stands: its owner, else its root, else its area launcher. */
  private static SpawnHost shooterOf(ProjectileEntity projectile) {
    if (projectile.getOwner() != null) {
      return projectile.getOwner();
    }
    if (projectile.getRoot() != null) {
      return projectile.getRoot();
    }
    return projectile.getAreaLauncher();
  }

  /** Whether an entity is a crown tower, the king tower or a princess tower. */
  private static boolean crownTower(WorldEntity entity) {
    return entity.getTargetView().isCrownTowerTarget();
  }
}
