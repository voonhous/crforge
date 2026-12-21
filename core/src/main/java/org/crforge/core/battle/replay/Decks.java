/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.List;

/**
 * Both sides' decks as the commands read them ({@link CommandReader#command}): built once, after
 * both sides' decks and avatars are read and the card level minimum has raised the levels, from the
 * lists the translation holds, side 0 first. A command finds its side by the account and its card
 * in that side's deck.
 *
 * @param cards each side's cards, by row name in the scenario's order; in a best-of Duel its four
 *     decks of eight, deck after deck ({@link Deck#cards})
 * @param levels each side's card levels by deck index as the scenario gives them ({@link
 *     Deck#levels})
 * @param raisedLevels each side's card levels by deck index raised by the card level minimum
 *     ({@link DeckReader#raise})
 * @param slotFlags each side's card slot flags by deck index ({@link Deck#slotFlags})
 * @param accounts each side's account id, its high and low word ({@link AvatarReader#read})
 * @param bestOf whether the game mode is a best-of Duel ({@link BattleHeader#bestOf}): a deck pick
 *     is read, and a play's item carries its card's index in the deck of eight that holds it
 */
record Decks(
    List<List<String>> cards,
    List<int[]> levels,
    List<int[]> raisedLevels,
    List<int[]> slotFlags,
    List<int[]> accounts,
    boolean bestOf) {}
