/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.battle;

import java.util.HashMap;
import java.util.Map;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.deploy.CardPlacement;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.CombatObserver;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.crforge.core.pathfinding.combat.DamageResult;
import org.crforge.core.pathfinding.math.FixedMath;

/**
 * Keeps what has happened to each character of a battle, the last of each kind of event with its
 * step, for the frames to carry as {@link EntityView.Events}, where each kind is described. It only
 * listens to the battle's observer calls and takes no part in it. Besides them it reads two columns
 * of a projectile's row that no rule of the battle reads, ShakesShooter and ShakesTargets.
 *
 * <p>Events are kept by the entity itself and not by its id, as a best-of Duel gives the ids of one
 * round out again in the next. They are dated by the battle's own step count: a command runs before
 * the entities are visited, while the tick the observers are handed is still the last step's.
 */
public final class ViewEventLog implements WorldObserver, CombatObserver {

  /** The table of the projectile rows. */
  private static final String PROJECTILES = "projectiles";

  private final Battle battle;
  private final GameTables tables;
  private final Map<WorldEntity, Entry> entries = new HashMap<>();

  private ViewEventLog(Battle battle, GameTables tables) {
    this.battle = battle;
    this.tables = tables;
  }

  /** One character's events: how many, and the step of the last of each kind, -1 for none yet. */
  private static final class Entry {
    private int collects;
    private int collectTick = -1;
    private int spawns;
    private int spawnTick = -1;
    private int launchTick = -1;
    private int targetShakeTick = -1;
    private int kickTick = -1;
    private int shakeDirX;
    private int shakeDirY;
    private int damageTick = -1;
    private int hitTick = -1;
    private int hitDirX;
    private int hitDirY;
    private EntityView.Origin origin = EntityView.Origin.NONE;
    private String originRow;
    private int originTick = -1;
    private boolean originDeploying;
    private EntityView.Play play;
  }

  /**
   * Attaches a new log to a battle and returns it. Attach it before the battle's first step, or the
   * events before it are missing.
   *
   * @param battle the battle
   */
  public static ViewEventLog attach(Standard1v1Battle battle) {
    ViewEventLog log =
        new ViewEventLog(battle.getBattle(), battle.getWorld().getRecords().tables());
    battle.getWorld().addObserver(log);
    battle.getWorld().addCombatObserver(log);
    return log;
  }

  /** A character's events, their ages counted from the last step the battle has run. */
  EntityView.Events events(WorldEntity entity) {
    Entry entry = entries.get(entity);
    if (entry == null) {
      return EntityView.Events.NONE;
    }
    return new EntityView.Events(
        entry.collects,
        ageMs(entry.collectTick),
        entry.spawns,
        ageMs(entry.spawnTick),
        ageMs(entry.launchTick),
        ageMs(entry.targetShakeTick),
        ageMs(entry.kickTick),
        entry.shakeDirX,
        entry.shakeDirY,
        ageMs(entry.damageTick),
        ageMs(entry.hitTick),
        entry.hitDirX,
        entry.hitDirY,
        entry.origin == EntityView.Origin.NONE
            ? EntityView.Arrival.NONE
            : new EntityView.Arrival(
                entry.origin,
                entry.originRow,
                ageMs(entry.originTick),
                entry.originDeploying,
                entry.play));
  }

  /**
   * The battle time from the step of an event to the last step run, or -1 for no event. A step the
   * battle stopped part way through is not counted as run, so its events would be one step ahead of
   * the last step run: they are of age 0, as the events of the last whole step are.
   */
  private int ageMs(int eventTick) {
    return eventTick < 0 ? -1 : Math.max(battle.getTick() - 1 - eventTick, 0) * Battle.STEP_MS;
  }

  private Entry entry(WorldEntity entity) {
    return entries.computeIfAbsent(entity, e -> new Entry());
  }

  @Override
  public void elixirCollected(int tick, WorldEntity collector, int side, int amount) {
    Entry entry = entry(collector);
    entry.collects++;
    entry.collectTick = battle.getTick();
  }

  @Override
  public void spawnerFired(
      int tick,
      CharacterEntity spawner,
      String row,
      int count,
      int radius,
      int timerAfter,
      int waveMade) {
    Entry entry = entry(spawner);
    entry.spawns++;
    entry.spawnTick = battle.getTick();
  }

