/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import lombok.Builder;
import lombok.Getter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that forces its owner's target onto the parent of the area effect that caused it, for a
 * time, with a buff on the owner for as long. Only an area effect with a parent taunts, and only a
 * character is taunted: any other cause or owner does nothing. The owner's run is made and armed at
 * once.
 *
 * <p>The arming picks one duration and buff. A crown tower that would take the forced object as its
 * target gets the crown tower duration and buff. Otherwise an owner that can attack the forced
 * object gets the valid duration and buff, and one that cannot gets the invalid ones, only when the
 * row names an invalid buff. A run left with no duration finishes at once. A building's reference
 * is forced only while the forced object is within its reach: its sight range out from the object's
 * edge, and no nearer than its minimum range. Each step takes 50 ms off the duration; a building
 * owner has its reach tested each step, its reference forced again while the row allows building
 * retargeting. As the duration runs out, the falloff runs down and, spent, gives the reference up
 * unless the owner is attacking. Every finish removes the valid and invalid buffs from the owner
 * while the row removes its buff on death; the crown tower buff is never removed by name.
 *
 * <p>A building that is not a crown tower, as a Cannon, takes the building owner's steps too; its
 * reference is forced at the arming without the reach test when the forced object is not a
 * building.
 *
 * <p>Whether the owner can attack the forced object reads the object's layer at the arming: in the
 * air, the owner's air attack; on the ground, or in the air only because FORCE_IS_AIR holds it
 * there (a ground unit an uppercut or a knock lifted), its ground attack or no air attack.
 *
 * <p>A unit routing across underground, as a Mighty Miner whose lane switch fires on the step the
 * hero Knight's hit reaches it, is taunted as any unit, and the run's next step lets it go.
 *
 * <p>Refused rather than guessed, as the row is built: the end by a stun and the visual effect. As
 * it starts: a taunted unit that rides on another or carries riders, or that tunnels to its
 * placement or routes across visible, and a forced object not in the battle.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_16_635_13,
    note =
        "Settled line for line: the perform's gates, the forced object the area effect's parent,"
            + " the arming's valid branch, the buff with the forced object as its source, the one"
            + " step that ends it and the buff removed as it finishes; held by the reference"
            + " battle card_GoblinDemolisher, where the Goblin Demolisher's cancelling area"
            + " effect taunts it onto itself for one tick. The crown tower branch, the building's"
            + " reach test, its steps with the building retargeting, and the expiry with the"
            + " reference kept by an attacking tower and given up by a standing one, held by"
            + " ability_hero_knight, where the hero Knight's ability taunts both towers before"
            + " it. A building other than a crown tower taunted onto the hero Knight: a Cannon"
            + " from within its reach and from beyond it (forced at the arming, given up on a"
            + " step out of reach, forced again within it) and an Inferno Tower from within it,"
            + " held by recordings of the game. The arming's invalid branch, the falloff"
            + " on a lost reach, the re-arm and the run ending as its forced object leaves are"
            + " translated but held by no run. A start on a unit routing across underground, a"
            + " Mighty Miner whose lane switch fires on the step the hero Knight's hit reaches"
            + " it: the start and the arming read no pathfinding state and the next step lets it"
            + " go, settled line for line on game client 16.635.13; held by"
            + " taunt_on_switch_step_knight and taunt_on_switch_step_tower, played to the end."
            + " Refused: the end by a stun, the visual effect, a taunted rider or carrier, a unit"
            + " tunnelling to its placement or routing across visible, and a forced object not"
            + " in the battle. A forced object in the air is judged by the owner's air attack unless"
            + " FORCE_IS_AIR holds it there: settled line for line; recorded"
            + " battles where the Goblin Demolisher, lifted by an uppercut, is taunted onto itself"
            + " play on with it, though they do not tell it from the ground rule.")
@Getter
public final class Taunt extends RowAction {

  /** Whether the run ends when the owner loses its reach on the forced object; on by default. */
  private final boolean resetsOnDistance;

  /** Whether the falloff runs down as the duration runs out; on by default. */
  private final boolean resetOnExpiration;

  /** Whether a building owner's reference is forced again each step it reaches the object. */
  private final boolean allowBuildingRetargeting;

  /** How long the run outlasts a lost reach, in milliseconds. */
  private final int falloffDelayMs;

  /** How long the owner is taunted when it can attack the forced object, in milliseconds. */
  private final int validDurationMs;

  /** The buff put on the owner when it can attack the forced object, or null for none. */
  private final String validTargetBuff;

  /** How long the owner is taunted when it cannot attack the forced object, in milliseconds. */
  private final int invalidDurationMs;

  /** The buff put on the owner when it cannot attack the forced object, or null for none. */
  private final String invalidTargetBuff;

  /** How long a crown tower is taunted, in milliseconds. */
  private final int crownTowerDurationMs;

  /** The buff put on a crown tower, or null for none. */
  private final String crownTowerBuff;

  /** Whether the valid and invalid buffs leave the owner as the run finishes; on by default. */
  private final boolean removeBuffOnDeath;

  /**
   * @param row the row's shared columns
   * @param resetsOnDistance whether the run ends when the owner loses its reach
   * @param resetOnExpiration whether the falloff runs down as the duration runs out
   * @param allowBuildingRetargeting whether a building's reference is forced again each step
   * @param falloffDelayMs how long the run outlasts a lost reach
   * @param validDurationMs how long the owner is taunted when it can attack the forced object
   * @param validTargetBuff the buff put on the owner then, or null for none
   * @param invalidDurationMs how long the owner is taunted when it cannot attack it
   * @param invalidTargetBuff the buff put on the owner then, or null for none
   * @param crownTowerDurationMs how long a crown tower is taunted
   * @param crownTowerBuff the buff put on a crown tower, or null for none
   * @param removeBuffOnDeath whether the valid and invalid buffs leave as the run finishes
   */
  @Builder
  public Taunt(
      ActionRow row,
      boolean resetsOnDistance,
      boolean resetOnExpiration,
      boolean allowBuildingRetargeting,
      int falloffDelayMs,
      int validDurationMs,
      String validTargetBuff,
      int invalidDurationMs,
      String invalidTargetBuff,
      int crownTowerDurationMs,
      String crownTowerBuff,
      boolean removeBuffOnDeath) {
    super(row);
    this.resetsOnDistance = resetsOnDistance;
    this.resetOnExpiration = resetOnExpiration;
    this.allowBuildingRetargeting = allowBuildingRetargeting;
    this.falloffDelayMs = falloffDelayMs;
    this.validDurationMs = validDurationMs;
    this.validTargetBuff = validTargetBuff;
    this.invalidDurationMs = invalidDurationMs;
    this.invalidTargetBuff = invalidTargetBuff;
    this.crownTowerDurationMs = crownTowerDurationMs;
    this.crownTowerBuff = crownTowerBuff;
    this.removeBuffOnDeath = removeBuffOnDeath;
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return start(holder, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator) {
    ActionOwner cause = instigator == null ? null : instigator.getOwner();
    ActionOwner forced = cause == null ? null : cause.areaEffectParent();
    if (forced == null || holder.getOwner() == null) {
      return null;
    }
    return holder.getOwner().taunt(this, cause, forced, holder.passPhase());
  }
}
