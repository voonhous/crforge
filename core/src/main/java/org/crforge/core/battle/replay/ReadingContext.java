/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;
import org.crforge.core.battle.replay.ReplayScenario.Refusal;

/**
 * The reading of a {@link ReplayScenario}: its ledger of what became of each scenario field, the
 * refusals a survey meets, and the checks that feed them ({@link #required}, {@link #pin}, {@link
 * #onlyFields}, {@link #refuse}). It holds no tables, no replay format and no game mode: the reader
 * reads each section of the scenario and writes that section's ledger lines and refusals here.
 *
 * <p>The ledger is one live map for the life of the reader: a key keeps the place it was first
 * written at and the text it was last written with, a reading that fails leaves what it wrote, and
 * a second reading adds to it. Outside a survey a refusal is thrown; in a survey ({@link #survey})
 * it is listed and the reading goes on.
 */
final class ReadingContext {

  private final Map<String, String> mapping = new LinkedHashMap<>();

  /** The refusals a survey has met, or null outside a survey, when a refusal is thrown. */
  private List<Refusal> refusals;

  /** What became of each scenario field, in the order they were read. */
  Map<String, String> mapping() {
    return mapping;
  }

  /**
   * Runs a reading as a survey: each refusal is listed instead of thrown, the reading going on. A
   * refusal that leaves nothing to read on with ends the survey and is listed last.
   *
   * @param reading the reading, as outside a survey
   * @return the refusals in the order they were met; empty when the reading maps it all
   */
  List<Refusal> survey(Runnable reading) {
    refusals = new ArrayList<>();
    try {
      reading.run();
    } catch (UnsupportedScenarioException e) {
      refusals.add(new Refusal(e.feature(), e.input()));
    } catch (RuntimeException e) {
      refusals.add(new Refusal(String.valueOf(e.getMessage()), "the reading stops here"));
    }
    List<Refusal> found = refusals;
    refusals = null;
    return found;
  }

  /** Whether a survey is running: a refusal is listed, not thrown. */
  private boolean surveying() {
    return refusals != null;
  }

  /**
   * Reads one command. Outside a survey a command that cannot be read stops the reading. A survey
   * lists it and goes on to the next one: a refusal as it was refused, and an input that cannot be
   * read at all (an {@link IllegalArgumentException}, such as a missing field) under the command,
   * {@code cmd[index]}.
   *
   * @param index the command's place in the scenario's list
   * @param reading the command's reading, given the index
   */
  void readCommand(int index, IntConsumer reading) {
    try {
      reading.accept(index);
    } catch (UnsupportedScenarioException e) {
      // A survey lists a command it cannot read and goes on to the next one.
      if (!surveying()) {
        throw e;
      }
      refusals.add(new Refusal(e.feature(), e.input()));
    } catch (IllegalArgumentException e) {
      if (!surveying()) {
        throw e;
      }
      refusals.add(new Refusal(e.getMessage(), "cmd[" + index + "]"));
    }
  }

  /**
   * Refuses an input: thrown as {@link UnsupportedScenarioException}, or in a survey listed, the
   * reading going on.
   */
  void refuse(String feature, String input) {
    if (!surveying()) {
      throw new UnsupportedScenarioException(feature, input);
    }
    refusals.add(new Refusal(feature, input));
  }

  /** Accepts only the value the mapping was established on. */
  void pin(JsonNode node, String field, String expected) {
    pin(node, field, expected, field);
  }

  void pin(JsonNode node, String field, String expected, String where) {
    JsonNode value = required(node, field);
    if (!value.toString().equals(expected)) {
      refuse(
          "a value of " + where + " other than " + expected + ", which has no production input",
          where + "=" + value);
    }
    mapping.put(where, "pinned: " + expected);
  }

  /** Known field names: some named in a collection and more. */
  static String[] with(Collection<String> names, String... more) {
    List<String> all = new ArrayList<>(List.of(more));
    all.addAll(names);
    return all.toArray(String[]::new);
  }

  /** Refuses a field the mapping does not know. */
  void onlyFields(JsonNode node, String where, String... known) {
    List<String> names = List.of(known);
    for (Iterator<String> it = node.fieldNames(); it.hasNext(); ) {
      String name = it.next();
      if (!names.contains(name)) {
        refuse("the field " + name + ", which has no mapping", where + "." + name);
      }
    }
  }

  static JsonNode required(JsonNode node, String field) {
    JsonNode value = node.get(field);
    if (value == null) {
      throw new IllegalArgumentException("the scenario has no " + field);
    }
    return value;
  }
}
