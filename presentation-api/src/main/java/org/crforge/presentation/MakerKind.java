/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

/**
 * How the battle made a character outside a card play, told by {@link MakerFrame#kind}. A later
 * minor version of the API may add a kind; a plugin should treat one it does not know as made by
 * the battle in a way it does not show.
 */
public enum MakerKind {
  /**
   * Not made by the battle as one of the kinds below: a card play's unit (told by {@link
   * CardPlayFrame#unitIds}), a placement, a tower, any entity that is not a character, a character
   * made before the plugin followed the battle, and a frame built without a maker.
   */
  NONE,

  /**
   * An object's own spawner: a character's or building's, its row's spawn character, each firing a
   * batch (the Witch's Skeletons, a Tombstone's); or an area effect's, its row's spawn character
   * over its life, one at a time (the Graveyard's Skeletons). The maker is the spawner.
   */
  SPAWN,

  /** A buff's spawner, firing on the character that carries the buff: the maker is the carrier. */
  BUFF_SPAWN,

  /**
   * A rider its carrier's row attaches ({@code SpawnAttach}), made as the carrier enters the
   * deploying state: the maker is the carrier, as {@link EntityFrame#carrierId} also tells.
   */
  RIDER,

  /**
   * A dying object's death spawn: its row's death spawn character, then its second death spawn
   * row's, each row a batch of its own. The maker is the dying object.
   */
  DEATH_SPAWN,

  /** The death spawn of a buff the maker carried as it died. */
  BUFF_DEATH_SPAWN,

  /**
   * An action's spawn: a spawn row an object runs (on its start, an attack, a death or a timer), a
   * guard's spawn, a Goblin Hut's life state, a summon run on an area effect. The maker is the
   * object the action ran on: a character, building, area effect or projectile, or an object the
   * battle runs a row from that no frame shows.
   */
  ACTION,

  /** The character a unit's ability leaves on its spot as it fires: the maker is the unit. */
  ABILITY,

  /** A projectile's impact spawn (the Goblin Barrel's Goblins): the maker is the projectile. */
  IMPACT,

  /** A Clone's copy of a unit: the maker is the Clone's area effect. */
  CLONE,

  /**
   * The object a unit that surfaced is morphed into (the Goblin Drill): the maker is that unit,
   * which leaves.
   */
  MORPH
}
