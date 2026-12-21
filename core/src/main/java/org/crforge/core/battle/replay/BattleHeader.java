/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.Map;

/**
 * A replay's battle header as {@link BattleHeaderReader#read} read it: what the rest of the reading
 * needs of it.
 *
 * @param modeHeader the header values the game mode pins, by field, beyond the defaults: the mode's
 *     own ({@code gmt}, {@code lvlcap} and {@code trail}), or under an event the Ladder header with
 *     the event's game mode type, its id as {@code te} and the mode's {@code tps}; a best-of Duel's
 *     battle takes its game mode type from it
 * @param friendlyLevel the level the kings and towers stand at under the {@value
 *     ReplayScenario#FRIENDLY} card level adjustment, or 0 under any other
 * @param bestOf whether the game mode is a best-of Duel
 * @param clanWar whether the game mode is a clan war Duel, a best-of Duel of {@value
 *     ReplayScenario#WAR_DECK_PICK}
 */
record BattleHeader(
    Map<String, String> modeHeader, int friendlyLevel, boolean bestOf, boolean clanWar) {}
