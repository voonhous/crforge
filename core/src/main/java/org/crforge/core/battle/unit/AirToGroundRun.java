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
import org.crforge.core.battle.action.AirToGround;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * One run of an air-to-ground action on a character or a tower: a phase and its counter. On the
 * ground (phase 0) the unit is held for the whole duration; an air unit descends (1) for the
 * transition, is held on the ground (2) for the whole less two transitions, and climbs (3) for the
 * transition; a hovering unit is held (2) from the start for the whole duration and finishes there,
 * with no climb. On the ground each step pushes the unit down by the flying height a ground-to-air
 * run gave it as that run started, 0 for a unit no such run lifts; so a unit held on the ground
 * that a ground-to-air run then lifts has the lift's pushes cancelled step by step, and stays at
 * height 0. The row's action once on the ground is scheduled on the unit, the unit its cause, once:
 * at the end of the descent for an air unit, or at the start for a unit that starts on the ground;
 * a hold that starts on the ground never descends, so it never schedules it again. Each step of a
 * phase pushes the height change of that step, for a unit with a movement component, and every held
 * step raises FORCE_IS_GROUND, on the ground only when the row asks for it. The run's finish resets
 * the path of a unit that started at a flying height, when the row asks for it. Each start, phase
 * change, finish and re-trigger is told to the battle's observers.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled line for line: the start, the four phases, their pushes and FORCE_IS_GROUND, the"
            + " re-trigger and the finish; held by the reference battles spell_vines_into_push,"
            + " cg_vines_king_giant_minipekka and card_Vines. The climb's one step is held by"
            + " BattleAirToGroundTest and the re-trigger of a hold on the ground by"
            + " BattleShapeSelectorTest, by a selector written in Vines' form; the re-trigger of"
            + " a hold in the air or of a climb by nothing. The path reset of an air unit at the"
            + " end is held by BattleAirToGroundTest and reached by tv_replay_014; a Goblin Giant"
            + " carrying riders by cg_vines_goblingiant_riders. A hovering unit held from the"
            + " start by BattleAirToGroundTest and recorded Vines battles on the Ghost and its"
            + " evolution; its re-trigger by a recorded Mirror of Vines. A clone's copy of its"
            + " unit's run, held, descending and climbing, and the landing actions a clone skips,"
            + " by recorded Clones of a held Baby Dragon and of falling evolved Royal Hogs. The"
            + " push on the ground, minus the flying height a ground-to-air run gave the unit,"
            + " held by BattleAirToGroundTest and by a recorded battle of a hero Wizard Vines"
            + " held before its ability lifted it.")
final class AirToGroundRun extends ActionInstance {

  /** Milliseconds one step takes off the counter. */
  private static final int STEP_MS = 50;

  static final int GROUND = 0;
  static final int DESCENDING = 1;
  static final int HELD = 2;
  static final int CLIMBING = 3;

  private final AirToGround row;
  private final WorldEntity unit;

  /** The height the unit flies at, or -1 for a ground unit. */
  private int height = -1;

  /**
   * Whether the run started on a hovering unit, held from the start: its hold finishes the run
   * where another's turns into the climb.
   */
  private boolean hovering;

  /** What is left of the phase, in milliseconds. */
  private int counter = -1;

  private int phase = GROUND;

  /**
   * The start: an air unit descends from its flying height, a unit flying at a height but on the
   * ground layer is held at once, a hovering unit (as its tag word gives it) is held at once for
   * the whole duration with no height, and any other ground unit is held where it is.
   */
  AirToGroundRun(AirToGround row, WorldEntity unit) {
    super(row);
    this.row = row;
    this.unit = unit;
    // The height a ground-to-air run left on the unit when above 0, else its row's.
    int flying =
        unit.flyingHeightOverride() > 0
            ? unit.flyingHeightOverride()
            : unit.getData().flyingHeight();
    if (flying >= 1) {
      height = flying;
      if (unit.getView().isAir()) {
        phase = DESCENDING;
        counter = row.getTransitionDurationMs();
      } else {
        phase = HELD;
        counter = row.getTotalDurationMs() - row.getTransitionDurationMs();
      }
    } else if (unit.layerHovering()) {
      // The held phase with no height: each step pushes 1 up, which the fold clamps away.
      hovering = true;
      phase = HELD;
      counter = row.getTotalDurationMs();
    } else {
      phase = GROUND;
      counter = row.getTotalDurationMs();
    }
  }

  /**
   * The run a clone's start makes when the entity that caused it, a character or a tower, lists a
   * run of the same singleton row, as the clone's unit does when the clone's creator starts the row
   * again on the clone: the new run takes that run's phase and counter, and the height its own
   * unit's row flies at, 0 for a ground row; it is never a hovering unit's hold, and it schedules
   * no action once on the ground as it starts.
   *
   * @param row the row
   * @param unit the clone
   * @param from the cause's run of the row
   */
  AirToGroundRun(AirToGround row, WorldEntity unit, AirToGroundRun from) {
    super(row);
    this.row = row;
    this.unit = unit;
    height = unit.getData().flyingHeight();
    phase = from.phase;
    counter = from.counter;
  }

  /**
   * Whether the run starts with its unit on the ground already (held where it is, held at a flying
   * height on the ground layer, or hovering), so that the start, not the end of a descent, has the
   * action once on the ground scheduled.
   */
  boolean startsOnTheGround() {
    return phase != DESCENDING;
  }

