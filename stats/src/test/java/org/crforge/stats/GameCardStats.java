/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.TreeMap;

/**
 * The game's own per-play statistics of a battle, as a reference battle's {@code card_stats.json}
 * holds them, summed per card play: what {@link PlayStatsCheck} holds crforge's stats to.
 *
 * <p>The file holds each side's records, one per card row and variant the side played, in the
 * game's order: the card's name and id, the variant, one counter per statistic type (the list index
 * is the type), and the per-play events, each a statistic type, a cast id and an amount. The game
 * keeps every statistic per card play this way: a play is its side and its cast id, the side's
 * count of card plays before it.
 *
 * <p>Of the game's statistic types the check reads five: damage dealt, units killed, buildings
 * killed (towers included), King tower damage and princess tower damage. Each counter of a record
 * is the sum of its events of the same type; a file in which one of the five is not is refused.
 *
 * @param plays the numbers of each card play the file has an event of, by side and cast id (a play
 *     with events of other types only has numbers of 0)
 * @param tick the battle tick the statistics stand at
 */
record GameCardStats(Map<PlayStatsCheck.Play, PlayStatsCheck.Numbers> plays, int tick) {

  /** The number of statistic types, one counter each in a record. */
  static final int TYPES = 36;

  /** Damage dealt: the hit points and the shield hit points the play's hits took. */
  static final int DAMAGE_DEALT = 1;

  /** Units killed: the kills of targets that are not buildings. */
  static final int UNITS_KILLED = 2;

  /** Buildings killed: the kills of buildings, crown towers included. */
  static final int BUILDINGS_KILLED = 3;

  /** King tower damage. */
  static final int KING_TOWER_DAMAGE = 29;

  /** Princess tower damage. */
  static final int PRINCESS_TOWER_DAMAGE = 30;

  private static final int[] READ = {
    DAMAGE_DEALT, UNITS_KILLED, BUILDINGS_KILLED, KING_TOWER_DAMAGE, PRINCESS_TOWER_DAMAGE
  };

  /**
   * Reads a file's statistics.
   *
   * @param file the parsed {@code card_stats.json}
   * @return its numbers per card play
   * @throws IllegalArgumentException when the file is not of that shape, or a counter the check
   *     reads is not the sum of its record's events
   */
  static GameCardStats read(JsonNode file) {
    JsonNode sides = file.path("sides");
    require(file.path("tick").isInt() && sides.isArray(), "no tick or no sides");
    Map<PlayStatsCheck.Play, long[]> sums = new TreeMap<>();
    for (JsonNode side : sides) {
      require(side.path("side").isInt() && side.path("records").isArray(), "a side of no records");
      int number = side.path("side").asInt();
      for (JsonNode record : side.path("records")) {
        JsonNode counters = record.path("counters");
        require(
            counters.isArray() && counters.size() == TYPES,
            "a record without " + TYPES + " counters");
        long[] ofRecord = new long[TYPES];
        for (JsonNode event : record.path("events")) {
          int type = event.path("type").asInt(-1);
          require(type >= 0 && type < TYPES, "an event of an unknown type " + event.path("type"));
          long amount = event.path("amount").asLong();
          ofRecord[type] += amount;
          PlayStatsCheck.Play play = new PlayStatsCheck.Play(number, event.path("cast_id").asInt());
          sums.computeIfAbsent(play, p -> new long[TYPES])[type] += amount;
        }
        for (int type : READ) {
          require(
              counters.get(type).asLong() == ofRecord[type],
              "the "
                  + record.path("card").asText()
                  + " record's counter of type "
                  + type
                  + " is not the sum of its events");
        }
      }
    }
    Map<PlayStatsCheck.Play, PlayStatsCheck.Numbers> plays = new TreeMap<>();
    sums.forEach(
        (play, s) ->
            plays.put(
                play,
                new PlayStatsCheck.Numbers(
                    s[DAMAGE_DEALT],
                    s[UNITS_KILLED] + s[BUILDINGS_KILLED],
                    s[KING_TOWER_DAMAGE] + s[PRINCESS_TOWER_DAMAGE])));
    return new GameCardStats(plays, file.path("tick").asInt());
  }

  private static void require(boolean condition, String what) {
    if (!condition) {
      throw new IllegalArgumentException("not a card statistics file: " + what);
    }
  }
}
