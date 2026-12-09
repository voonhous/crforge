/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.TargetLocks;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.pathfinding.EntityFlags;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.crforge.core.pathfinding.grid.CellGrid;
import org.crforge.core.pathfinding.grid.CellTests;
import org.crforge.core.pathfinding.move.MovementState;
import org.crforge.core.util.GameUnits;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Fisherman's special attack where the reference runs leave it: the ring it loads in, both
 * bounds counted from its reference's radius; the load slowed by a buff; the hook on a building,
 * which drags him at the self-drag speed; the pull of a slow troop at no less than 60 of its speed;
 * a hook whose owner leaves, or is stunned, or whose target leaves or dies, before or during the
 * pull; a troop let go mid-attack, which attacks on; a troop let go on the river, and the Fisherman
 * dragged onto it; a hook at a dashing troop, which the untouchable test may keep out of it, and at
 * one in a jump, which is put down; and the hooks and specials the battle refuses.
 */
class BattleFishermanTest {

  /** Which bit of a tag word each flag is, as the configured tables number the game tags. */
  private static final EntityFlags BITS = EntityFlags.of(GameData.tables());

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The Fisherman's point, on the bottom side's left, away from every tower. */
  private static final int X = 3500;

  private static final int Y = 11000;

  /** The Fisherman's row, whose special columns the expected values read. */
  private static final GameRow FISHERMAN = Shipped.unitRow("Fisherman");

  /** The hook's row: its drag speeds. */
  private static final GameRow HOOK =
      Shipped.row("projectiles", Shipped.text(FISHERMAN, "ProjectileSpecial"));

  /** A Knight's radius, from which both bounds of its ring are counted. */
  private static final int KNIGHT_RADIUS =
      Shipped.number(Shipped.unitRow("Knight"), "CollisionRadius");

  /** The near bound of a Knight's ring: its radius plus the special's minimum range. */
  private static final int RING_MIN = KNIGHT_RADIUS + Shipped.number(FISHERMAN, "SpecialMinRange");

  /** The far bound of a Knight's ring: its radius plus the special's range. */
  private static final int RING_MAX = KNIGHT_RADIUS + Shipped.number(FISHERMAN, "SpecialRange");

  /** The special's load, in milliseconds: the row's SpecialLoadTime. */
  private static final int LOAD = Shipped.number(FISHERMAN, "SpecialLoadTime");

  /** The floor of a pulled troop's speed, in percent of the drag-back speed. */
  private static final int PULL_FLOOR = 60;

  /** A distance from the Fisherman inside a Knight's ring, 1500 past its near bound. */
  private static final int IN_RING = RING_MIN + 1500;

  /** A battle with the towers passive, one Fisherman that never walks, and what his hooks do. */
  private static final class Scene {
    final Standard1v1Battle match;
    final List<String> armed = new ArrayList<>();
    final List<String> states = new ArrayList<>();
    final List<String> left = new ArrayList<>();
    final List<ProjectileEntity> hooks = new ArrayList<>();
    final List<Integer> launchTicks = new ArrayList<>();
    final List<String> buffs = new ArrayList<>();
    final List<String> relocations = new ArrayList<>();
    CharacterEntity fisherman;
    int tick;

    Scene() {
      this(GameData.tables());
    }

    Scene(GameTables tables) {
      this(tables, X, Y);
    }

    Scene(GameTables tables, int x, int y) {
      match = new Standard1v1Battle(tables, LEVEL, false);
      match
          .getWorld()
          .addObserver(
              new WorldObserver() {
                @Override
                public void specialArmed(
                    int t,
                    CharacterEntity unit,
                    WorldEntity reference,
                    long distanceSquared,
                    int ringMin,
                    int ringMax,
                    int loadMs,
                    int afterMs) {
                  armed.add(
                      t + " " + reference.name() + " " + ringMin + " " + ringMax + " " + afterMs);
                }

                @Override
                public void dragStateSet(
                    int t, ProjectileEntity projectile, WorldEntity unit, int oldState, int now) {
                  states.add(t + " " + unit.name() + " " + oldState + " " + now);
                }

                @Override
                public void holdLeft(int t, WorldEntity unit, ProjectileEntity projectile) {
                  left.add(t + " held " + unit.name());
                }

                @Override
                public void followLeft(int t, WorldEntity unit, ProjectileEntity projectile) {
                  left.add(t + " followed " + unit.name());
                }

                @Override
                public void projectileLaunched(int t, ProjectileEntity projectile) {
                  if (projectile.getData().dragBackSpeed() >= 1) {
                    hooks.add(projectile);
                    launchTicks.add(t);
                  }
                }

                @Override
                public void buffApplied(int t, WorldEntity target, BuffInstance buff) {
                  buffs.add(t + " applied " + target.name());
                }

                @Override
                public void buffRefreshed(
                    int t, WorldEntity target, BuffInstance buff, int before, SpawnHost source) {
                  buffs.add(t + " refreshed " + target.name());
                }

                @Override
                public void relocated(
                    int t, WorldEntity unit, int fromX, int fromY, int toX, int toY) {
                  relocations.add(unit.name() + " " + toX + " " + toY);
                }
              });
      fisherman = still(0, 0, "Fisherman", x, y, "F");
    }

