/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.presentation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.core.pathfinding.target.TargetView;
import org.crforge.presentation.AreaHitPassFrame;
import org.crforge.presentation.DashFrame;
import org.crforge.presentation.DashMoment;
import org.crforge.presentation.DeathCause;
import org.crforge.presentation.DeathFrame;
import org.crforge.presentation.ForcedAnimationFrame;
import org.crforge.presentation.MakerFrame;
import org.crforge.presentation.MakerKind;
import org.crforge.presentation.StrikeFrame;

/**
 * Collects a tick's deaths, strikes, dash moments and area hit passes for a plugin, and the forced
 * animation each entity was last told to show and the animation parameters it was last told to
 * hold, as values copied while the battle tells them. It only reads what it is handed and only
 * listens; the host drains it after each step. An entity is reported dead once, under the first
 * cause told. A morph, a plain removal and a spawner leaving at its limit tell none of the hooks
 * here, so they are no deaths. A forced animation run or an animation parameter set before the log
 * was attached was not heard, so it is not known. It also holds what made each character the battle
 * made outside a card play, for the character's life; one made before the log was attached is not
 * known.
 */
final class TickEventLog implements WorldObserver {

  private final List<DeathFrame> deaths = new ArrayList<>();

  private final List<StrikeFrame> strikes = new ArrayList<>();

  private final List<DashFrame> dashes = new ArrayList<>();

  private final List<AreaHitPassFrame> areaHitPasses = new ArrayList<>();

  /**
   * The forced animation each entity was last told to run, by id, in the order first told; one not
   * yet drained holds a start tick of -1.
   */
  private final Map<Integer, ForcedAnimationFrame> forced = new LinkedHashMap<>();

  /**
   * The animation parameters each entity was last told to hold, by id: each parameter's name and
   * value, in the order first set.
   */
  private final Map<Integer, Map<String, Integer>> parameters = new HashMap<>();

  /** What made each character the battle made outside a card play, by id. */
  private final Map<Integer, Made> makers = new HashMap<>();

  /** The ids of {@link #makers} that have stood in a frame. */
  private final Set<Integer> makersShown = new HashSet<>();

  /** Who has been reported dead. */
  private final Set<Integer> dead = new HashSet<>();

  private boolean stopped;

  /** Stops collecting: an observer cannot be detached from a battle. */
  void stop() {
    stopped = true;
    deaths.clear();
    strikes.clear();
    dashes.clear();
    areaHitPasses.clear();
    forced.clear();
    parameters.clear();
    makers.clear();
    makersShown.clear();
  }

  /** The dash moments told since the last drain. */
  List<DashFrame> drainDashes() {
    List<DashFrame> drained = List.copyOf(dashes);
    dashes.clear();
    return drained;
  }

  /** The area hit passes told since the last drain. */
  List<AreaHitPassFrame> drainAreaHitPasses() {
    List<AreaHitPassFrame> drained = List.copyOf(areaHitPasses);
    areaHitPasses.clear();
    return drained;
  }

  /**
   * The forced animation each entity of the frame shows, by id: a run told since the last drain
   * takes the frame's tick as its start, and an entity no longer in the frame is let go.
   *
   * @param tick the tick of the frame they are told in
   * @param present the ids of the entities in that frame
   */
  Map<Integer, ForcedAnimationFrame> forcedAnimations(int tick, Set<Integer> present) {
    forced.keySet().retainAll(present);
    forced.replaceAll(
        (id, run) ->
            run.startTick() >= 0
                ? run
                : new ForcedAnimationFrame(
                    run.action(),
                    run.customState(),
                    tick,
                    run.playbackDurationMs(),
                    run.forcedDurationMs()));
    return Map.copyOf(forced);
  }

