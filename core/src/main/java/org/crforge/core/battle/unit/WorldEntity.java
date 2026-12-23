/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.crforge.core.util.ValidationUtils.checkArgument;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;
import lombok.Getter;
import lombok.Setter;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.EntityActions;
import org.crforge.core.battle.action.ActionContext;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.action.ActionOwner;
import org.crforge.core.battle.action.AirToGround;
import org.crforge.core.battle.action.ArcPullToPosition;
import org.crforge.core.battle.action.BarbBarrelHeroReRoll;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.action.Berserk;
import org.crforge.core.battle.action.BlowdartController;
import org.crforge.core.battle.action.BlowdartDamage;
import org.crforge.core.battle.action.BurstAttack;
import org.crforge.core.battle.action.DamageHeard;
import org.crforge.core.battle.action.DamageType;
import org.crforge.core.battle.action.GhostEvo;
import org.crforge.core.battle.action.GiantBufferBuff;
import org.crforge.core.battle.action.GroundToAir;
import org.crforge.core.battle.action.MusketeerSnipe;
import org.crforge.core.battle.action.OverrideAbilityButtonState;
import org.crforge.core.battle.action.ResetPath;
import org.crforge.core.battle.action.ResetTarget;
import org.crforge.core.battle.action.RunActionOnInstigatorDeath;
import org.crforge.core.battle.action.RunActionOnTroopDestroyed;
import org.crforge.core.battle.action.TakeDamage;
import org.crforge.core.battle.action.Taunt;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.filter.FilterSubject;
import org.crforge.core.battle.filter.ObjectCensus;
import org.crforge.core.battle.projectile.ProjectileAmounts;
import org.crforge.core.battle.projectile.ProjectileData;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.projectile.ProjectileLauncher;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnArguments;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.spawn.SpawnPerform;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.EntityFlags;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.combat.AreaDamage;
import org.crforge.core.pathfinding.combat.DamageApplication;
import org.crforge.core.pathfinding.combat.DamageQueries;
import org.crforge.core.pathfinding.combat.DamageResult;
import org.crforge.core.pathfinding.combat.Healing;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.crforge.core.pathfinding.combat.LevelScaling;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.crforge.core.pathfinding.combat.RarityTable;
import org.crforge.core.pathfinding.combat.ScalingGlobals;
import org.crforge.core.pathfinding.combat.ScalingMode;
import org.crforge.core.pathfinding.index.SpatialIndex;
import org.crforge.core.pathfinding.move.MovementState;
import org.crforge.core.pathfinding.target.DefaultSelectionQueries;
import org.crforge.core.pathfinding.target.DefaultTargetSelection;
import org.crforge.core.pathfinding.target.HitApplication;
import org.crforge.core.pathfinding.target.HitQueries;
import org.crforge.core.pathfinding.target.ReferenceSetter;
import org.crforge.core.pathfinding.target.RemovalNotice;
import org.crforge.core.pathfinding.target.SelectionChain;
import org.crforge.core.pathfinding.target.TargetView;
import org.crforge.core.pathfinding.target.TargetingConfig;
import org.crforge.core.pathfinding.target.TargetingOutcome;
import org.crforge.core.pathfinding.target.TargetingState;
import org.crforge.core.pathfinding.target.ValidatorQueries;