  int phase() {
    return phase;
  }

  int counter() {
    return counter;
  }

  int height() {
    return height;
  }

  @Override
  protected void update(ActionHolder holder) {
    int phaseBefore = phase;
    int counterBefore = counter;
    List<Integer> pushes = new ArrayList<>();
    switch (phase) {
      case GROUND -> {
        if (counter <= 0) {
          end();
        } else {
          // The hold on the ground pushes the unit down by the flying height a ground-to-air run
          // gave it, 0 without one: a unit held here and then lifted, as the hero Wizard Vines
          // holds before its ability lifts it, has each of the lift's pushes cancelled by this
          // one, so it stays at height 0 and, under both force tags, on the ground layer.
          push(-unit.flyingHeightOverride(), pushes);
          if (row.isAllowIsGroundTagOnIdle()) {
            unit.raiseForceIsGround();
          }
          counter -= STEP_MS;
        }
      }
      case DESCENDING -> descend(holder, pushes);
      case HELD -> hold(pushes);
      case CLIMBING -> {
        int t = row.getTransitionDurationMs();
        int now;
        if (counter < 0) {
          now = height;
        } else if (counter > t) {
          now = 0;
        } else {
          now = height + -height * counter / t;
        }
        push(now - height, pushes);
        if (counter <= 0) {
          end();
        } else {
          counter -= STEP_MS;
        }
      }
      default -> throw new IllegalStateException("phase " + phase);
    }
    if (phase != phaseBefore || isFinished()) {
      unit.world()
          .getEvents()
          .airToGroundStepped(
              unit, phaseBefore, phase, counterBefore, counter, isFinished(), pushes);
    }
  }

  /**
   * The descent: the height from the flying height toward 0 over the transition; at its end the
   * hold for the whole less two transitions, and the action once on the ground scheduled on the
   * unit with the unit as its cause.
   */
  private void descend(ActionHolder holder, List<Integer> pushes) {
    int t = row.getTransitionDurationMs();
    int now;
    if (counter < 0) {
      now = 0;
    } else if (counter > t) {
      now = height;
    } else {
      now = counter * height / t;
    }
    push(now - height, pushes);
    if (counter > 0) {
      counter -= STEP_MS;
      return;
    }
    phase = HELD;
    counter = row.getTotalDurationMs() - 2 * t;
    if (row.getOnGround() != null && landingActionsRun(row, unit)) {
      holder.schedule(row.getOnGround(), ActionHolder.OWN_DELAY, false, holder);
    }
  }

  /**
   * The hold: FORCE_IS_GROUND and the height at 0; at its end the climb, or for a hovering unit the
   * finish, in the same step.
   */
  private void hold(List<Integer> pushes) {
    unit.raiseForceIsGround();
    push(-height, pushes);
    if (counter > 0) {
      counter -= STEP_MS;
      return;
    }
    if (hovering) {
      end();
      return;
    }
    phase = CLIMBING;
    counter = row.getTransitionDurationMs() - STEP_MS;
  }

  /**
   * Whether the row's landing actions, its action once on the ground among them, are scheduled on
   * the unit: always for a unit that is not a clone; for a clone only when the row lets a clone
   * trigger them, which is refused, as no reference holds one.
   *
   * @param row the row
   * @param unit the unit the run holds
   * @return true to schedule them
   */
  static boolean landingActionsRun(AirToGround row, WorldEntity unit) {
    if (!(unit instanceof CharacterEntity character) || !character.isClone()) {
      return true;
    }
    if (row.isCloneTriggersLandingActions()) {
      throw new UnsupportedOperationException(
          row.name()
              + " schedules its action once on the ground on the clone "
              + unit.name()
              + ", whose row sets CloneTriggersLandingActions, which is not modelled");
    }
    return false;
  }

  /** Pushes a height change to a unit with a movement component. */
  private void push(int delta, List<Integer> pushes) {
    if (unit.hasMovementComponent()) {
      unit.pushHeight(delta, 0);
      pushes.add(delta);
    }
  }

  /**
   * The finish and what follows it at once: with ResetPathAtEnd, a unit the run started at a flying
   * height has its route emptied when it has a movement component, switched on or not. A unit held
   * on the ground keeps a route a ground search gave it, so an air unit would otherwise fly on
   * along it; the next route preparation makes it a straight air route again.
   */
  private void end() {
    finish();
    if (row.isResetPathAtEnd() && height >= 1 && unit.hasMovementComponent()) {
      if (!(unit instanceof CharacterEntity character)) {
        throw new UnsupportedOperationException(
            row.name()
                + " ends on "
                + unit.name()
                + ", not a character, resetting its path,"
                + " which is not modelled");
      }
      character.resetRoute();
    }
  }

  /** A second start of the row: the phase's counter starts over, a climb turning into a descent. */
  @Override
  protected void retrigger(ActionHolder holder) {
    switch (phase) {
      case GROUND -> counter = row.getTotalDurationMs();
      case HELD -> counter = row.getTotalDurationMs() - row.getTransitionDurationMs();
      case CLIMBING -> {
        counter = row.getTransitionDurationMs() - counter;
        phase = DESCENDING;
      }
      default -> {
        // A descent carries on as it was.
      }
    }
    unit.world().getEvents().airToGroundRetriggered(unit, row.name(), phase, counter);
  }
}