  /**
   * The animation parameters each entity of the frame holds, by id: the last value set for each
   * parameter, held until the entity leaves the frame, which lets them go. An entity with none set
   * is absent.
   *
   * @param present the ids of the entities in the frame they are told in
   */
  Map<Integer, Map<String, Integer>> animationParameters(Set<Integer> present) {
    parameters.keySet().retainAll(present);
    Map<Integer, Map<String, Integer>> held = new HashMap<>();
    parameters.forEach(
        (id, values) -> held.put(id, Collections.unmodifiableMap(new LinkedHashMap<>(values))));
    return Collections.unmodifiableMap(held);
  }

  /**
   * What made each character of the frame, by id, held for its life: a character that stood in an
   * earlier frame and is absent from this one has left, and is let go. One not yet shown is kept
   * for the frame that first shows it, as a child the holder admits at a later cleanup is; one
   * still unshown a few ticks after its making never joined the battle, and is let go.
   *
   * @param tick the tick of the frame they are told in
   * @param present the ids of the entities in the frame they are told in
   */
  Map<Integer, MakerFrame> makers(int tick, Set<Integer> present) {
    makers
        .entrySet()
        .removeIf(e -> !makersShown.contains(e.getKey()) && tick > e.getValue().tick() + 3);
    makersShown.removeIf(
        id -> {
          if (present.contains(id)) {
            return false;
          }
          makers.remove(id);
          return true;
        });
    Map<Integer, MakerFrame> told = new HashMap<>();
    makers.forEach(
        (id, made) -> {
          if (present.contains(id)) {
            makersShown.add(id);
          }
          told.put(id, made.frame());
        });
    return Collections.unmodifiableMap(told);
  }

  /**
   * A making as the battle told it. The maker's id is read as the frame is built: a carrier makes
   * its riders in a card play before the holder gives the carrier its id.
   */
  private record Made(
      int tick, BattleEntity maker, String name, MakerKind kind, int index, int count, String row) {

    MakerFrame frame() {
      return new MakerFrame(maker.getId(), name, kind, index, count, row);
    }
  }

  /** The deaths told since the last drain. */
  List<DeathFrame> drainDeaths() {
    List<DeathFrame> drained = List.copyOf(deaths);
    deaths.clear();
    return drained;
  }

  /** The strikes told since the last drain. */
  List<StrikeFrame> drainStrikes() {
    List<StrikeFrame> drained = List.copyOf(strikes);
    strikes.clear();
    return drained;
  }

  @Override
  public void entityDied(int tick, WorldEntity dying, BattleEntity attacker) {
    died(dying, attacker == dying ? DeathCause.KAMIKAZE : DeathCause.KILLED);
  }

  @Override
  public void decayDied(int tick, WorldEntity entity, int hitPointsBefore) {
    died(entity, DeathCause.DECAY);
  }

  @Override
  public void diedAtRemoval(int tick, WorldEntity entity) {
    died(entity, DeathCause.EXPIRED);
  }

  @Override
  public void parentLeft(int tick, CharacterEntity rider, CharacterEntity parent) {
    died(rider, DeathCause.PARENT_LEFT);
  }

  @Override
  public void attackHitLanded(int tick, WorldEntity attacker, WorldEntity victim, boolean special) {
    if (!stopped) {
      strikes.add(new StrikeFrame(attacker.getId(), victim.getId(), special));
    }
  }

  @Override
  public void dashWindupStarted(int tick, CharacterEntity unit, int windupMs) {
    dash(unit, DashMoment.WINDUP_STARTED);
  }

  @Override
  public void dashStarted(
      int tick,
      CharacterEntity unit,
      TargetView reference,
      int fromX,
      int fromY,
      int aimX,
      int aimY) {
    dash(unit, DashMoment.STARTED);
  }

  @Override
  public void dashLanded(
      int tick, CharacterEntity unit, WorldEntity hit, int damage, boolean area) {
    dash(unit, DashMoment.LANDED);
  }