    /** A unit placed at a tick that never walks, under a name of its own. */
    CharacterEntity still(int at, int side, String row, int x, int y, String name) {
      CharacterEntity unit =
          match.deploy(at, match.getWorld().getRecords().unit(row), LEVEL, side, x, y, name);
      unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      return unit;
    }

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        match.getBattle().step();
        tick++;
      }
    }

    /** Steps until the first hook has hooked its target, and through that tick. */
    ProjectileEntity stepToTheHook() {
      while ((hooks.isEmpty() || !hooks.get(0).isHooked()) && tick < 200) {
        step(1);
      }
      assertThat(hooks).isNotEmpty();
      return hooks.get(0);
    }
  }

  @Test
  @DisplayName(
      "the load arms on a reference from its radius plus the minimum range out to its radius plus"
          + " the special range, both bounds inclusive")
  void theRing() {
    for (int distance : new int[] {RING_MIN - 1, RING_MIN, RING_MAX, RING_MAX + 1}) {
      Scene scene = new Scene();
      scene.still(0, 1, "Knight", X, Y + distance, "K");
      scene.step(30);
      boolean inRing = distance >= RING_MIN && distance <= RING_MAX;
      if (inRing) {
        assertThat(scene.armed).as("%d", distance).hasSize(1);
        // The load already less the arming visit's 50.
        assertThat(scene.armed.get(0))
            .as("%d", distance)
            .endsWith(" K " + RING_MIN + " " + RING_MAX + " " + (LOAD - 50));
      } else {
        assertThat(scene.armed).as("%d", distance).isEmpty();
      }
    }
  }

  @Test
  @DisplayName(
      "the load takes 50 a visit off the row's load time and fires on the visit that empties it;"
          + " slowed, the slow's share of 50 a visit")
  void theLoad() {
    Scene plain = new Scene();
    plain.still(0, 1, "Knight", X, Y + IN_RING, "K");
    plain.step(60);
    int armedAt = Integer.parseInt(plain.armed.get(0).split(" ")[0]);
    // The load loses 50 a visit and fires on the visit that empties it.
    assertThat(plain.launchTicks.get(0) - armedAt).isEqualTo(visitsToEmpty(LOAD, 50));

    Scene slowed = new Scene();
    slowed.still(0, 1, "Knight", X, Y + IN_RING, "K");
    slowed
        .fisherman
        .getBuffs()
        .apply(GameData.records().buff("IceWizardSlowDown"), 10000, LEVEL, null, 0);
    slowed.step(80);
    int slowedAt = Integer.parseInt(slowed.armed.get(0).split(" ")[0]);
    // Under the slow's hit speed multiplier the load loses that share of 50 a visit, the arming
    // visit's included.
    int slowedStep =
        50
            * (100
                + Shipped.number(
                    Shipped.row("character_buffs", "IceWizardSlowDown"), "HitSpeedMultiplier"))
            / 100;
    assertThat(slowed.armed.get(0)).endsWith(" " + (LOAD - slowedStep));
    assertThat(slowed.launchTicks.get(0) - slowedAt).isEqualTo(visitsToEmpty(LOAD, slowedStep));
  }

  @Test
  @DisplayName(
      "a hook on a building drags the Fisherman to it at the self-drag speed, until within both"
          + " radii, and lets him walk on")
  void aBuilding() {
    Scene scene = new Scene();
    scene.still(0, 1, "Cannon", X, Y + IN_RING, "C");
    scene.stepToTheHook();
    assertThat(scene.states).singleElement().asString().endsWith(" F 2 13");
    GridEntity f = scene.fisherman.getView();
    int before = f.getY();
    scene.step(1);
    // The hook row's DragSelfSpeed.
    assertThat(f.getY() - before).isEqualTo(Shipped.number(HOOK, "DragSelfSpeed"));
    assertThat(f.getX()).isEqualTo(X);
    while (f.getState() == GridEntityState.FOLLOWING_REMOVED_BUILDING && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(scene.states.get(1)).endsWith(" F 13 1");
    // Within the Cannon's radius and his of the point it was hooked at.
    assertThat(scene.hooks.get(0).getY() - f.getY())
        .isLessThanOrEqualTo(
            Shipped.number(Shipped.unitRow("Cannon"), "CollisionRadius")
                + Shipped.number(FISHERMAN, "CollisionRadius"));
    assertThat(scene.fisherman.isActive(CharacterEntity.MOVEMENT_SLOT)).isTrue();
  }

  @Test
  @DisplayName(
      "landing from a hook on a building empties the Fisherman's route, so a route he held through"
          + " the drag is not walked on")
  void aBuildingLandingEmptiesTheRoute() {
    Scene scene = new Scene();
    scene.still(0, 1, "Cannon", X, Y + IN_RING, "C");
    scene.stepToTheHook();
    scene.step(1);
    GridEntity f = scene.fisherman.getView();
    assertThat(f.getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED_BUILDING);
    // A route held through the drag, as one prepared when he took his reference again in the
    // windup is: a cell in front of him, toward the Cannon.
    MovementState movement = scene.fisherman.getUnit().movement();
    CellGrid grid = scene.match.getWorld().getGrid();
    int cell =
        grid.index(X / GameUnits.UNITS_PER_TILE, (Y + IN_RING / 2) / GameUnits.UNITS_PER_TILE);
    movement.getRoute().add(cell);
    assertThat(movement.getRoute().isEmpty()).isFalse();
    while (f.getState() == GridEntityState.FOLLOWING_REMOVED_BUILDING && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(scene.states.get(1)).endsWith(" F 13 1");
    // Leaving the pulled state empties the route before the entry to moving, which keeps the
    // route it finds when the Fisherman holds no reference.
    assertThat(movement.getRoute().isEmpty()).as("the route emptied as he lands").isTrue();
    assertThat(movement.getRouteLeadsAway()).isZero();
  }

  @Test
  @DisplayName(
      "a troop slower than 60 is pulled at 60 of the drag-back speed, and the pull does not read"
          + " its mass or its pushback")
  void aSlowTroop(@TempDir Path folder) throws IOException {
    // A Knight at 20, and a Golem at 60, which its walk and wait times raise as its row is loaded.
    int drag = Shipped.number(HOOK, "DragBackSpeed");
    GameTables altered =
        GameData.altered(
            folder,
            "characters",
            rows -> {
              GameData.columns(rows, "Knight").put("Speed", 20);
              GameData.columns(rows, "Golem").put("Speed", 60);
            });
    Scene scene = new Scene(altered);
    scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    ProjectileEntity hook = scene.stepToTheHook();
    int before = hook.getY();
    scene.step(1);
    assertThat(before - hook.getY()).isEqualTo(drag * PULL_FLOOR / 100);

    Scene golem = new Scene(altered);
    golem.still(0, 1, "Golem", X, Y + IN_RING, "G");
    ProjectileEntity pull = golem.stepToTheHook();
    int from = pull.getY();
    golem.step(1);
    // The pull reads the speed the Golem's row is loaded at: its 60, raised by its walk and wait
    // times, (wait + walk) * 1000 / walk * speed / 1000.
    GameRow golemRow = Shipped.unitRow("Golem");
    int walk = Shipped.number(golemRow, "StopMovementAfterMS");
    int wait = Shipped.number(golemRow, "WaitMS");
    int loaded = (wait + walk) * 1000 / walk * 60 / 1000;
    assertThat(from - pull.getY()).isEqualTo(drag * Math.max(PULL_FLOOR, loaded) / 100);
  }

  @Test
  @DisplayName(
      "a troop let go keeps the reference it was attacking however far the pull took it, and its"
          + " attack goes on from where the hook stopped it")
  void aPulledAttackerAttacksOn() {
    GameRow giantRow = Shipped.unitRow("Giant");
    int giantRadius = Shipped.number(giantRow, "CollisionRadius");
    // The Fisherman in the middle, a Giant in his ring below him, and below the Giant, within half
    // its range, a Cannon of the Fisherman's side, the only building near it, which it attacks.
    int x = 9000;
    int fy = 13000;
    int gy = fy - giantRadius - Shipped.number(FISHERMAN, "SpecialMinRange") - 1500;
    int cy =
        gy
            - giantRadius
            - Shipped.number(Shipped.unitRow("Cannon"), "CollisionRadius")
            - Shipped.number(giantRow, "Range") / 2;
    Scene scene = new Scene(GameData.tables(), x, fy);
    CharacterEntity cannon = scene.still(0, 0, "Cannon", x, cy, "C");
    CharacterEntity giant = scene.still(0, 1, "Giant", x, gy, "G");
    scene.stepToTheHook();
    assertThat(giant.getView().getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
    // Hooked in range, mid-way through a hit: the reference is kept, and the attack timer stands.
    assertThat(giant.getTargeting().getReference().id()).isEqualTo(cannon.getId());
    int timer = giant.getTargeting().getAttackTimerMs();
    assertThat(timer % Shipped.number(giantRow, "HitSpeed")).isGreaterThan(50);
    while (giant.getView().getState() == GridEntityState.FOLLOWING_REMOVED && scene.tick < 200) {
      scene.step(1);
    }
    // Let go far out of its range, it still holds the Cannon: its targeting component was off in
    // the pulled state, so the reference check of the exit did not run.
    assertThat(giant.getView().getState()).isEqualTo(GridEntityState.STANDING);
    assertThat(giant.getView().getY()).isGreaterThan(gy + 1500);
    assertThat(giant.getTargeting().getReference().id()).isEqualTo(cannon.getId());
    assertThat(giant.getTargeting().getAttackTimerMs()).isEqualTo(timer);
    // The step after, it attacks on where it stands, its timer going on from where it stood.
    scene.step(1);
    assertThat(giant.getView().getState()).isEqualTo(GridEntityState.ATTACKING);
    assertThat(giant.getTargeting().getReference().id()).isEqualTo(cannon.getId());
    assertThat(giant.getTargeting().getAttackTimerMs()).isEqualTo(timer + 50);
  }

  @Test
  @DisplayName(
      "a troop stunned as the hook pulls it loses its reference, though its targeting component is"
          + " off")
  void aPulledAttackerStunned() {
    GameRow giantRow = Shipped.unitRow("Giant");
    int giantRadius = Shipped.number(giantRow, "CollisionRadius");
    int x = 9000;
    int fy = 13000;
    int gy = fy - giantRadius - Shipped.number(FISHERMAN, "SpecialMinRange") - 1500;
    int cy =
        gy
            - giantRadius
            - Shipped.number(Shipped.unitRow("Cannon"), "CollisionRadius")
            - Shipped.number(giantRow, "Range") / 2;
    Scene scene = new Scene(GameData.tables(), x, fy);
    CharacterEntity cannon = scene.still(0, 0, "Cannon", x, cy, "C");
    CharacterEntity giant = scene.still(0, 1, "Giant", x, gy, "G");
    scene.stepToTheHook();
    assertThat(giant.getTargeting().getReference().id()).isEqualTo(cannon.getId());
    assertThat(giant.isActive(CharacterEntity.TARGETING_SLOT)).isFalse();
    giant.getBuffs().apply(GameData.records().buff("ZapFreeze"), 500, LEVEL, null, 0);
    scene.step(1);
    assertThat(giant.getView().getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
    // The gate at the tail of its state visit finds the stun and drops the reference.
    assertThat(giant.getTargeting().getReference()).isNull();
  }

  @Test
  @DisplayName(
      "a pulled troop drops a reference out of its attack range, and its targeting and movement are"
          + " off until it is let go")
  void aPulledTroop() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    scene.stepToTheHook();
    assertThat(knight.getView().getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
    assertThat(knight.getTargeting().getReference()).isNull();
    assertThat(knight.isActive(CharacterEntity.TARGETING_SLOT)).isFalse();
    assertThat(knight.getView().isMovementActive()).isFalse();
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.COMPONENTS_DISABLED);
    // Held: his targeting is on again, his movement is not.
    assertThat(scene.fisherman.isActive(CharacterEntity.TARGETING_SLOT)).isTrue();
    assertThat(scene.fisherman.getView().isMovementActive()).isFalse();
    while (knight.getView().getState() == GridEntityState.FOLLOWING_REMOVED && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(knight.getView().getState()).isEqualTo(GridEntityState.STANDING);
    assertThat(knight.isActive(CharacterEntity.TARGETING_SLOT)).isTrue();
    assertThat(knight.getView().isMovementActive()).isTrue();
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.ATTACKING);
    assertThat(scene.fisherman.getView().isMovementActive()).isTrue();
  }

  @Test
  @DisplayName(
      "a Fisherman who leaves during the pull ends his hook where it is, with no second impact; the"
          + " troop stands where the pull left it")
  void theOwnerLeaves() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    ProjectileEntity hook = scene.stepToTheHook();
    scene.step(2);
    scene.match.getWorld().getHits().kill(scene.fisherman, null);
    // Removed at that tick's cleanup; the next tick the troop takes the hook's last place and the
    // hook ends without a step, so the tick after the troop is let go where it stands.
    while (knight.getView().getState() == GridEntityState.FOLLOWING_REMOVED && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(hook.isReleased()).isTrue();
    assertThat(scene.buffs).noneMatch(b -> b.contains("refreshed"));
    assertThat(scene.left).noneMatch(l -> l.contains("held"));
    assertThat(knight.getView().getX()).isEqualTo(hook.getX());
    assertThat(knight.getView().getY()).isEqualTo(hook.getY());
    assertThat(knight.getView().getState()).isEqualTo(GridEntityState.STANDING);
  }

  @Test
  @DisplayName("a Fisherman stunned during the pull loses his hook as if he had left")
  void theOwnerIsStunned() {
    Scene scene = new Scene();
    scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    ProjectileEntity hook = scene.stepToTheHook();
    scene.step(1);
    scene.fisherman.getBuffs().apply(GameData.records().buff("ZapFreeze"), 500, LEVEL, null, 1);
    scene.step(3);
    assertThat(hook.isReleased()).isTrue();
    assertThat(scene.buffs).noneMatch(b -> b.contains("refreshed"));
  }

  @Test
  @DisplayName(
      "a troop that leaves during the pull lets the hook go at once, with an impact on nothing, and"
          + " the Fisherman goes on")
  void theTargetLeaves() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    ProjectileEntity hook = scene.stepToTheHook();
    scene.step(2);
    scene.match.getWorld().getHits().kill(knight, null);
    scene.step(2);
    assertThat(hook.isReleased()).isTrue();
    assertThat(scene.left).anyMatch(l -> l.endsWith("held F"));
    scene.step(1);
    assertThat(scene.fisherman.getView().getState())
        .isNotEqualTo(GridEntityState.COMPONENTS_DISABLED);
  }

  @Test
  @DisplayName(
      "a Bowler is pulled at its row's speed or 60 of the drag-back speed, whichever is larger")
  void aSlowTroopOn16() {
    Scene scene = new Scene();
    scene.still(0, 1, "Bowler", X, Y + IN_RING, "B");
    ProjectileEntity hook = scene.stepToTheHook();
    int before = hook.getY();
    scene.step(1);
    // The Bowler's speed, from its row, against the floor.
    int speed = Shipped.number(Shipped.unitRow("Bowler"), "Speed");
    assertThat(before - hook.getY())
        .isEqualTo(Shipped.number(HOOK, "DragBackSpeed") * Math.max(PULL_FLOOR, speed) / 100);
  }

  @Test
  @DisplayName(
      "a hook whose target leaves while it flies out ends on its next step, where it is, with no"
          + " hook")
  void theTargetLeavesInFlight() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    stepToTheFlight(scene);
    ProjectileEntity hook = scene.hooks.get(0);
    assertThat(hook.isHooked()).isFalse();
    scene.match.getWorld().getHits().kill(knight, null);
    // Removed at that tick's cleanup; the hook's next step ends it where it stands.
    scene.step(1);
    int x = hook.getX();
    int y = hook.getY();
    scene.step(1);
    assertThat(hook.isReleased()).isTrue();
    assertThat(hook.isHooked()).isFalse();
    assertThat(hook.getX()).isEqualTo(x);
    assertThat(hook.getY()).isEqualTo(y);
    assertThat(scene.states).isEmpty();
  }

  @Test
  @DisplayName(
      "a troop that dies during the pull ends the hook on its next step, where it stands, and the"
          + " waiting Fisherman resumes in that step and walks again")
  void theTargetDiesInThePullOn16() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    ProjectileEntity hook = scene.stepToTheHook();
    scene.step(2);
    // The kill lands at the tick's damage drain, after the hook's step, and the Knight leaves at
    // that tick's cleanup.
    scene.match.getWorld().getHits().kill(knight, null);
    scene.step(1);
    assertThat(hook.isReleased()).isFalse();
    int x = hook.getX();
    int y = hook.getY();
    scene.step(1);
    assertThat(hook.isReleased()).isTrue();
    assertThat(hook.getX()).isEqualTo(x);
    assertThat(hook.getY()).isEqualTo(y);
    // Resumed in the hook's step, not at the cleanup that removes the hook, and asked to move: his
    // movement, off while he waited, is on again.
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.MOVING);
    assertThat(scene.fisherman.getView().isMovementActive()).isTrue();
  }

  @Test
  @DisplayName("a troop let go on the river is moved off it as it stands")
  void letGoOnTheRiver() {
    // Away from the bridges: the pull ends over the water.
    Scene scene = new Scene(GameData.tables(), 6500, 13500);
    CharacterEntity knight = scene.still(0, 1, "Knight", 6500, 13500 + IN_RING, "K");
    scene.stepToTheHook();
    while (knight.getView().getState() == GridEntityState.FOLLOWING_REMOVED && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(scene.relocations).hasSize(1);
    GridEntity view = knight.getView();
    assertThat(CellTests.cellBlocked(scene.match.getWorld().getGrid(), view.getX(), view.getY()))
        .isZero();
  }

  @Test
  @DisplayName(
      "a Fisherman a hook on a building drags over the river is moved off the water as he is let"
          + " go, still following the hook")
  void draggedOntoTheRiver() {
    // Away from the bridges, the Cannon just past the river: the drag ends over the water.
    int cannonY = 17500;
    Scene scene = new Scene(GameData.tables(), 6500, cannonY - IN_RING);
    scene.still(0, 1, "Cannon", 6500, cannonY, "C");
    scene.stepToTheHook();
    GridEntity f = scene.fisherman.getView();
    while (f.getState() == GridEntityState.FOLLOWING_REMOVED_BUILDING && scene.tick < 200) {
      scene.step(1);
    }
    // Let go on the water, and moved off it in the same step.
    assertThat(scene.states.get(1)).endsWith(" F 13 1");
    assertThat(scene.relocations).singleElement().asString().startsWith("F ");
    assertThat(CellTests.cellBlocked(scene.match.getWorld().getGrid(), f.getX(), f.getY()))
        .isZero();
    assertThat(f.getState()).isEqualTo(GridEntityState.MOVING);
  }

  /** The pulled troop's scene of the river: the Fisherman away from the bridges. */
  private static Scene riverPull() {
    return new Scene(GameData.tables(), 6500, 13500);
  }

  /** The Knight the river scene's Fisherman hooks. */
  private static CharacterEntity riverKnight(Scene scene) {
    return scene.still(0, 1, "Knight", 6500, 13500 + IN_RING, "K");
  }

  @Test
  @DisplayName(
      "a troop cloned while pulled leaves the pull for the clone's setup where the hook has it, on"
          + " the river, with no move off the water, and moves apart from there; the hook flies on"
          + " to its aim and is let go there, and the waiting Fisherman goes on")
  void aPulledTroopCloned() {
    // The tick on which the pull has the Knight over the water, from the same scene uncloned.
    Scene dry = riverPull();
    CharacterEntity dryKnight = riverKnight(dry);
    dry.stepToTheHook();
    CellGrid grid = dry.match.getWorld().getGrid();
    while (dryKnight.getView().getState() == GridEntityState.FOLLOWING_REMOVED
        && CellTests.cellBlocked(grid, dryKnight.getView().getX(), dryKnight.getView().getY()) == 0
        && dry.tick < 200) {
      dry.step(1);
    }
    assertThat(dryKnight.getView().getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
    int cloneTick = dry.tick - 1;
    int x = dryKnight.getView().getX();
    int y = dryKnight.getView().getY();

    // The Knight's side clones it on that tick, after the hook's step.
    Scene scene = riverPull();
    CharacterEntity knight = riverKnight(scene);
    List<CharacterEntity> clones = new ArrayList<>();
    scene
        .match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void cloned(
                  int t,
                  CharacterEntity original,
                  CharacterEntity clone,
                  SpawnHost instigator,
                  List<Integer> visits) {
                clones.add(clone);
              }
            });
    scene.step(cloneTick);
    scene.match.placeAreaEffect(cloneTick, "Clone", LEVEL, 1, x, y, "C");
    scene.step(1);

    GridEntity view = knight.getView();
    assertThat(clones).hasSize(1);
    assertThat(view.getState()).isEqualTo(GridEntityState.CLONE_SETUP);
    assertThat(view.getX()).isEqualTo(x);
    assertThat(view.getY()).isEqualTo(y);
    assertThat(CellTests.cellBlocked(scene.match.getWorld().getGrid(), x, y)).isNotZero();
    assertThat(scene.relocations).isEmpty();
    CharacterEntity clone = clones.get(0);
    assertThat(clone.getView().getX()).isEqualTo(x);
    assertThat(clone.getView().getY()).isEqualTo(y);

    // The two move apart from the water; the hook, no longer pulling, flies on toward its aim.
    ProjectileEntity hook = scene.hooks.get(0);
    assertThat(hook.isReleased()).isFalse();
    int statesBefore = scene.states.size();
    int hookX = hook.getX();
    int hookY = hook.getY();
    scene.step(1);
    assertThat(view.getY()).isNotEqualTo(y);
    assertThat(clone.getView().getY()).isNotEqualTo(y);
    assertThat(hook.isReleased()).isFalse();
    assertThat(new int[] {hook.getX(), hook.getY()}).isNotEqualTo(new int[] {hookX, hookY});
    while (!hook.isReleased() && scene.tick < 300) {
      scene.step(1);
    }
    assertThat(hook.isReleased()).isTrue();
    // Let go on its arrival with no state asked of anyone, and the Knight moved off no cell; the
    // Fisherman goes on once the hook has left.
    assertThat(scene.states).hasSize(statesBefore);
    assertThat(scene.relocations).isEmpty();
    scene.step(2);
    assertThat(scene.fisherman.getView().getState())
        .isNotEqualTo(GridEntityState.COMPONENTS_DISABLED);
  }

  @Test
  @DisplayName(
      "a Fisherman cloned while a hook on a building drags him leaves the drag for the clone's"
          + " setup where he stands, his targeting switched off, so the hook's next step finds its"
          + " owner lost and ends it where it stands at the building")
  void aDraggedFishermanCloned() {
    int cannonY = 17500;
    Scene scene = new Scene(GameData.tables(), 6500, cannonY - IN_RING);
    scene.still(0, 1, "Cannon", 6500, cannonY, "C");
    ProjectileEntity hook = scene.stepToTheHook();
    GridEntity f = scene.fisherman.getView();
    scene.step(2);
    assertThat(f.getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED_BUILDING);
    int statesBefore = scene.states.size();

    scene.match.placeAreaEffect(scene.tick, "Clone", LEVEL, 0, f.getX(), f.getY(), "Clone");
    scene.step(1);
    assertThat(f.getState()).isEqualTo(GridEntityState.CLONE_SETUP);
    assertThat(scene.fisherman.isActive(CharacterEntity.TARGETING_SLOT)).isFalse();
    assertThat(hook.isReleased()).isFalse();
    int hx = hook.getX();
    int hy = hook.getY();

    scene.step(1);
    assertThat(hook.isReleased()).isTrue();
    assertThat(hook.getX()).isEqualTo(hx);
    assertThat(hook.getY()).isEqualTo(hy);
    // Nothing more is asked of the Fisherman by the hook, and he is moved off no cell.
    assertThat(scene.states).hasSize(statesBefore);
    assertThat(scene.relocations).isEmpty();
  }

  @Test
  @DisplayName(
      "a hook arriving at a dashing troop the untouchable test passes by does not hook it: it ends"
          + " at its aim as an ordinary arrival")
  void aDashingUntouchableTroop() {
    Scene scene = new Scene();
    CharacterEntity dasher = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    stepToTheFlight(scene);
    GridEntity view = dasher.getView();
    ProjectileEntity hook = scene.hooks.get(0);
    while (!hook.isReleased() && scene.tick < 200) {
      // Dashing, and still immune from it: the untouchable test passes the troop by.
      view.setPendingFlags(view.getPendingFlags() | BITS.dashing());
      dasher.getUnit().timers().setDashImmunityRemainingMs(1000);
      scene.step(1);
    }
    assertThat(hook.isReleased()).isTrue();
    assertThat(hook.isHooked()).isFalse();
    assertThat(scene.states).isEmpty();
    // Released at its aim, the troop's point.
    assertThat(hook.getX()).isEqualTo(view.getX());
    assertThat(hook.getY()).isEqualTo(view.getY());
    assertThat(view.getState()).isNotEqualTo(GridEntityState.FOLLOWING_REMOVED);
  }

  @Test
  @DisplayName("a hook arriving at a dashing troop the untouchable test does not pass by hooks it")
  void aDashingTouchableTroop() {
    Scene scene = new Scene();
    CharacterEntity dasher = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    stepToTheFlight(scene);
    GridEntity view = dasher.getView();
    ProjectileEntity hook = scene.hooks.get(0);
    while (!hook.isHooked() && scene.tick < 200) {
      view.setPendingFlags(view.getPendingFlags() | BITS.dashing());
      scene.step(1);
    }
    assertThat(hook.isHooked()).isTrue();
    assertThat(view.getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
  }

  @Test
  @DisplayName(
      "a hook arriving at a troop in a jump puts it down: on the ground, asked to stand, then"
          + " pulled")
  void aTroopInTheAir() {
    Scene jumping = new Scene();
    CharacterEntity jumper = jumping.still(0, 1, "Knight", X, Y + IN_RING, "K");
    stepToTheFlight(jumping);
    GridEntity view = jumper.getView();
    ProjectileEntity hook = jumping.hooks.get(0);
    while (!hook.isHooked() && jumping.tick < 200) {
      view.setState(GridEntityState.JUMPING);
      view.setZ(1000);
      jumping.step(1);
    }
    assertThat(hook.isHooked()).isTrue();
    // In the step it hooks (the battle's tick before the scene's count moved on): put down and
    // asked to stand, pulled, and the Fisherman waits.
    String at = (jumping.tick - 1) + " ";
    assertThat(jumping.states)
        .containsExactly(
            at + "K " + GridEntityState.JUMPING + " " + GridEntityState.STANDING,
            at + "K " + GridEntityState.STANDING + " " + GridEntityState.FOLLOWING_REMOVED,
            at + "F " + GridEntityState.ATTACKING + " " + GridEntityState.COMPONENTS_DISABLED);
    assertThat(view.getZ()).isZero();
    assertThat(view.getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
  }

  @Test
  @DisplayName(
      "a hook arriving at a troop another holds a lock on does not hook it: it ends at its aim as"
          + " an ordinary arrival")
  void aLockedTroop() {
    Scene locked = new Scene();
    CharacterEntity held = locked.still(0, 1, "Knight", X, Y + IN_RING, "K");
    CharacterEntity holder = farOff(locked);
    stepToTheFlight(locked);
    hold(locked, holder, held);
    ProjectileEntity hook = locked.hooks.get(0);
    while (!hook.isReleased() && locked.tick < 200) {
      locked.step(1);
    }
    GridEntity view = held.getView();
    assertThat(hook.isReleased()).isTrue();
    assertThat(hook.isHooked()).isFalse();
    // Neither the troop nor the Fisherman is asked into a hook's state.
    assertThat(locked.states).isEmpty();
    // Released at its aim, the troop's point.
    assertThat(hook.getX()).isEqualTo(view.getX());
    assertThat(hook.getY()).isEqualTo(view.getY());
    assertThat(view.getState()).isNotEqualTo(GridEntityState.FOLLOWING_REMOVED);
  }

  @Test
  @DisplayName(
      "a hook arriving at a troop another held a lock on during its flight but no longer does"
          + " hooks it: only the arrival's answer counts")
  void aTroopLockedDuringTheFlight() {
    Scene scene = new Scene();
    CharacterEntity held = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    CharacterEntity holder = farOff(scene);
    stepToTheFlight(scene);
    hold(scene, holder, held);
    // One step under the lock, then let go: the next pre-pass drops it.
    scene.step(1);
    ProjectileEntity hook = scene.hooks.get(0);
    assertThat(hook.isReleased()).isFalse();
    scene.match.getWorld().locks().release(holder.getId(), held.getId(), 0);
    while (!hook.isHooked() && !hook.isReleased() && scene.tick < 200) {
      scene.step(1);
    }
    // Hooked as any troop is: pulled, and the Fisherman waits for the pull.
    assertThat(hook.isHooked()).isTrue();
    assertThat(held.getView().getState()).isEqualTo(GridEntityState.FOLLOWING_REMOVED);
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.COMPONENTS_DISABLED);
  }

  @Test
  @DisplayName(
      "a pulled troop another then holds a lock on is let go at once: it no longer follows the"
          + " hook, which is released, and stands; the Fisherman goes on waiting")
  void aPulledTroopLocked() {
    Scene scene = new Scene();
    CharacterEntity held = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    CharacterEntity holder = farOff(scene);
    scene.stepToTheHook();
    hold(scene, holder, held);
    ProjectileEntity hook = scene.hooks.get(0);
    assertThat(hook.isHooked()).isTrue();
    scene.step(1);
    assertThat(hook.isReleased()).isTrue();
    assertThat(held.getUnit().timers().getFollowTarget()).isNull();
    // Nothing asks a state of the troop or the Fisherman: the troop's own state visit, later in
    // the same step and with nothing to follow, has it stand, and the Fisherman stays in his
    // waiting state.
    assertThat(scene.states.stream().filter(s -> s.startsWith(scene.tick - 1 + " "))).isEmpty();
    assertThat(held.getView().getState()).isEqualTo(GridEntityState.STANDING);
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.COMPONENTS_DISABLED);
  }

  @Test
  @DisplayName(
      "a pulled troop another then holds a lock on, on the step the hook arrives back, is let go"
          + " and the hook ends as an ordinary arrival, landing at its aim; the troop stands and the"
          + " Fisherman waits until he starts an attack")
  void aPulledTroopLockedAsItArrives() {
    // The same scene played without the lock gives the step the hook arrives back on.
    Scene probe = new Scene();
    probe.still(0, 1, "Knight", X, Y + IN_RING, "K");
    farOff(probe);
    ProjectileEntity probed = probe.stepToTheHook();
    while (!probed.isReleased() && probe.tick < 400) {
      probe.step(1);
    }
    assertThat(probed.isReleased()).isTrue();
    int arrival = probe.tick - 1;

    Scene scene = new Scene();
    CharacterEntity held = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    CharacterEntity holder = farOff(scene);
    scene.step(arrival);
    ProjectileEntity hook = scene.hooks.get(0);
    assertThat(hook.isHooked()).isTrue();
    assertThat(hook.isReleased()).isFalse();
    hold(scene, holder, held);
    scene.step(1);
    // Let go as on any hooked step: no longer followed, the hook released.
    assertThat(hook.isReleased()).isTrue();
    assertThat(held.getUnit().timers().getFollowTarget()).isNull();
    // Then, with the lock's answer, the arrival is an ordinary one: the hook lands at its aim,
    // where
    // the hooked arrival of the probe was released where it stood.
    assertThat(hook.getX()).isEqualTo(hook.getAimX());
    assertThat(hook.getY()).isEqualTo(hook.getAimY());
    assertThat(probed.getX() != probed.getAimX() || probed.getY() != probed.getAimY()).isTrue();
    // Nothing asks a state of the troop or the Fisherman in that step: the troop, with nothing to
    // follow, stands; the Fisherman stays in his waiting state until he starts an attack, here on
    // the next step, the troop pulled within his range.
    assertThat(scene.states.stream().filter(s -> s.startsWith(scene.tick - 1 + " "))).isEmpty();
    assertThat(held.getView().getState()).isEqualTo(GridEntityState.STANDING);
    assertThat(scene.fisherman.getView().getState()).isEqualTo(GridEntityState.COMPONENTS_DISABLED);
    scene.step(1);
    assertThat(scene.fisherman.getView().getState())
        .isNotEqualTo(GridEntityState.COMPONENTS_DISABLED);
  }

  /** A Knight far off on the other half, out of everyone's sight: a lock's holder. */
  private static CharacterEntity farOff(Scene scene) {
    return scene.still(0, 0, "Knight", 15500, 3000, "holder");
  }

  /** Gives the holder a lock on the troop, on the hook's channel, until it is released. */
  private static void hold(Scene scene, CharacterEntity holder, CharacterEntity held) {
    TargetLocks locks = scene.match.getWorld().locks();
    locks.request(holder.getId(), held.getId(), 0, 1, 0);
    locks.postPass();
  }

  @Test
  @DisplayName(
      "a special that lists its targets, and a special range without a special projectile, are"
          + " refused with their row")
  void refusedRows(@TempDir Path folder) throws IOException {
    Files.createDirectories(folder.resolve("list"));
    Files.createDirectories(folder.resolve("direct"));
    BattleRecords listing =
        new Standard1v1Battle(
                GameData.altered(
                    folder.resolve("list"),
                    "characters",
                    rows ->
                        GameData.columns(rows, "Fisherman")
                            .put("SpecialAttacksToIgnoreList", true)),
                LEVEL,
                false)
            .getWorld()
            .getRecords();
    assertThat(listing.unit("Fisherman").unmodelledColumns())
        .containsExactly("SpecialAttacksToIgnoreList");
    BattleRecords direct =
        new Standard1v1Battle(
                GameData.altered(
                    folder.resolve("direct"),
                    "characters",
                    rows -> GameData.columns(rows, "Fisherman").put("ProjectileSpecial", "")),
                LEVEL,
                false)
            .getWorld()
            .getRecords();
    assertThat(direct.unit("Fisherman").unmodelledColumns()).containsExactly("SpecialRange");
  }

  @Test
  @DisplayName(
      "a hook at point blank keeps the troop's reference in range as it is pulled; as each is asked"
          + " into its state, the troop's targeting is off and the waiting Fisherman's back on, his"
          + " reference kept")
  void aPointBlankHook() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    List<String> seen = new ArrayList<>();
    scene
        .match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void dragStateSet(
                  int t, ProjectileEntity projectile, WorldEntity unit, int oldState, int now) {
                CharacterEntity c = (CharacterEntity) unit;
                seen.add(
                    unit.name()
                        + " "
                        + now
                        + " targeting "
                        + c.isActive(CharacterEntity.TARGETING_SLOT)
                        + " reference "
                        + (c.getTargeting().getReference() == null
                            ? null
                            : c.getTargeting().getReference().name()));
              }
            });
    while (scene.armed.isEmpty() && scene.tick < 200) {
      scene.step(1);
    }
    // The load goes on with the Knight brought into melee reach; it is hooked where it stands.
    knight.getView().setY(Y + 1500);
    scene.stepToTheHook();
    assertThat(seen)
        .containsExactly("K 12 targeting false reference F", "F 14 targeting true reference K");
  }

  @Test
  @DisplayName("the hook is on the ground where it hooks, whatever height it arrived at")
  void theHookIsOnTheGround() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X, Y + IN_RING, "K");
    // Raised off the ground, the Knight draws the hook's aim, and its arrival, up to it.
    knight.getView().setZ(500);
    ProjectileEntity hook = scene.stepToTheHook();
    assertThat(hook.getZ()).isZero();
  }

  @Test
  @DisplayName(
      "a troop let go has its charge, its pushback's bytes, the point it aimed at and its walk's"
          + " move time reset, and keeps a reference the pull took it out of range of")
  void aTroopLetGo() {
    Scene scene = new Scene();
    CharacterEntity prince = scene.still(0, 1, "Prince", X, Y + IN_RING, "P");
    // A friend of the Fisherman's the Prince fights where it stands, out of the Fisherman's way.
    scene.still(0, 0, "Knight", X + 1500, Y + IN_RING, "bait");
    scene.stepToTheHook();
    assertThat(prince.getTargeting().getReference().name()).isEqualTo("bait");
    MovementState movement = prince.getUnit().movement();
    movement.setChargeProgress(5000);
    movement.setPushbackInFlight(1);
    movement.setAttackPushback(1);
    movement.setExplicitX(100);
    movement.setExplicitY(100);
    // Part way through a walk's stretch, as a unit that walks and waits by turns may be hooked.
    movement.setMoveTimeMs(300);
    movement.setMoveTimeMsCopy(300);
    while (prince.getView().getState() == GridEntityState.FOLLOWING_REMOVED && scene.tick < 200) {
      scene.step(1);
    }
    assertThat(movement.getChargeProgress()).isZero();
    // The move time and its copy start again from 0: the walk's next stretch is a whole one.
    assertThat(movement.getMoveTimeMs()).isZero();
    assertThat(movement.getMoveTimeMsCopy()).isZero();
    assertThat(movement.getPushbackInFlight()).isZero();
    assertThat(movement.getAttackPushback()).isZero();
    assertThat(movement.getExplicitX()).isEqualTo(-1);
    assertThat(movement.getExplicitY()).isEqualTo(-1);
    // Its targeting component was off while it was pulled, so the exit's reference check did not
    // run.
    assertThat(prince.getTargeting().getReference().name()).isEqualTo("bait");
  }

  @Test
  @DisplayName("a unit that forgets the hook it followed is resumed")
  void forgettingResumes() {
    Scene scene = new Scene();
    CharacterEntity knight = scene.still(0, 1, "Knight", X + 8000, Y + IN_RING, "K");
    scene.step(30);
    knight.requestState(GridEntityState.STANDING);
    ProjectileEntity hook =
        new ProjectileEntity(
            scene.match.getWorld(),
            scene.match.getWorld().getRecords().projectile("FishermanProjectile"),
            0);
    knight.follow(hook);
    knight.entityRemoved(hook);
    assertThat(scene.left).singleElement().asString().endsWith(" followed K");
    assertThat(knight.getView().getState()).isEqualTo(GridEntityState.MOVING);
  }

  @Test
  @DisplayName("a Fisherman whose row ignores buildings for his special never loads it at a Cannon")
  void ignoringBuildings(@TempDir Path folder) throws IOException {
    Scene scene =
        new Scene(
            GameData.altered(
                folder,
                "characters",
                rows -> GameData.columns(rows, "Fisherman").put("SpecialIgnoreBuildings", true)));
    scene.still(0, 1, "Cannon", X, Y + IN_RING, "C");
    scene.step(60);
    assertThat(scene.armed).isEmpty();
  }

  @Test
  @DisplayName("a hooking projectile that deals damage is refused with its row")
  void aDamagingHook(@TempDir Path folder) throws IOException {
    BattleRecords records =
        new Standard1v1Battle(
                GameData.altered(
                    folder,
                    "projectiles",
                    rows -> GameData.columns(rows, "FishermanProjectile").put("Damage", 100)),
                LEVEL,
                false)
            .getWorld()
            .getRecords();
    assertThat(records.projectile("FishermanProjectile").unmodelledColumns())
        .containsExactly("Damage");
  }

  /** Steps a scene until its first hook is in flight, not yet arrived. */
  private static void stepToTheFlight(Scene scene) {
    while (scene.hooks.isEmpty() && scene.tick < 200) {
      scene.step(1);
    }
    scene.step(1);
  }

  /** The visits a countdown takes to reach 0 or below at a given step. */
  private static int visitsToEmpty(int countdown, int step) {
    return (countdown + step - 1) / step;
  }
}
