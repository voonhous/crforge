/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

/**
 * A character's dash timers as the battle holds them after a tick, in milliseconds. Each is the
 * battle's own counter, read as it stands, not a time worked out from the dash's moments: a buff
 * that scales a step scales what it takes off, and a timer the battle clears or reloads shows so.
 *
 * @param windupMs the dash wind-up timer of the character's targeting component. Its targeting
 *     visit, with the reference in dash range, loads it with the row's {@code DashCooldown} from a
 *     timer at or under 0 ({@link DashMoment#WINDUP_STARTED}) and takes the step off it, which a
 *     buff scales; the dash starts on the visit it reaches 0. A reference lost, out of reach or a
 *     {@code NO_DASH} tag clears it to 0 before the dash. At the start a row with a {@code
 *     DashLandingTime} leaves it at 0, and a row without one (the Bandit, the Boss Bandit) reloads
 *     it to its {@code DashCooldown}, which shows on the start's frame only: each targeting visit
 *     while the character is {@code DASHING} (or jumping) clears it to 0, so the wind-up after a
 *     dash starts from 0 again. 0 for none
 * @param flightTimeLeftMs the dash time of the character's movement component, for a row with a
 *     {@code DashConstantTime} (the Mega Knight): loaded with it as the dash starts and 50 less
 *     after each of the dash's movement visits, unscaled, so a dash that runs its whole time tells
 *     it from the constant time down to 0 and at -50 on the landing's frame. A dash hit on a
 *     building sets it to 0. The battle keeps the last value after the landing until the next dash
 *     loads it, so it is the flight time left only while the state is {@code DASHING} and no
 *     landing hold runs. 0 for a row without a constant time, whose dash runs until it is near its
 *     node, and for a character that has not dashed
 * @param landingHoldMs the landing hold of a row with a {@code DashLandingTime}: loaded with 50 as
 *     the dash lands, and 50 more on each state visit, the landing tick's own included, so the
 *     landing's frame tells 100; back to 0 on the visit it reaches the landing time, which releases
 *     the character to {@code MOVING}. The character stays {@code DASHING} while it is above 0. 0
 *     for none, and for a row without a landing time
 */
public record DashTimerFrame(int windupMs, int flightTimeLeftMs, int landingHoldMs) {

  /** No dash timer: anything but a character, and a frame built without them. */
  public static final DashTimerFrame NONE = new DashTimerFrame(0, 0, 0);
}