  /**
   * An area effect's update: one on which a hit fell is a hit pass. The filter form's update counts
   * one hit on the update a pass is due, whether or not anything was in reach; the other form
   * counts the hits that fell in the step.
   */
  @Override
  public void areaEffectUpdated(
      int tick,
      AreaEffectEntity areaEffect,
      int before,
      int after,
      int hits,
      int radius,
      List<Integer> damages) {
    if (!stopped && hits >= 1) {
      areaHitPasses.add(
          new AreaHitPassFrame(
              areaEffect.getId(),
              areaEffect.getData().name(),
              areaEffect.getX(),
              areaEffect.getY()));
    }
  }

  /** A making told without its row: held with none. */
  @Override
  public void characterMade(
      int tick,
      BattleEntity maker,
      CharacterEntity child,
      org.crforge.core.battle.unit.MakerKind kind,
      int index,
      int count) {
    characterMade(tick, maker, child, kind, "", index, count);
  }

  @Override
  public void characterMade(
      int tick,
      BattleEntity maker,
      CharacterEntity child,
      org.crforge.core.battle.unit.MakerKind kind,
      String row,
      int index,
      int count) {
    if (!stopped) {
      makers.put(
          child.getId(), new Made(tick, maker, rowName(maker), makerKind(kind), index, count, row));
    }
  }

  /** A maker's row name, as its frame's name; for an object no frame shows, the battle's name. */
  private static String rowName(BattleEntity maker) {
    if (maker instanceof WorldEntity entity) {
      return entity.getData().name();
    }
    if (maker instanceof AreaEffectEntity area) {
      return area.getData().name();
    }
    if (maker instanceof ProjectileEntity projectile) {
      return projectile.getData().name();
    }
    return maker instanceof SpawnHost host ? host.name() : "";
  }

  /** The API's name of how the battle made a character. */
  static MakerKind makerKind(org.crforge.core.battle.unit.MakerKind kind) {
    return switch (kind) {
      case SPAWN -> MakerKind.SPAWN;
      case BUFF_SPAWN -> MakerKind.BUFF_SPAWN;
      case RIDER -> MakerKind.RIDER;
      case DEATH_SPAWN -> MakerKind.DEATH_SPAWN;
      case BUFF_DEATH_SPAWN -> MakerKind.BUFF_DEATH_SPAWN;
      case ACTION -> MakerKind.ACTION;
      case ABILITY -> MakerKind.ABILITY;
      case IMPACT -> MakerKind.IMPACT;
      case CLONE -> MakerKind.CLONE;
      case MORPH -> MakerKind.MORPH;
    };
  }

  @Override
  public void forcedAnimationRun(
      int tick,
      BattleEntity entity,
      String action,
      int customState,
      int playbackDurationMs,
      int forcedDurationMs) {
    if (!stopped) {
      // Removed first, so a later run is listed in the order it was told.
      forced.remove(entity.getId());
      forced.put(
          entity.getId(),
          new ForcedAnimationFrame(action, customState, -1, playbackDurationMs, forcedDurationMs));
    }
  }

  @Override
  public void forcedAnimationStopped(int tick, BattleEntity entity, String action) {
    if (!stopped) {
      forced.remove(entity.getId());
    }
  }

  @Override
  public void animationModifierSet(
      int tick, BattleEntity entity, String action, String parameter, int value) {
    if (!stopped) {
      parameters.computeIfAbsent(entity.getId(), id -> new LinkedHashMap<>()).put(parameter, value);
    }
  }

  private void dash(CharacterEntity unit, DashMoment moment) {
    if (!stopped) {
      dashes.add(new DashFrame(unit.getId(), moment));
    }
  }

  private void died(WorldEntity entity, DeathCause cause) {
    if (stopped || !dead.add(entity.getId())) {
      return;
    }
    deaths.add(
        new DeathFrame(
            entity.getId(),
            entity.getData().name(),
            entity.side(),
            entity.getView().getX(),
            entity.getView().getY(),
            cause));
  }
}