/**
 * An entity that stands on the arena: it has a position, a collision circle and a side, the spatial
 * index lists it, the building overlay may stamp it, and other entities may target it. Every troop
 * and every building is one, so they are all of the character kind and share one band of ids.
 *
 * <p>The entity's position and state live in its {@link GridEntity}; there is no second copy to
 * keep in step. Its {@link TargetView} is the identity other entities hold a reference by, so it is
 * created once and kept for the entity's whole life.
 *
 * <p>An entity is created at a level. Its hit points and its damage are the published columns
 * scaled to that level at creation, and again when an action changes its level; the level itself is
 * kept packed against the entity's rarity, as the scaling reads it. An entity whose hit points at
 * its level are not positive carries no hit-points object and counts as alive.
 *
 * <p>Every one of them, a tower as much as a troop, carries a targeting component: the working
 * state of its target choice and its attack, and the selection chain that answers which target it
 * should have. Whether the component runs, and what drives it, is the subclass's to decide; what
 * the component needs from the battle is kept here once. Every arena entity of a tick is made known
 * to it before any visit, the opposing side's towers become its default targets, a hit it lands
 * goes through the hit application, and an entity that leaves the battle is dropped from it at
 * once.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_635_1,
    note =
        "Settled: the level packed against the rarity at creation, the hit points and the damage"
            + " at that level, a unit that fires with no damage of its own taking its"
            + " projectile's damage at its level, the alive answer, the removal test, the tag"
            + " word recomputed at the pre-hook from the one-step word, the actions' tags and the"
            + " listed buffs' tags, and that a removable entity leaves the holder at the next"
            + " cleanup, which tells every other entity at once; a targeting component on every"
            + " entity, seeded with the opposing side's towers, whose hits go through the hit"
            + " application, whose area, for a row with an area radius, takes the entity as its"
            + " owner, and whose reference to an entity that left is dropped by the removal"
            + " notice; the component's bypass byte at 1, so a target killed earlier in the pass"
            + " is kept and attacked until the cleanup, held by the reference battles"
            + " troops_minipekka_vs_pekka and status_zap_interrupts_megaminion_minipekka; the"
            + " lost-reference query of a loss in the preloaded windup, its stop held by"
            + " troops_minipekka_vs_pekka, spell_rage_into_push and random_battle16_s0007, its"
            + " run-on answers for a row centred on itself, a projectile that does not home and a"
            + " running burst by a unit test of every shipped row alone; a level change moving"
            + " the level, the damage from the next hit, the maxima and, on a rise only, the hit"
            + " points by their share; a death handing what killed it - the unit, the projectile,"
            + " the typed hit's source still in the battle, the killer - to the battle's death"
            + " handler; a row swap reading the new row from then on, the maxima recomputed at"
            + " the kept level and the hit points kept; the attack sequence's entry at the index"
            + " giving the next hit's projectile and damage for an order of two or more, and an"
            + " index-setting action storing only below the order's length; a shield created full"
            + " at its value at the level by the card hit-points rule, every hit it takes"
            + " reported, the excess of a hit lost, and its break resetting an attacker with an"
            + " attack sequence, held by card_RoyalRecruits, evo_royalrecruits_vs_musketeer,"
            + " status_guards_shields_vs_valkyrie_and_archers and card_SkeletonWarriors - the"
            + " reset, a shield and its maximum kept through a swap to a row without a shield,"
            + " held by dpshield_zap_tap_heal and dpshield_tap_heal, and a shield through a level"
            + " change, held by no run; the"
            + " pending-damage slot summing the damage of the shots on their way and raising the"
            + " duration to a shot's flight rounded up to 50 ms, at most 1000, and the level the"
            + " pending-damage rule reads the row's full hit points at, held by the battle"
            + " references' re-locks and drops, the rounding, the raise, the cap and the level by"
            + " unit tests alone. Once an air-to-ground run has held it, the pre-hook folds the"
            + " height changes pushed since the last one into its height offset and reads its"
            + " layer from its tag word and live height, held by spell_vines_into_push,"
            + " cg_vines_king_giant_minipekka and card_Vines; once a knock has started on it, the"
            + " same with each push's floor and FORCE_IS_AIR, and the hold, layer and contact"
            + " tags of its word told as they change, held by cg_megaknight_evo_uppercut_giant"
            + " and evo_megaknight_vs_musketeer. The fold runs for an entity without a movement"
            + " component too, so a Moving Cannon broken down under a knock comes down with it,"
            + " held by rascalboy_push_cannon_lands_front and rascalboy_push_cannon_lands_side."
            + " The row's action run as it attacks, scheduled on"
            + " the entity with the hit's target as its cause and run in its pending pass of the"
            + " same tick, held by evo_valkyrie_vs_musketeer and evo_royalgiant_vs_musketeer;"
            + " nothing scheduled for a hit with no target, carried and held by no run. Every hit"
            + " its target's bookkeeping lets through counted by the entity, its BuffAfterHits"
            + " entry reached applied to itself and the counter back to 0 at the last, held by"
            + " evo_barbarians_vs_musketeer and evo_bats_vs_musketeer; a list of counts, a"
            + " projectile's shooter and a reflecting unit by BattleBuffAfterHitsTest; a typed"
            + " hit's and damage over time's count of a BuffAfterHits row refused. Traced on game"
            + " client 16.635.1, held by no reference yet: the buff on damage the drain applies"
            + " and its time read at the drain from the attack sequence entry the index then"
            + " selects, in an order of two or more, its CustomBuffOnDamage when it names one and"
            + " its CustomBuffOnDamageTime when 0 or more, else the row's; no buff or a time of 0"
            + " applying nothing; by BattleAttackSequenceBuffOnDamageTest alone. Also traced on"
            + " 16.635.1, no reference holds it yet: a hit discarded for distance skips its end"
            + " under the battle's LOGIC_SKIP_KAMIKAZE_ON_DISCARDED_HIT.")
public abstract class WorldEntity extends BattleEntity implements ActionOwner, SpawnHost {

  /** Side of the player at the low end of the arena. */
  public static final int SIDE_BOTTOM = 0;

  /** Side of the player at the high end of the arena. */
  public static final int SIDE_TOP = 1;

  /** The slot of the targeting component the combat gate switches, on a character and a tower. */
  private static final int GATED_SLOT = 0;

  /** The longest flight the pending duration is raised to, in milliseconds. */
  private static final int MAX_PENDING_DURATION_MS = 1000;

  /** The global that lets an area attack run on once its target has gone. */
  private static final String ALLOW_AOE_ATTACKS_WITHOUT_TARGET = "ALLOW_AOE_ATTACKS_WITHOUT_TARGET";

  /** The battle's shared arena state. */
  protected final BattleWorld world;

  /** The entity's data row, which a data-changing action may swap for another. */
  @Getter private UnitData data;

  /** The entity as the routing grid, the spatial index and the overlay see it. */
  @Getter private final GridEntity view;

  /** The entity as a target: what every other entity's selection and validation look at. */
  @Getter private final TargetView targetView;

  /** The entity's level, packed against its rarity; see {@link PackedLevel}. */
  @Getter private int packedLevel;

  /** The entity's hit points, or null when its hit points at its level are not positive. */
  @Getter private final HitPoints hitPoints;

  /**
   * True once the entity has left the battle. A reference that outlives it, such as a typed hit's
   * source, then answers the level it had but no longer its own rarity row.
   */
  @Getter private boolean left;

  /** The entity's action holder, made the first time anything schedules on it; null until then. */
  private ActionHolder actionHolder;

  /**
   * The card play the entity traces back to (see {@link PlayIdentity}): a unit a card play makes
   * takes the play's, a unit another object makes its maker's, a tower none.
   */
  @Setter private PlayIdentity identity = PlayIdentity.NOT_MODELLED;

  /** The entity's variables, which its actions write and expressions from it read. */
  private final Map<Integer, Integer> variables = new HashMap<>();

  /** Damage of one hit at the entity's level, which a level change moves. */
  @Getter private int damage;

  /** The working state of the entity's targeting component: its reference and attack timing. */
  @Getter private final TargetingState targeting;

  /** The hooking or pingpong projectile the targeting component is held on, or null for none. */
  private ProjectileEntity held;

  /** Answers which target the targeting component should have now. */
  @Getter private final SelectionChain selection;

  /** The buffs listed on the entity, in slot 3, and what they make of its speeds. */
  @Getter private final BuffComponent buffs;

  /**
   * How many attacks the entity has made that were not cancelled for distance: with its id, the key
   * a reflecting target deals its damage back by, once per attack.
   */
  @Getter private int attackCount;

  /**
   * The attack keys a reflecting entity has dealt its damage back for, never cleared: each the
   * attack count and id of the one the reflect keyed the hit by (see {@link #reflectOnce}).
   */
  private final List<Long> reflectedKeys = new ArrayList<>();

  /** Whether the hit speed was 0 at the last combat gate: a stun was holding the entity. */
  private boolean gateStunned;

  /** True once the opposing side's towers have been registered as default targets. */
  private boolean towersRegistered;

  /**
   * The world's pre-pass that last listed the entity among the arena entities, or -1 before the
   * first; the next pre-pass tells the entities that arrived since from it.
   */
  int listedPass = -1;

  /**
   * The world's pre-pass at which the entity last registered every listed arena entity as a
   * candidate, or -1 before the first.
   */
  private int candidatesPass = -1;

  /**
   * @param world the battle's shared arena state
   * @param data the entity's published columns
   * @param view the entity as the grid sees it
   * @param targetingConfig the entity's targeting columns
   * @param level the entity's level, counted from 1; a king tower's may be 0, one below its
   *     rarity's first level
   */
  protected WorldEntity(
      BattleWorld world,
      UnitData data,
      GridEntity view,
      TargetingConfig targetingConfig,
      int level) {
    super(KIND_CHARACTER);
    checkArgument(data.rarity() != null, () -> data.name() + " has no rarity to scale by");
    this.world = world;
    this.data = data;
    this.view = view;
    // The view's flag words are numbered as the battle's game tags table numbers the tags.
    view.setFlagBits(world.getFlagBits());
    this.targetView = new TargetView(view, targetingConfig);
    this.targeting = new TargetingState();
    targeting.setOwner(view);
    targeting.setConfig(targetingConfig);
    // The entity's running actions hear of every reference its setter stores.
    targeting.setReferenceListener(this::referenceStored);
    // A row that loads before its first hit is born with its whole load still to run: the
    // countdown starts at LoadTime and only the targeting visits run it down, so a unit that has
    // just deployed winds up the full load before it can fire.
    if (targetingConfig.loadFirstHit()) {
      targeting.setLoadTimerMs(targetingConfig.loadTime());
    }
    // The selection asks the battle the validator's pending-damage questions about a candidate.
    this.selection =
        new SelectionChain(
            world.getIndex(),
            targeting,
            world.getTileMap().height(),
            world.getValidatorQueries(),
            DefaultSelectionQueries.standard1v1(),
            DefaultTargetSelection.Rules.standard());
    // The component's bypass byte is 1, so a target killed earlier in the pass is kept to the
    // cleanup.
    targeting.setAliveCheckBypass(true);
    // A match's end holds every attack timer at zero.
    selection.setAttackTimersHeld(world::isMatchEnded);
    // A building with no reference resets its attack, and asks to resume, only when it has hit
    // points at the first level, as a walking unit always does: a Cannon, an Inferno Tower or a
    // crown tower does, a bomb or a dummy of the buildings table does not.
    selection.setBuildingKeepsAttacking(data.hitpoints() != 0);
    // An attack whose reference went in the preloaded windup stops or runs on by the row.
    boolean aoeWithoutTarget = world.getRecords().globalBoolean(ALLOW_AOE_ATTACKS_WITHOUT_TARGET);
    selection.setStopsWithoutTarget(
        () -> stopsWithoutTarget(this.data, targeting.getBurstProgressMs(), aoeWithoutTarget));
    selection.setHitSink(
        (target, sequenceIndex, extraTargets, last) -> {
          refuseHit();
          return HitApplication.apply(targeting, target, sequenceIndex, last, hitQueries());
        });
    // The attack timer, the dash and the special loads step by the time the buffs scale.
    this.buffs = new BuffComponent(this, world);
    selection.setTimeScaler(buffs::hitSpeed);
    // A timer-driven sequence's index is the window its attack timer has reached.
    selection.setWindowWalk(attackTimerMs -> this.data.attackSequence().windowAt(attackTimerMs));
    attach(buffs);
    // Every entity carries a buff component, which the priority rule asks about, and the targeting
    // visit too before it clears a dash wind-up that has lost its reference.
    targetView.setBuffComponentPresent(true);
    selection.setBuffComponentPresent(true);
    if (data.ignoreTargetsWithBuff() != null) {
      // A row that ranks the carriers of a buff lower asks each candidate's buff list for it.
      String ranked = data.ignoreTargetsWithBuff();
      selection.setDeprioritizingBuffCarrier(
          candidate -> world.entityOf(candidate.getEntity()).getBuffs().carries(ranked));
    }
    // A king tower's level is packed as the battle's setup packs it, with no floor, so a king
    // level of 0 stands one step below the rarity's first level; every other row's is re-based on
    // its rarity from a Common level.
    this.packedLevel =
        data.king()
            ? PackedLevel.king(level, data.rarity())
            : PackedLevel.fromLevel(level, data.rarity());
    targetView.setPendingDamageKey(packedLevel);
    ScalingGlobals globals = ScalingGlobals.standard();
    int maximum =
        LevelScaling.hitpoints(
            globals,
            data.hitpoints(),
            packedLevel,
            data.rarity(),
            data.king(),
            data.summonerTower());
    this.hitPoints = maximum > 0 ? new HitPoints(maximum) : null;
    if (hitPoints != null) {
      hitPoints.setDecayStep(HitPoints.decayStep(maximum, data.lifeTimeMs()));
      // The shield starts full, at its value at the level by the card rule.
      int shield = shieldAt(data, packedLevel);
      hitPoints.setShieldMaximum(shield);
      hitPoints.setShield(shield);
    }
    this.damage = damageAt(packedLevel);
    // A candidate advertises its current hit points to an attacker that prefers the weakest.
    targetView.setHitPointsPresent(hitPoints != null);
    targetView.setCrownTowerTarget(data.king() || data.summonerTower());
    refreshHitPoints();
  }

  /**
   * The lost-reference query, asked while the entity holds no reference in its preloaded windup:
   * without the global that lets an area attack run on without a target, it stops; an attack
   * centred on itself and a running burst run on; then a row without a projectile stops, and one
   * with a projectile stops only when it homes.
   *
   * @param data the entity's row
   * @param burstProgressMs the burst's progress; a burst runs while it is above zero
   * @param aoeWithoutTarget the global ALLOW_AOE_ATTACKS_WITHOUT_TARGET
   */
  static boolean stopsWithoutTarget(UnitData data, int burstProgressMs, boolean aoeWithoutTarget) {
    if (!aoeWithoutTarget) {
      return true;
    }
    if (data.selfAsAoeCenter() || burstProgressMs > 0) {
      return false;
    }
    return data.projectile() == null || data.projectile().homing();
  }

  /**
   * Takes one damage event.
   *
   * <p>An entity without hit points takes nothing. Everything the rest of the battle reads about
   * this entity's hit points - whether it is alive, and what an attacker that prefers the weakest
   * candidate sees - is brought back into step here, so no pass can read a stale answer.
   *
   * <p>A death the event causes is not run here: the battle tells its observers of the event first,
   * then runs the death with what dealt it.
   *
   * @param damage hit points the source is dealing, before the two sides' buffs
   * @param dedupeId id of a source that must land on this entity only once; 0 for a direct hit
   * @param directionX direction of the hit along the arena's width
   * @param directionY direction of the hit along the arena's length
   */
  public DamageResult takeDamage(int damage, int dedupeId, int directionX, int directionY) {
    return takeDamage(damage, dedupeId, directionX, directionY, false);
  }

  /**
   * Deals one damage event to the entity, as {@link #takeDamage(int, int, int, int)} does.
   *
   * @param passesHidden true for a hit the damage entry lets through while the entity is hidden: an
   *     area effect's that reaches hidden units
   */
  public DamageResult takeDamage(
      int damage, int dedupeId, int directionX, int directionY, boolean passesHidden) {
    return takeDamage(damage, dedupeId, directionX, directionY, passesHidden, null, null);
  }

  /**
   * Deals one damage event to the entity, as {@link #takeDamage(int, int, int, int)} does.
   *
   * @param passesHidden true for a hit the damage entry lets through while the entity is hidden: an
   *     area effect's that reaches hidden units
   * @param dealer the character or tower that dealt the hit and counts it once the bookkeeping lets
   *     it through, a projectile's shooter for its impact; null for a hit none dealt
   * @param cause what the hit came from - the unit, the projectile, the area effect - which a
   *     shield the hit breaks names as the cause of its action; null for none
   */
  DamageResult takeDamage(
      int damage,
      int dedupeId,
      int directionX,
      int directionY,
      boolean passesHidden,
      WorldEntity dealer,
      SpawnHost cause) {
    return takeDamage(damage, dedupeId, directionX, directionY, passesHidden, dealer, cause, null);
  }

  /**
   * Deals one damage event to the entity, as {@link #takeDamage(int, int, int, int)} does.
   *
   * @param heard told in the subtraction, before anything is taken off, or null: the listening runs
   *     of the projectile that dealt the hit
   */
  DamageResult takeDamage(
      int damage,
      int dedupeId,
      int directionX,
      int directionY,
      boolean passesHidden,
      WorldEntity dealer,
      SpawnHost cause,
      Runnable heard) {
    return takeDamage(
        damage, dedupeId, directionX, directionY, passesHidden, dealer, cause, heard, false);
  }

  /**
   * Deals one damage event to the entity, as {@link #takeDamage(int, int, int, int)} does.
   *
   * @param noCounter true for a hit whose damage is flagged NoCounter: the entity's runs are told
   *     so, and a counter does not answer it
   */
  DamageResult takeDamage(
      int damage,
      int dedupeId,
      int directionX,
      int directionY,
      boolean passesHidden,
      WorldEntity dealer,
      SpawnHost cause,
      Runnable heard,
      boolean noCounter) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    DamageResult result =
        DamageApplication.damage(
            hitPoints,
            damage,
            dedupeId,
            directionX,
            directionY,
            damageQueries(passesHidden, dealer, true, heard, cause, false, noCounter));
    shieldHit(damage, shieldBefore, cause);
    refreshHitPoints();
    return reportHit(result, dealer, cause, damage, hitPointsBefore, shieldBefore);
  }

  /**
   * Takes a reflected attack's damage, as the damage drain deals it: the damage entry as any hit's,
   * with the battle's holds, the hidden test and the untouchable test lifted, the one struck never
   * riding on a parent. The hit does not pierce immunity, so an unkillable target is held at 1 hit
   * point as by any other hit, and a target whose tags forbid damage takes none of it.
   */
  DamageResult takeReflectedDamage(
      WorldEntity reflecting, int damage, int directionX, int directionY) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    // The reflected hit names the reflecting unit as its source, so the entry would scale it by
    // that unit's percents as any hit's; no Ladder card gives a reflecting unit a buff that sets
    // one, and no recording holds it.
    if (reflecting.getBuffs().damagePercent() != 100
        || reflecting.getBuffs().crownTowerDamagePercent() != 100) {
      throw new UnsupportedOperationException(
          "a reflected attack from "
              + reflecting.name()
              + " on "
              + name()
              + ", whose buffs scale its damage, is not modelled");
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    boolean crownTower = targetView.isCrownTowerTarget();
    DamageResult result =
        DamageApplication.damage(
            hitPoints,
            damage,
            0,
            directionX,
            directionY,
            new DamageQueries() {
              @Override
              public boolean crownTowerTarget() {
                return crownTower;
              }

              // The bookkeeping refuses the reflected hit, as any hit that does not pierce
              // immunity, on an entity whose tag word holds NO_DAMAGE (an evolved Skeleton Army's
              // spectral soldier, a ghost of the evolved Minion Horde): it keeps the reflect's
              // buff, taken before the hit, and loses nothing.
              @Override
              public boolean damageForbidden() {
                return (view.getFlags() & view.getFlagBits().noDamage()) != 0;
              }

              @Override
              public int modifyDamage(int amount) {
                return buffs.damageReduction(amount);
              }

              // The reflecting unit dealt the hit, and counts it.
              @Override
              public void hitCounted() {
                reflecting.countHit(WorldEntity.this, true);
              }

              @Override
              public void hitPointsTaken(int amount) {
                scheduleDamageTaken();
              }

              // The subtraction holds an entity whose tag word holds UNKILLABLE at 1 hit point at
              // least: the reflected hit does not pierce immunity.
              @Override
              public boolean unkillable() {
                return WorldEntity.this.unkillable();
              }
            });
    shieldHit(damage, shieldBefore, reflecting);
    refreshHitPoints();
    return reportHit(result, reflecting, reflecting, damage, hitPointsBefore, shieldBefore);
  }

  /** Refuses a hit whose path to a reflecting entity's reflect is not modelled. */
  private void refuseReflect(String hit) {
    if (data.reflectedAttackBuff() != null) {
      throw new UnsupportedOperationException(
          name() + " reflects and takes " + hit + ", whose reflect is not modelled");
    }
  }

  /**
   * Lists the attack a hit on this reflecting entity came from, by the attack count and id of the
   * one the reflect keys it by - on client 17 the hit's source, a rider for its own shot; before it
   * the one struck back, the parent a rider rides on, so every shot of a parent's riders is the
   * parent's current attack: true the first time, when the reflect deals its damage, and false for
   * every later hit of the same attack.
   */
  boolean reflectOnce(WorldEntity keyed) {
    long key = ((long) keyed.getAttackCount() << 32) | (keyed.getId() & 0xffffffffL);
    if (reflectedKeys.contains(key)) {
      return false;
    }
    reflectedKeys.add(key);
    return true;
  }

  /**
   * The death slot's component switches: what the dying entity no longer does, switched off once
   * what its buffs leave has been made and before its death damage. The entity is still visited by
   * the rest of the tick and leaves the holder only in its closing cleanup.
   */
  protected void deathSwitches() {}

  /**
   * The death of the entity, in the pass whose hit took its hit points to zero, once the battle has
   * told its observers of that hit: the battle's death slot, which switches off what the entity no
   * longer does, and its death handler. The killing side is the attacker's, and none without one.
   *
   * @param attacker what killed it, or null for nothing
   */
  void die(BattleEntity attacker) {
    die(attacker, sideOf(attacker));
  }

  /**
   * The death of the entity, with the side of the hit that killed it given apart from the attacker,
   * as damage over time gives the side its buff was applied for. With no attacker and a side - the
   * damage of a buff whose source is gone, or a hit of the evolved Dart Goblin's poison run - the
   * game's death handler hands the killed action a cause that carries that side alone, no object.
   *
   * @param attacker what killed it, or null for nothing
   * @param killingSide the side of the killing hit, or -1 for none
   */
  void die(BattleEntity attacker, int killingSide) {
    // The combat observers hear of the death before the death handler runs it.
    if (world.getEvents().combatListening()) {
      world.getEvents().died(this, attacker, killingSide);
    }
    world.getDeaths().entityDied(this, attacker, killingSide);
  }

  /** The side of what killed an entity: an arena entity's, a projectile's or an area effect's. */
  private static int sideOf(BattleEntity attacker) {
    if (attacker instanceof WorldEntity entity) {
      return entity.side();
    }
    if (attacker instanceof ProjectileEntity projectile) {
      return projectile.getSide();
    }
    if (attacker instanceof AreaEffectEntity areaEffect) {
      return areaEffect.side();
    }
    return -1;
  }

  /**
   * Makes every arena entity of this tick known to the entity's selection. The first call that
   * finds the opposing side's towers also registers its princess towers as the default targets, in
   * creation order along the arena's width, and seeds the selection with its king, which is no
   * candidate itself. A rider registered in the command pass of the battle's first tick, before any
   * pre-pass has listed the towers, has them registered by that tick's pre-pass.
   */
  void registerCandidates(List<WorldEntity> present) {
    int enemy = opposing(side());
    if (!towersRegistered
        && present.stream()
            .anyMatch(e -> e instanceof TowerEntity tower && tower.getPlacedSide() == enemy)) {
      towersRegistered = true;
      for (WorldEntity entity : present) {
        if (entity instanceof TowerEntity tower && tower.getPlacedSide() == enemy) {
          if (tower.getData().king()) {
            // The king fills the side's tower slot: it seeds the selection and is no candidate.
            selection.register(tower.getTargetView());
            if (selection.getSeed() == null) {
              selection.setSeed(tower.getTargetView());
            }
          } else {
            selection.registerTower(tower.getTargetView());
          }
        }
      }
    }
    // By index: the pre-pass calls this for every entity, and an iterator each time is garbage.
    for (int i = 0; i < present.size(); i++) {
      WorldEntity entity = present.get(i);
      if (selection.view(entity.getView()) == null) {
        selection.register(entity.getTargetView());
      }
    }
  }

  /**
   * {@link #registerCandidates(List)} at a pre-pass, with the arena entities the pre-pass lists
   * that the one before it did not. An entity that registered the whole list at the pre-pass before
   * holds every entity of it that is still in the battle: a registration is dropped only when its
   * entity leaves the battle, which it never comes back to. Only the arrivals can then be missing,
   * so it asks only of them, in the list's order, and registers the same entities in the same order
   * as a walk over the whole list would.
   *
   * @param present the arena entities the pre-pass lists
   * @param arrivals those of them the pre-pass before did not list, in the same order
   * @param pass the pre-pass's number, one more than the one before
   */
  void registerCandidates(List<WorldEntity> present, List<WorldEntity> arrivals, int pass) {
    boolean holdsLastList = candidatesPass == pass - 1 && towersRegistered;
    registerCandidates(holdsLastList ? arrivals : present);
    candidatesPass = pass;
  }

  /**
   * The entity has gone over to the other side, as the barbarian of a turned reroll does: its
   * default targets are those of the side it faces now. The game reads them from the side the
   * entity is on each time it selects, the king facing that side as the seed and that king's side's
   * princess towers as the candidates, so the ones registered for its first side are dropped and
   * the opposing side's towers still in the battle registered at once, as the first registration
   * does.
   */
  void defaultTargetsTurnedOver() {
    selection.clearDefaultTargets();
    towersRegistered = false;
    registerCandidates(world.presentListed());
  }

  /**
   * The side change of a buff that switches teams, as an instance moves its carrier to the side it
   * was applied for and as it moves the carrier back: nothing for a side below 0 or the side the
   * entity is on. Otherwise the entity takes the side, and its identity loses its deck slot, its
   * cast id, variant and card id kept, so it credits no deck card from then on, back on its own
   * side as well; a character is then kept from every character's targeting for the attack-finish
   * time, as a spawned child is. Nothing else changes: its hit points, position, target, attack
   * timing, other buffs and level. Its default targets become those of the side it is on now.
   *
   * @param side the side it goes to
   */
  void switchSide(int side) {
    if (side < 0 || side == side()) {
      return;
    }
    view.setSide(side);
    if (identity.modelled()) {
      identity =
          new PlayIdentity(
              -1,
              identity.castId(),
              identity.variant(),
              identity.cardId(),
              identity.castBuffsHeld());
    }
    sideSwitched();
    defaultTargetsTurnedOver();
  }

  /**
   * What a side change starts on the entity itself, after its side and identity: by default
   * nothing; a character starts the immunity a spawned child starts.
   */
  protected void sideSwitched() {}

  /** Drops an entity that has left the battle from the entity's default targets. */
  void forget(GridEntity departed) {
    selection.unregister(departed);
  }

  /**
   * Holds the targeting component on a projectile the entity launched: its visit returns early
   * until the projectile leaves the battle. A hooking projectile and a pingpong projectile hold it
   * so from their launch; a pingpong projectile's return lets the visit go on earlier (see {@link
   * #pingpongReturned}).
   *
   * @param projectile the hooking or pingpong projectile
   */
  public void hold(ProjectileEntity projectile) {
    targeting.setVisitSuspended(true);
    held = projectile;
  }

  /**
   * The targeting component's notice: a reference to the entity that left is dropped at once, and a
   * projectile it was held on is forgotten, which lets its visit go on.
   */
  @Override
  protected void entityRemoved(BattleEntity removed) {
    if (removed instanceof WorldEntity gone) {
      RemovalNotice.entityRemoved(targeting, gone.getTargetView(), null);
    }
    if (removed != null && removed == held) {
      held = null;
      targeting.setVisitSuspended(false);
      world.getEvents().holdLeft(this, (ProjectileEntity) removed);
    }
    // The buff component hears of it after the targeting component.
    buffs.entityRemoved(removed);
  }

  /**
   * What one of the entity's hits needs from the battle: the damage of a hit at the entity's level,
   * the battle's hit ids, the target the damage is dealt to, and the launch of the projectiles of
   * an entity that fires.
   */
  private HitQueries hitQueries() {
    return new HitQueries() {
      @Override
      public int damage() {
        return attackDamage();
      }

      // The step's pushback of at least 1 moves a target with a movement component away from where
      // the owner stands, the gates lifted by the step's IsMeleePushbackAll; one without, a
      // building or a tower, stays where it is. The area branch's push is not modelled.
      @Override
      public void stepPushback(TargetView target) {
        int pushback = stepMeleePushback();
        if (pushback < 1) {
          return;
        }
        if (target == null) {
          throw new UnsupportedOperationException(
              name() + " hits an area with its attack sequence step's MeleePushback, not modelled");
        }
        if (world.entityOf(target.getEntity()) instanceof CharacterEntity pushed
            && pushed.hasMovementComponent()) {
          pushed.pushedByStep(getView().getX(), getView().getY(), pushback, stepMeleePushbackAll());
        }
      }

      @Override
      public int chargeProgress() {
        return WorldEntity.this.chargeProgress();
      }

      @Override
      public int chargedDamage() {
        return WorldEntity.this.chargedDamage();
      }

      @Override
      public void resetCharge() {
        WorldEntity.this.resetCharge();
      }

      @Override
      public void buffOnDamage(TargetView target) {
        WorldEntity.this.buffOnDamage(target);
      }

      @Override
      public void hitEnded() {
        WorldEntity.this.hitEnded();
      }

      @Override
      public boolean skipsEndOfDiscardedHit() {
        return world.isSkipKamikazeOnDiscardedHit();
      }

      @Override
      public void hitAllowed() {
        WorldEntity.this.hitAllowed();
      }

      @Override
      public void attackCounted() {
        attackCount++;
        // With the count the hit raises ATTACKING for one step.
        getView()
            .setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().attacking());
      }

      @Override
      public void directHitDealt() {
        // A row with an area effect on its hits makes it where the entity stands.
        if (data.areaEffectOnHit() != null) {
          world.areaEffectOnHit(WorldEntity.this);
        }
      }

      @Override
      public boolean ownerMovementOn() {
        return WorldEntity.this instanceof CharacterEntity c && c.movementOn();
      }

      @Override
      public void attackRecoil(int x, int y) {
        if (WorldEntity.this instanceof CharacterEntity c) {
          c.recoil(x, y);
        }
      }

      @Override
      public int nextHitId() {
        return world.nextHitId();
      }

      @Override
      public void dealDamage(
          TargetView target, int damage, int hitId, int directionX, int directionY) {
        // Queued for the damage drain.
        world.getHits().dealDirectHit(WorldEntity.this, target, damage, directionX, directionY);
      }

      @Override
      public void launchProjectiles(
          TargetingState t, TargetView target, int sequenceIndex, boolean special) {
        ProjectileLauncher.launch(WorldEntity.this, t, target, sequenceIndex, special, world);
      }

      @Override
      public boolean projectileOverridden() {
        return buffs.overrideProjectile() != null;
      }

      @Override
      public boolean entryDecidesProjectile() {
        return data.attackSequence().replacesAttack();
      }

      @Override
      public boolean entryFires() {
        return attackProjectile() != null;
      }

      @Override
      public boolean entryAction() {
        return attackAction() != null;
      }

      @Override
      public void runEntryAction(TargetView target) {
        WorldEntity.this.runEntryAction(target);
      }

      @Override
      public void runAttackAction(TargetView target) {
        WorldEntity.this.runAttackAction(target);
      }

      @Override
      public void runAttackSelfAction() {
        WorldEntity.this.runAttackSelfAction();
      }

      @Override
      public void runAdditionalAttackAction(TargetView target) {
        WorldEntity.this.runAdditionalAttackAction(target);
      }

      @Override
      public void areaDamage(int x, int y, int radius, int damage, int towerDamage, int hitId) {
        damageArea(x, y, radius, damage, towerDamage, hitId);
      }

      @Override
      public boolean hitListeners() {
        return !hitListenerRuns().isEmpty()
            || berserking()
            || ghostEvoRunning()
            || burstAttackRunning()
            || snipeRunning();
      }

      @Override
      public int listenedDamage(int damage, int hitId, boolean crownTower) {
        List<GiantBufferBuff.Run> runs = hitListenerRuns();
        int out = damage;
        for (int i = runs.size() - 1; i >= 0; i--) {
          out = runs.get(i).damage(out, hitId, crownTower);
        }
        return out;
      }

      @Override
      public void attackEnded() {
        actionHolder().attackEnded();
      }
    };
  }

  /**
   * Tells the entity's listening actions, from the last listed down, of a projectile it is
   * registering: an enchanting buff on its completing hit hands the projectile a copy, listed on
   * the projectile's own holder.
   *
   * @param projectile the projectile being registered
   */
  public void projectileRegistered(ProjectileEntity projectile) {
    List<GiantBufferBuff.Run> runs = hitListenerRuns();
    for (int i = runs.size() - 1; i >= 0; i--) {
      GiantBufferBuff.Run copy = runs.get(i).projectileCopy(projectile);
      if (copy != null) {
        projectile.actionHolder().list(copy);
      }
    }
  }

  /**
   * A damage the entity deals outside a direct hit or a launch, handed through its listening
   * actions from the last listed down, as its hits' damage is, with the hit id it carries.
   *
   * @param damage the damage before the listeners
   * @param hitId the hit's id
   * @return the damage the listeners hand back
   */
  int listenedDamage(int damage, int hitId) {
    List<GiantBufferBuff.Run> runs = hitListenerRuns();
    int out = damage;
    for (int i = runs.size() - 1; i >= 0; i--) {
      out = runs.get(i).damage(out, hitId, false);
    }
    return out;
  }

  /**
   * The entity's running actions that change its hits' damage, in list order: its enchanting buffs.
   * Every other class keeps the base damage slots, which hand a damage on unchanged, so the chains
   * are those of the enchanting buffs alone. The king tower's own actions are never listed as
   * listeners.
   */
  private List<GiantBufferBuff.Run> hitListenerRuns() {
    if (actionHolder == null || data.king()) {
      return List.of();
    }
    List<GiantBufferBuff.Run> runs = new ArrayList<>();
    for (ActionInstance instance : actionHolder.running()) {
      if (instance instanceof GiantBufferBuff.Run run) {
        runs.add(run);
      }
    }
    return runs;
  }

  /** Whether an evolved Royal Ghost's run is listed, whose hit notice may summon. */
  private boolean ghostEvoRunning() {
    if (actionHolder == null || data.king()) {
      return false;
    }
    for (ActionInstance instance : actionHolder.running()) {
      if (instance instanceof GhostEvo.Run) {
        return true;
      }
    }
    return false;
  }

  /** Whether an evolved Musketeer's snipe is listed, which spends a round on every landed shot. */
  private boolean snipeRunning() {
    if (actionHolder == null || data.king()) {
      return false;
    }
    for (ActionInstance instance : actionHolder.running()) {
      if (instance instanceof MusketeerSnipe.Run) {
        return true;
      }
    }
    return false;
  }

  /**
   * Tells the entity's running actions of a reference its setter stored; nothing while it has no
   * action holder, which no run is listed on.
   */
  private void referenceStored(TargetView reference) {
    if (actionHolder != null) {
      actionHolder.referenceStored(reference == null ? MusketeerSnipe.NONE : reference.id());
    }
  }

  /** Whether a charge counter's run is listed, which spends a charge on every landed attack. */
  private boolean burstAttackRunning() {
    if (actionHolder == null || data.king()) {
      return false;
    }
    for (ActionInstance instance : actionHolder.running()) {
      if (instance instanceof BurstAttack.Run) {
        return true;
      }
    }
    return false;
  }

  /**
   * What a charge counter's run reads of the entity - whether its targeting component is on, its
   * attack timer and its buffs' scaling of a time step - and the attack sequence index it stores,
   * as an index-setting action does with the component on.
   */
  @Override
  public BurstAttack.Host burstAttackHost(BurstAttack action) {
    return new BurstAttack.Host() {
      @Override
      public boolean targetingActive() {
        return isActive(0);
      }

      @Override
      public int attackTimerMs() {
        return targeting.getAttackTimerMs();
      }

      @Override
      public int timeStep(int stepMs) {
        return buffs.hitSpeed(stepMs);
      }

      @Override
      public void setAttackSequenceIndex(int index) {
        WorldEntity.this.setAttackSequenceIndex(index, false);
      }
    };
  }

  /**
   * Whether a Berserker's run is listed on the entity: it hears of every attack that lands, though
   * it leaves the damage alone. The king tower's own actions are never told.
   */
  private boolean berserking() {
    if (actionHolder == null || data.king()) {
      return false;
    }
    for (ActionInstance instance : actionHolder.running()) {
      if (instance.getAction() instanceof Berserk) {
        return true;
      }
    }
    return false;
  }

  /**
   * The buff the entity's row applies to what its direct hit reached, for its BuffOnDamageTime: not
   * applied here, as the game applies it at the damage drain, where the queued hit carries it.
   * Nothing for a row without one. A hit on a target the entity has given up would apply it to
   * nothing the reference shows, so it is refused.
   *
   * @param target what the hit was aimed at, or null
   */
  private void buffOnDamage(TargetView target) {
    if (data.mayBuffOnDamage() && target == null) {
      throw new UnsupportedOperationException(
          name() + " applies its BuffOnDamage with a hit on nothing, not modelled");
    }
  }

  /**
   * Each of the entity's hits its tags let through and not cancelled for distance; a tower's does
   * nothing.
   */
  protected void hitAllowed() {
    // A tower takes no buff while it is not attacking.
  }

  /** The end of each of the entity's hits; a tower's does nothing. */
  protected void hitEnded() {
    // Only a Kamikaze character's hit does anything at its end.
  }

  /** Refuses a hit whose effect on the entity itself is not established; a tower's has none. */
  protected void refuseHit() {
    // A tower's hit is fully modelled.
  }

  /** The progress of the entity's charge; a tower tracks none. */
  protected int chargeProgress() {
    return HitQueries.NO_CHARGE;
  }

  /** The damage of the entity's charged hit at its level; a tower's ordinary damage. */
  protected int chargedDamage() {
    return attackDamage();
  }

  /** Resets the entity's charge after a hit; a tower has none to reset. */
  protected void resetCharge() {
    // A tower tracks no charge.
  }

  /**
   * The area of one of the entity's hits: every arena entity in the circle that the entity's own
   * targeting may hit, its own side spared, takes the damage or the crown-tower damage, with no
   * limit and no split. It passes by the victims {@link #passedByAreaCollection()} names, tested as
   * it collects: a dasher whose immunity after its dash still counts takes no share, even when its
   * own visit of the tick counts the immunity to 0 before the damage drain.
   */
  private void damageArea(int x, int y, int radius, int damage, int towerDamage, int hitId) {
    List<TargetView> entities = new ArrayList<>();
    for (WorldEntity entity : world.present()) {
      entities.add(entity.getTargetView());
    }
    AreaDamage.Area area =
        new AreaDamage.Area(x, y, radius, damage, towerDamage, hitId, 0, false, true, true, false);
    AreaDamage.Outcome outcome =
        AreaDamage.damage(
            targeting,
            entities,
            area,
            ValidatorQueries.standard1v1(),
            new AreaDamage.Queries() {
              // A hidden victim, and one the area's state gate refuses as it collects.
              @Override
              public boolean untouchable(TargetView victim) {
                return world.entityOf(victim.getEntity()).passedByAreaCollection();
              }

              @Override
              public DamageResult damage(TargetView victim, int dealt, int id) {
                return world
                    .getHits()
                    .dealAreaDamage(
                        WorldEntity.this, world.entityOf(victim.getEntity()), dealt, id);
              }
            });
    world.getEvents().areaDamaged(this, area, outcome);
  }

  /**
   * What the damage chain asks about this entity as a target, and about the battle: a match's
   * tiebreaker holds every hit from its first step, and its end refuses every hit's subtraction.
   */
  protected DamageQueries damageQueries() {
    return damageQueries(false);
  }

  /**
   * What the damage chain asks about the entity.
   *
   * @param passesHidden true for a hit the damage entry lets through while the entity is hidden: an
   *     area effect's that reaches hidden units
   */
  protected DamageQueries damageQueries(boolean passesHidden) {
    return damageQueries(passesHidden, null, true);
  }

  /**
   * What the damage chain asks about the entity, and who counts the hit.
   *
   * @param passesHidden true for a hit the damage entry lets through while the entity is hidden
   * @param dealer the character or tower that counts the hit once the bookkeeping lets it through,
   *     or null for none
   * @param buffAfterHitsHeld false on a path a BuffAfterHits buff from the count is not held on,
   *     where a row with one is refused
   */
  private DamageQueries damageQueries(
      boolean passesHidden, WorldEntity dealer, boolean buffAfterHitsHeld) {
    return damageQueries(passesHidden, dealer, buffAfterHitsHeld, null);
  }

  /**
   * What the damage chain asks about the entity, who counts the hit, and who hears of it before the
   * subtraction.
   *
   * @param heard told in the subtraction, before anything is taken off, or null for nobody
   */
  private DamageQueries damageQueries(
      boolean passesHidden, WorldEntity dealer, boolean buffAfterHitsHeld, Runnable heard) {
    return damageQueries(passesHidden, dealer, buffAfterHitsHeld, heard, null, false);
  }

  /**
   * What the damage chain asks about the entity, who counts the hit, who hears of it before the
   * subtraction, and what the entity's runs hear of it at the entry.
   *
   * @param cause what the hit came from, which the entity's runs are told, or null for nothing
   * @param reflected true for a hit whose damage is flagged Reflected
   */
  private DamageQueries damageQueries(
      boolean passesHidden,
      WorldEntity dealer,
      boolean buffAfterHitsHeld,
      Runnable heard,
      SpawnHost cause,
      boolean reflected) {
    return damageQueries(passesHidden, dealer, buffAfterHitsHeld, heard, cause, reflected, false);
  }

  /**
   * What the damage chain asks about the entity, as the overload above, with the hit's NoCounter
   * flag.
   *
   * @param noCounter true for a hit whose damage is flagged NoCounter
   */
  private DamageQueries damageQueries(
      boolean passesHidden,
      WorldEntity dealer,
      boolean buffAfterHitsHeld,
      Runnable heard,
      SpawnHost cause,
      boolean reflected,
      boolean noCounter) {
    return new DamageQueries() {
      // The entry tells the entity's runs of the hit, from the last listed to the first, when it
      // has a holder at all.
      @Override
      public int heard(int amount) {
        if (actionHolder == null) {
          return amount;
        }
        DamageHeard hit = new DamageHeard(amount, reflected, noCounter, cause);
        actionHolder.damageHeard(hit);
        return hit.getAmount();
      }

      @Override
      public void beforeSubtraction() {
        if (heard != null) {
          heard.run();
        }
      }

      @Override
      public void hitPointsTaken(int amount) {
        scheduleDamageTaken();
      }

      @Override
      public void hitCounted() {
        if (dealer != null) {
          dealer.countHit(WorldEntity.this, buffAfterHitsHeld);
        }
      }

      @Override
      public boolean crownTowerTarget() {
        return targetView.isCrownTowerTarget();
      }

      @Override
      public boolean damageHeld() {
        return world.isHitsHeld();
      }

      // The damage entry refuses an entity whose tag word holds NO_DAMAGE, whatever the source:
      // the word folds its row's tags and those its runs raised for the step, such as a hero
      // Barbarian Barrel's roll.
      @Override
      public boolean damageForbidden() {
        return (view.getFlags() & view.getFlagBits().noDamage()) != 0;
      }

      // The damage entry refuses a hidden entity, unless the hit passes it.
      @Override
      public boolean hidden() {
        return !passesHidden && WorldEntity.this.hidden();
      }

      // The entry and the bookkeeping refuse an entity in its tunnel, and one the untouchable
      // test refuses with the immunity left after a dash counted: one riding on a parent, one
      // dashing under a row with a dash immunity, and one whose immunity still lasts. A hit that
      // passes hidden entities (DamagesHidden) reaches one in its tunnel: the game's untouchable
      // test asks no state, and the spawn-pathfinding state only makes a unit hidden, which the
      // entry's gate asks only of a hit without the flag. So client 17's Earthquake, whose buff's
      // damage carries the flag, hits an evolved Goblin Drill moving underground.
      @Override
      public boolean untouchable() {
        return passesHidden
            ? WorldEntity.this.untouchableByTest(true)
            : tunnelling() || WorldEntity.this.untouchable(true);
      }

      @Override
      public boolean battleEnded() {
        return world.isMatchEnded();
      }

      // The crown towers, which a best-of round's clearing also leaves standing.
      @Override
      public boolean roundOverTower() {
        return world.isRoundOver() && WorldEntity.this instanceof TowerEntity;
      }

      // The entry lowers the amount by the entity's damage reduction, then floors it at 1.
      @Override
      public int modifyDamage(int damage) {
        return buffs.damageReduction(damage);
      }

      // The entry scales the damage by the percents of the buffs its source carries: the
      // character or tower that dealt a direct hit or the area of its hit. A projectile or an area
      // effect, the source of its own hits, carries none, so its shooter's or owner's buffs leave
      // its hits alone.
      @Override
      public int attackerDamagePercent() {
        return cause instanceof WorldEntity source ? source.getBuffs().damagePercent() : 100;
      }

      // After the first, on a crown tower, the percent the source's buffs give for one.
      @Override
      public int attackerCrownTowerPercent() {
        return cause instanceof WorldEntity source
            ? source.getBuffs().crownTowerDamagePercent()
            : 100;
      }

      // The subtraction holds an entity whose tag word holds UNKILLABLE at 1 hit point at least.
      @Override
      public boolean unkillable() {
        return WorldEntity.this.unkillable();
      }
    };
  }

  /**
   * One step of the lifetime decay on the entity's hit points, advertised at once to attackers that
   * prefer the weakest.
   *
   * @return true when the step took the last hit point
   */
  protected boolean decay() {
    boolean last = hitPoints.decay();
    refreshHitPoints();
    return last;
  }

  /**
   * The combat gate at the tail of the state visit: switches the targeting component on or off and
   * tells the battle of a reference it dropped.
   *
   * @param targetingOn whether the targeting component is on as the gate reaches it
   * @param routePreparer prepares a route when the dropped reference asks for one
   */
  protected void combatGate(boolean targetingOn, Runnable routePreparer) {
    TargetView before = targeting.getReference();
    boolean alive = HitPoints.alive(hitPoints);
    int hitSpeed = buffs.hitSpeed(CombatGate.HIT_SPEED_STEP_MS);
    boolean on =
        CombatGate.targetingOn(
            view,
            targeting,
            targetingOn,
            alive,
            hitSpeed,
            data.hitpoints() != 0,
            routePreparer,
            this::resumeAfterDrop,
            keepsTargetWhileCasting());
    if (before != null && targeting.getReference() == null) {
      world.getEvents().combatGateDropped(this, before, hitSpeed);
    }
    // Only a switch a stun causes, or the first after one, is told.
    boolean stunned = alive && hitSpeed == 0;
    if (on != isActive(GATED_SLOT) && (stunned || gateStunned)) {
      world.getEvents().combatComponentSwitched(this, on, hitSpeed);
    }
    gateStunned = stunned;
    setActive(GATED_SLOT, on);
    if (!on) {
      // Every gate that switches the component off raises COMBAT_DISABLED for one step, whatever
      // the reason, so the tag lasts from the step after the first such gate to the step after the
      // last; an expression, a pause tag or a filter that reads it sees a stun, a deploy or a cast.
      getView()
          .setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().combatDisabled());
      targetingSwitchedOff();
    }
  }

  /**
   * What the targeting component does each time it is switched off, its slot's reset. By default
   * nothing; a character clears its strike-now byte, and a unit whose dashes chain ends its chain.
   */
  protected void targetingSwitchedOff() {}

  /**
   * Whether the entity is hidden: no attacker takes it, the damage entry refuses it, and every hit,
   * area and buff passes it by but an area effect's that reaches hidden units. A tower never hides.
   */
  public boolean hidden() {
    return false;
  }

  /**
   * Whether the entity's tag word holds UNKILLABLE, as a buff of the Berserker hero form sets it: a
   * hit that does not pierce immunity leaves it at 1 hit point at least, and a projectile attacker
   * keeps it as a target whatever damage is on its way.
   */
  public boolean unkillable() {
    return (view.getFlags() & view.getFlagBits().unkillable()) != 0;
  }

  /** Whether the entity tunnels to its placement, untouchable there. A tower never tunnels. */
  protected boolean tunnelling() {
    return false;
  }

  /**
   * Whether the entity is underground, which a game object filter that drops underground objects
   * asks. A tower never is.
   */
  public boolean underground() {
    return false;
  }

  /**
   * Whether an area or a buff passes the entity by: while it is hidden, unless it comes from an
   * area effect that reaches hidden units. Such an area effect reaching an entity hidden in a way
   * the battle does not model is refused.
   *
   * @param reachesHidden true for an area effect's that reaches hidden units
   */
  public boolean passedBy(boolean reachesHidden) {
    if (!hidden()) {
      return false;
    }
    if (reachesHidden) {
      if (!reachableWhileHidden()) {
        throw new UnsupportedOperationException(
            "an area effect that reaches hidden units reaches "
                + name()
                + ", which is not modelled");
      }
      return false;
    }
    return true;
  }

  /**
   * Whether a projectile's area, a dash landing's area or the area of a direct hit passes the
   * entity by as it collects its victims: while it is hidden, or when the area's state gate refuses
   * it - the untouchable test with the immunity left after a dash counted, which a tower never
   * fails. The gate is tested as the area collects, at the impact, the landing or the hit, and not
   * again when the damage drain deals the shares: a dasher whose own visit of the tick counts its
   * immunity down to 0 after the area is still passed by. The death damage passes by a hidden
   * entity only.
   */
  public boolean passedByAreaCollection() {
    return passedBy(false) || untouchable(true);
  }

  /**
   * Whether an area effect that reaches hidden units reaches the entity while it is hidden, as the
   * battle models it. A tower never hides.
   */
  protected boolean reachableWhileHidden() {
    return false;
  }

  /** Whether the entity's ability keeps its target while it casts; a tower has no ability. */
  protected boolean keepsTargetWhileCasting() {
    return false;
  }

  /**
   * Resumes the entity after its reference was dropped, as a dashing row's null path asks. A tower
   * never dashes, so it never asks.
   */
  protected void resumeAfterDrop() {
    throw new UnsupportedOperationException(name() + " asked to resume, which only a dasher does");
  }

  /**
   * Whether the entity is untouchable: attached to another, or still immune from a dash. A tower is
   * never attached and never dashes.
   */
  boolean untouchable() {
    return untouchable(true);
  }

  /**
   * Whether the entity is untouchable, counting the immunity that lingers after a dash only when
   * asked: a projectile's buff on its one target does not count it.
   *
   * @param dashImmunity true to count the immunity left after a dash
   */
  boolean untouchable(boolean dashImmunity) {
    return false;
  }

  /**
   * The game's untouchable test alone, without the tunnel the battle counts as untouchable as well:
   * a hit the damage entry lets through while the entity is hidden (DamagesHidden) asks only this,
   * the tunnel being one of the hidden test's states. A tower is never untouchable.
   *
   * @param dashImmunity true to count the immunity left after a dash
   */
  boolean untouchableByTest(boolean dashImmunity) {
    return false;
  }

  /**
   * The entity's pending-damage slot, which a homing shot calls on its target: the shot's damage is
   * added to what is on its way to the entity, and a shot starting its flight raises the pending
   * duration to its flight time rounded up to 50 ms, at most 1000. A shot handing its damage back
   * passes the damage negated and a time of -1, which leaves the duration alone. A sum below zero
   * is kept, as the game keeps it after reporting it.
   *
   * @param amount the damage to add, negative to hand it back
   * @param flightMs the shot's flight time in milliseconds, or -1 for none
   */
  public void addPendingDamage(int amount, int flightMs) {
    view.setPendingDamageAmount(view.getPendingDamageAmount() + amount);
    if (flightMs < 0) {
      return;
    }
    int rounded = (flightMs + 49) / 50 * 50;
    view.setPendingDamageDurationMs(
        Math.min(Math.max(view.getPendingDamageDurationMs(), rounded), MAX_PENDING_DURATION_MS));
  }

  /**
   * Takes one hit of a buff's damage over time: refused where damage is forbidden and while the
   * entity is hidden, with no dedupe id and no heading.
   */
  DamageResult takeDamageOverTime(int damage, SpawnHost source) {
    return takeDamageOverTime(damage, source, null);
  }

  /** The guards client 17 asks before adding a typed hit to the queue. */
  boolean acceptsTypedDamage(boolean passesHidden) {
    DamageQueries queries = damageQueries(passesHidden);
    return hitPoints != null
        && !queries.damageForbidden()
        && !queries.hidden()
        && !queries.immune()
        && !queries.untouchable();
  }

  /** Client 17's type skips the second protection reduction at the entry. */
  DamageResult takeDamageOverTime(int damage, SpawnHost source, BuffDamage type) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    // A character or tower that applied the buff counts its hits.
    WorldEntity dealer = source instanceof WorldEntity entity ? entity : null;
    DamageQueries queries = damageQueries(type != null && type.damagesHidden(), dealer, false);
    DamageResult result =
        type == null
            ? DamageApplication.overTime(hitPoints, damage, queries)
            : DamageApplication.settledTypedHit(hitPoints, damage, 0, 0, 0, queries);
    shieldHit(damage, shieldBefore, source);
    refreshHitPoints();
    return reportHit(result, dealer, source, damage, hitPointsBefore, shieldBefore);
  }

  /**
   * The entity's hit points and shield at a level, as a context writer reads them: its row's hit
   * points and shield hit points at that many steps above the Common first level re-based on its
   * rarity - the level target_max_hp with an argument reads. The hit points go by the row's own
   * rule, as the entity's maximum does at its creation: the king tower's for a summoner, a princess
   * tower's for a summoner tower, else the card rule, which is every character's; the shield by the
   * card rule. A character and a crown tower are the one kind of object the game reads this way, so
   * a princess tower an evolved Pekka kills is written by its row like any unit. The level left out
   * (-1), which reads the maximum and the shield as they stand, is refused: no row leaves it out.
   */
  @Override
  public int[] contextHitpoints(int levelIndex) {
    if (levelIndex < 0) {
      throw new UnsupportedOperationException(
          "a context writer with no level, which reads "
              + name()
              + "'s hit points as they"
              + " stand, is not modelled");
    }
    UnitData row = getData();
    int packed =
        PackedLevel.pack(
            (RarityTable.COMMON.relativeLevel() << 8) | (levelIndex & 0xff), row.rarity());
    int hitpoints =
        LevelScaling.hitpoints(
            ScalingGlobals.standard(),
            row.hitpoints(),
            packed,
            row.rarity(),
            row.king(),
            row.summonerTower());
    int shield =
        LevelScaling.scale(
            ScalingGlobals.standard(),
            row.shieldHitpoints(),
            packed,
            ScalingMode.CARD_HITPOINTS,
            row.rarity());
    return new int[] {hitpoints, shield};
  }

  /**
   * The shield maximum the hit points take when their maxima are worked out again from the row, by
   * a swap or a level change: the row's shield at the level, or, for a row without a shield, the
   * maximum the hit points already have, which a swap away from a row with a shield leaves behind.
   *
   * @param rowShield the row's shield at the level, 0 for none
   */
  private int shieldMaximumTaken(int rowShield) {
    return rowShield != 0 ? rowShield : hitPoints.getShieldMaximum();
  }

  /** A shield's value at a level: its row's ShieldHitpoints by the card hit-points rule. */
  private static int shieldAt(UnitData row, int packedLevel) {
    if (row.shieldHitpoints() <= 0) {
      return 0;
    }
    return LevelScaling.scale(
        ScalingGlobals.standard(),
        row.shieldHitpoints(),
        packedLevel,
        ScalingMode.CARD_HITPOINTS,
        row.rarity());
  }

  /**
   * After a hit that met the shield: the battle hears of it, and a hit that brought the shield to 0
   * broke it, in the hit's own pass.
   *
   * @param cause what the hit came from, or null for none
   */
  private void shieldHit(int damage, int shieldBefore, SpawnHost cause) {
    if (shieldBefore < 1 || damage < 1 || hitPoints.getShield() == shieldBefore) {
      return;
    }
    world.getEvents().shieldHit(this, damage, shieldBefore, hitPoints.getShield());
    if (hitPoints.getShield() == 0) {
      world.shieldBroken(this, cause);
    }
  }

  /**
   * The row's action as its shield breaks, scheduled on the entity's own holder with what the
   * breaking hit came from as its cause and the row's own delay: with none it is queued for the
   * battle's next pending pass of the tick, or started at once when the break comes inside one. The
   * hit's excess past the shield is lost with it, whatever the action does.
   *
   * @param cause what the breaking hit came from, or null for none
   */
  void scheduleShieldLost(SpawnHost cause) {
    if (data.shieldLostAction() == null) {
      return;
    }
    // Built at each break, from the row the entity has then.
    BattleAction row = world.getActions().build(data.shieldLostAction(), world.binding(this));
    world.shieldLostScheduled(this, row.name(), cause);
    actionHolder()
        .schedule(row, ActionHolder.OWN_DELAY, false, cause == null ? null : cause.actionHolder());
  }

  /**
   * The row's action as a hit takes hit points off the entity, scheduled on the entity's own holder
   * with the entity itself as its cause and the row's own delay, as the subtraction's tail does
   * after the death test: a killing hit schedules it too, and a hit its shield takes does not. Each
   * hit schedules it anew; the row's own gate decides whether it does anything.
   */
  void scheduleDamageTaken() {
    if (data.onDamageTakenAction() == null) {
      return;
    }
    // Built at each hit, from the row the entity has then.
    BattleAction row = world.getActions().build(data.onDamageTakenAction(), world.binding(this));
    actionHolder().schedule(row, ActionHolder.OWN_DELAY, false, actionHolder());
  }

  /** Brings the alive answer and the advertised hit points back into step with the object. */
  /**
   * Takes its share of another object's hit points, as a morph gives it: the other's hit points
   * times this maximum over the other's, rounded toward zero.
   *
   * @param from the object it replaces
   */
  void takeHitPointShare(WorldEntity from) {
    HitPoints old = from.getHitPoints();
    long share = (long) old.getHitPoints() * hitPoints.getMaximum() / old.getMaximum();
    hitPoints.setHitPoints((int) share);
    refreshHitPoints();
  }

  /**
   * Takes one heal of a buff's heal over time, capped as the hit-point object caps it: a king tower
   * below its maximum stops one short of it.
   *
   * @param amount the heal
   * @param overHealPercent the share of the maximum the heal may reach; 0 for the maximum
   */
  void takeHeal(int amount, int overHealPercent) {
    Healing.heal(hitPoints, amount, overHealPercent, data.king());
    refreshHitPoints();
  }

  /** Client 17 never lowers existing over-heal when a lower-cap heal arrives. */
  void takeTypedHeal(int amount, int maxHealPercent) {
    Healing.typedHeal(hitPoints, amount, maxHealPercent, data.king());
    refreshHitPoints();
  }

  @Override
  public void queueHeal(ActionOwner cause, HealType type, int added) {
    int amount = type.amount(getTargetView().crownTower()) + added;
    if (type.levelScaling() && cause != null) {
      // Client 17 uses the cause's level/rarity and adds the
      // expression before scaling. A missing cause is Common level zero.
      amount =
          LevelScaling.scale(
              ScalingGlobals.standard(),
              amount,
              cause.actionPackedLevel(),
              ScalingMode.CARD_DAMAGE,
              cause instanceof AreaEffectEntity area
                  ? area.getData().rarity()
                  : cause.actionRarity());
    }
    world.getHits().queueActionHeal(this, amount, type.maxHealPercent());
  }

  void refreshHitPoints() {
    view.setAlive(HitPoints.alive(hitPoints));
    targetView.setHitPoints(hitPoints == null ? 0 : hitPoints.getHitPoints());
  }

  @Override
  public PlayIdentity identity() {
    return identity;
  }

  /** The entity's unique name within the battle, as logs, refusals and the visualizer name it. */
  public String name() {
    return view.getName();
  }

  public int side() {
    return view.getSide();
  }

  /** The entity's level, counted from 1. */
  public int level() {
    return PackedLevel.level(packedLevel);
  }

  /** The side facing the given one. */
  public static int opposing(int side) {
    return side == SIDE_BOTTOM ? SIDE_TOP : SIDE_BOTTOM;
  }

  /**
   * Refreshes the previous-position copy from the current position at the head of a tick, before
   * anything has moved, so a pass that reads it during the tick sees where the entity stood when
   * the tick began.
   */
  void beginTick() {
    view.setPrevX(view.getX());
    view.setPrevY(view.getY());
    view.setPrevZ(view.getZ());
  }

  /**
   * Runs after each projectile the entity launches, with that projectile's aim. By default nothing;
   * a character whose row pushes it back asks for its pushback here.
   *
   * @param aimX where the projectile is aimed
   * @param aimY where the projectile is aimed
   */
  public void launched(int aimX, int aimY) {}

  /**
   * The tag recompute the holder's add runs as the entity is handed over and again as it is
   * admitted: the bare recompute, without the pre-hook's readers of the new word. A character
   * spawned on another unit therefore carries its row's tags in its registration visit, and a row
   * that sets AVOIDANCE_AS_OBSTACLE keeps its push pass from moving it on the tick it is made; a
   * one-step tag written between the hand-over and the admission is folded at the admission and
   * gone from the next pre-hook.
   */
  @Override
  protected void addTagFold() {
    recomputeTags();
  }

  /**
   * The tag word every reader sees becomes the one-step word handlers wrote since the last
   * recompute, which is then cleared, with the tags of every action the entity lists, of every buff
   * listed on it and, for a character, the tags its own row sets.
   */
  private void recomputeTags() {
    GridEntity view = getView();
    view.setFlags(view.getPendingFlags() | actionTags() | buffs.tags() | rowTags());
    view.setPendingFlags(0);
  }

  /**
   * The tag recompute every entity runs first thing in its pre-hook: the tag word every reader sees
   * becomes the one-step word handlers wrote since the last recompute, which is then cleared,
   * together with the tags of every action the entity runs, of every buff listed on it and, for a
   * character, the tags its own row sets. A tag a handler sets therefore lasts one step, a tag an
   * action or a buff sets lasts as long as the action or the buff is listed. The holder's add runs
   * the same recompute ({@link #addTagFold()}), so a row's tags are there from the moment the
   * entity is handed over, before its registration visit.
   */
  @Override
  protected void preHook() {
    recomputeTags();
    GridEntity view = getView();
    if (tagsWatched) {
      long word = view.getFlags() & watchedTagMask();
      if (word != watchedWord) {
        watchedWord = word;
        world.getEvents().tagWordChanged(this, word);
      }
    }
    foldLayer();
    if (captureWatched) {
      long word = view.getFlags() & world.captureTags();
      boolean hidden = (view.getFlags() & view.getFlagBits().hidden()) != 0;
      if (word != captureWord || hidden != captureHidden) {
        captureWord = word;
        captureHidden = hidden;
        world.getEvents().captureTagsFolded(this, hidden, word);
      }
    }
  }

  /**
   * True once a capture has dragged the entity: from then on each pre-hook tells the observers when
   * its hidden tag or the capture's tags in its word change.
   */
  private boolean captureWatched;

  /** The capture's tags of the word the last pre-hook made. */
  private long captureWord;

  /** Whether the word the last pre-hook made held the hidden tag. */
  private boolean captureHidden;

  /** Raises the capture's tags for one step, and watches them from the next pre-hook. */
  void raiseCaptureTags(long tags) {
    getView().setPendingFlags(getView().getPendingFlags() | tags);
    captureWatched = true;
  }

  /**
   * True once an uppercut has started on the entity or a knock has raised tags on it: from then on
   * each pre-hook tells the observers when the hold, layer and contact tags of its word change.
   */
  private boolean tagsWatched;

  /** The watched tags of the word the last pre-hook made. */
  private long watchedWord;

  /**
   * The tags an uppercut and a knock raise and hold, or their rows set: the word's watched part.
   */
  long watchedTagMask() {
    EntityFlags bits = world.getFlagBits();
    return bits.noMove()
        | bits.noMoveAllowAttract()
        | bits.noAttack()
        | bits.lockTarget()
        | bits.forceIsAir()
        | bits.disablePhysical();
  }

  /**
   * Raises tags for one step, as an uppercut or a knock does: in the tag word from the next
   * pre-hook, which from then on watches the word.
   */
  void raiseWatched(long tags) {
    getView().setPendingFlags(getView().getPendingFlags() | tags);
    watchTags();
  }

  /**
   * From the next pre-hook on, tells the observers when the watched part of the entity's word
   * changes, as an uppercut's start asks: its row's tags reach the word without a raise.
   */
  void watchTags() {
    tagsWatched = true;
  }

  /**
   * True once an air-to-ground run or a knock has started on the entity: from then on its pre-hook
   * folds the height changes pushed since the last one and reads its layer from its tag word.
   */
  private boolean layered;

  /**
   * The flying height a ground-to-air run gave the entity as it started, or 0 for none: an
   * air-to-ground run starting on it reads this height in place of its row's when it is above 0.
   */
  private int flyingHeightOverride;

  /** The flying height a ground-to-air run gave the entity, or 0 for none. */
  int flyingHeightOverride() {
    return flyingHeightOverride;
  }

  /** Sets the flying height a ground-to-air run gives the entity as it starts. */
  void setFlyingHeightOverride(int height) {
    flyingHeightOverride = height;
  }

  /** The height changes pushed since the last pre-hook, each with its floor, in order. */
  private final List<int[]> heightPushes = new ArrayList<>();

  /** Makes the pre-hook fold the entity's height and read its layer from then on. */
  void startLayering() {
    layered = true;
  }

  /**
   * The pre-hook's fold of the height changes into the height offset, for every entity, with a
   * movement component or without one: the changes pushed since the last pre-hook, an air-to-ground
   * run's or a knock's, and the heights a river jump's visits sampled into its movement component.
   * The offset becomes their sum, clamped so the live height stays between the lowest and the
   * highest of its base height and the changes' floors, and 0 with none. So a unit that jumps the
   * river stands at its last sample's height through the step it lands in and is down from the next
   * pre-hook, and the contact passes compare that height.
   *
   * <p>The changes and the offset are the entity's own, not its movement component's, so a unit
   * that loses its movement component in the air, as a Moving Cannon breaking down under a knock,
   * still has the knock's heights folded and comes down with it; with no change pushed its offset
   * is 0 at the next pre-hook, as for any entity.
   *
   * <p>An entity an air-to-ground run or a knock has held also has its layer read again from its
   * tag word and its live height. The push height is the live height for every entity, read as the
   * contact passes ask for it ({@link GridEntity#getZTotal()}).
   */
  private void foldLayer() {
    GridEntity view = getView();
    int base = view.getZ();
    int total = 0;
    int low = base;
    int high = base;
    // By index: every pre-hook walks this list, and the loop only reads it.
    for (int i = 0, n = heightPushes.size(); i < n; i++) {
      int[] push = heightPushes.get(i);
      total += push[0];
      if (push[1] > high) {
        high = push[1];
      } else if (push[1] < low) {
        low = push[1];
      }
    }
    MovementState movement = heightSamples();
    if (movement != null) {
      List<Integer> heights = movement.getJumpHeights();
      List<Integer> floors = movement.getJumpAbsoluteHeights();
      int count = Math.min(heights.size(), floors.size());
      for (int i = 0; i < count; i++) {
        total += heights.get(i);
        int floor = floors.get(i);
        if (floor > high) {
          high = floor;
        } else if (floor < low) {
          low = floor;
        }
      }
      heights.clear();
      floors.clear();
    }
    view.setHeightOffset(Math.max(Math.min(total, high - base), low - base));
    heightPushes.clear();
    if (layered) {
      view.setAir(layerAir());
    }
  }

  /**
   * The movement component whose jump samples the pre-hook folds into the height offset, or null
   * for an entity whose class keeps none.
   */
  MovementState heightSamples() {
    return null;
  }

  /**
   * The entity's layer as its tag word and its live height give it: with both force tags, in the
   * air above height 0; with FORCE_IS_AIR alone in the air, with FORCE_IS_GROUND alone on the
   * ground; with neither, in the air when its row flies.
   */
  boolean layerAir() {
    long flags = getView().getFlags();
    boolean air = (flags & world.forceIsAir()) != 0;
    boolean ground = (flags & world.forceIsGround()) != 0;
    if (air && ground) {
      return getView().getZ() + getView().getHeightOffset() > 0;
    }
    if (air || ground) {
      return air;
    }
    return data.flyingHeight() > 0;
  }

  /**
   * Whether the entity stands on the ground, as its tag word and its live height give it: with both
   * force tags, at height 0; with FORCE_IS_GROUND alone on the ground, with FORCE_IS_AIR alone not;
   * with neither, on the ground when its row's flying height is 0.
   */
  boolean layerGround() {
    long flags = getView().getFlags();
    boolean air = (flags & world.forceIsAir()) != 0;
    boolean ground = (flags & world.forceIsGround()) != 0;
    if (air && ground) {
      return getView().getZ() + getView().getHeightOffset() == 0;
    }
    if (air || ground) {
      return ground;
    }
    return data.flyingHeight() == 0;
  }

  /**
   * Whether the entity hovers, as its tag word gives it: never while either force tag is in it,
   * else when its row hovers.
   */
  boolean layerHovering() {
    long forced = world.forceIsAir() | world.forceIsGround();
    return (getView().getFlags() & forced) == 0 && data.hovering();
  }

  /**
   * Makes an arc pull's run on an entity that is not pulled: one without a movement component, as a
   * crown tower, which the King's pull may claim. The run ends at once, with nothing done.
   */
  @Override
  public ActionInstance arcPull(
      ArcPullToPosition action, ActionHolder instigator, ActionContext context) {
    return new ActionInstance(action) {
      {
        finish();
      }

      @Override
      protected void update(ActionHolder holder) {}
    };
  }

  /** Whether the entity has a movement component, switched on or not. */
  boolean hasMovementComponent() {
    return component(CharacterEntity.MOVEMENT_SLOT) != null;
  }

  /**
   * Pushes a change of height, which the next pre-hook folds into the height offset.
   *
   * @param delta the change
   * @param floor a height the fold lets the live height reach, beyond the base height
   */
  void pushHeight(int delta, int floor) {
    heightPushes.add(new int[] {delta, floor});
  }

  /** Raises FORCE_IS_GROUND for one step: in the tag word from the next pre-hook. */
  void raiseForceIsGround() {
    getView().setPendingFlags(getView().getPendingFlags() | world.forceIsGround());
  }

  /** The battle the entity belongs to. */
  BattleWorld world() {
    return world;
  }

  /**
   * Drops the entity's target for a target reset row, as the reset does on the targeting component
   * when the entity has one: a character's reference and its pending-damage keep byte are cleared;
   * an entity without one is left alone. Any other entity with a targeting component is refused.
   */
  @Override
  public void resetTarget(ResetTarget action) {
    if (component(CharacterEntity.TARGETING_SLOT) == null) {
      return;
    }
    if (!(this instanceof CharacterEntity unit)) {
      throw new UnsupportedOperationException(
          action.name() + " resets the target of " + name() + ", which is not modelled");
    }
    unit.resetTargetAfterWarp();
  }

  /**
   * Starts a hero Barbarian Barrel's reroll on the entity, listed by the holder. Only a character
   * takes one; a clone is refused, as its projectile would carry the clone's answer.
   */
  @Override
  public ActionInstance barbBarrelReRoll(BarbBarrelHeroReRoll action, int phase) {
    if (!(this instanceof CharacterEntity unit) || unit.isClone()) {
      throw new UnsupportedOperationException(
          action.name() + " rerolls " + name() + ", not a character or a clone, not modelled");
    }
    return new BarbReRollRun(action, unit);
  }

  /**
   * Empties the entity's route for a path reset row, as the reset does on the movement component
   * when the entity has one: a character's route and its route-leads-away bit are cleared; an
   * entity without one is left alone. Any other entity with a movement component is refused.
   */
  @Override
  public void resetPath(ResetPath action) {
    if (!hasMovementComponent()) {
      return;
    }
    if (!(this instanceof CharacterEntity unit)) {
      throw new UnsupportedOperationException(
          action.name() + " resets the path of " + name() + ", which is not modelled");
    }
    unit.resetRoute();
  }

  /**
   * Starts an air-to-ground run on the entity, listed by the holder. A unit carrying riders is held
   * like any other: the run reads and moves only the unit it is on, and its riders, which nothing
   * targets, are left to follow it. A hovering unit is held from the start (see {@link
   * AirToGroundRun}). The start asks a clone for one thing more: whether the entity that caused the
   * run is a character or a tower whose own holder lists a run of the same singleton row, finished
   * or not. Then the clone's run copies the first such run: its phase and counter, at the height
   * the clone's row flies at, with no action once on the ground scheduled. That is the run the
   * clone's creator starts again on the clone of a unit an air-to-ground action holds, the unit the
   * cause, so the clone is held as its unit is and let go with it. Any other clone starts as any
   * unit does, whatever its height or layer: one on the ground, such as each skeleton the Skeleton
   * King's graveyard makes, is held like any other ground unit, one in the air, such as a cloned
   * Baby Dragon Vines reaches, is pulled down, and a hovering one is held from the start; it has
   * the action once on the ground scheduled only when the row lets a clone trigger its landing
   * actions. A unit that rides another and a hovering row a force tag already holds, which the run
   * would take for a plain ground unit, are refused: no reference holds one.
   *
   * @param action the row
   * @param phase the pending pass it starts in
   * @param instigator the holder of the entity that caused it, or null for none
   * @return the run
   */
  @Override
  public ActionInstance airToGround(AirToGround action, int phase, ActionHolder instigator) {
    if (this instanceof CharacterEntity unit && unit.getParent() != null) {
      throw new UnsupportedOperationException(
          action.name() + " holds " + name() + ", a rider, which is not modelled");
    }
    if (this instanceof CharacterEntity unit
        && unit.isClone()
        && instigator != null
        && (instigator.getOwner() instanceof CharacterEntity
            || instigator.getOwner() instanceof TowerEntity)
        && action.singleton()) {
      for (ActionInstance listed : instigator.running()) {
        if (listed.getAction().name().equals(action.name())) {
          startLayering();
          AirToGroundRun copy = new AirToGroundRun(action, this, (AirToGroundRun) listed);
          world
              .getEvents()
              .airToGroundStarted(
                  this, action.name(), phase, copy.phase(), copy.counter(), copy.height());
          return copy;
        }
      }
    }
    if (data.hovering() && !layerHovering()) {
      throw new UnsupportedOperationException(
          action.name()
              + " holds "
              + name()
              + ", a hovering unit a force tag already holds, which no reference holds");
    }
    startLayering();
    AirToGroundRun run = new AirToGroundRun(action, this);
    world
        .getEvents()
        .airToGroundStarted(this, action.name(), phase, run.phase(), run.counter(), run.height());
    if (run.startsOnTheGround()
        && action.getOnGround() != null
        && AirToGroundRun.landingActionsRun(action, this)) {
      // A unit already on the ground as the run starts, as an evolved Royal Hog Vines holds is
      // when a hit makes it fall, has the action once on the ground scheduled at once, itself its
      // cause, as the end of a descent schedules it. A clone has it only when the row lets a clone
      // trigger its landing actions.
      actionHolder().schedule(action.getOnGround(), ActionHolder.OWN_DELAY, false, actionHolder());
    }
    return run;
  }

  /**
   * Starts a ground-to-air run on the entity, listed by the holder. Only a character takes one; a
   * clone, a hovering unit, and a unit that rides another or carries riders are refused.
   */
  @Override
  public ActionInstance groundToAir(GroundToAir action, int phase) {
    if (!(this instanceof CharacterEntity unit)
        || data.hovering()
        || unit.isClone()
        || unit.getParent() != null
        || !unit.riders().isEmpty()) {
      throw new UnsupportedOperationException(
          action.name()
              + " lifts "
              + name()
              + ", not a character, or a clone, a hovering unit, a rider or a carrier, which is"
              + " not modelled");
    }
    startLayering();
    GroundToAirRun run = new GroundToAirRun(action, unit);
    world.getEvents().groundToAirStarted(this, action.name(), phase, run.phase(), run.counter());
    return run;
  }

  /** The entity's team: 2 for a neutral side, else its side's lowest bit. */
  @Override
  public int actionTeam() {
    return SpatialIndex.team(getView());
  }

  @Override
  public void filteredByTeam(
      String action, ActionOwner instigator, boolean sameTeam, String chosen) {
    world
        .getEvents()
        .filteredByTeam(
            this, action, instigator instanceof SpawnHost host ? host : null, sameTeam, chosen);
  }

  @Override
  public void instigatorGone(RunActionOnInstigatorDeath action, BattleAction scheduled) {
    world.getEvents().instigatorGone(this, action.name(), scheduled.name());
  }

  @Override
  public RunActionOnTroopDestroyed.Host troopDestroyedHost(RunActionOnTroopDestroyed action) {
    WorldEntity self = this;
    return new RunActionOnTroopDestroyed.Host() {
      @Override
      public void listen(RunActionOnTroopDestroyed.Listener listener) {
        world.getDeaths().listenForDestroyed(self, action.name(), listener);
      }

      @Override
      public void unlisten(RunActionOnTroopDestroyed.Listener listener) {
        world.getDeaths().unlistenForDestroyed(self, action.name(), listener);
      }

      @Override
      public int side() {
        return self.side();
      }

      @Override
      public int team() {
        return self.side() & 1;
      }

      @Override
      public String rowName() {
        return data.name();
      }
    };
  }

  @Override
  public IntSupplier actionClock(BattleAction action) {
    return world::tick;
  }

  /** The tags of every action the entity lists, finished ones included. */
  protected long actionTags() {
    return actionHolder == null ? 0 : actionHolder.tags();
  }

  /** The tags the entity's own row sets, which the recompute adds only for a character: none. */
  protected long rowTags() {
    return 0;
  }

  /** The entity's action holder if one was made already, else null; this makes none. */
  public ActionHolder madeActionHolder() {
    return actionHolder;
  }

  /**
   * Schedules a row a run on the instigator hands back to the entity, built for it, so its
   * expressions read the entity, with the handing holder as its cause.
   */
  @Override
  public void runFromInstigated(
      BattleAction action, String actionToExecute, ActionHolder instigated) {
    BattleAction built = world.getActions().build(actionToExecute, world.binding(this));
    actionHolder().schedule(built, ActionHolder.OWN_DELAY, false, instigated);
  }

  /**
   * The entity's action holder, made on first use as the standard game makes it. Its pending passes
   * are the battle's, so it reads the battle's in-pass flag.
   */
  @Override
  public ActionHolder actionHolder() {
    if (actionHolder == null) {
      actionHolder = new ActionHolder(this, world.getHolder()::isInPendingPass);
    }
    return actionHolder;
  }

  @Override
  public int x() {
    return view.getX();
  }

  @Override
  public int actionX() {
    return x();
  }

  @Override
  public int y() {
    return view.getY();
  }

  @Override
  public int kind() {
    return getKind();
  }

  /** Every arena entity answers as a character, whose own columns a spawner may read. */
  @Override
  public boolean isCharacter() {
    return true;
  }

  /** No entity carries a prestige yet, so a spawn that inherits it inherits none. */
  @Override
  public int prestige() {
    return 0;
  }

  @Override
  public int packedLevel() {
    return packedLevel;
  }

  @Override
  public List<SpawnHost> spawnCharacters(SpawnArguments arguments) {
    return world.getSpawns().spawnCharacters(this, arguments);
  }

  @Override
  public void handOverChampion(SpawnHost child) {
    world.handOverChampion(this, child);
  }

  @Override
  public SpawnPerform.PlacementSearch buildingPlacement(UnitData child) {
    return world.getSpawns().buildingPlacement(this, child);
  }

  @Override
  public void overrideAbilityButton(OverrideAbilityButtonState action) {
    world.overrideAbilityButton(side(), action);
  }

  @Override
  public void spawnAreaEffect(
      String action, String areaEffect, SpawnHost source, int offsetX, int offsetY, int phase) {
    world.spawnAreaEffect(this, action, areaEffect, source, offsetX, offsetY, phase);
  }

  @Override
  public void spawnAreaEffect(
      String action,
      String areaEffect,
      SpawnHost source,
      Integer x,
      Integer y,
      int offsetX,
      int offsetY,
      String onSpawned,
      ActionContext context,
      int phase) {
    AreaEffectEntity spawned =
        world.spawnAreaEffect(
            this,
            action,
            areaEffect,
            source,
            x == null ? x() : x,
            y == null ? y() : y,
            offsetX,
            offsetY,
            phase);
    if (onSpawned != null) {
      spawned.runOnSpawned(
          onSpawned, source instanceof WorldEntity cause ? cause.actionHolder() : null, context);
    }
  }

  @Override
  public void spawnProjectile(
      String action,
      String projectile,
      int startHeight,
      IntSupplier aimX,
      IntSupplier aimY,
      boolean spawnClass,
      boolean fromContext,
      Integer targetId,
      int startOffset,
      int phase) {
    world.actionProjectile(
        this,
        action,
        projectile,
        startHeight,
        aimX,
        aimY,
        spawnClass,
        fromContext,
        targetId,
        startOffset,
        phase);
  }

  /**
   * Before its registration visit, a spawned entity takes its id into its view and learns this
   * tick's arena entities as its candidates, the opposing towers among them, as the pre-pass would
   * have given it. One made after a cleanup has removed an entity of that list, such as a death
   * spawn made inside the cleanup that removes a princess tower, after the tower, learns only the
   * entities still in the battle: the removed tower has already left its side's list, which every
   * unit reads as it selects, so the entity never finds it there.
   */
  @Override
  protected void beforeRegistrationVisit() {
    view.setId(getId());
    registerCandidates(world.presentListed());
  }

  @Override
  public EntityActions actions() {
    return actionHolder == null ? EntityActions.NONE : actionHolder;
  }

  /** Marks the entity as gone from the battle, at the cleanup that removes it. */
  void leave() {
    left = true;
  }

  /** Let go by the fold instead of admitted, the entity is gone from the battle. */
  @Override
  protected void releasedAtFold() {
    leave();
  }

  /** The entity as a game object filter asks about it. */
  public FilterSubject filterSubject() {
    return new EntityFilterSubject(this);
  }

  @Override
  public FilterSubject actionFilterSubject() {
    return filterSubject();
  }

  @Override
  public boolean actionCharacter() {
    return true;
  }

  /** The battle's live objects as a filter asks about them, for this entity's team and row. */
  @Override
  public ObjectCensus census() {
    return new ObjectCensus(world.filterSubjects(), side() & 1, data.name());
  }

  @Override
  public HitPoints actionHitPoints() {
    return hitPoints;
  }

  @Override
  public int actionPackedLevel() {
    return packedLevel;
  }

  @Override
  public int actionId() {
    return getId();
  }

  @Override
  public RarityTable actionRarity() {
    return data.rarity();
  }

  @Override
  public String actionRowName() {
    return data.name();
  }

  @Override
  public int actionRunPassTick() {
    return world.getHolder().runPassTick();
  }

  @Override
  public boolean liveObject(int id) {
    return world.liveObject(id) != null;
  }

  /**
   * Takes a new level, as a level-changing action gives it. Nothing happens when the level it
   * stands for is the one the entity has. Otherwise the level is re-based on the entity's rarity,
   * its damage follows from the next hit on, and its hit points take the change: the maximum and
   * both team pools are the new level's, and the hit points keep their share of the old maximum, in
   * hundred-thousandths and truncated; on a rise they are never lowered, and on a fall they are
   * lowered to their share but never below 1. A projectile already in flight keeps the level it was
   * launched at. Nothing else of the entity changes.
   *
   * <p>A fall is reached only by a negative adjustment, which only the expression form writes.
   *
   * <p>An entity whose hit points decay over its row's lifetime keeps decaying: the decay's step is
   * worked out again from the new maximum and the row's lifetime, as the entity's creation works it
   * out, and the hundredths it carries are kept.
   *
   * <p>A king tower takes it the same way: its maximum is worked out at the new level by the king's
   * own rule, the one its creation uses, and its hits follow, as the Royal Chef's level-up does
   * when a deflected pancake lands back on the king. A princess-slot tower is refused rather than
   * guessed: no shipped content changes its level, so no recording holds it.
   *
   * <p>The shield's maximum follows the level too when the row has a shield (a row without one
   * keeps the maximum a swap away from a row with a shield left), and a shield that is up, under an
   * old maximum of at least 1, keeps its share as the hit points do, never lowered on a rise and
   * never below 1 on a fall; a broken one stays at 0. The growth percentage the share is taken at
   * is the usual 100, as no unit that grows is modelled.
   *
   * @param packed the new level, packed
   */
  @Override
  public void changeLevel(int packed) {
    int delta = effectiveLevel(packed) - effectiveLevel(packedLevel);
    if (delta == 0) {
      return;
    }
    if (data.summonerTower()) {
      throw new UnsupportedOperationException(
          "changing the level of " + name() + ", a princess-slot tower, is not established");
    }
    packedLevel = PackedLevel.pack(packed, data.rarity());
    targetView.setPendingDamageKey(packedLevel);
    damage = damageAt(packedLevel);
    if (hitPoints == null) {
      return;
    }
    int oldMaximum = hitPoints.getMaximum();
    int maximum =
        LevelScaling.hitpoints(
            ScalingGlobals.standard(),
            data.hitpoints(),
            packedLevel,
            data.rarity(),
            data.king(),
            data.summonerTower());
    hitPoints.setMaximum(maximum);
    hitPoints.setTeamPool(0, maximum);
    hitPoints.setTeamPool(1, maximum);
    // The lifetime decay's step is worked out again from the new maximum, as the maxima are; the
    // hundredths carried so far are kept.
    hitPoints.setDecayStep(HitPoints.decayStep(maximum, data.lifeTimeMs()));
    // The share is kept either way: on a rise the hit points are never lowered, on a fall they are
    // never taken below 1. Both steps are 32-bit and truncate, as the game's own arithmetic does.
    int share = hitPoints.getHitPoints() * 100_000 / oldMaximum;
    int rescaled = maximum * share / 100_000;
    hitPoints.setHitPoints(Math.max(delta >= 1 ? hitPoints.getHitPoints() : 1, rescaled));
    // The shield's maximum follows the level, or stays as it is for a row without a shield; a
    // shield that is up keeps its share by the same rule, and a broken one stays broken.
    int oldShieldMaximum = hitPoints.getShieldMaximum();
    int shieldMaximum = shieldMaximumTaken(shieldAt(data, packedLevel));
    hitPoints.setShieldMaximum(shieldMaximum);
    if (hitPoints.getShield() >= 1 && oldShieldMaximum >= 1) {
      int shieldShare = hitPoints.getShield() * 100_000 / oldShieldMaximum;
      int shieldRescaled = shieldMaximum * shieldShare / 100_000;
      hitPoints.setShield(Math.max(delta >= 1 ? hitPoints.getShield() : 1, shieldRescaled));
    }
    refreshHitPoints();
  }

  /**
   * Takes another data row, as a data-changing action gives it. Only a character can: see its own
   * swap.
   *
   * @param rowName the name of the new character row
   * @param resetTarget true to give up the target rather than keep it
   */
  @Override
  public void changeData(String rowName, boolean resetTarget) {
    throw new UnsupportedOperationException(name() + " cannot take another data row");
  }

  /**
   * A taunt reaching an entity that is neither a unit nor a tower, which none is: refused, as such
   * an entity is not established.
   */
  @Override
  public ActionInstance taunt(Taunt action, ActionOwner instigator, ActionOwner forced, int phase) {
    throw new UnsupportedOperationException(
        action.name() + " taunts the building " + name() + ", which is not modelled");
  }

  /**
   * Forces the entity's reference onto an object, as a taunt's arming and its building steps do.
   *
   * @param forced the object
   * @param skipRecheck true to set the reference without the setter's re-check
   */
  void tauntReference(WorldEntity forced, boolean skipRecheck) {
    ReferenceSetter.setReference(
        getTargeting(),
        forced.getTargetView(),
        false,
        false,
        skipRecheck,
        selection,
        selection.getOutcome());
  }

  /**
   * Sets the entity's reference as a flying warp's arrival does when it keeps its target: onto the
   * target, through the setter's re-check, or given up when there is none.
   *
   * @param keep the target, or null to give the reference up
   */
  void warpReference(WorldEntity keep) {
    ReferenceSetter.setReference(
        getTargeting(),
        keep == null ? null : keep.getTargetView(),
        false,
        false,
        false,
        selection,
        selection.getOutcome());
  }

  /**
   * Gives the entity's reference up, as a taunt's end does: the taunt's own call of the setter with
   * no reference. The setter's path for no reference asks a dasher to resume, and the resume runs
   * there and then, inside the taunt's run: the moving state is asked for in the holder's run pass,
   * on the step the taunt lets go. The request does not wait for the targeting visit's outcome,
   * which is cleared as the next visit begins: a standing dasher whose taunt ends would otherwise
   * go on standing.
   *
   * @param keepWindUp true to keep the wind-up as it is, as the end of its duration does
   */
  void tauntDrop(boolean keepWindUp) {
    TargetingOutcome outcome = new TargetingOutcome();
    outcome.setRoutePreparer(selection.getOutcome().getRoutePreparer());
    ReferenceSetter.setReference(
        getTargeting(), null, false, keepWindUp, false, selection, outcome);
    if (outcome.isResumeRequested()) {
      resumeAfterDrop();
    }
  }

  /** Locks the entity's selector from its next pre-hook, for one step. */
  void raiseLockTarget() {
    getView().setPendingFlags(getView().getPendingFlags() | getView().getFlagBits().lockTarget());
  }

  /**
   * Puts a taunt's buff on the entity, the forced object its source, at that object's level and for
   * its side. The taunt's run is listed by the entity's own holder, so a rider takes the buff as
   * from an action of its own.
   */
  void tauntBuff(String buff, int timeMs, WorldEntity source) {
    getBuffs()
        .applyByOwnAction(
            world.buffData(buff), timeMs, source.packedLevel(), source, source.side(), null);
  }

  /** Tells the observers what a taunt's arming or step did. */
  void tauntStepped(WorldEntity forced, int durationMs, int falloffMs, List<String> calls) {
    world.getEvents().tauntStepped(this, forced, durationMs, falloffMs, calls);
  }

  /**
   * The part of a row swap every entity shares: the row itself, read from here on wherever the
   * entity reads a column, the damage of its next hit, and the hit points' maximum and both team
   * pools recomputed from the new row at the level the entity has, which is not re-based. The hit
   * points themselves are kept, even above the new maximum. The shield is kept as it is; its
   * maximum is the new row's when that row has a shield and stays as it was when it has none.
   *
   * <p>Refused rather than guessed: a row with a shield taken by an entity whose shield maximum is
   * 0, which the game fills to the new maximum.
   *
   * @param next the new row
   */
  protected void swapRow(UnitData next) {
    if (hitPoints == null ? next.hitpoints() > 0 : next.hitpoints() <= 0) {
      throw new UnsupportedOperationException(
          name() + " would gain or lose its hit points by taking " + next.name());
    }
    if (hitPoints != null
        && hitPoints.getShieldMaximum() == 0
        && shieldAt(next, packedLevel) != 0) {
      // The game fills the shield to the new row's maximum here, which no recording holds: no
      // shipped swap takes a row with a shield.
      throw new UnsupportedOperationException(
          name()
              + " would take "
              + next.name()
              + ", a row with a shield without a shield maximum,"
              + " which is not modelled");
    }
    data = next;
    damage = damageAt(packedLevel);
    if (hitPoints != null) {
      int maximum =
          LevelScaling.hitpoints(
              ScalingGlobals.standard(),
              next.hitpoints(),
              packedLevel,
              next.rarity(),
              next.king(),
              next.summonerTower());
      hitPoints.setMaximum(maximum);
      hitPoints.setTeamPool(0, maximum);
      hitPoints.setTeamPool(1, maximum);
      // The shield's maximum is the new row's only when that row has a shield: a row without one
      // leaves the maximum as it was, so a heal still fills a shield that is up to it. The shield
      // itself is kept as it is.
      hitPoints.setShieldMaximum(shieldMaximumTaken(shieldAt(next, packedLevel)));
    }
    refreshHitPoints();
  }

  /**
   * The projectile the entity's next hit launches: the attack sequence's entry at the index, when
   * the sequence has two or more in its order, otherwise the row's.
   */
  public ProjectileData attackProjectile() {
    AttackSequence sequence = data.attackSequence();
    return sequence.replacesAttack()
        ? sequence.entryAt(targeting.getAttackSequenceIndex()).projectile()
        : data.projectile();
  }

  /**
   * The projectile the first of each hit's projectiles is: in an order of two or more, the custom
   * first projectile of the entry at the index itself, when it names one; otherwise the row's, or
   * null for none. The index picks from the entries as listed, not through the order.
   */
  public ProjectileData customFirstProjectile() {
    AttackSequence sequence = data.attackSequence();
    if (sequence.replacesAttack()) {
      int index = targeting.getAttackSequenceIndex();
      if (index < 0 || index >= sequence.entries().size()) {
        throw new UnsupportedOperationException(
            name() + " reads its attack sequence entry " + index + " as listed, not modelled");
      }
      ProjectileData first = sequence.entries().get(index).customFirstProjectile();
      if (first != null) {
        return first;
      }
    }
    return data.customFirstProjectile();
  }

  /**
   * The distance from the entity a launch starts at: in an order of two or more, the entry's start
   * radius when the order's entry at the index sets one, else the row's ProjectileStartRadius.
   */
  public int projectileStartRadius() {
    AttackSequence sequence = data.attackSequence();
    if (sequence.replacesAttack()) {
      int radius =
          sequence.entryAt(targeting.getAttackSequenceIndex()).customProjectileStartRadius();
      if (radius != -1) {
        return radius;
      }
    }
    return data.projectileStartRadius();
  }

  /**
   * The height above the entity a launch starts at: in an order of two or more, the entry's start
   * height when the order's entry at the index sets one, else the row's ProjectileStartZ.
   */
  public int projectileStartZ() {
    AttackSequence sequence = data.attackSequence();
    if (sequence.replacesAttack()) {
      int z = sequence.entryAt(targeting.getAttackSequenceIndex()).customProjectileStartZ();
      if (z != -1) {
        return z;
      }
    }
    return data.projectileStartZ();
  }

  /**
   * The projectile one of the entity's hits launches, after its listed runs have had it: each run,
   * from the last listed to the first, is handed what the one after it left. Only the evolved Dart
   * Goblin's dart choice picks another; every other run hands back what it was given.
   *
   * @param projectile the projectile the hit would launch
   * @param target what the hit is aimed at, or null for nothing
   * @return the projectile the hit launches
   */
  public ProjectileData handProjectile(ProjectileData projectile, WorldEntity target) {
    if (actionHolder == null) {
      return projectile;
    }
    List<ActionInstance> runs = actionHolder.running();
    for (int i = runs.size() - 1; i >= 0; i--) {
      if (runs.get(i) instanceof BlowdartDartSelectRun select) {
        projectile = select.select(projectile, target);
      }
    }
    return projectile;
  }

  /** True while one of the entity's listed runs picks the projectile of its hits. */
  public boolean picksProjectile() {
    if (actionHolder == null) {
      return false;
    }
    for (ActionInstance run : actionHolder.running()) {
      if (run instanceof BlowdartDartSelectRun) {
        return true;
      }
    }
    return false;
  }

  /** Starts the evolved Dart Goblin's poison controller on the entity its darts hit. */
  @Override
  public ActionInstance blowdartController(BlowdartController action, ActionHolder instigator) {
    return new BlowdartControllerRun(action, this, instigator);
  }

  /** Starts the evolved Dart Goblin's poison damage on the entity a poison area reached. */
  @Override
  public ActionInstance blowdartDamage(BlowdartDamage action, ActionHolder instigator) {
    return new BlowdartDamageRun(action, this, instigator);
  }

  /** The rows of the entity's attack sequence entries' actions, built on first use, by name. */
  private final Map<String, BattleAction> entryActionRows = new HashMap<>();

  /**
   * The action the entity's next hit runs in place of hitting: the attack sequence's entry's at the
   * index, at any length of the order, when the entry names one; otherwise null. Unlike the entry's
   * projectile and damage, its action is read in a sequence of one too.
   */
  private String attackAction() {
    AttackSequence sequence = data.attackSequence();
    return sequence.entries().isEmpty()
        ? null
        : sequence.entryAt(targeting.getAttackSequenceIndex()).doAttackAction();
  }

  /**
   * Schedules the entry's action on the entity with the hit's target as its cause, queued as the
   * row's own delay asks: from the targeting visit it runs in the entity's pending pass of the same
   * tick.
   *
   * @param target what the hit was aimed at, or null for no cause
   */
  private void runEntryAction(TargetView target) {
    BattleAction row =
        entryActionRows.computeIfAbsent(
            attackAction(), name -> world.getActions().build(name, world.binding(this)));
    WorldEntity cause = target == null ? null : world.entityOf(target.getEntity());
    actionHolder()
        .schedule(row, ActionHolder.OWN_DELAY, false, cause == null ? null : cause.actionHolder());
  }

  /**
   * The hits the entity has dealt that a target's hit points let through, since its BuffAfterHits
   * list last came round.
   */
  @Getter private int hitCounter;

  /**
   * One hit the entity dealt that the target's hit points let through, past the battle's hold, the
   * untouchable test and the dedupe list and before the subtraction: one count per target per
   * damage, a projectile's impact for its shooter. The counter goes up by one; then every listed
   * buff instance of a row that sets RemoveOnAttack, without a parent, is removed; then the row's
   * hit action (OnHitTargetAction) is scheduled on the entity with the target as its cause, queued
   * as the row's own delay asks and not run at once, so it runs in the entity's pending pass of the
   * hit's tick, after the damage; then the BuffAfterHits entries are walked in order, an entry
   * whose count is not above the old counter skipped and the walk ended at the first above the new
   * one, so the entry picked is the one whose count the counter just reached; the last entry,
   * picked, sets the counter back to 0. The buff picked is applied to the entity itself, with no
   * parent, for its BuffAfterHitsTime, at the entity's level, the entity its source and its side
   * the side.
   *
   * @param target what the hit reached
   * @param buffHeld false on a path no reference holds a BuffAfterHits buff or a hit action on, a
   *     typed hit's or a buff's damage over time, where a row that would apply or run one is
   *     refused
   */
  void countHit(WorldEntity target, boolean buffHeld) {
    int old = hitCounter;
    hitCounter = old + 1;
    // RemoveOnAttack: the instances of every listed row that sets it, without a parent, go before
    // the hit action is scheduled; their remove actions are scheduled as they go.
    if (buffs.removesOnAttack()) {
      if (!buffHeld) {
        throw new UnsupportedOperationException(
            name()
                + " hits "
                + target.name()
                + " carrying a buff removed on attack, by a typed hit or damage over time, which"
                + " is not modelled");
      }
      buffs.removeOnAttack();
    }
    runHitTargetAction(target, buffHeld);
    List<Integer> counts = data.buffAfterHitsCounts();
    if (counts.isEmpty()) {
      return;
    }
    if (!buffHeld) {
      throw new UnsupportedOperationException(
          name()
              + " hits "
              + target.name()
              + " with BuffAfterHits "
              + data.buffAfterHits()
              + " by a typed hit or damage over time, which is not modelled");
    }
    if (data.buffAfterHits().size() != counts.size()
        || data.buffAfterHitsTimesMs().size() != counts.size()) {
      throw new UnsupportedOperationException(
          name() + " lists BuffAfterHits, counts and times of different lengths, not modelled");
    }
    String buff = null;
    int time = 0;
    for (int i = 0; i < counts.size(); i++) {
      int count = counts.get(i);
      if (count <= old) {
        continue;
      }
      if (count > hitCounter) {
        break;
      }
      buff = data.buffAfterHits().get(i);
      time = data.buffAfterHitsTimesMs().get(i);
      if (i == counts.size() - 1) {
        hitCounter = 0;
      }
    }
    world.getEvents().hitCounted(this, target, old, hitCounter, buff, time);
    if (buff != null) {
      buffs.apply(world.buffData(buff), time, getPackedLevel(), this, side());
    }
  }

  /** The row the entity's row runs for each hit it lands, built on first use. */
  private BattleAction hitTargetActionRow;

  /**
   * Schedules the row's hit action (OnHitTargetAction) on the entity with what it hit as its cause,
   * queued as the row's own delay asks and not run at once. A row without one schedules nothing.
   *
   * @param target what the hit reached
   * @param held false on a typed hit's or a buff's damage over time, which no reference holds a hit
   *     action on: a row that sets one is refused there
   */
  private void runHitTargetAction(WorldEntity target, boolean held) {
    if (data.onHitTargetAction() == null) {
      return;
    }
    if (!held) {
      throw new UnsupportedOperationException(
          name()
              + " hits "
              + target.name()
              + " with OnHitTargetAction "
              + data.onHitTargetAction()
              + " by a typed hit or damage over time, which is not modelled");
    }
    if (hitTargetActionRow == null) {
      hitTargetActionRow = world.getActions().build(data.onHitTargetAction(), world.binding(this));
    }
    actionHolder()
        .schedule(hitTargetActionRow, ActionHolder.OWN_DELAY, false, target.actionHolder());
  }

  /** The row the entity's row runs as it attacks, built on first use. */
  private BattleAction attackActionRow;

  /**
   * Schedules the row's attack action on the entity with the hit's target as its cause, queued as
   * the row's own delay asks: from the targeting visit it runs in the entity's pending pass of the
   * same tick. Without a target nothing is scheduled, as the scheduler takes its cause's reference
   * first.
   *
   * @param target what the hit was aimed at, or null when the entity had given it up
   */
  private void runAttackAction(TargetView target) {
    String action = attackActionName();
    if (action == null || target == null) {
      return;
    }
    WorldEntity cause = world.entityOf(target.getEntity());
    if (cause == null) {
      throw new UnsupportedOperationException(
          name() + " hit something that is not an entity of the battle, not modelled");
    }
    BattleAction row;
    if (action.equals(data.onAttackAction())) {
      if (attackActionRow == null) {
        attackActionRow = world.getActions().build(action, world.binding(this));
      }
      row = attackActionRow;
    } else {
      row =
          entryActionRows.computeIfAbsent(
              action, name -> world.getActions().build(name, world.binding(this)));
    }
    actionHolder().schedule(row, ActionHolder.OWN_DELAY, false, cause.actionHolder());
  }

  /**
   * The attack action a hit schedules: the custom one of the entry the index selects, at any length
   * of the order, when the index is not -1 and the entry names one; otherwise the row's
   * OnAttackAction, or null for none.
   */
  private String attackActionName() {
    AttackSequence sequence = data.attackSequence();
    int index = targeting.getAttackSequenceIndex();
    if (index != TargetingState.NO_SEQUENCE_STEP
        && index < sequence.order().size()
        && !sequence.entries().isEmpty()) {
      String custom = sequence.entryAt(index).customOnAttackAction();
      if (custom != null) {
        return custom;
      }
    }
    return data.onAttackAction();
  }

  /**
   * The additional attack action of the attack sequence entry the index selects, or null for none:
   * read from an entry at any length of the order. The loader holds the entry's normal and special
   * actions to one name, so which of the two a hit takes is not asked.
   */
  private String additionalAttackActionName() {
    AttackSequence sequence = data.attackSequence();
    int index = targeting.getAttackSequenceIndex();
    if (index < 0 || index >= sequence.order().size() || sequence.entries().isEmpty()) {
      return null;
    }
    AttackSequence.Entry entry = sequence.entryAt(index);
    if (!Objects.equals(
        entry.additionalOnNormalAttackAction(), entry.additionalOnSpecialAttackAction())) {
      throw new UnsupportedOperationException(
          name()
              + " has an attack sequence entry whose normal and special additional attack"
              + " actions differ, not modelled");
    }
    return entry.additionalOnNormalAttackAction();
  }

  /**
   * Schedules the additional attack action of the attack sequence entry the hit read on the entity
   * with the hit's target as its cause, queued as the row's own delay asks and not run at once:
   * from the targeting visit it runs in the entity's pending pass of the same tick, so an index it
   * sets reaches the following hit. The game schedules it through the same scheduler as the row's
   * attack action, so without a target nothing is scheduled.
   *
   * @param target what the hit was aimed at, or null when the entity had given it up
   */
  private void runAdditionalAttackAction(TargetView target) {
    String action = additionalAttackActionName();
    if (action == null || target == null) {
      return;
    }
    WorldEntity cause = world.entityOf(target.getEntity());
    if (cause == null) {
      throw new UnsupportedOperationException(
          name() + " hit something that is not an entity of the battle, not modelled");
    }
    BattleAction row =
        entryActionRows.computeIfAbsent(
            action, name -> world.getActions().build(name, world.binding(this)));
    actionHolder().schedule(row, ActionHolder.OWN_DELAY, false, cause.actionHolder());
  }

  /** The row the entity's row runs on itself as it attacks, built on first use. */
  private BattleAction attackSelfActionRow;

  /**
   * Schedules the row's own attack action (OnAttackSelfAction) on the entity with the entity itself
   * as its cause, queued as the row's own delay asks and not run at once: from the targeting visit
   * it runs in the entity's pending pass of the same tick, after the hit has read its attack
   * sequence entry, so an index it sets reaches the following hit. Scheduled after the attack
   * action, whether or not the hit has a target.
   */
  private void runAttackSelfAction() {
    if (data.onAttackSelfAction() == null) {
      return;
    }
    if (attackSelfActionRow == null) {
      attackSelfActionRow =
          world.getActions().build(data.onAttackSelfAction(), world.binding(this));
    }
    actionHolder().schedule(attackSelfActionRow, ActionHolder.OWN_DELAY, false, actionHolder());
  }

  /**
   * The damage of the entity's next direct hit: the attack sequence's entry at the index, at the
   * entity's level and falling back to the entry's projectile as the row's damage does, when the
   * sequence has two or more in its order; otherwise the row's.
   */
  /**
   * The buff the damage drain applies to what one of the entity's direct hits reached, read as the
   * drain deals the hit: the CustomBuffOnDamage of the entry the index then selects, in an order of
   * two or more, when the entry names one; otherwise the row's BuffOnDamage, or null for none.
   */
  String buffOnDamageAtDrain() {
    AttackSequence sequence = data.attackSequence();
    if (sequence.replacesAttack()) {
      String custom = sequence.entryAt(targeting.getAttackSequenceIndex()).customBuffOnDamage();
      if (custom != null) {
        return custom;
      }
    }
    return data.buffOnDamage();
  }

  /**
   * How long the buff of {@link #buffOnDamageAtDrain()} lasts, read with it: the
   * CustomBuffOnDamageTime of the entry the index then selects, in an order of two or more, when it
   * is 0 or more; otherwise the row's BuffOnDamageTime. A time of 0 applies nothing.
   */
  int buffOnDamageTimeAtDrain() {
    AttackSequence sequence = data.attackSequence();
    if (sequence.replacesAttack()) {
      int custom = sequence.entryAt(targeting.getAttackSequenceIndex()).customBuffOnDamageTime();
      if (custom >= 0) {
        return custom;
      }
    }
    return data.buffOnDamageTimeMs();
  }

  /** The MeleePushback of the attack sequence step the next hit lands with; 0 without one. */
  int stepMeleePushback() {
    AttackSequence sequence = data.attackSequence();
    if (!sequence.replacesAttack()) {
      return 0;
    }
    return sequence.entryAt(targeting.getAttackSequenceIndex()).meleePushback();
  }

  /**
   * Whether the push of the attack sequence step the next hit lands with lifts the gates that would
   * refuse it (IsMeleePushbackAll); false without one.
   */
  boolean stepMeleePushbackAll() {
    AttackSequence sequence = data.attackSequence();
    if (!sequence.replacesAttack()) {
      return false;
    }
    return sequence.entryAt(targeting.getAttackSequenceIndex()).meleePushbackAll();
  }

  /**
   * The damage of the entity's next hit at its level, a special hit's aside: the row's own, or in
   * an order of two or more the entry at the attack sequence index's, unless that entry leaves its
   * Damage out (-1), when the row's own stands.
   */
  int attackDamage() {
    AttackSequence sequence = data.attackSequence();
    if (!sequence.replacesAttack()) {
      return damage;
    }
    AttackSequence.Entry entry = sequence.entryAt(targeting.getAttackSequenceIndex());
    if (entry.damage() == AttackSequence.Entry.ROW_DAMAGE) {
      return damage;
    }
    ScalingGlobals globals = ScalingGlobals.standard();
    ProjectileData projectile = entry.projectile();
    return LevelScaling.damage(
        globals,
        entry.damage(),
        packedLevel,
        data.rarity(),
        data.king(),
        data.summonerTower(),
        projectile == null
            ? null
            : () -> ProjectileAmounts.damage(globals, projectile, packedLevel));
  }

  /**
   * Lets the entity's targeting go on after a pingpong projectile it launched came back: the hold
   * the launch set is cleared, so the visit passes its reference check again once the resume delay
   * has run. The return tells only a targeting component that is on. One that is off, as a stun
   * leaves it, keeps the hold, and the projectile's removal at the next cleanup clears it: the
   * notice of an entity that leaves reaches every component, one that is off too, and forgets a
   * hold on the projectile that left, as it does a hooking projectile's.
   *
   * @param projectile the projectile that came back
   */
  public void pingpongReturned(ProjectileEntity projectile) {
    if (!isActive(GATED_SLOT)) {
      hold(projectile);
      return;
    }
    held = null;
    targeting.setVisitSuspended(false);
  }

  /**
   * Lets the entity's targeting go on after a pingpong projectile it launched was deflected for the
   * first time: the hold the launch set is cleared, whether the targeting component is on or off,
   * so the visit passes its reference check again once the resume delay has run.
   *
   * @param projectile the projectile turned around
   */
  public void pingpongDeflected(ProjectileEntity projectile) {
    held = null;
    targeting.setVisitSuspended(false);
  }

  /**
   * Stores an attack sequence index, as an index-setting action does: only below the length of the
   * order, a longer one dropped and the old one kept, and, unless the action asks otherwise, only
   * while the targeting component is on.
   *
   * @param index the index
   * @param evenIfCombatDisabled true to store it with the targeting component off too
   */
  @Override
  public void setAttackSequenceIndex(int index, boolean evenIfCombatDisabled) {
    if (!evenIfCombatDisabled && !isActive(0)) {
      return;
    }
    if (index < 0) {
      throw new UnsupportedOperationException(
          name() + " was given the attack sequence index " + index + ", which is not established");
    }
    if (data.attackSequence().order().size() > index) {
      targeting.setAttackSequenceIndex(index);
    }
  }

  /**
   * Clears the hit-in-progress flag of the entity's targeting component, as an index-setting action
   * with ResetRealHitStarted does: only while the component is on, unless the action asks
   * otherwise. The flag hit in progress without a reference is left as it is.
   *
   * @param evenIfCombatDisabled true to clear it with the targeting component off too
   */
  @Override
  public void resetHitInProgress(boolean evenIfCombatDisabled) {
    if (!evenIfCombatDisabled && !isActive(0)) {
      return;
    }
    targeting.setHitInProgress(false);
  }

  /**
   * Raises the instant-hit byte of the entity's targeting component, as an instant-hit action does,
   * whether the component is switched on or not; the next attack-timer advance reads and clears it.
   */
  @Override
  public void setInstantHit() {
    targeting.setInstantHit(true);
  }

  @Override
  public int attackSequenceIndex() {
    return targeting.getAttackSequenceIndex();
  }

  @Override
  public void berserked(Berserk.Event event, int before, int index) {
    world.getEvents().berserked(this, event, before, index);
  }

  @Override
  public int actionUnitGlobalId() {
    return data.globalId();
  }

  @Override
  public void instigatorChecked(String action, ActionOwner instigator, String scheduled) {
    world.getEvents().instigatorChecked(this, action, instigator, scheduled);
  }

  /** The level a packed value stands for: the relative level plus the signed steps. */
  static int effectiveLevel(int packed) {
    return ((packed >> 8) & 0xff) + (byte) packed;
  }

  /**
   * Damage of one hit at a level. A unit that fires and has no damage of its own deals its
   * projectile's damage at its level.
   */
  private int damageAt(int packed) {
    ScalingGlobals globals = ScalingGlobals.standard();
    ProjectileData projectile = data.projectile();
    return LevelScaling.damage(
        globals,
        data.damage(),
        packed,
        data.rarity(),
        data.king(),
        data.summonerTower(),
        projectile == null ? null : () -> ProjectileAmounts.damage(globals, projectile, packed));
  }

  @Override
  public boolean kingTower() {
    return getData().king();
  }

  @Override
  public void spawnBuff(String action, String buff, int timeMs, ActionOwner source) {
    spawnBuff(action, buff, timeMs, source, false);
  }

  @Override
  public void spawnBuff(
      String action, String buff, int timeMs, ActionOwner source, boolean sourceAsParent) {
    if (!(source instanceof SpawnHost host)) {
      throw new UnsupportedOperationException(
          action + " puts a buff on " + name() + " from no object, which is not modelled");
    }
    BattleEntity parent = null;
    if (sourceAsParent) {
      if (!(source instanceof BattleEntity entity)) {
        throw new UnsupportedOperationException(
            action + " makes " + host + " the parent of a buff, which is not modelled");
      }
      parent = entity;
    }
    world.spawnBuff(this, action, buff, timeMs, host, parent);
  }

  @Override
  public void killBy(ActionOwner killer) {
    world.getHits().kill(this, killer instanceof WorldEntity entity ? entity : null);
  }

  @Override
  public void queueTypedHit(ActionOwner source, int amount, DamageType type) {
    // The hit's attacker is its source. A reflecting entity strikes back at a character, building
    // or tower (refused as the hit is dealt) and at a projectile's root; nothing for an area effect
    // or for no source. A source of another kind is refused here.
    if (source != null
        && !(source instanceof WorldEntity)
        && !(source instanceof AreaEffectEntity)) {
      refuseReflect("a typed hit");
    }
    world
        .getHits()
        .queueTypedHit(source instanceof WorldEntity entity ? entity : null, this, type, amount);
  }

  @Override
  public void queueActionDamage(ActionOwner source, TakeDamage.Damage damage, int added) {
    world.getHits().queueActionDamage(source, this, damage, added);
  }

  /**
   * Takes a damage-taking action's hit from the drain, its amount already settled: the damage entry
   * as for any hit, the dealer counting it, the source named as its cause, and the entity's runs
   * told whether its damage is a Reflected one. A Reflected hit on a reflecting entity is refused;
   * any other hit's reflect is the drain's to run.
   *
   * @param dealer the character or tower that caused the action and counts the hit, or null for
   *     none
   * @param cause what the hit came from - that entity, or the area effect whose hit ran the action
   *     - which a shield the hit breaks names as the cause of its action; null for none
   * @param amount the amount the drain settled on
   * @param reflected true under the damage's Reflected flag
   * @param passesHidden true under the damage's DamagesHidden flag: the damage entry lets the hit
   *     through while the entity is hidden
   * @return what the hit did; a death it causes is the battle's to run
   */
  DamageResult takeActionDamage(
      WorldEntity dealer,
      SpawnHost cause,
      int amount,
      boolean reflected,
      boolean passesHidden,
      int directionX,
      int directionY) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    // The hit's attacker is the action's cause, and the drain runs the reflect after the hit. A
    // Reflected damage on a reflecting entity, whose effect on the reflect is not established (no
    // row the battle plays deals one), stays refused.
    if (reflected) {
      refuseReflect("a damage-taking action's Reflected hit");
    }
    if (passesHidden && hidden() && !reachableWhileHidden()) {
      throw new UnsupportedOperationException(
          "a damage that reaches hidden units reaches " + name() + ", which is not modelled");
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    DamageQueries queries = damageQueries(passesHidden, dealer, true, null, cause, reflected);
    DamageResult result =
        world.isSettleTypedDamageAtQueue()
            ? DamageApplication.settledTypedHit(
                hitPoints, amount, 0, directionX, directionY, queries)
            : DamageApplication.damage(hitPoints, amount, 0, directionX, directionY, queries);
    shieldHit(amount, shieldBefore, cause);
    refreshHitPoints();
    return reportHit(result, dealer, cause, amount, hitPointsBefore, shieldBefore);
  }

  /**
   * Takes a typed hit from the drain, its pipeline already run.
   *
   * @return what the hit did; a death it causes is the battle's to run
   */
  DamageResult takeTypedHit(
      WorldEntity source, int amount, int damageId, int directionX, int directionY) {
    return takeTypedHit(source, source, amount, damageId, directionX, directionY);
  }

  /**
   * Takes a typed hit counted by one entity and caused by another, as an area effect's typed hit
   * is: counted by nothing, its shield break naming the area effect as its cause.
   *
   * @param dealer what counts the hit, or null for nothing
   * @param cause what a shield it breaks names as the cause of its action, or null for none
   */
  DamageResult takeTypedHit(
      WorldEntity dealer,
      SpawnHost cause,
      int amount,
      int damageId,
      int directionX,
      int directionY) {
    WorldEntity source = dealer;
    // A typed hit's attacker is its dealer. One from an area effect, or from nothing, strikes
    // nothing back (the drain runs the reflect of an area effect's hit with the area effect as its
    // attacker); one a character, building or tower deals is refused.
    if (dealer != null) {
      refuseReflect("a typed hit");
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    DamageResult result =
        DamageApplication.typedHit(
            hitPoints,
            amount,
            damageId,
            directionX,
            directionY,
            damageQueries(false, source, false, null, cause, false));
    shieldHit(amount, shieldBefore, cause);
    refreshHitPoints();
    return reportHit(result, dealer, cause, amount, hitPointsBefore, shieldBefore);
  }

  /**
   * Takes a kill: the whole hit points as one hit that ignores the battle's holds.
   *
   * @return what the kill did; the death it causes is the battle's to run
   */
  DamageResult takeKill() {
    return takeKill(killAmount(), null, null);
  }

  /**
   * Takes a kill, counted by the one that dealt it. The kill's amount is the hit points it was
   * queued with, which a heal since may have left short of the hit points now; the damage entry
   * lowers it by the entity's damage reduction (see {@link DamageApplication#kill}).
   *
   * @param amount the hit points the entity had as the kill was queued
   * @param dealer what counts the kill as its hit: a Kamikaze unit killing itself; null for none
   * @param cause what the kill came from, which a shield it breaks names as the cause of its
   *     action; null for none
   * @return what the kill did; the death it causes is the battle's to run
   */
  DamageResult takeKill(int amount, WorldEntity dealer, SpawnHost cause) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    // The kill's attacker is its killer. A reflect needs an attacker before it asks anything else,
    // so a kill with none - a fallen king's circle, a tiebreaker's clearing, a kill without a
    // killer - is never struck back and kills a reflecting unit as any other. One with a killer
    // stays refused.
    if (dealer != null || cause != null) {
      refuseReflect("a kill");
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    DamageResult result =
        DamageApplication.kill(hitPoints, amount, damageQueries(false, dealer, true));
    shieldHit(amount, shieldBefore, cause);
    refreshHitPoints();
    return reportHit(result, dealer, cause, amount, hitPointsBefore, shieldBefore);
  }

  /**
   * The amount a kill queued now carries: the entity's hit points as they are, or 0 for an entity
   * without any.
   */
  int killAmount() {
    return hitPoints == null ? 0 : hitPoints.getHitPoints();
  }

  /**
   * Takes one step of its own Kamikaze drain, which is refused where damage is forbidden and passes
   * the battle's holds.
   *
   * @param damage the drain's step
   * @return what the step did; the death it causes is the battle's to run
   */
  DamageResult takeKamikazeDrain(int damage) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    refuseReflect("a Kamikaze drain");
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    // The unit is its own attacker, and counts the step.
    DamageResult result =
        DamageApplication.kamikazeDrain(hitPoints, damage, damageQueries(false, this, true));
    shieldHit(damage, shieldBefore, this);
    refreshHitPoints();
    return reportHit(result, this, this, damage, hitPointsBefore, shieldBefore);
  }

  /**
   * Takes one step of a tiebreaker's drain, which passes the battle's holds.
   *
   * @param damage the drain's step
   * @return what the step did; the death it causes is the battle's to run
   */
  DamageResult takeDrain(int damage) {
    if (hitPoints == null) {
      return DamageResult.NOTHING;
    }
    int hitPointsBefore = hitPoints.getHitPoints();
    int shieldBefore = hitPoints.getShield();
    DamageResult result = DamageApplication.drain(hitPoints, damage, damageQueries());
    shieldHit(damage, shieldBefore, null);
    refreshHitPoints();
    return reportHit(result, null, null, damage, hitPointsBefore, shieldBefore);
  }

  /**
   * Tells the combat observers of a hit one of the damage entries above dealt, once its hit points
   * have taken it, and hands its result back unchanged. Only a hit that landed is told, and only
   * while a combat observer is attached: without one, this is one check and builds nothing.
   *
   * @param result what the hit did
   * @param dealer what counts the hit, or null for none
   * @param cause what the hit came from, or null for none
   * @param asked the amount the entry was handed
   * @param hitPointsBefore the entity's hit points before the hit
   * @param shieldBefore its shield before the hit
   * @return the result, unchanged
   */
  private DamageResult reportHit(
      DamageResult result,
      WorldEntity dealer,
      SpawnHost cause,
      int asked,
      int hitPointsBefore,
      int shieldBefore) {
    if (world.getEvents().combatListening() && result.landed()) {
      world
          .getEvents()
          .hit(
              this,
              dealer,
              cause,
              asked,
              hitPointsBefore - hitPoints.getHitPoints(),
              shieldBefore - hitPoints.getShield());
    }
    return result;
  }

  @Override
  public int variable(int key) {
    return variables.getOrDefault(key, world.variableStart(key));
  }

  @Override
  public void setVariable(int key, int value) {
    variables.put(key, value);
  }

  /** True once the entity has asked to be removed regardless of its hit points. */
  protected boolean removalRequested() {
    return false;
  }

  @Override
  protected void onRegistered() {
    view.setId(getId());
  }

  @Override
  public boolean isRemovable() {
    return HitPoints.removable(removalRequested(), hitPoints);
  }
}
