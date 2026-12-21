/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.List;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * One side's deck as {@link DeckReader#read} read it: what the rest of the reading needs of it.
 *
 * @param cards the deck's cards, by row name in the scenario's order; in a best-of Duel its four
 *     decks of eight, deck after deck
 * @param levels each card's level, counted from 1, as the scenario gives it, or under the {@value
 *     ReplayScenario#FRIENDLY} card level adjustment as the game sets it; not raised by a card
 *     level minimum ({@link DeckReader#raise})
 * @param slotFlags each card's slot flags: the evolution slot's and the hero slot's bits
 * @param towers the side's towers, at the levels the scenario gives, or as the {@value
 *     ReplayScenario#FRIENDLY} adjustment sets them
 * @param pickDeck in a best-of Duel, the cards of its four decks as the deck pick reads them
 *     ({@link DeckReader#bestOfDeck}); else empty
 */
record Deck(
    List<String> cards,
    int[] levels,
    int[] slotFlags,
    Standard1v1Battle.Towers towers,
    List<String> pickDeck) {}
