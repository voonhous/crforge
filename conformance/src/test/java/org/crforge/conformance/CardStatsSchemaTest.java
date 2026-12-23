/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.conformance;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.airlift.compress.zstd.ZstdOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.crforge.conformance.ReferenceSuite.CaseResult;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ContentFields;
import org.crforge.core.battle.replay.ScenarioItems;
import org.crforge.core.battle.replay.Scenarios;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The observation schema whose references also carry the game's own per-play statistics: its two
 * scopes, observations that are those of the identity schema, and its references in both forms, the
 * statistics file beside the trace, compared tick by tick as the identity schema's are.
 */
class CardStatsSchemaTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final String ID = "crforge.native-battle-smoke.v4";

  @TempDir Path folder;

  @Test
  void theSchemaHasAnExactHorizonAndATerminalAwareScopeWithTheIdentity() {
    SmokeSchema exact = SmokeSchema.of(ID, SmokeSchema.V3.observationScope() + "/card-stats");
    SmokeSchema terminal =
        SmokeSchema.of(ID, SmokeSchema.V3_TERMINAL.observationScope() + "/card-stats");

    assertThat(exact.id()).isEqualTo(ID);
    assertThat(exact.terminal()).isFalse();
    assertThat(exact.identity()).isTrue();
    assertThat(terminal.id()).isEqualTo(ID);
    assertThat(terminal.terminal()).isTrue();
    assertThat(terminal.identity()).isTrue();
  }

  @Test
  void aRunObservesWhatAnIdentityRunObserves() throws IOException {
    GameTables tables = GameTables.loadConfigured();
    byte[] scenario = MAPPER.writeValueAsBytes(ScenarioItems.fitted(Scenarios.knight(), tables));
    for (boolean terminal : List.of(true, false)) {
      ReplaySmokeRun.InProcessRun identity =
          ReplaySmokeRun.runInProcess(
              terminal ? SmokeSchema.V3_TERMINAL : SmokeSchema.V3, 260, scenario, tables);
      ReplaySmokeRun.InProcessRun withStats =
          ReplaySmokeRun.runInProcess(schema(terminal), 260, scenario, tables);

      assertThat(withStats.status()).isEqualTo("completed");
      assertThat(new String(withStats.trace(), StandardCharsets.UTF_8))
          .isEqualTo(new String(identity.trace(), StandardCharsets.UTF_8))
          .contains("\"cast_id\"");
      assertThat(withStats.manifest().get("schema")).isEqualTo(ID);
    }
  }

  @Test
  void aReferenceIsReadInTheFormItsTerminalFieldsNameWithItsStatisticsBeside() throws IOException {
    GameTables tables = GameTables.loadConfigured();
    byte[] scenario = MAPPER.writeValueAsBytes(ScenarioItems.fitted(Scenarios.knight(), tables));
    // One reference of each form: a terminal-aware one carries its executed steps and termination,
    // an exact-horizon one carries neither. Both carry a statistics file, which the comparison of
    // the observations leaves alone.
    for (boolean terminal : List.of(true, false)) {
      ReplaySmokeRun.InProcessRun recorded =
          ReplaySmokeRun.runInProcess(schema(terminal), 260, scenario, tables);
      writeReference(terminal ? "terminal" : "exact", scenario, recorded);
    }
    ObjectNode corpus = MAPPER.createObjectNode();
    corpus.put("corpus", "stats");
    corpus.put("schema", ID);
    corpus.put(ContentFields.CONTENT_VERSION, tables.version());
    corpus.put(ContentFields.CONTENT_SHA, tables.contentSha());
    for (String name : List.of("terminal", "exact")) {
      corpus
          .withArray("cases")
          .addObject()
          .put("id", name)
          .put("reference", "battles/" + name)
          .put("scenario_sha256", sha256(scenario))
          .put("ticks", 260);
    }
    Files.createDirectories(folder.resolve("corpora"));
    MAPPER.writeValue(folder.resolve("corpora/stats.json").toFile(), corpus);

    List<CaseResult> results =
        ReferenceSuite.runAll(ReferenceSuite.load(folder).cases(), tables, 1);

    assertThat(results).extracting(CaseResult::outcome).containsOnly("diagnostic_match");
    assertThat(results).hasSize(2);
  }

  private static SmokeSchema schema(boolean terminal) {
    return SmokeSchema.of(
        ID,
        (terminal ? SmokeSchema.V3_TERMINAL : SmokeSchema.V3).observationScope() + "/card-stats");
  }

  /**
   * Writes a reference battle folder in the published layout, from a run of this process, with a
   * statistics file of hand-written values beside it and its digest in the reference.
   */
  private void writeReference(String name, byte[] scenario, ReplaySmokeRun.InProcessRun run)
      throws IOException {
    Path battle = Files.createDirectories(folder.resolve("battles").resolve(name));
    Files.write(battle.resolve("scenario.json"), scenario);
    try (OutputStream out =
        new ZstdOutputStream(Files.newOutputStream(battle.resolve("observations.jsonl.zst")))) {
      out.write(run.trace());
    }
    byte[] stats =
        "{\"tick\": 260, \"sides\": [{\"side\": 0, \"records\": []}, {\"side\": 1, \"records\": []}]}\n"
            .getBytes(StandardCharsets.UTF_8);
    Files.write(battle.resolve("card_stats.json"), stats);
    Map<String, Object> manifest = run.manifest();
    ObjectNode reference = MAPPER.createObjectNode();
    reference.put("schema", String.valueOf(manifest.get("schema")));
    reference.put("ticks", 260);
    if (manifest.containsKey("executed_ticks")) {
      reference.set("executed_ticks", MAPPER.valueToTree(manifest.get("executed_ticks")));
      reference.set("termination", MAPPER.valueToTree(manifest.get("termination")));
    }
    reference.set("observations", MAPPER.valueToTree(manifest.get("observations")));
    reference.put("trace_sha256", sha256(run.trace()));
    reference.put("scenario_sha256", sha256(scenario));
    reference.put("card_stats_sha256", sha256(stats));
    MAPPER.writeValue(battle.resolve("reference.json").toFile(), reference);
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
