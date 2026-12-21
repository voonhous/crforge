/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.Test;

/**
 * The reader of a replay's root alone: the root's ledger lines in their order with the seed given
 * back, a root field it does not know refused at {@code $} after them, and an input summary entry
 * naming neither side's account listed in a survey, the reading going on to the next entry. What
 * the reader's other tests hold through {@link ReplayScenario#translate} and {@link
 * ReplayScenario#survey} is not repeated here: the capture block's line written before its checks
 * ({@link ReplayScenarioLedgerOnRefusalTest}) and a capture block of other data refused naming both
 * ({@link ReplayCaptureBlockTest}).
 */
class RootReaderTest {

  /** A reader of the configured version's replays, on a context of its own. */
  private static RootReader reader(ReadingContext context) {
    GameTables tables = GameData.tables();
    return new RootReader(tables, ReplayFormat.orShared(tables.version()), context);
  }

  /** The every-field replay's ledger entries of its root: those written before its battle's. */
  private static Map<String, String> rootEntries() {
    Map<String, String> all = ReplayScenarioLedgerTest.everyField().entries();
    Map<String, String> root = new LinkedHashMap<>();
    for (String key : ReplayScenarioLedgerTest.everyField().keysBefore("battle.gamemode")) {
      root.put(key, all.get(key));
    }
    return root;
  }

  @Test
  void writesTheRootsLinesInOrderAndGivesTheSeedBack() {
    ObjectNode scenario = ReaderFixtures.everyField(GameData.tables());
    ReadingContext context = new ReadingContext();

    int seed = reader(context).read(scenario);

    assertThat(seed).isEqualTo(scenario.path("rndSeed").asInt());
    assertThat(context.mapping()).containsExactlyEntriesOf(rootEntries());
  }

  @Test
  void refusesARootFieldItDoesNotKnowAtTheRootAfterTheRootsLines() {
    ObjectNode scenario = ReaderFixtures.everyField(GameData.tables());
    scenario.put("unmapped", 1);
    ReadingContext context = new ReadingContext();
    RootReader reader = reader(context);

    assertThat(context.survey(() -> reader.read(scenario)))
        .containsExactly(
            new ReplayScenario.Refusal("the field unmapped, which has no mapping", "$.unmapped"));
    assertThat(context.mapping()).containsExactlyEntriesOf(rootEntries());
  }

  @Test
  void listsAnInputSummaryEntryNamingNeitherSidesAccountAndReadsOnToTheNext() {
    List<int[]> accounts = List.of(new int[] {0, 1}, new int[] {0, 2});
    ObjectNode scenario = JsonNodeFactory.instance.objectNode();
    ArrayNode summary = scenario.putArray("input_summary");
    summary.addObject().put("idHi", 0).put("idLo", 3);
    summary.addObject().put("idHi", 0).put("idLo", 1).put("had_any_drags", 1);
    ReadingContext context = new ReadingContext();
    RootReader reader = reader(context);

    assertThat(context.survey(() -> reader.inputSummary(scenario, accounts)))
        .containsExactly(
            new ReplayScenario.Refusal(
                "an input summary entry naming neither side's account", "input_summary[0]"),
            new ReplayScenario.Refusal(
                "an input summary entry whose had_any_drags is no boolean",
                "input_summary[1].had_any_drags"));
    assertThat(context.mapping()).containsOnlyKeys("input_summary");
  }
}
