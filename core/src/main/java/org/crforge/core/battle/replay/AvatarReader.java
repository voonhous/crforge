/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;
import static org.crforge.core.battle.replay.ReplayScenario.AVATAR_ARENA_CARRIED;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import java.util.List;
import java.util.Map;

/**
 * The reader of a replay's avatars ({@code battle.avatarN}), for a {@link ReplayScenario}: each
 * side's account id and arena, the format's avatar pins and the avatar's known and carried fields.
 * It holds the replay format, the rows the data ids name (the arena's) and the reading's context,
 * which its ledger lines and refusals go to.
 *
 * <p>It is called for each side right after that side's deck ({@link DeckReader#read}), side 0
 * first.
 */
final class AvatarReader {

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it calls this reader.
   */
  private final ReplayFormat format;

  /** The rows the scenario's data ids name ({@link ReplayRows}): the arena's. */
  private final ReplayRows replayRows;

  /** The reading's context, which the avatars' ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the avatars' ledger lines and refusals go to
   */
  AvatarReader(ReplayFormat format, ReplayRows replayRows, ReadingContext context) {
    this.format = format;
    this.replayRows = replayRows;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * Reads one side's avatar ({@link #avatar}).
   *
   * @param battle the scenario's {@code battle}
   * @param side the side, 0 or 1
   * @param arenas the sides' arenas read so far, to which this avatar's is added
   * @return its account id, high word then low word
   */
  int[] read(JsonNode battle, int side, List<String> arenas) {
    return avatar(required(battle, "avatar" + side), side, arenas);
  }

  /**
   * An avatar.
   *
   * @param arenas the sides' arenas read so far, to which this avatar's is added
   * @return its account id, high word then low word
   */
  private int[] avatar(JsonNode avatar, int side, List<String> arenas) {
    String field = "battle.avatar" + side;
    // In a replay read by 14.593.1's fields the king tower is created at the summoner level of the
    // avatar's exp level; only the first exp level, whose king level is KING_LEVEL, has a
    // production input. A generated case's king does not follow the exp level
    // (GENERATED_KING_LEVEL). A format whose king level is in the player data has no exp level
    // pinned.
    format.avatarPins().forEach((name, value) -> context.pin(avatar, name, value));
    arenas.add(replayRows.arena(required(avatar, "arena").asInt(), field + ".arena"));
    context.onlyFields(
        avatar,
        field,
        with(
            format.avatarCarried().keySet(),
            "accountID.hi",
            "accountID.lo",
            "expLevel",
            "name",
            "arena",
            "npc"));
    mapping.put(
        "battle.avatarN.accountID.hi/lo",
        "consumed: names the side of a command; the low word is the player's word that joins its"
            + " deck shuffle's draw"
            + (format.accountHighOptional()
                ? "; a high word left out is 0, as the side's commands give it"
                : ""));
    mapping.put("battle.avatarN.name", "carried: presentation");
    mapping.put("battle.avatarN.arena", AVATAR_ARENA_CARRIED);
    format
        .avatarCarried()
        .forEach((name, what) -> mapping.put("battle.avatarN." + name, "carried: " + what));
    JsonNode high =
        format.accountHighOptional() && !avatar.has("accountID.hi")
            ? IntNode.valueOf(0)
            : required(avatar, "accountID.hi");
    return new int[] {high.asInt(), required(avatar, "accountID.lo").asInt()};
  }
}