  @Override
  public void projectileLaunched(int tick, ProjectileEntity projectile) {
    WorldEntity owner = projectile.getOwner();
    if (owner == null) {
      return;
    }
    Entry entry = entry(owner);
    entry.launchTick = battle.getTick();
    GameRow row = row(projectile);
    int length = row == null ? 0 : row.intValue("ShakesShooter");
    if (length < 1 || owner.getData().building()) {
      return;
    }
    GridEntity view = owner.getView();
    int[] direction = {view.getX() - projectile.getAimX(), view.getY() - projectile.getAimY()};
    FixedMath.normalize(direction, length);
    entry.kickTick = battle.getTick();
    entry.shakeDirX = direction[0];
    entry.shakeDirY = direction[1];
  }

  @Override
  public void projectileImpacted(
      int tick, ProjectileEntity projectile, WorldEntity target, int damage, DamageResult result) {
    GameRow row = row(projectile);
    if (row == null || !row.bool("ShakesTargets") || target.getData().building()) {
      return;
    }
    Entry entry = entry(target);
    entry.targetShakeTick = battle.getTick();
    entry.shakeDirX = target.getView().getX() - projectile.getX();
    entry.shakeDirY = target.getView().getY() - projectile.getY();
  }

  /** A projectile's row, or null for one whose name is no row of the table. */
  private GameRow row(ProjectileEntity projectile) {
    GameTable projectiles = tables.table(PROJECTILES);
    String name = projectile.getData().name();
    return projectiles.has(name) ? projectiles.row(name) : null;
  }

  /** A hit that landed is a damage while it leaves its target hit points. */
  @Override
  public void hit(CombatObserver.Hit hit) {
    if (hit.target().getHitPoints().getHitPoints() >= 1) {
      entry(hit.target()).damageTick = battle.getTick();
    }
  }

  @Override
  public void projectileHitAimed(
      int tick, ProjectileEntity projectile, WorldEntity target, int directionX, int directionY) {
    directedHit(target, directionX, directionY);
  }

  @Override
  public void travellingHitQueued(
      int tick, ProjectileEntity projectile, WorldEntity target, int directionX, int directionY) {
    directedHit(target, directionX, directionY);
  }

  @Override
  public void directHitQueued(
      int tick, WorldEntity attacker, WorldEntity target, int directionX, int directionY) {
    if (target != null) {
      directedHit(target, directionX, directionY);
    }
  }

  @Override
  public void carriedPushHitQueued(
      int tick, CharacterEntity unit, WorldEntity target, int directionX, int directionY) {
    directedHit(target, directionX, directionY);
  }

  @Override
  public void tetherHit(
      int tick,
      AreaEffectEntity owner,
      WorldEntity target,
      int damage,
      int directionX,
      int directionY,
      DamageResult result) {
    directedHit(target, directionX, directionY);
  }

  @Override
  public void pushbackStarted(int tick, WorldEntity unit, int directionX, int directionY) {
    directedHit(unit, directionX, directionY);
  }

  /** A hit or push with a direction; a later one, of the same step too, takes its place. */
  private void directedHit(WorldEntity target, int directionX, int directionY) {
    Entry entry = entry(target);
    entry.hitTick = battle.getTick();
    entry.hitDirX = directionX;
    entry.hitDirY = directionY;
  }

  /** Every unit of a play is told here; only for one that tunnels is it all that is told. */
  @Override
  public void characterPlayed(int tick, CharacterEntity unit) {
    if (unit.getView().getState() == GridEntityState.SPAWN_PATHFIND) {
      arrived(unit, EntityView.Origin.PLAYED, null, new EntityView.Play(-1, false, true, 0, 0));
    }
  }

  @Override
  public void characterPlacedInFormation(
      int tick, CharacterEntity unit, CardPlacement.Unit placed) {
    boolean waited = unit.getView().getState() == GridEntityState.WAITING_TO_DEPLOY;
    arrived(
        unit,
        EntityView.Origin.PLAYED,
        null,
        new EntityView.Play(placed.index(), waited, false, placed.dx(), placed.dy()));
  }

  @Override
  public void characterDeathSpawned(int tick, WorldEntity dying, CharacterEntity child) {
    arrived(child, EntityView.Origin.DEATH_SPAWN, dying.getData().name(), null);
  }

  @Override
  public void characterSpawned(
      int tick, SpawnHost source, CharacterEntity child, int createdX, int createdY) {
    if (source instanceof ProjectileEntity projectile) {
      arrived(child, EntityView.Origin.PROJECTILE_SPAWN, projectile.getData().name(), null);
    }
  }

  private void arrived(
      CharacterEntity unit, EntityView.Origin origin, String row, EntityView.Play play) {
    Entry entry = entry(unit);
    entry.origin = origin;
    entry.originRow = row;
    entry.originTick = battle.getTick();
    int state = unit.getView().getState();
    entry.originDeploying =
        state == GridEntityState.DEPLOYING || state == GridEntityState.CLONE_SETUP;
    entry.play = play;
  }
}
