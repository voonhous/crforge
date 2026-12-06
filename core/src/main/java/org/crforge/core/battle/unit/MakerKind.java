/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

/**
 * What made a character outside a card play, as the battle tells its observers ({@link
 * WorldObserver#characterMade}). It changes nothing the battle computes.
 */
public enum MakerKind {
  /**
   * An object's own spawner: a character's or building's (its row's spawn character, each firing a
   * batch), or an area effect's (its row's spawn character over its life, the Graveyard's).
   */
  SPAWN,

  /** A buff's spawner, firing on the character that carries the buff, its maker. */
  BUFF_SPAWN,

  /** A rider its carrier's row attaches, made as the carrier enters the deploying state. */
  RIDER,

  /** A dying object's death spawn: its row's death spawn character, and its second row's. */
  DEATH_SPAWN,

  /** The death spawn of a buff its maker carried as it died. */
  BUFF_DEATH_SPAWN,

  /**
   * An action's spawn: a spawn row run by its owner, a guard's spawn, a Goblin Hut's life state or
   * a summon run on an area effect. Its maker is the action's owner.
   */
  ACTION,

  /** The character a unit's ability leaves on its spot as it fires. */
  ABILITY,

  /** A projectile's impact spawn. */
  IMPACT,

  /** A Clone's copy of a unit; its maker is the Clone's area effect. */
  CLONE,

  /** The object a unit that surfaced is morphed into; its maker is that unit. */
  MORPH
}
