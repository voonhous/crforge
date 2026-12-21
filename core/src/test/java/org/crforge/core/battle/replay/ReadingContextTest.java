/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * The reading context alone, on hand-written JSON: a refusal thrown outside a survey and listed in
 * one, the pinned values, the unknown fields, the required fields, a command a survey goes past,
 * and the ledger's order. The texts are the context's own words.
 */
class ReadingContextTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static JsonNode json(String text) {
    try {
      return MAPPER.readTree(text);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  /** A refusal of a value other than the one a field is pinned to. */
  private static ReplayScenario.Refusal pinned(String where, String expected, String value) {
    return new ReplayScenario.Refusal(
        "a value of " + where + " other than " + expected + ", which has no production input",
        where + "=" + value);
  }

  /** A refusal of a field the mapping does not know. */
  private static ReplayScenario.Refusal unknown(String where, String name) {
    return new ReplayScenario.Refusal(
        "the field " + name + ", which has no mapping", where + "." + name);
  }

  @Test
  void aRefusalIsThrownOutsideASurveyAndListedInOneInOrder() {
    ReadingContext context = new ReadingContext();

    assertThatThrownBy(() -> context.refuse("a first feature", "a=1"))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo("a first feature");
              assertThat(e.input()).isEqualTo("a=1");
            });

