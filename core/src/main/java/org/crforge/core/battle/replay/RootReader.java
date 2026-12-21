/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;
import static org.crforge.core.battle.replay.ReadingContext.with;
import static org.crforge.core.battle.replay.ReplayScenario.side;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.crforge.core.battle.data.GameTables;

/**
 * The reader of a replay's root, for a {@link ReplayScenario}: everything of the document outside
 * {@code battle} and {@code cmd}. That is the capture block ({@link ReplayCapture}), the seed, the
 * wall clock and the last tick, the events, the root fields the replay format pins, the check of
 * the root's known fields, and the client 17 input summary. It holds the tables, which the capture
 * block is held to, the replay format and the reading's context, which its ledger lines and
 * refusals go to. It holds no command types and no game mode.
 *
 * <p>It is called at two points of {@link ReplayScenario#translate}: {@link #read} first, before
 * anything of the battle is read, and {@link #inputSummary} later, after both sides' accounts are
 * read, because the summary's entries name those accounts. The translation decides when each runs.
 */
final class RootReader {

  /** The client 17 replay's root field summarizing each player's input (inputSummary). */
  private static final String INPUT_SUMMARY = "input_summary";

  /** The game tables, whose data version and content sha a capture block must name. */
  private final GameTables tables;

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it calls this reader.
   */
  private final ReplayFormat format;

