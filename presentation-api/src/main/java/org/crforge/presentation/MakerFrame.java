/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

/**
 * What made a character outside a card play, and its place in the batch made with it, as the battle
 * made it. It is held for the character's life.
 *
 * <p>A batch is what one making makes at once: one firing of a spawner, one death spawn row, one
 * spawn row's run, one impact, a carrier's riders. A making of a single character, a buff's spawn,
 * an ability's, a Clone's copy or a morph, is a batch of one. An area effect's spawner makes one
 * character at a time over its life: its batch is that life, the index the character's number among
 * the spawns the life holds and the count how many it holds.
 *
 * @param id the {@link EntityFrame#id} of the maker. The maker may have left the battle, as a dying
 *     object or a projectile that landed has, and an object the battle runs a row from may never
 *     stand in a frame; {@link #NO_MAKER} for {@link #NONE}
 * @param name the maker's row name, as its {@link EntityFrame#name} (for an object no frame shows,
 *     the name the battle gives it); empty for {@link #NONE}
 * @param kind how the maker made the character
 * @param index the character's index in its batch, from 0, in the order the batch was made: its
 *     place on a spawner's ring or in an impact's formation; 0 for {@link #NONE}
 * @param count how many characters its batch makes; 0 for {@link #NONE}
 * @param row the game-table row the making ran, beyond the maker's own row: for {@link
 *     MakerKind#ACTION}, the action row the maker ran, a spawn row ({@code ActionSpawn}, {@code
 *     ActionSpawnToLocation}) or a guard spawn row, by its name in the actions table; for {@link
 *     MakerKind#BUFF_SPAWN} and {@link MakerKind#BUFF_DEATH_SPAWN}, the buff's row name (the maker
 *     is the buff's carrier). Empty for any other kind, for an {@link MakerKind#ACTION} making
 *     whose run the battle core does not hand its row to the spawn (a Goblin Hut's life state, a
 *     summon on an area effect), for {@link #NONE} and for a frame built without it
 */
public record MakerFrame(int id, String name, MakerKind kind, int index, int count, String row) {

  /** The maker id of {@link #NONE}. No entity of a battle has this id. */
  public static final int NO_MAKER = -1;

  /**
   * No maker told: a card play's unit, a placement, a tower, an entity that is not a character, a
   * character made before the plugin followed the battle, and a frame built without one.
   */
  public static final MakerFrame NONE = new MakerFrame(NO_MAKER, "", MakerKind.NONE, 0, 0, "");

  public MakerFrame {
    java.util.Objects.requireNonNull(name, "name; empty stands for none");
    java.util.Objects.requireNonNull(kind, "kind; MakerKind.NONE stands for none");
    java.util.Objects.requireNonNull(row, "row; empty stands for none");
  }
}
