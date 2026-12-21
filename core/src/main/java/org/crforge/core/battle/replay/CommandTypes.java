/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.crforge.core.battle.data.GameVersions;

/**
 * The command type numbers of one data version's replays: which {@code ct} is a card play, which an
 * ability command and which a best-of Duel's deck pick. The numbers are a protocol detail of each
 * game version, so a version is listed here only once its replays have established them; the
 * commands of any other version are reported unsupported rather than read by another version's
 * numbers.
 *
 * @param dataVersion the data version, as the game tables name it ({@code GameTables.version()})
 * @param play the command type of a card play
 * @param ability the command type of an ability command, the tap on a champion's button
 * @param deckPick the command type of a deck pick, a best-of Duel player's pick of one of its four
 *     decks before a round, or {@link #NONE} where no Duel of the version has established it
 */
public record CommandTypes(String dataVersion, int play, int ability, int deckPick) {

  /** No command type: the version's replays have not established one. */
  public static final int NONE = -1;

  /**
   * The command types of a version with no deck pick established.
   *
   * @param dataVersion the data version
   * @param play the command type of a card play
   * @param ability the command type of an ability command
   */
  public CommandTypes(String dataVersion, int play, int ability) {
    this(dataVersion, play, ability, NONE);
  }

  /**
   * The command types of each data version whose replays have established them. The numbers are the
   * game client's: client 16.402.17's replays of data version 16.402.18 established them for every
   * data version that client runs ({@link GameVersions#CLIENT_16_402_17_DATA}), and clients
   * 16.635.1 and 16.635.13 keep them for every data version 16.635.13 runs ({@link
   * GameVersions#CLIENT_16_635_13_DATA}).
   */
  private static final Map<String, CommandTypes> BY_VERSION = byVersion();

  /** The table of {@link #BY_VERSION}. */
  private static Map<String, CommandTypes> byVersion() {
    Map<String, CommandTypes> byVersion = new HashMap<>();
    byVersion.put(
        GameVersions.DATA_14_593_1, new CommandTypes(GameVersions.DATA_14_593_1, 124, 178));
    // Client 16.402.17 numbers its commands anew: 124 and 178 are no longer a play and an ability
    // command, and are refused in its replays.
    for (String version : GameVersions.CLIENT_16_402_17_DATA) {
      byVersion.put(version, new CommandTypes(version, 153, 189));
    }
    // Client 16.635.1 builds a replay's command from its type as 16.402.17 does: 153 is the card
    // play, the command that reads the play's position (px, py), side (sid) and item (sel), and 189
    // the ability command, the one that reads the character it is given for (cgid); 124 and 178
    // build no command. The types it adds name neither a play nor an ability command, and are
    // refused like any type not mapped here. Client 16.635.13 numbers them as 16.635.1 does.
    // In client 17.456.261206, 15 is a best-of Duel's deck pick, whose field didx gives the index
    // of
    // the deck picked: Duels recorded on data version 17.456.261213 established it for every data
    // version the client runs.
    for (String version : GameVersions.BATTLE_DATA) {
      byVersion.put(
          version,
          new CommandTypes(
              version, 153, 189, GameVersions.CLIENT_17_456_DATA.contains(version) ? 15 : NONE));
    }
    return Map.copyOf(byVersion);
  }

  /**
   * The command types of a data version.
   *
   * @param dataVersion the data version, or null
   * @return its command types, or empty when they are not established
   */
  public static Optional<CommandTypes> of(String dataVersion) {
    return dataVersion == null
        ? Optional.empty()
        : Optional.ofNullable(BY_VERSION.get(dataVersion));
  }

  /**
   * What a command type is in this version.
   *
   * @return "a card play", "an ability command", "a deck pick", or null for a type this version
   *     does not map
   */
  public String describe(int type) {
    if (type == play) {
      return "a card play";
    }
    if (type == ability) {
      return "an ability command";
    }
    if (deckPick != NONE && type == deckPick) {
      return "a deck pick";
    }
    return null;
  }
}
