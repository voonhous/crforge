/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.spawn;

/**
 * The card play an object of the battle traces back to, as the game keeps it on every object: four
 * values the play writes on what it makes, which every object then hands on to the objects it makes
 * at their creation.
 *
 * <ul>
 *   <li>the deck slot: the index of the deck card the play was made from (a Mirror's own slot for a
 *       Mirror's play);
 *   <li>the cast id: the playing side's count of card plays before this one, each side counting
 *       from 0; a Mirror is a play of its own, an ability is not a play;
 *   <li>the variant: the play's evolution field, 1 for an evolved play, 2 for a hero play, else 0;
 *   <li>the card id: the id the game gives a card row, its table's number times a million plus its
 *       index in the table. A play's characters and area effects carry the row the play is placed
 *       as (an evolved or hero play's own row, the card a Mirror repeats, the option a variant card
 *       is played as); the projectiles its cast throws carry the deck card the play was made from
 *       (the base card of an evolved or hero play, the Mirror for a Mirror's play).
 * </ul>
 *
 * <p>An object no play made, such as a tower, a tower's shot or an object made for the enemy side
 * by a buff's death spawn, carries {@link #NO_PLAY}. An object made by a path whose identity the
 * battle core does not model carries {@link #NOT_MODELLED}, which is never a game value: a reader
 * that needs the identity refuses it.
 *
 * <p>The cast id is also what a cast-specific buff row matches its instances by. A battle in which
 * such a buff is applied from an object whose identity reached it through a creation path no
 * reference battle holds a cast-specific buff on is refused: {@link #castBuffsHeld()} is false for
 * such an identity and for every identity handed on from it.
 *
 * <p>Outside a match, and for a unit placed without a play, the battle hands out a cast id of its
 * own below -1 that no other play or placement shares, with no deck slot; that numbering has no
 * counterpart in the game.
 *
 * @param deckSlot the deck slot, or -1 for none
 * @param castId the cast id, or -1 for none
 * @param variant the variant: 0, 1 or 2
 * @param cardId the card row's id, or -1 for none
 * @param castBuffsHeld whether a cast-specific buff applied from an object of this identity is held
 *     by a reference battle; the game has no such value
 */
public record PlayIdentity(
    int deckSlot, int castId, int variant, int cardId, boolean castBuffsHeld) {

  /**
   * The identity of an object no card play made. No reference battle holds a cast-specific buff
   * applied from such an object.
   */
  public static final PlayIdentity NO_PLAY = new PlayIdentity(-1, -1, 0, -1, false);

  /**
   * The identity of an object made by a path that carries none here: its cast id is {@link
   * SpawnHost#UNMODELLED_CAST_ID}, and so is every other value.
   */
  public static final PlayIdentity NOT_MODELLED =
      new PlayIdentity(
          SpawnHost.UNMODELLED_CAST_ID,
          SpawnHost.UNMODELLED_CAST_ID,
          SpawnHost.UNMODELLED_CAST_ID,
          SpawnHost.UNMODELLED_CAST_ID,
          false);

  /**
   * An identity a card play or a placement writes, whose cast-specific buffs reference battles
   * hold.
   *
   * @param deckSlot the deck slot, or -1 for none
   * @param castId the cast id, or -1 for none
   * @param variant the variant: 0, 1 or 2
   * @param cardId the card row's id, or -1 for none
   */
  public PlayIdentity(int deckSlot, int castId, int variant, int cardId) {
    this(deckSlot, castId, variant, cardId, true);
  }

  /** Whether the identity is modelled: false only for {@link #NOT_MODELLED}. */
  public boolean modelled() {
    return castId != SpawnHost.UNMODELLED_CAST_ID;
  }

  /**
   * The same play with another card id, as a play's cast projectiles carry its deck card's row.
   *
   * @param id the card id
   */
  public PlayIdentity withCardId(int id) {
    return new PlayIdentity(deckSlot, castId, variant, id, castBuffsHeld);
  }

  /**
   * The same identity handed on through a creation path no reference battle holds a cast-specific
   * buff on.
   */
  public PlayIdentity castBuffsUnheld() {
    return castBuffsHeld ? new PlayIdentity(deckSlot, castId, variant, cardId, false) : this;
  }
}
