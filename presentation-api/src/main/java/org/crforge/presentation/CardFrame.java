/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

/**
 * One card of a hand, or the next card, at a tick.
 *
 * @param name the card row name, empty for {@link #NONE}
 * @param cost its own row's cost in whole elixir, which need not be what a play of it spends: a
 *     Mirror's play adds the card it repeats, and an evolved, hero or variant play costs its own
 *     row or option
 * @param level the level its side plays it at, counted from 1 across all rarities
 * @param pending whether it was played through the session's commands, from the screen or by a
 *     model playing its side, and waits for its play to run; a replay's queued plays never show it
 * @param available whether it can be selected now; never for the next card, which is not in hand
 * @param evolutionCount the king's count for an evolution slot's card, 0 for any other: its plays
 *     since its last evolved or hero play, up to its need
 * @param evolutionNeed the count its evolved row asks for (its DarkElixirCost), 0 for a card
 *     outside an evolution slot or without an evolved row. A card in both an evolution slot and the
 *     hero slot tells it too, from API 1.11 (0 before). crforge plays such a card as its hero form
 *     while its count is short, and that play resets the count, so its count stays 0 below the need
 * @param evolved whether its next play is evolved
 * @param hero whether its next play is its hero form ({@link CardForm#HERO}): the card item its
 *     side builds for its deck index carries the hero field, as a card in its deck's hero slot does
 *     whenever its next play is not evolved (a card in both an evolution slot and the hero slot
 *     plays evolved once its count is reached, and hero otherwise). Never with {@link #evolved};
 *     false for {@link #NONE} and for a frame built without it
 */
public record CardFrame(
    String name,
    int cost,
    int level,
    boolean pending,
    boolean available,
    int evolutionCount,
    int evolutionNeed,
    boolean evolved,
    boolean hero) {

  /** No card: an empty hand slot, or no next card. */
  public static final CardFrame NONE = new CardFrame("", 0, 0, false, false, 0, 0, false, false);
}
