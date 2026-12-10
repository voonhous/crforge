/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.action.GroundToAir;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.grid.CellGrid;
import org.crforge.core.pathfinding.grid.Relocation;

/**
 * One run of a ground-to-air action on a character: a phase and its counter, and the flying height
 * of the row the character had as it started. A ground character climbs (1) for the transition, is
 * held at the height (2) for the whole less two transitions, and then comes back down (3) over the
 * transition. Each start and each step is told to the battle's observers.
 *
 * <p>Each climbing step raises FORCE_IS_AIR and the row's climbing tags and, for a character whose
 * movement component is on, pushes the change from the row height to the climb's height at that
 * step, with the row's flying height as the push's floor: 0 at the first step, then a share of the
 * flying height that grows by a transition's share of it each 50 ms, and the whole height once the
 * counter is out. The step that finds the counter out turns to the hold without taking 50 ms off:
 * the path is reset when the row asks for it and the movement component is on, the hold's counter
 * is the whole less two transitions, and the row's action at the height is scheduled on the
 * character with the character as its cause. Each held step raises FORCE_IS_AIR and the row's held
 * tags and, for a character with a movement component, pushes the flying height. The held step that
 * finds the counter out turns to the descent: its counter is the transition, the row's action at
 * the start of the descent is scheduled on the character with the character as its cause, and 50 ms
 * are taken off.
 *
 * <p>Each descending step raises FORCE_IS_AIR while more than 149 ms are left, and the row's
 * descending tags always; for a character with a movement component it pushes the change from the
 * row height to the descent's height at that step, the transition's share of the climb left above
 * the row height (the whole climb with more than a transition left, none below 0), with the flying
 * height as the floor. Then the character's length is eased toward the point the relocation off
 * water gives for it, by the counter's share of the transition (none below 0, all of it above the
 * transition), its width kept. The step that finds the counter out schedules the row's action on
 * the ground, as the others are, and ends the run: the flying height override is cleared, and the
 * path is reset when the row asks for it and the movement component is on.
 *
 * <p>A character already in the air as the run starts, as a knock throwing it up leaves it, starts
 * the climb part of the way up while its live height is below the row's flying height: the counter
 * is the transition less the live height's share of it. One of a ground row at or above the height
 * starts held, its counter the whole less one transition: it never climbs, so its path is not reset
 * and the row's action at the height is not scheduled, and it comes down as any other. One of a
 * flying row at or above the height is refused.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "Settled line for line: the start on a ground character, the climb's tags, heights and"
            + " pushes in 32-bit arithmetic, the turn at the height (the path reset, the hold's"
            + " counter and the scheduled action), the hold's tags and pushes, the turn to the"
            + " descent with its scheduled action, the descent's tags, heights, pushes and landing"
            + " relocation, and the end with the override cleared and the path reset; held by"
            + " ability_hero_wizard and cg_wizard_hero_lands. The start in the air below the height,"
            + " its counter the transition less the live height's share, held by a recorded witness"
            + " outside the locked references. The start of a ground row in the air at or above"
            + " the height, held at once for the whole less a transition with no climb and no"
            + " action at the height, held by a recorded witness outside the locked references."
            + " Refused: the start of a flying row in the air at or above the height.")
final class GroundToAirRun extends ActionInstance {

  /** Milliseconds one step takes off the counter. */
  private static final int STEP_MS = 50;

  static final int CLIMBING = 1;
  static final int HELD = 2;
  static final int DESCENDING = 3;

  /** A descending step raises FORCE_IS_AIR while its counter is above this. */
  private static final int AIR_WHILE_ABOVE_MS = 149;

  private final GroundToAir row;
  private final CharacterEntity unit;

  /** The flying height of the character's row as the run started, which the pushes start from. */
  private final int rowHeight;

  /** What is left of the phase, in milliseconds. */
  private int counter;

  private int phase;

  /**
   * The start: the character's flying height override takes the row's flying height, and the climb
   * starts with the whole transition left on the ground, or with the transition less the live
   * height's share of it in the air below the row's flying height. A ground row in the air at or
   * above that height starts held, with the whole less one transition left.
   */
  GroundToAirRun(GroundToAir row, CharacterEntity unit) {
    super(row);
    this.row = row;
    this.unit = unit;
    unit.setFlyingHeightOverride(row.getFlyingHeight());
    rowHeight = unit.getData().flyingHeight();
    phase = CLIMBING;
    int t = row.getTransitionDurationMs();
    // The layer as the tag word and the live height give it now, whatever the last pre-hook
    // folded: a unit a knock throws is in the air from its FORCE_IS_AIR.
    if (!unit.layerAir()) {
      counter = t;
      return;
    }
    // In the air: the climb starts part of the way up, at the live height's share of the
    // transition, so it reaches the row's flying height in that much less time.
    GridEntity view = unit.getView();
    int height = view.getZ() + view.getHeightOffset();
    int flying = row.getFlyingHeight();
    if (height >= flying) {
      // At or above the row's height the run starts with no climb. A flying row only waits the
      // whole with no height, which no recording holds and a wrong guess would change silently.
      if (rowHeight >= 1) {
        throw new UnsupportedOperationException(
            row.name()
                + " lifts "
                + unit.name()
                + ", a flying row already in the air at its flying height, which is not"
                + " modelled");
      }
      // A ground row is held at once for the whole less one transition: no climb, so no path
      // reset and no action at the height (the unit keeps its row), and the descent as usual.
      phase = HELD;
      counter = row.getTotalDurationMs() - t;
      return;
    }
    counter = t - (flying > height ? divide(t * height, flying) : t);
  }

  int phase() {
    return phase;
  }

  int counter() {
    return counter;
  }

  @Override
  protected void update(ActionHolder holder) {
    int phaseBefore = phase;
    int counterBefore = counter;
    List<Integer> pushes = new ArrayList<>();
    switch (phase) {
      case CLIMBING -> climb(holder, pushes);
      case HELD -> hold(holder, pushes);
      case DESCENDING -> descend(holder, pushes);
      default -> throw new IllegalStateException("phase " + phase);
    }
    unit.world()
        .getEvents()
        .groundToAirStepped(unit, phaseBefore, phase, counterBefore, counter, pushes);
  }

  /**
   * The climb: the tags, the height for the counter pushed against the row height, and at the end
   * of the counter the turn to the hold.
   */
  private void climb(ActionHolder holder, List<Integer> pushes) {
    unit.raiseWatched(unit.world().forceIsAir() | row.getToAirTags());
    int t = row.getTransitionDurationMs();
    int height = row.getFlyingHeight();
    int now;
    if (counter < 0) {
      now = height;
    } else if (counter > t) {
      now = 0;
    } else {
      now = divide(-(height * counter), t) + height;
    }
    boolean moving = unit.movementOn();
    if (moving) {
      unit.pushHeight(now - rowHeight, height);
      pushes.add(now - rowHeight);
    }
    if (counter > 0) {
      counter -= STEP_MS;
      return;
    }
    phase = HELD;
    if (moving && row.isResetPathInAir()) {
      unit.resetRoute();
    }
    counter = row.getTotalDurationMs() - 2 * t;
    if (row.getOnFlyHeightReached() != null) {
      holder.schedule(row.getOnFlyHeightReached(), ActionHolder.OWN_DELAY, false, holder);
    }
  }

  /**
   * The hold: the tags and the flying height pushed; at the end of its counter the turn to the
   * descent, whose action at the start is scheduled before 50 ms are taken off its counter.
   */
  private void hold(ActionHolder holder, List<Integer> pushes) {
    unit.raiseWatched(unit.world().forceIsAir() | row.getOnAirTags());
    if (unit.hasMovementComponent()) {
      unit.pushHeight(row.getFlyingHeight(), row.getFlyingHeight());
      pushes.add(row.getFlyingHeight());
    }
    if (counter <= 0) {
      phase = DESCENDING;
      counter = row.getTransitionDurationMs();
      if (row.getOnStartDescending() != null) {
        holder.schedule(row.getOnStartDescending(), ActionHolder.OWN_DELAY, false, holder);
      }
    }
    counter -= STEP_MS;
  }

  /**
   * The descent: the tags, the height for the counter pushed against the row height, the landing
   * relocation, and at the end of the counter the action on the ground and the end of the run.
   */
  private void descend(ActionHolder holder, List<Integer> pushes) {
    long tags = row.getToGroundTags();
    if (counter > AIR_WHILE_ABOVE_MS) {
      tags |= unit.world().forceIsAir();
    }
    unit.raiseWatched(tags);
    int t = row.getTransitionDurationMs();
    int height = row.getFlyingHeight();
    if (unit.hasMovementComponent()) {
      int now;
      if (counter < 0) {
        now = rowHeight;
      } else if (counter > t) {
        now = height;
      } else {
        now = divide((height - rowHeight) * counter, t) + rowHeight;
      }
      unit.pushHeight(now - rowHeight, height);
      pushes.add(now - rowHeight);
    }
    land();
    if (counter > 0) {
      counter -= STEP_MS;
      return;
    }
    if (row.getOnGround() != null) {
      holder.schedule(row.getOnGround(), ActionHolder.OWN_DELAY, false, holder);
    }
    finish();
    // The run's end: the override an air-to-ground run would read is cleared, and the path is
    // reset when the row asks for it and the movement component is on.
    unit.setFlyingHeightOverride(0);
    if (row.isResetPathWhenBackToGround() && unit.movementOn()) {
      unit.resetRoute();
    }
  }

  /**
   * The landing relocation of a descending step: the length eased toward the one the relocation off
   * water gives for the character's point, by the counter's share of the transition, the width
   * kept. A point the relocation leaves on its length is not moved.
   */
  private void land() {
    GridEntity view = unit.getView();
    CellGrid grid = unit.world().getGrid();
    int y = view.getY();
    int to =
        Relocation.unpackY(
            Relocation.relocate(
                grid.getWidth(), grid.getHeight(), view.getX(), y, -1, grid::water));
    if (to == y) {
      return;
    }
    int t = row.getTransitionDurationMs();
    int share;
    if (counter < 0) {
      share = 0;
    } else if (counter > t) {
      share = to - y;
    } else {
      share = divide((to - y) * counter, t);
    }
    view.setY(y + share);
  }

  /** A 32-bit signed division as the hardware does it: truncated, and 0 for a zero divisor. */
  private static int divide(int dividend, int divisor) {
    return divisor == 0 ? 0 : dividend / divisor;
  }
}