    assertThat(
            context.survey(
                () -> {
                  context.refuse("a first feature", "a=1");
                  context.refuse("a second feature", "b=2");
                }))
        .containsExactly(
            new ReplayScenario.Refusal("a first feature", "a=1"),
            new ReplayScenario.Refusal("a second feature", "b=2"));
  }

  @Test
  void aSurveyThatMeetsNoRefusalListsNone() {
    ReadingContext context = new ReadingContext();

    assertThat(context.survey(() -> context.pin(json("{\"hm\":false}"), "hm", "false"))).isEmpty();
  }

  @Test
  void pinWritesItsLedgerLineAndRefusesAnyOtherValue() {
    ReadingContext context = new ReadingContext();
    JsonNode node = json("{\"gmt\":1,\"te\":-1,\"lvlcap\":3}");

    context.pin(node, "gmt", "1");
    context.pin(node, "te", "-1", "battle.te");

    assertThat(context.mapping())
        .containsExactly(Map.entry("gmt", "pinned: 1"), Map.entry("battle.te", "pinned: -1"));

    // Outside a survey the wrong value stops the reading before its ledger line is written.
    assertThatThrownBy(() -> context.pin(node, "lvlcap", "0"))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              ReplayScenario.Refusal expected = pinned("lvlcap", "0", "3");
              assertThat(e.feature()).isEqualTo(expected.feature());
              assertThat(e.input()).isEqualTo(expected.input());
            });
    assertThat(context.mapping()).doesNotContainKey("lvlcap");

    // In a survey it is listed, and the reading writes the line and goes on.
    assertThat(context.survey(() -> context.pin(node, "lvlcap", "0", "battle.lvlcap")))
        .containsExactly(pinned("battle.lvlcap", "0", "3"));
    assertThat(context.mapping()).containsEntry("battle.lvlcap", "pinned: 0");
  }

  @Test
  void pinOfAMissingFieldThrowsAsRequiredDoes() {
    ReadingContext context = new ReadingContext();

    assertThatThrownBy(() -> context.pin(json("{}"), "hm", "false"))
        .isExactlyInstanceOf(IllegalArgumentException.class)
        .hasMessage("the scenario has no hm");
    assertThat(context.mapping()).isEmpty();
  }

  @Test
  void onlyFieldsRefusesEachUnknownFieldWithItsPath() {
    ReadingContext context = new ReadingContext();
    JsonNode node = json("{\"zz\":1,\"sp\":[],\"yy\":2,\"sc\":[]}");

    context.onlyFields(json("{\"sp\":[],\"sc\":[]}"), "battle.deck0", "sp", "sc");
    assertThatThrownBy(() -> context.onlyFields(node, "battle.deck0", "sp", "sc"))
        .isInstanceOfSatisfying(
            UnsupportedScenarioException.class,
            e -> {
              assertThat(e.feature()).isEqualTo(unknown("battle.deck0", "zz").feature());
              assertThat(e.input()).isEqualTo(unknown("battle.deck0", "zz").input());
            });

    // In a survey every unknown field is listed, in the document's order.
    assertThat(context.survey(() -> context.onlyFields(node, "battle.deck0", "sp", "sc")))
        .containsExactly(unknown("battle.deck0", "zz"), unknown("battle.deck0", "yy"));
  }

  @Test
  void withNamesTheGivenFieldsThenTheCollection() {
    assertThat(ReadingContext.with(List.of("c", "d"), "a", "b"))
        .containsExactly("a", "b", "c", "d");
  }

  @Test
  void requiredGivesAFieldAndThrowsOnAMissingOneInASurveyToo() {
    ReadingContext context = new ReadingContext();
    JsonNode node = json("{\"rndSeed\":7}");

    assertThat(ReadingContext.required(node, "rndSeed").asInt()).isEqualTo(7);
    assertThatThrownBy(() -> ReadingContext.required(node, "cmd"))
        .isExactlyInstanceOf(IllegalArgumentException.class)
        .hasMessage("the scenario has no cmd");

    // It is no refusal: it ends a survey, listed last.
    assertThat(
            context.survey(
                () -> {
                  context.refuse("a first feature", "a=1");
                  ReadingContext.required(node, "cmd");
                  context.refuse("never met", "b=2");
                }))
        .containsExactly(
            new ReplayScenario.Refusal("a first feature", "a=1"),
            new ReplayScenario.Refusal("the scenario has no cmd", "the reading stops here"));
  }

  @Test
  void aSurveyListsACommandItCannotReadAndGoesOn() {
    ReadingContext context = new ReadingContext();
    JsonNode command = json("{\"ct\":1}");

    List<ReplayScenario.Refusal> found =
        context.survey(
            () -> {
              context.readCommand(0, i -> context.refuse("a command type", "cmd[" + i + "].ct=1"));
              context.readCommand(1, i -> ReadingContext.required(command, "c"));
              context.readCommand(2, i -> context.mapping().put("cmd[i].ct", "read"));
            });

    assertThat(found)
        .containsExactly(
            new ReplayScenario.Refusal("a command type", "cmd[0].ct=1"),
            new ReplayScenario.Refusal("the scenario has no c", "cmd[1]"));
    assertThat(context.mapping()).containsEntry("cmd[i].ct", "read");
  }

  @Test
  void outsideASurveyACommandThatCannotBeReadStopsTheReading() {
    ReadingContext context = new ReadingContext();
    JsonNode command = json("{\"ct\":1}");

    assertThatThrownBy(() -> context.readCommand(0, i -> context.refuse("a command type", "ct=1")))
        .isExactlyInstanceOf(UnsupportedScenarioException.class);
    assertThatThrownBy(() -> context.readCommand(1, i -> ReadingContext.required(command, "c")))
        .isExactlyInstanceOf(IllegalArgumentException.class)
        .hasMessage("the scenario has no c");
  }

  @Test
  void theLedgerKeepsAKeysFirstPlaceAndLastTextAndStaysOneMap() {
    ReadingContext context = new ReadingContext();
    Map<String, String> ledger = context.mapping();

    context.pin(json("{\"t\":0}"), "t", "0");
    ledger.put("battle.gamemode", "first");
    context.pin(json("{\"t\":0}"), "t", "0");
    context.survey(() -> ledger.put("battle.gamemode", "last"));

    assertThat(context.mapping()).isSameAs(ledger);
    assertThat(ledger)
        .containsExactly(Map.entry("t", "pinned: 0"), Map.entry("battle.gamemode", "last"));
  }

  @Test
  void aSurveyThatEndsInAThrowLeavesSurveyModeAgain() {
    ReadingContext context = new ReadingContext();

    assertThat(
            context.survey(
                () -> {
                  throw new UnsupportedScenarioException("an ending feature", "x=1");
                }))
        .containsExactly(new ReplayScenario.Refusal("an ending feature", "x=1"));
    assertThatThrownBy(() -> context.refuse("a feature", "a=1"))
        .isExactlyInstanceOf(UnsupportedScenarioException.class);

    assertThat(
            context.survey(
                () -> {
                  throw new IllegalStateException("an ending message");
                }))
        .containsExactly(new ReplayScenario.Refusal("an ending message", "the reading stops here"));
    assertThatThrownBy(() -> context.refuse("a feature", "a=1"))
        .isExactlyInstanceOf(UnsupportedScenarioException.class);
    assertThatThrownBy(() -> context.readCommand(0, i -> context.refuse("a feature", "a=1")))
        .isExactlyInstanceOf(UnsupportedScenarioException.class);
  }
}
