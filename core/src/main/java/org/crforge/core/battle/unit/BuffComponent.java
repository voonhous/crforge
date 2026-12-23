/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.ToIntFunction;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.crforge.core.battle.BattleComponent;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.expression.Expression;
import org.crforge.core.battle.expression.ExpressionCompiler;
import org.crforge.core.battle.expression.ExpressionEvaluator;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.combat.LevelScaling;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.crforge.core.pathfinding.combat.ScalingGlobals;
import org.crforge.core.pathfinding.combat.ScalingMode;
import org.crforge.core.pathfinding.math.FixedMath;
import org.crforge.core.pathfinding.target.TargetingState;

/**
 * The buffs listed on a character or a tower, in slot 3, and what they make of its speeds.
 *
 * <p><b>Apply.</b> A buff reaches an entity from an area effect's hit or a projectile's impact.
 * First the entity's running actions, if it has a holder, see the buff from the last listed to the
 * first, each handed what the one after it answered, and may put another buff in its place; only
 * the evolved Rage Barbarian's ghost wait does. Then a building takes nothing of a buff that
 * ignores buildings, an entity tagged against buffs takes nothing, and a crown tower nothing of one
 * that spares them. On client 17 a buff with a death spawn is not put on a unit whose Kamikaze hit
 * has ended with no Kamikaze time. Otherwise an instance of the same row is refreshed instead of a
 * second one listed: any instance of the row, or with stacking only the one the same source
 * applied, or for a buff specific to a player only one from the same side. A refresh keeps the
 * longer time, growing the whole by the difference, and the higher level; on client 17 an
 * application from a source gives the instance the highest level among the sources' latest
 * applications still running instead (see {@link BuffInstance#applyFromSource}). A buff added as an
 * individual one, as Dark Magic's are, refreshes nothing. With nothing to refresh a new instance is
 * listed last, its level packed against the buff's rarity. A buff with a death spawn that would
 * make another with a death spawn give way is refused.
 *
 * <p><b>Riders.</b> An apply on a parent that carries riders, the Goblin Giant or the Ram, that was
 * not refused ends by handing the buff to each rider the battle lists, in the order they were made:
 * every row but a Clone one, the row it names for riders in its place, with the parent's time,
 * level, source, side and parent. A rider made in the tick of the apply, as a unit that waited its
 * turn makes its riders in its state visit, is listed only at the next cleanup and takes nothing.
 * Each rider's apply is its own, under its own refusals, refreshing or listing its own instance,
 * which its own visit steps, so with the same time the instances run out on the same tick; removing
 * the parent's touches none of them. A rider takes a buff in no other way.
 *
 * <p><b>Visit.</b> In the holder tick's pass 3 each instance, from the last to the first, loses 50
 * ms and is removed once its time is 0; a buff with a life condition asks it of the carrier after
 * the step, while the instance has time left, and an answer of 0 spends that time; the damage and
 * the heal over time due come in the instance's own turn, its damage before its heal: the damage is
 * lowered by the reduction of the instances listed then, before any listed ahead of it is visited
 * and removed, and queued for the damage drain, which lowers it once more by what is listed there.
 * An instance counts visits toward its next hit, which comes as the count reaches the hit
 * frequency; for a buff whose hits follow their source, as the Earthquake's do, each visit first
 * sets the count from the age of the area effect that applied it, so every target of one area
 * effect is hit on the same ticks whenever it entered, and two of them hit on their own clocks. The
 * damage is the damage per second at the instance's level, rounded down to a multiple of what one
 * hit can deal, for the period of the hit; a crown tower takes the per-hit column or that share
 * raised by the crown-tower percent, and a building the building percent of it. The heal is the
 * heal per second at the instance's level for the period of the hit, a crown tower's that heal
 * raised by the crown-tower percent.
 *
 * <p><b>Invisibility.</b> Each listed instance of a buff that makes its carrier invisible counts
 * once, from its listing to its removal; the carrier is invisible while the count is 1 or more.
 * Each instance of a buff that locks the carrier's reference counts the same way, into the count
 * its selector reads: while it is 1 or more and the carrier holds a reference, the selector keeps
 * it.
 *
 * <p><b>Parents.</b> An instance keeps the parent it was applied with only for a buff that stacks:
 * an area effect applies a buff its parent controls, the Tornado's, with itself as the parent. An
 * instance with the same parent already listed, of any row, stops a new one from being listed. The
 * visit removes an instance whose parent is removable as it removes one whose time has run out, and
 * a parent that leaves the battle removes its instances at once, where a source that leaves is only
 * forgotten. The not-attacking section removes only the instances of its row without a parent.
 *
 * <p><b>Attacks.</b> A hit the carrier deals that the target's hit points let through removes, from
 * the last listed instance to the first, every instance without a parent of each row that sets
 * RemoveOnAttack. While listed, the first instance whose row names a projectile puts it in place of
 * every projectile of the carrier's hits.
 *
 * <p><b>Hooks.</b> A new instance schedules its row's start action as it is listed, a refresh
 * nothing; every removal - the expiry, the not-attacking section's, an attack's, a parent leaving -
 * schedules its row's remove action before the counts drop, and a death removes nothing. Each goes
 * on the carrier's own holder with the carrier as its cause and the row's own delay, starting at
 * once inside any pending pass of the battle, another entity's included (a rider handed a buff in
 * its parent's pass runs the start action there), and queued anywhere else. A clone's copy of an
 * instance with either is refused.
 *
 * <p><b>Tags.</b> The tags every listed instance's row sets join the carrier's tag word at its
 * pre-hook, from the one after the instance is listed to the last before it is removed.
 *
 * <p><b>Scales.</b> The speed, the attack time step and the spawn time step each take the largest
 * boost of the listed rows, from 100, times what the largest slow leaves of 100: Rage makes a step
 * of 50 one of 65, and a stun of -100 makes it 0.
 *
 * <p><b>Attacker's percents.</b> The rows' damage multipliers, and their percents for a crown
 * tower, fold to the largest value above 100 times the smallest from 1 to 99, over 100; a value
 * below 1 counts for nothing. The damage entry scales a hit the carrier deals by the first and a
 * hit on a crown tower by the second after it, each truncated and floored at 1.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_635_1,
    note =
        "Held by the reference battles card_Rage, spell_rage_into_push, card_Zap,"
            + " spell_zap_into_push, card_Poison, spell_poison_into_push, card_Snowball and"
            + " spell_snowball_into_push, the last two with a projectile as the source: the apply"
            + " with its refresh by row, by source under stacking, the new instance and its"
            + " level; the visit in pass 3, the 50 ms step and the removal, the damage over time"
            + " on a unit and a crown tower; the speed, hit speed and spawn speed scales. Held by"
            + " card_BattleHealer, random_battle16_s0025 and card_Ghost: the heal over time on a"
            + " unit, the invisible count and the removal of a row's instances. Held by"
            + " card_Earthquake, spell_earthquake_into_push and random_battle16_s0039: hits that"
            + " follow their source area effect's age, one instance per source, a building's"
            + " damage percent, and the source forgotten as its area effect leaves. Held by"
            + " tv-replays-v3/tv_replay_001: no damage over time on a hidden carrier, a burning"
            + " Mighty Miner routing across the arena. Held by the random battles that play Dark"
            + " Magic (random_battle16_s0010, random_battle16_s0013, random_battle16_s0014,"
            + " random_battle16_s0024): a 100 ms buff's one hit on its second visit and the"
            + " per-hit crown tower column. Held by BattleLaserBallTest alone: a buff added as an"
            + " individual one, which refreshes nothing. Translated but held by no run: a"
            + " player-specific refresh, a crown tower's heal and a negative hit frequency. A"
            + " death spawn is left by the dying carrier (see the battle's death slot), held by"
            + " card_WitchMother; one giving way to another is refused. Held by"
            + " golden-gaps-v1/ram_rider_vs_knights, where Rage reaches the ram and its rider: a"
            + " buff on a parent handed to each rider, made and refreshed, as an instance of the"
            + " rider's own that its own visit steps; by RiderTest: a row named for riders handed"
            + " in its place, a Clone row kept from them, a rider's own refusal and the parent's"
            + " removal leaving the riders' instances; by icewizhero-cube-v1 and"
            + " BattleRiderMadeThisTickTest: a rider made in the tick of the apply, not yet listed,"
            + " taking nothing. A clone's copy of an instance that spawns"
            + " carrying the spawner as its original left it, its child a clone, and a copy of a"
            + " row that is not cloned taken off before any visit, by BattleSkeletonsEvoTest and"
            + " no run. A buff applied to a rider other than"
            + " through its parent is refused. Refused by the row: projectiles, chains, morphs,"
            + " an action other than a start, remove or stacked action that names its row, tags"
            + " other than the one that keeps enemies from pushing the carrier, switching team,"
            + " shields, hit point multipliers, and an action on a reduction. The damage"
            + " reduction, the largest at or above 0 and the smallest at or below 0 under the"
            + " protection cap, at the hit-points entry, held by ability_monk,"
            + " random_battle16_s0048 and knight_evolved_third_play; two reducing buffs on one"
            + " carrier by BuffComponentTest; on the damage over time, the pending damage's"
            + " lethal test and the refusal of a push, by BattleMonkTest; on a typed hit by no"
            + " run. Held by card_Tornado and spell_tornado_into_push: the parent an instance"
            + " keeps, a refresh keeping the damage counter, and the removal of a parent's"
            + " instances as it leaves. Translated but held by no run: an instance with the same"
            + " parent stopping a new one, the removal by a parent that is removable at the"
            + " visit, and the not-attacking section sparing an instance with a parent. A buff"
            + " that locks its carrier's reference is counted for the selector while it is"
            + " listed; card_GoblinDemolisher lists one, and whether it changes a selection there"
            + " is not checked. Held by ability_little_prince, card_LittlePrince and"
            + " random_battle16_s0047: a buff's life condition, asked of the carrier after the"
            + " step of an instance with time left, an answer of 0 ending it on that visit;"
            + " BuffComponentTest holds that it is not asked of an instance its step spends or of"
            + " one that never runs out. The tags of the listed rows in the carrier's tag word"
            + " from its next pre-hook while they are listed, held by evo_valkyrie_vs_musketeer"
            + " and BattleAttackActionTest. The start action on a new instance and the remove"
            + " action on a removal, held by evo_ghost_vs_musketeer, cg_ghost_evo_cloned,"
            + " evo_barbarians_vs_musketeer and evo_bats_vs_musketeer; none on a refresh and none"
            + " at a death by BattleBuffAfterHitsTest. Held by evo_skeletons_vs_musketeer: an"
            + " instance's spawner, one child in front of its carrier on the instance's first"
            + " visit, linked into its carrier's group chain; translated but held by no run: an"
            + " interval, a wave and a pause past the first firing; refused: a firing with the"
            + " chain at the group's limit, a child released at the fold, a tower or building"
            + " carrier. Held by ability_hero_mega_minion_vs_musketeer: an instance removed by"
            + " its carrier's counted hit, its remove action scheduled, and the projectile of the"
            + " first listed instance that names one fired in place of the carrier's. Traced on"
            + " client 16.635.1 and held by no reference yet (none exists for that client):"
            + " a cast-specific row (CastIdSpecificBuff) refreshes only the instance listed from"
            + " the same cast, the cast id each instance keeps from its source as it is listed,"
            + " after the player-specific test, which decides alone when both are set; held by"
            + " BattleCastIdSpecificBuffTest. A cast-specific row applied from a source whose"
            + " cast id is not modelled is refused.")
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public final class BuffComponent implements BattleComponent {

  /** The slot of the buff component on every character and tower. */
  public static final int SLOT = 3;

  /** Milliseconds one visit takes off each instance. */
  private static final int STEP_MS = 50;

  private static final int PERCENT = 100;

  /** The speed percents of a component with nothing listed. */
  private static final int[] NO_PERCENTS = new int[0];

  private final WorldEntity entity;
  private final BattleWorld world;

  /** The listed instances, oldest first. */
  private final List<BuffInstance> items = new ArrayList<>();

  /** How many listed instances make the carrier invisible. */
  private int invisibleCount;

  /** The start and remove actions of the rows listed so far, built for the carrier, by name. */
  private final Map<String, BattleAction> hookRows = new HashMap<>();

  /** The life conditions of the rows listed so far, compiled for the carrier, by their text. */
  private final Map<String, Expression> lifeConditions = new HashMap<>();

  @Override
  public int index() {
    return SLOT;
  }

  /**
   * Whether an instance of the named buff row is listed, as the priority rule of a row that ranks
   * that buff's carriers lower asks.
   *
   * @param buff the buff row's name
   */
  public boolean carries(String buff) {
    for (BuffInstance instance : items) {
      if (instance.getBuff().name().equals(buff)) {
        return true;
      }
    }
    return false;
  }

  /** How many listed instances make the carrier invisible; it is invisible at 1 or more. */
  public int invisibleCount() {
    return invisibleCount;
  }

  /** The tags every listed instance's row sets, together: the carrier's pre-hook adds them. */
  public long tags() {
    long tags = 0;
    // By index: each tag recompute asks this, and the loop only reads the list.
    for (int i = 0, n = items.size(); i < n; i++) {
      tags |= items.get(i).getBuff().gameTagsToSet();
    }
    return tags;
  }

  /** The listed instances, oldest first. */
  public List<BuffInstance> items() {
    return Collections.unmodifiableList(items);
  }

  /**
   * Applies a buff to the entity: refreshes the instances it matches, or lists a new one; a buff
   * added as an individual one matches none.
   *
   * @param buff the buff's row
   * @param time how long it lasts, in milliseconds
   * @param packedLevel the level it is applied at, packed against the source's rarity
   * @param source what applies it
   * @param side the side it is applied for
   */
  void apply(BuffData buff, int time, int packedLevel, SpawnHost source, int side) {
    apply(buff, time, packedLevel, source, side, null);
  }

  /**
   * Applies a buff to the entity with a parent: refreshes the instances it matches, or lists a new
   * one, unless an instance with the same parent is listed already.
   *
   * @param buff the buff's row
   * @param time how long it lasts, in milliseconds
   * @param packedLevel the level it is applied at, packed against the source's rarity
   * @param source what applies it
   * @param side the side it is applied for
   * @param parent the entity whose removal removes the instance, kept only for a buff that stacks;
   *     null for none
   */
  void apply(
      BuffData buff, int time, int packedLevel, SpawnHost source, int side, BattleEntity parent) {
    apply(buff, time, packedLevel, source, side, parent, false);
  }

  /**
   * Applies a buff an action puts on the entity whose holder runs it, as {@link #apply(BuffData,
   * int, int, SpawnHost, int, BattleEntity)} does. A rider takes it as any unit does: the action
   * runs on the rider's own holder (the remove action of an instance its parent handed it, for
   * one), so nothing selects the rider, and the game's spawn calls the same apply the hand-over
   * calls, with the same flags.
   *
   * @param buff the buff's row
   * @param time how long it lasts, in milliseconds
   * @param packedLevel the level it is applied at, packed against the source's rarity
   * @param source what applies it
   * @param side the side it is applied for
   * @param parent the entity whose removal removes the instance, kept only for a buff that stacks;
   *     null for none
   */
  void applyByOwnAction(
      BuffData buff, int time, int packedLevel, SpawnHost source, int side, BattleEntity parent) {
    apply(buff, time, packedLevel, source, side, parent, true);
  }

  /**
   * The apply, from a source, from a parent handing the buff to this rider, or from an action of
   * the entity's own.
   *
   * @param riderTakes true when a rider takes the buff: a parent hands it over, or an action the
   *     rider's own holder runs puts it on the rider
   */
  private void apply(
      BuffData buff,
      int time,
      int packedLevel,
      SpawnHost source,
      int side,
      BattleEntity parent,
      boolean riderTakes) {
    // The entity's running actions see the buff before any gate, from the last listed to the
    // first, and may put another buff in its place.
    ActionHolder holder = entity.madeActionHolder();
    if (holder != null) {
      String offered = holder.offerBuff(buff.name());
      if (!offered.equals(buff.name())) {
        buff = world.getRecords().buff(offered);
      }
    }
    if (entity.getTargetView().building() && buff.ignoreBuildings()) {
      return;
    }
    if ((entity.getView().getFlags() & entity.getView().getFlagBits().noBuffs()) != 0) {
      return;
    }
    // A rider takes a buff from its parent or from an action of its own: an area effect's buff
    // test refuses it, and a hit's buff goes to the parent. Any other apply on a rider is not
    // modelled.
    if (!riderTakes && entity instanceof CharacterEntity c && c.getParent() != null) {
      throw new UnsupportedOperationException(
          buff.name()
              + " is applied to "
              + entity.name()
              + ", a rider, other than through its parent, which is not modelled");
    }
    // A carrier of a buff some character passes over, rather than ranks lower, is not modelled:
    // the validator would read it.
    if (world.passedOverBySomeone(buff.name())) {
      throw new UnsupportedOperationException(
          buff.name() + " is a buff a character's targeting reads, which is not modelled");
    }
    if (buff.noEffectToCrownTowers() && entity.getTargetView().crownTower()) {
      return;
    }
    if (entity.getData().ignoreBuffs().contains(buff.name())) {
      return;
    }
    // Client 17: a buff with a death spawn is not put on a unit whose Kamikaze hit has ended,
    // unless its row drains it over a Kamikaze time; the end of the hit deleted the ones it
    // carried.
    if (world.isDeathSpawnBuffRefusedAfterKamikaze()
        && buff.deathSpawnCount() >= 1
        && entity instanceof CharacterEntity unit
        && unit.isKamikazeHitEnded()
        && unit.getData().kamikazeTimeMs() == 0) {
      return;
    }
    int level = PackedLevel.pack(packedLevel, buff.rarity());
    // A cast-specific row matches by the source's cast id. A source made by a path that carries
    // none here is refused, and so is one whose cast id reached it through a path no reference
    // battle holds a cast-specific buff on.
    if (buff.castIdSpecificBuff() && source != null && !source.identity().castBuffsHeld()) {
      throw new UnsupportedOperationException(
          buff.name()
              + " is applied to "
              + entity.name()
              + " from "
              + source.name()
              + (source.identity().modelled()
                  ? ", whose cast id reached it by a path no reference battle holds this on"
                  : ", whose cast id is not modelled")
              + ", which the row's CastIdSpecificBuff reads");
    }
    if (buff.switchTeam()) {
      // A buff that switches teams is modelled as the hit of a projectile lands it, and as the
      // carrier hands it to its riders: what any other source starts, an area effect's buff among
      // them, is not established.
      if (!(source instanceof ProjectileEntity)) {
        throw new UnsupportedOperationException(
            buff.name()
                + ", a buff that switches teams, is applied to "
                + entity.name()
                + " by "
                + (source == null ? "no source" : source.name())
                + ", not by a projectile's hit, which is not modelled");
      }
      if (opposedSwitch(source)) {
        return;
      }
    }
    boolean create = true;
    // A buff added as an individual one matches nothing: every application lists a new instance.
    for (int i = items.size() - 1; i >= 0 && !buff.addAsIndividualBuff(); i--) {
      BuffInstance instance = items.get(i);
      boolean same = instance.getBuff().name().equals(buff.name());
      boolean refresh;
      if (buff.enableStacking()) {
        refresh = same && instance.getSource() == source;
      } else if (!same) {
        refresh = false;
      } else if (buff.playerSpecificBuff()) {
        // The side test decides alone, whether or not the row is cast-specific as well.
        refresh = source != null && instance.getSide() == source.side();
      } else if (buff.castIdSpecificBuff()) {
        // Only the instance a source of the same cast listed: the king's count of card plays its
        // play carried, which every object the play made carries on. Each play of a side counts
        // on its own king, so the same count from the other side matches too.
        refresh = source != null && instance.getCastId() == source.castId();
      } else {
        refresh = true;
      }
      if (refresh) {
        int before = instance.getRemaining();
        int totalBefore = instance.getTotal();
        int levelBefore = instance.getPackedLevel();
        if (world.isBuffLevelBySource() && source != null) {
          instance.refreshFromSource(time, level, sourceKey(source));
        } else {
          instance.refresh(time, level);
        }
        if (instance.getRemaining() != before
            || instance.getTotal() != totalBefore
            || instance.getPackedLevel() != levelBefore) {
          world.getEvents().buffRefreshed(entity, instance, before, source);
        }
        // Every refresh then schedules the row's stacked action, whether it changed the instance
        // or not, as a listing schedules the start action.
        hook(instance, instance.getBuff().onStackedAction(), false);
        create = false;
      }
    }
    // A buff with a death spawn removes every listed one with a death spawn, unless both allow
    // another; no run holds the removal.
    if (buff.deathSpawn() != null) {
      for (BuffInstance instance : items) {
        BuffData old = instance.getBuff();
        if (old.deathSpawn() != null
            && !(old.otherBuffDeathSpawnAllowed() && buff.otherBuffDeathSpawnAllowed())) {
          throw new UnsupportedOperationException(
              buff.name()
                  + " would remove "
                  + old.name()
                  + " from "
                  + entity.name()
                  + ", one death spawn buff giving way to another, which is not modelled");
        }
      }
    }
    // An instance with the same parent already listed, of any row, stops a new one.
    if (parent != null) {
      for (BuffInstance instance : items) {
        if (instance.getParent() == parent) {
          create = false;
          break;
        }
      }
    }
    if (create) {
      BuffInstance instance =
          new BuffInstance(world.nextBuffKey(), buff, time, level, source, side, parent);
      if (world.isBuffLevelBySource() && source != null) {
        instance.applyFromSource(sourceKey(source), time, level);
      }
      items.add(instance);
      onListed(instance);
      // A buff that gives a charge range resets the charge, now that it is listed.
      if (buff.overrideChargeRange() != 0 && entity instanceof CharacterEntity character) {
        character.buffChargeReset(instance);
      }
      hook(instance, instance.getBuff().onStartAction(), true);
      if (buff.switchTeam()) {
        startSwitch(instance);
      }
      world.getEvents().buffApplied(entity, instance);
    }
    handOver(buff, time, packedLevel, source, side, parent);
  }

  /**
   * The walk a buff that switches teams makes before anything else of its apply, from a source:
   * from the last listed instance to the first, each of a row that switches teams is asked. One
   * applied for the side the source is on now ends the apply, nothing listed and nothing refreshed.
   * Any other is removed, which moves the carrier back at once; when the carrier stood on the
   * source's side before that instance moved it, the apply ends there too, with no new instance,
   * and otherwise the walk goes on and the apply after it.
   *
   * @param source what applies the buff
   * @return true when the apply ends
   */
  private boolean opposedSwitch(SpawnHost source) {
    for (int i = items.size() - 1; i >= 0; i--) {
      BuffInstance instance = items.get(i);
      if (!instance.getBuff().switchTeam()) {
        continue;
      }
      if (source.side() == instance.getSide()) {
        return true;
      }
      int from = instance.getSwitchedFrom();
      items.remove(i);
      onRemoved(instance);
      world.getEvents().buffRemoved(entity, instance);
      if (from == source.side()) {
        return true;
      }
    }
    return false;
  }

  /**
   * The start of a buff that switches teams, as its new instance is listed, after the row's start
   * action is scheduled: unless it is applied for no side, or the carrier is a tower the globals
   * keep where it is, the instance keeps the carrier's side and moves it to the side the instance
   * is applied for.
   */
  private void startSwitch(BuffInstance instance) {
    if (instance.getSide() < 0 || !world.switchesTeam(entity)) {
      return;
    }
    refuseHiddenSwitch(instance);
    instance.switchedFrom(entity.side());
    entity.switchSide(instance.getSide());
    world.carrierSwitched(true);
  }

  /**
   * Refuses a carrier that is hidden or underground as a buff that switches teams moves it, or
   * while one has moved it: whether the game moves such an object, and what it does with one that
   * hides on the other side, is not established.
   */
  private void refuseHiddenSwitch(BuffInstance instance) {
    if (entity.hidden() || entity.underground()) {
      throw new UnsupportedOperationException(
          entity.name()
              + " is hidden or underground while "
              + instance.getBuff().name()
              + ", a buff that switches teams, moves it, which is not modelled");
    }
  }

  /**
   * The carrier's death, before what its buffs leave: every listed instance that moved it, from the
   * first to the last, moves it back to the side it stood on before.
   */
  void switchBackAtDeath() {
    for (BuffInstance instance : items) {
      switchBack(instance);
    }
  }

  /** Whether a listed instance has moved the carrier and not moved it back. */
  boolean switched() {
    for (BuffInstance instance : items) {
      if (instance.getSwitchedFrom() >= 0) {
        return true;
      }
    }
    return false;
  }

  /** An instance that moved the carrier moves it back, once. */
  private void switchBack(BuffInstance instance) {
    int from = instance.takeSwitchedFrom();
    if (from >= 0) {
      entity.switchSide(from);
      world.carrierSwitched(false);
    }
  }

  /**
   * The key client 17 keeps a source's applications of an instance under (see {@link
   * BuffInstance#applyFromSource}): a projectile's is the id of the entity that launched it, kept
   * after that has left the battle, so every shot of one unit shares its entry; a projectile with
   * no launcher counts as itself; any other source's is its own id.
   *
   * @param source what applies the buff
   */
  static int sourceKey(SpawnHost source) {
    if (source instanceof ProjectileEntity projectile && projectile.getOwnerId() != 0) {
      return projectile.getOwnerId();
    }
    if (source instanceof BattleEntity entity) {
      return entity.getId();
    }
    throw new UnsupportedOperationException(
        source.name() + " applies a buff, a source with no id, which is not modelled");
  }

  /**
   * The end of an apply on a parent that carries riders: every buff but a Clone one is handed to
   * each rider in the battle's live list, in the order they were made (a rider made in this tick
   * waits for the next cleanup to be listed), the row it names for riders in its place, with the
   * apply's own time, level, source, side and parent. Each rider's apply is its own: its refusals,
   * its refresh or its own instance, which its own visit steps; removing the parent's instance
   * touches none of them.
   */
  private void handOver(
      BuffData buff, int time, int packedLevel, SpawnHost source, int side, BattleEntity parent) {
    if (!(entity instanceof CharacterEntity carrier)
        || !carrier.getData().spawnAttach()
        || buff.cloneBuff()) {
      return;
    }
    BuffData handed =
        buff.attachedInheritAs() == null ? buff : world.buffData(buff.attachedInheritAs());
    for (CharacterEntity rider : List.copyOf(carrier.riders())) {
      // The riders are found in the battle's live list: a rider made this tick, as a parent that
      // waited its turn makes its riders as it starts deploying, waits for the next cleanup to be
      // listed and is passed over.
      if (world.liveObject(rider.getId()) != rider) {
        continue;
      }
      BuffComponent buffs = rider.getBuffs();
      Set<String> held = new HashSet<>();
      for (BuffInstance instance : buffs.items) {
        held.add(instance.getKey());
      }
      buffs.apply(handed, time, packedLevel, source, side, parent, true);
      List<BuffInstance> instances = new ArrayList<>();
      for (BuffInstance instance : buffs.items) {
        if (instance.getBuff().name().equals(handed.name())) {
          instances.add(instance);
        }
      }
      world
          .getEvents()
          .buffHandedOver(carrier, rider, handed, time, packedLevel, source, instances, held);
    }
  }

  /**
   * Lists a copy of each instance another entity's component lists, in its order, as a clone takes
   * its original's buffs: each with the time it has left. The copy is the original's list read back
   * into this one, so an instance this component already lists - a row's buff while not attacking
   * that its level setter put on, as a Ghost's clone carries - is written over by the copy at its
   * index or dropped past the copy's end: the component lists the copies alone.
   *
   * <p>The read-back lists the copies and nothing more: no copy schedules its row's start action,
   * nor its stacked action, and no copy resets the charge for a charge range, which only an apply
   * does as it lists or refreshes an instance. The actions of a copy run later as any instance's
   * do: its remove action as it runs out or is removed, its stacked action as it is refreshed.
   *
   * <p>A copy of an instance whose row spawns carries the spawner as the original left it: its
   * timer, the firings of its wave and the firings it has left. A copy that stays fires on the
   * clone as the original's would on the unit, and its child is a clone of 1 hit point, as every
   * spawn of a clone (the evolved Skeletons' duplication, when its row is cloned).
   *
   * <p>Then the copies of a row that is not cloned are taken off: walking the list from the first,
   * at each index whose row is not cloned, every instance of that row with the same parent is
   * removed, from the last to the first, as any removal is, its remove action scheduled on the
   * clone. The walk goes on at the next index, so an instance moved down onto the index just walked
   * is not asked.
   *
   * @param original the original's component
   */
  void copyFrom(BuffComponent original) {
    // A copy of a buff that switches teams, or of a carrier it moved, is not modelled.
    for (BuffInstance instance : original.items) {
      if (instance.getBuff().switchTeam()) {
        throw new UnsupportedOperationException(
            entity.name()
                + " takes a copy of "
                + instance.getBuff().name()
                + ", a buff that switches teams, which is not modelled");
      }
    }
    for (BuffInstance held : items) {
      // Written over or dropped with no remove action run: an instance whose removal would run
      // one, give a charge range or hold a spawner is not modelled.
      if (held.getBuff().onRemoveAction() != null
          || held.getBuff().overrideChargeRange() != 0
          || held.getBuff().spawnObject() != null
          || held.getBuff().switchTeam()) {
        throw new UnsupportedOperationException(
            entity.name()
                + " takes a copy of buffs while it carries "
                + held.getBuff().name()
                + ", whose removal is not modelled");
      }
    }
    for (BuffInstance held : List.copyOf(items)) {
      items.remove(held);
      onRemoved(held);
    }
    // Listed with the counters the original's component holds for them, a spawner's timer and
    // firings among them; no action is scheduled and no charge is reset.
    for (BuffInstance instance : original.items) {
      BuffInstance copy = instance.copy(world.nextBuffKey());
      items.add(copy);
      onListed(copy);
      world.getEvents().buffCopied(original.entity, entity, copy);
    }
    // The copies of a row that is not cloned come off as removals do, their remove actions run on
    // the clone; the index goes on after each removal.
    for (int i = 0; i < items.size(); i++) {
      BuffInstance instance = items.get(i);
      if (instance.getBuff().notCloned()) {
        removeParented(instance.getBuff().name(), instance.getParent());
      }
    }
  }

  /**
   * Removes every listed instance of a row without a parent, from the last to the first, as the
   * not-attacking section asks for its buff's instances.
   *
   * @param buff the buff row's name
   */
  void removeRow(String buff) {
    for (int i = items.size() - 1; i >= 0; i--) {
      BuffInstance instance = items.get(i);
      if (instance.getBuff().name().equals(buff) && instance.getParent() == null) {
        items.remove(i);
        onRemoved(instance);
        world.getEvents().buffRemoved(entity, instance);
      }
    }
  }

  /**
   * Removes every listed instance of a row whose parent is the given entity, from the last to the
   * first, as a dying unit's death slot asks for its starting buff's instances.
   *
   * @param buff the buff row's name
   * @param parent the dying entity
   */
  void removeParented(String buff, BattleEntity parent) {
    for (int i = items.size() - 1; i >= 0; i--) {
      BuffInstance instance = items.get(i);
      if (instance.getBuff().name().equals(buff) && instance.getParent() == parent) {
        items.remove(i);
        onRemoved(instance);
        world.getEvents().buffRemoved(entity, instance);
      }
    }
  }

  /**
   * Deletes every listed instance whose row has a death spawn (a DeathSpawnCount of at least one),
   * from the last to the first, as the end of a Kamikaze hit does before the unit kills itself: the
   * instance is taken out of the list and freed, and nothing else of a removal runs. So the kill
   * that follows makes none of its death spawns, and its remove action is not scheduled.
   *
   * <p>The delete does not give back an instance's share of the invisible count or of the locking
   * count, nor reset the charge for a charge range; a row with a death spawn that is invisible,
   * locks the target or gives a charge range is refused rather than guessed (no row is).
   */
  void deleteDeathSpawns() {
    for (int i = items.size() - 1; i >= 0; i--) {
      BuffInstance instance = items.get(i);
      BuffData buff = instance.getBuff();
      if (buff.deathSpawnCount() < 1) {
        continue;
      }
      if (buff.invisible() || buff.lockTarget() || buff.overrideChargeRange() != 0) {
        throw new UnsupportedOperationException(
            entity.name()
                + " deletes "
                + buff.name()
                + " at the end of a Kamikaze hit, a death spawn buff that is invisible, locks the"
                + " target or gives a charge range, which is not modelled");
      }
      items.remove(i);
      world.getEvents().buffRemoved(entity, instance);
    }
  }

  /**
   * RemoveOnAttack, as a hit the carrier dealt is counted: from the last listed instance to the
   * first, one whose row sets RemoveOnAttack removes every instance of its row without a parent,
   * from the last to the first, itself included when it has none. A walk whose next index lies past
   * the list the removals left, which would read a slot no longer listed, is refused.
   */
  void removeOnAttack() {
    for (int i = items.size() - 1; i >= 0; i--) {
      if (i >= items.size()) {
        throw new UnsupportedOperationException(
            entity.name()
                + " removes buffs on attack past the end of its shortened list, not modelled");
      }
      BuffData buff = items.get(i).getBuff();
      if (buff.removeOnAttack()) {
        removeRow(buff.name());
      }
    }
  }

  /** Whether a listed instance's row sets RemoveOnAttack. */
  boolean removesOnAttack() {
    for (BuffInstance instance : items) {
      if (instance.getBuff().removeOnAttack()) {
        return true;
      }
    }
    return false;
  }

  /**
   * The projectile the listed buffs put in place of every projectile of the carrier's hits: the
   * first listed instance's whose row names one, whatever comes after it; null for none.
   */
  public String overrideProjectile() {
    for (BuffInstance instance : items) {
      if (instance.getBuff().overrideProjectile() != null) {
        return instance.getBuff().overrideProjectile();
      }
    }
    return null;
  }

  /**
   * What listing an instance does at once: its share of the invisible count, and of the count of
   * instances that lock the carrier's reference, which its selector reads.
   */
  private void onListed(BuffInstance instance) {
    if (instance.getBuff().invisible()) {
      invisibleCount++;
    }
    if (instance.getBuff().lockTarget()) {
      TargetingState targeting = entity.getTargeting();
      targeting.setTargetLockingBuffs(targeting.getTargetLockingBuffs() + 1);
    }
  }

  /**
   * What the removal of an instance undoes at once: its share of the invisible count and of the
   * locking count, and its parent.
   */
  private void onRemoved(BuffInstance instance) {
    // The removal resets the charge again, with the instance taken out or not: no reference holds
    // which.
    if (instance.getBuff().overrideChargeRange() != 0) {
      throw new UnsupportedOperationException(
          entity.name()
              + " loses "
              + instance.getBuff().name()
              + ", which gives a charge range, not modelled");
    }
    hook(instance, instance.getBuff().onRemoveAction(), false);
    // An instance that moved the carrier moves it back, after the remove action is scheduled.
    switchBack(instance);
    if (instance.getBuff().invisible()) {
      invisibleCount--;
    }
    if (instance.getBuff().lockTarget()) {
      TargetingState targeting = entity.getTargeting();
      targeting.setTargetLockingBuffs(targeting.getTargetLockingBuffs() - 1);
    }
    instance.forgetParent();
  }

  /**
   * A buff's start action, as a new instance is listed, its remove action, as one is removed, or
   * its stacked action, as one is refreshed: scheduled on the carrier's own holder with the carrier
   * as its cause and the row's own delay, as any action with no request to start now is: at once
   * inside any pending pass of the battle, whichever entity's pass it is, and queued anywhere else.
   * The game asks the battle's one in-pass flag, set around each pending pass over every entity,
   * not the carrier's own pass: a rider listed before its parent and handed a buff in the parent's
   * pass runs the start action in that pass, on the parent's step. A refresh runs neither the start
   * nor the remove action, and a death removes nothing, so it runs none.
   *
   * @param instance the instance listed, removed or refreshed
   * @param action the row, or null for none
   * @param start true for the start action
   */
  private void hook(BuffInstance instance, String action, boolean start) {
    if (action == null) {
      return;
    }
    BattleAction row =
        hookRows.computeIfAbsent(
            action, name -> world.getActions().build(name, world.binding(entity)));
    world.getEvents().buffHookScheduled(entity, instance, action, start);
    entity.actionHolder().schedule(row, ActionHolder.OWN_DELAY, false, entity.actionHolder());
  }

  /**
   * The visit: each instance, from the last listed to the first, steps its time and deals its
   * damage over time when one is due, and is removed once its time runs out. The removals are
   * reported as the visit ends.
   */
  @Override
  public void visit() {
    // Nothing listed, nothing to step and nothing to report: most entities carry no buff, and the
    // two lists below were made for each of them on every step.
    if (items.isEmpty()) {
      return;
    }
    List<BuffInstance> snapshot = new ArrayList<>(items);
    // Made at the first removal only; null while nothing has been removed.
    List<BuffInstance> removed = null;
    for (int k = snapshot.size() - 1; k >= 0; k--) {
      BuffInstance instance = snapshot.get(k);
      instance.step(STEP_MS);
      if (instance.getSwitchedFrom() >= 0) {
        refuseHiddenSwitch(instance);
      }
      askLifeCondition(instance);
      followSource(instance);
      // The spawner comes after the source's clock and before the damage over time; its child is
      // made at once, inside the visit.
      if (instance.stepSpawner(spawnRate())) {
        world.getSpawns().buffSpawn(entity, instance);
        instance.spawnerFired();
      }
      // The hit due comes in the instance's own turn, before the instances listed ahead of it are
      // visited: an instance among them whose time this visit spends, its life condition failing,
      // still lowers the hit's damage here, though it is gone when the drain lowers it again (the
      // Valkyrie hero's whirlwind reduction on the visit its spin ends).
      int period = instance.countHit(STEP_MS);
      if (period != 0) {
        overTime(instance, period);
      }
      if (instance.finished() && items.remove(instance)) {
        onRemoved(instance);
        if (removed == null) {
          removed = new ArrayList<>();
        }
        removed.add(instance);
      }
    }
    if (removed != null) {
      for (BuffInstance instance : removed) {
        world.getEvents().buffRemoved(entity, instance);
      }
    }
  }

  /**
   * A buff's life condition, asked of the carrier as it stands after the step of an instance's
   * time, when the instance runs out and has time left: an answer of 0 spends its time, and the
   * visit removes it. Each condition is compiled once for the carrier.
   */
  private void askLifeCondition(BuffInstance instance) {
    String condition = instance.getBuff().aliveIfTrue();
    if (condition == null || !instance.asksLifeCondition()) {
      return;
    }
    BattleExpressionEnvironment environment = new BattleExpressionEnvironment(entity, world);
    Expression expression =
        lifeConditions.computeIfAbsent(
            condition, text -> ExpressionCompiler.compile(text, environment));
    int answer = ExpressionEvaluator.evaluate(expression, environment);
    world.getEvents().lifeConditionAsked(entity, instance, answer);
    if (answer == 0) {
      instance.expire();
    }
  }

  /**
   * For a buff whose hits follow their source, sets the instance's count toward its next hit from
   * the age of the area effect that applied it, after the step of its time; an instance that never
   * runs out, or whose source has left, counts on as a plain one.
   */
  private void followSource(BuffInstance instance) {
    if (!instance.getBuff().hitTickFromSource()
        || instance.getSource() == null
        || instance.getRemaining() == BuffInstance.FOREVER) {
      return;
    }
    // Only an area effect applies the one row that follows its source; the source is read as one.
    if (!(instance.getSource() instanceof AreaEffectEntity areaEffect)) {
      throw new UnsupportedOperationException(
          instance.getBuff().name()
              + " follows the clock of a source that is not an area effect, which is not modelled");
    }
    instance.followSource(areaEffect.age(), STEP_MS);
  }

  /**
   * One hit of an instance's damage and heal over time, for the period it covers: the damage first,
   * then the heal. The heal is dropped for a unit whose Kamikaze hit has ended: its kill of itself
   * is queued for the damage drain with the hit points it had as the hit ended, and its buffs are
   * visited after its hit, so a heal landing there would leave it standing on the heal's share
   * after the kill (a Battle Ram under a Heal Spirit's heal). A row with a Kamikaze time, whose
   * state visit drains it from then on, takes no heal either.
   */
  private void overTime(BuffInstance instance, int period) {
    BuffData buff = instance.getBuff();
    if (buff.damage() != null || buff.heal() != null) {
      typedOverTime(instance);
      return;
    }
    int level = instance.getPackedLevel();
    int damage;
    int heal;
    if (entity.getTargetView().crownTower()) {
      damage = crownTowerDamage(buff, level);
      heal = crownTowerHeal(buff, level);
    } else {
      damage = damagePerSecond(buff, level) * period / 1000;
      heal = atLevel(buff, buff.healPerSecond(), level) * period / 1000;
      if (entity.getTargetView().building() && buff.buildingDamagePercent() != 0) {
        damage = buff.buildingDamagePercent() * damage / PERCENT;
      }
    }
    // The damage goes through the carrier's own damage reduction first; the damage entry takes it
    // off once more.
    if (damage >= 1) {
      damage = damageReduction(damage);
      if (entity.getHitPoints() != null) {
        world.getHits().dealBuffDamage(entity, instance, damage);
      }
    }
    if (entity instanceof CharacterEntity character && character.isKamikazeHitEnded()) {
      heal = 0;
    }
    if (heal >= 1 && entity.getHitPoints() != null) {
      world.getHits().dealBuffHeal(entity, instance, heal);
    }
  }

  /** Client 17 uses per-hit amounts, independent of HitFrequency, and queues both kinds. */
  private void typedOverTime(BuffInstance instance) {
    BuffData buff = instance.getBuff();
    int level = instance.getPackedLevel();
    boolean tower = entity.getTargetView().crownTower();
    BuffDamage type = buff.damage();
    if (type != null && entity.acceptsTypedDamage(type.damagesHidden())) {
      int damage = type.amount(tower, entity.getTargetView().building());
      damage = atLevel(buff, damage, level);
      if (instance.getSource() instanceof WorldEntity source) {
        damage = Math.max(damage * source.getBuffs().damagePercent() / PERCENT, 0);
        if (tower) {
          damage = Math.max(damage * source.getBuffs().crownTowerDamagePercent() / PERCENT, 0);
        }
      }
      damage = Math.max(damageReduction(damage), 0);
      if (damage >= 1) {
        world.getHits().dealBuffDamage(entity, instance, damage);
      }
    }
    HealType heal = buff.heal();
    if (heal != null
        && entity.getHitPoints() != null
        && !(entity instanceof CharacterEntity character && character.isKamikazeHitEnded())) {
      int amount = heal.amount(tower);
      if (heal.levelScaling()) {
        amount = atLevel(buff, amount, level);
      }
      world.getHits().queueBuffHeal(entity, instance, amount);
    }
  }

  /** A crown tower's heal per hit: the heal per second at the level raised by the percent. */
  static int crownTowerHeal(BuffData buff, int packedLevel) {
    int value = atLevel(buff, buff.healPerSecond(), packedLevel);
    int percent = Math.max(buff.crownTowerDamagePercent(), -100) + 100;
    return (percent * value + 99) / 100;
  }

  /**
   * The damage per second at a level, rounded down to a multiple of what one hit deals when the hit
   * frequency is up to a second.
   */
  static int damagePerSecond(BuffData buff, int packedLevel) {
    int value = atLevel(buff, buff.damagePerSecond(), packedLevel);
    int frequency = buff.hitFrequency();
    if (frequency >= 1 && frequency <= 1000) {
      int step = 1000 / (frequency & 0xffff);
      value = value / step * step;
    }
    return value;
  }

  /**
   * A crown tower's damage per hit: the per-hit column at the level, or the rounded damage per
   * second raised by the crown-tower percent to a whole percent, for one hit frequency.
   */
  static int crownTowerDamage(BuffData buff, int packedLevel) {
    if (buff.crownTowerDamagePerHit() >= 1) {
      return atLevel(buff, buff.crownTowerDamagePerHit(), packedLevel);
    }
    int value = damagePerSecond(buff, packedLevel);
    int percent = Math.max(buff.crownTowerDamagePercent(), -100) + 100;
    value = (percent * value + 99) / 100;
    return value * Math.max(buff.hitFrequency(), 0) / 1000;
  }

  private static int atLevel(BuffData buff, int value, int packedLevel) {
    return LevelScaling.scale(
        ScalingGlobals.standard(), value, packedLevel, ScalingMode.CARD_DAMAGE, buff.rarity());
  }

  /**
   * An entity that left the battle: from the last instance to the first, one it is the parent of is
   * removed, and one it applied otherwise forgets it.
   */
  void entityRemoved(BattleEntity removed) {
    for (int i = items.size() - 1; i >= 0; i--) {
      BuffInstance instance = items.get(i);
      if (instance.getParent() == removed) {
        items.remove(i);
        onRemoved(instance);
        world.getEvents().buffRemoved(entity, instance);
      } else if (instance.getSource() == removed) {
        instance.forgetSource();
      }
    }
  }

  /**
   * The damage reduction: an amount that reaches the carrier, less the percent its listed buffs
   * take off - the largest DamageReduction at or above 0 plus the smallest at or below 0, held
   * within the protection cap either way - truncated. A negative percent raises the amount. Asked
   * at the hit-points entry, by the pending damage's lethal test, by a typed hit that the target's
   * protection lowers and by a buff's damage over time; a row that exempts a buff's own damage is
   * refused with its row. The entry asks it of every hit it deals, an amount of at least 1 floored
   * at 1 after it, the typed hit's and the damage over time's included, so those two lose the
   * reduction twice: once in their own stage, floored at 0, and once at the entry.
   *
   * @param amount the amount that reaches the carrier
   * @return the amount after the reduction
   */
  public int damageReduction(int amount) {
    int high = 0;
    int low = 0;
    for (BuffInstance instance : items) {
      int value = instance.getBuff().damageReduction();
      high = Math.max(high, value);
      low = Math.min(low, value);
    }
    int total = high + low;
    if (total == 0) {
      return amount;
    }
    int cap = world.protectionCapPercent();
    int percent = Math.max(Math.min(total, cap), -cap);
    return (PERCENT - percent) * amount / PERCENT;
  }

  /**
   * The percent the hits the carrier deals are scaled by, as the damage entry reads it: the listed
   * rows' DamageMultiplier folded as each listing and each removal folds it - the largest value
   * above 100, from 100, times the smallest value from 1 to 99, from 100, over 100, truncated. A
   * value below 1 counts for nothing, so a multiplier of -100 leaves the hits as they are.
   */
  public int damagePercent() {
    return foldPercents(BuffData::damageMultiplier);
  }

  /**
   * The percent the hits the carrier deals on a crown tower are scaled by after {@link
   * #damagePercent()}: the listed rows' CharacterCrownTowerDamagePercent folded the same way.
   */
  public int crownTowerDamagePercent() {
    return foldPercents(BuffData::characterCrownTowerDamagePercent);
  }

  /** The fold of one of the two attacker's percents over the listed rows. */
  private int foldPercents(ToIntFunction<BuffData> column) {
    int up = PERCENT;
    int down = PERCENT;
    for (BuffInstance instance : items) {
      int value = column.applyAsInt(instance.getBuff());
      if (value < 1) {
        continue;
      }
      if (value > PERCENT) {
        up = Math.max(up, value);
      } else if (value < PERCENT) {
        down = Math.min(down, value);
      }
    }
    return FixedMath.divOrZero(down * up, PERCENT);
  }

  /**
   * Whether a listed buff pulls its carrier: a row with an attraction or a lateral push, as a
   * Tornado's. A dashing unit is never in its dash range while one is listed.
   */
  public boolean pulls() {
    for (BuffInstance instance : items) {
      if (instance.getBuff().attracts()) {
        return true;
      }
    }
    return false;
  }

  /** Whether a listed buff keeps its carrier from being pushed back. */
  public boolean ignoresPushBack() {
    for (BuffInstance instance : items) {
      if (instance.getBuff().ignorePushBack()) {
        return true;
      }
    }
    return false;
  }

  /** The movement speed a base speed scales to. */
  public int speed(int base) {
    return scale(BuffData::speedMultiplier, base);
  }

  /** The attack time step a base step scales to; 0 under a stun. */
  public int hitSpeed(int base) {
    return scale(BuffData::hitSpeedMultiplier, base);
  }

  /** A spawn time step a base step scales to, as a Goblin Hut's life state advances its timer. */
  public int spawnSpeed(int base) {
    return scale(BuffData::spawnSpeedMultiplier, base);
  }

  /**
   * The charge range the listed buffs give their carrier: the first listed instance's whose row
   * sets one, whatever comes after it; 0 for none.
   */
  public int overrideChargeRange() {
    // By index: every movement visit asks this, and the loop only reads the list.
    for (int i = 0, n = items.size(); i < n; i++) {
      BuffInstance instance = items.get(i);
      if (instance.getBuff().overrideChargeRange() != 0) {
        return instance.getBuff().overrideChargeRange();
      }
    }
    return 0;
  }

  /**
   * The speed percents of the listed rows, which the speed budget scales by, one per instance in
   * listing order. A plain loop rather than a stream: the movement and state passes ask this for
   * every character on every step, and the stream's pipeline objects were a large share of what a
   * step allocates. With nothing listed the shared empty array is returned; its length of 0 leaves
   * nothing a caller could change.
   */
  public int[] speedPercents() {
    int count = items.size();
    if (count == 0) {
      return NO_PERCENTS;
    }
    int[] percents = new int[count];
    for (int k = 0; k < count; k++) {
      percents[k] = items.get(k).getBuff().speedMultiplier();
    }
    return percents;
  }

  /**
   * The spawn time percent: 100 without a buff, 0 under the tag that holds a spawner's time,
   * otherwise what the largest slow leaves of the largest boost.
   */
  public int spawnRate() {
    if ((entity.getView().getFlags() & entity.getView().getFlagBits().noSpawnTimer()) != 0) {
      return 0;
    }
    int[] extremes = extremes(BuffData::spawnSpeedMultiplier);
    return FixedMath.divOrZero(keep(extremes[1]) * extremes[0], PERCENT);
  }

  /** The largest boost times what the largest slow leaves, each division truncating. */
  private int scale(ToIntFunction<BuffData> column, int base) {
    int[] extremes = extremes(column);
    return FixedMath.divOrZero(
        FixedMath.divOrZero(extremes[0] * base, PERCENT) * keep(extremes[1]), PERCENT);
  }

  /** The largest value of at least 1, from 100, and the largest magnitude of a negative one. */
  private int[] extremes(ToIntFunction<BuffData> column) {
    int boost = PERCENT;
    int slow = 0;
    // By index: the speed and hit speed scales ask this several times a step for every unit, and
    // the loop only reads the list (the column is one of the row's own values).
    for (int i = 0, n = items.size(); i < n; i++) {
      int value = column.applyAsInt(items.get(i).getBuff());
      if (value >= 1) {
        boost = Math.max(boost, value);
      } else if (value < 0) {
        slow = Math.max(slow, -value);
      }
    }
    return new int[] {boost, slow};
  }

  private static int keep(int slow) {
    return Math.max(Math.min(PERCENT - slow, PERCENT), 0);
  }
}