  /** The reading's context, which the root's ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * @param tables the game tables the replay is read against
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param context the reading's context, which the root's ledger lines and refusals go to
   */
  RootReader(GameTables tables, ReplayFormat format, ReadingContext context) {
    this.tables = tables;
    this.format = format;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * Reads the replay's root before its battle: the capture block, the seed, the wall clock and the
   * last tick, the events or their pin, the root pins in the format's order, and last the check of
   * the root's known fields.
   *
   * @param scenario the scenario document
   * @return the battle stream's seed
   */
  int read(JsonNode scenario) {
    capture(scenario);
    int seed = required(scenario, "rndSeed").asInt();
    mapping.put("rndSeed", "consumed: BattleWorld.seed, the battle stream's seed");
    mapping.put("time", "carried: the replay's wall clock, no battle input");
    if (scenario.has("endTick")) {
      mapping.put(
          "endTick", "carried: the replay's last tick, where a viewer stops; no battle input");
    }
    if (format.events()) {
      events(scenario);
    } else {
      context.pin(scenario, "evt", "[]");
    }
    format.rootPins().forEach((field, value) -> context.pin(scenario, field, value));
    context.onlyFields(
        scenario,
        "$",
        with(
            format.rootPins().keySet(),
            with(
                format.inputSummary() ? List.of(INPUT_SUMMARY) : List.of(),
                "rndSeed",
                "time",
                "endTick",
                "battle",
                "cmd",
                "evt",
                ReplayCapture.FIELD)));
    return seed;
  }

  /**
   * The replay's capture block ({@link ReplayCapture}), in any format: an object of its fields
   * only, each a string, the client version and the content sha always given. It is no battle
   * input, but it names the data the replay was recorded on: a content sha other than the tables',
   * or a data version other than theirs, is refused, naming both.
   */
  private void capture(JsonNode scenario) {
    JsonNode block = scenario.get(ReplayCapture.FIELD);
    if (block == null) {
      return;
    }
    mapping.put(
        ReplayCapture.FIELD,
        "checked: the data the replay was recorded on, as the tool that saved it names it (client"
            + " version, data version, content sha, capture time); its content sha and data version"
            + " must be the tables', and it is no battle input");
    if (!block.isObject()) {
      context.refuse("a capture block that is not an object", ReplayCapture.FIELD + "=" + block);
      return;
    }
    context.onlyFields(block, ReplayCapture.FIELD, ReplayCapture.FIELDS.toArray(String[]::new));
    for (String field : ReplayCapture.FIELDS) {
      JsonNode value = block.get(field);
      if (value != null && !value.isTextual()) {
        context.refuse(
            "a capture block field that is not a string",
            ReplayCapture.FIELD + "." + field + "=" + value);
      }
    }
    for (String field : List.of(ReplayCapture.CLIENT_VERSION, ReplayCapture.CONTENT_SHA)) {
      if (block.get(field) == null) {
        context.refuse("a capture block that names no " + field, ReplayCapture.FIELD + "." + field);
      }
    }
    Optional<ReplayCapture> named = ReplayCapture.of(scenario);
    if (named.isEmpty()) {
      return;
    }
    ReplayCapture capture = named.get();
    String input;
    if (!capture.contentSha().equals(tables.contentSha())) {
      input = ReplayCapture.CONTENT_SHA + "=" + capture.contentSha();
    } else if (capture.contentVersion() != null
        && !capture.contentVersion().equals(tables.version())) {
      input = ReplayCapture.CONTENT_VERSION + "=" + capture.contentVersion();
    } else {
      return;
    }
    context.refuse(
        "a replay recorded on "
            + capture.recordedOn()
            + ", read against the game tables of data version "
            + tables.version()
            + " (content sha "
            + tables.contentSha()
            + ")",
        ReplayCapture.FIELD + "." + input);
  }

  /**
   * Reads the client 17 input summary, when the replay carries one: a list with at most one entry
   * per side, each naming the side's account ({@code idHi}, {@code idLo}) and, optionally, whether
   * the player dragged a card during the battle ({@code had_any_drags}). Generated battles carry it
   * empty, the game's replays one entry per player (one entry only in 32 of 19,505 replays of
   * 17.456.261206). It is the client's account of how a player gave input, not a command, so the
   * battle takes nothing from it: the game played 200 of those replays to the same trace with the
   * list emptied, and with every entry's {@code had_any_drags} turned and the two entries swapped.
   * Any other shape or field is refused.
   *
   * @param scenario the replay
   * @param accounts each side's account, high and low word
   */
  void inputSummary(JsonNode scenario, List<int[]> accounts) {
    JsonNode summary = scenario.get(INPUT_SUMMARY);
    if (summary == null) {
      return;
    }
    if (!summary.isArray()) {
      context.refuse("an input summary that is not a list", INPUT_SUMMARY + "=" + summary);
      return;
    }
    boolean[] named = new boolean[2];
    for (int i = 0; i < summary.size(); i++) {
      String field = INPUT_SUMMARY + "[" + i + "]";
      JsonNode entry = summary.get(i);
      if (!entry.isObject() || !entry.has("idHi") || !entry.has("idLo")) {
        context.refuse("an input summary entry that names no account", field + "=" + entry);
        continue;
      }
      context.onlyFields(entry, field, "idHi", "idLo", "had_any_drags");
      if (entry.has("had_any_drags") && !entry.get("had_any_drags").isBoolean()) {
        context.refuse(
            "an input summary entry whose had_any_drags is no boolean", field + ".had_any_drags");
      }
      int side;
      try {
        side = side(entry, field, accounts);
      } catch (IllegalArgumentException e) {
        context.refuse("an input summary entry naming neither side's account", field);
        continue;
      }
      if (named[side]) {
        context.refuse("two input summary entries of one side", field);
      }
      named[side] = true;
    }
    mapping.put(
        INPUT_SUMMARY,
        "carried: each player's account and had_any_drags, at most one entry per side; how the"
            + " player gave input, no battle input");
  }

  /**
   * The replay's events, in a format that carries them: each of a known event type, with only an
   * event's fields. They are what the players' clients showed, not commands, and give the battle no
   * input.
   */
  private void events(JsonNode scenario) {
    int index = 0;
    for (JsonNode event : required(scenario, "evt")) {
      String field = "evt[" + index + "]";
      context.onlyFields(event, field, ReplayFormat.EVENT_FIELDS.toArray(String[]::new));
      JsonNode type = required(event, "type");
      if (!type.isInt() || !ReplayFormat.EVENT_TYPES.contains(type.asInt())) {
        context.refuse(
            "an event of a type other than "
                + ReplayFormat.EVENT_TYPES.stream().sorted().toList()
                + ", whose effect on the battle is not established",
            field + ".type=" + type);
      }
      index++;
    }
    mapping.put(
        "evt",
        "carried: the replay's events, each of type "
            + ReplayFormat.EVENT_TYPES.stream().sorted().toList()
            + " with the fields "
            + ReplayFormat.EVENT_FIELDS.stream().sorted().toList()
            + "; no battle input, any other type unsupported");
  }
}
