/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.List;
import org.crforge.core.battle.match.BestOfMatch;

/**
 * A replay's players' data as {@link PlayerDataReader#read} read it: what the rest of the reading
 * needs of it.
 *
 * @param choices how many choices each entry's data lists, one per entry in order
 * @param kingLevels each side's king level, counted from 1, from its player data, in a format that
 *     gives it there; else empty
 * @param excludedEvolutions each side's evolutions excluded from the battle, by row name in the
 *     order its player's data lists them, in a format that reads them ({@link
 *     ReplayFormat#excludedEvolutions}); else empty
 * @param pickableDecks in a best-of Duel, each side's decks it may pick, by index, as its player's
 *     data lists them, or {@link BestOfMatch#ALL_DECKS} where it lists none; else empty
 */
record PlayerData(
    List<Integer> choices,
    List<Integer> kingLevels,
    List<List<String>> excludedEvolutions,
    List<List<Integer>> pickableDecks) {}
