/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.conformance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.pathfinding.ImplementationMode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The implementation modes give one battle: each public example battle (examples/{@literal
 * <version>}/battles), played whole on the tables of its own data version, has the same trace in
 * every mode, observation for observation, and the checked mode refuses nothing in it.
 */
class ImplementationModesTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TestFactory
  Stream<DynamicTest> everyExampleBattleHasOneTraceInEveryMode() throws IOException {
    Path examples = Path.of(System.getProperty("crforge.examples", "../examples"));
    assumeTrue(Files.isDirectory(examples), "no examples folder at " + examples);
    // Each listing names its battles and the shape of their scenarios.
    List<DynamicTest> battles = new ArrayList<>();
    try (Stream<Path> versions = Files.list(examples)) {
      for (Path version : versions.filter(Files::isDirectory).sorted().toList()) {
        try (Stream<Path> listings = Files.list(version.resolve("corpora"))) {
          for (Path listing : listings.sorted().toList()) {
            JsonNode corpus = MAPPER.readTree(Files.readAllBytes(listing));
            ScenarioShape shape =
                ScenarioShape.of(corpus.path("scenario_shape").asText(ScenarioShape.REPLAY.id()));
            for (JsonNode listed : corpus.path("cases")) {
              Path battle = version.resolve(listed.path("reference").asText());
              battles.add(
                  DynamicTest.dynamicTest(
                      version.getFileName() + "/" + battle.getFileName(),
                      () -> check(version.getFileName().toString(), battle, shape)));
            }
          }
        }
      }
    }
    assertThat(battles).isNotEmpty();
    return battles.stream();
  }

  /** The tables of a data version: the configured ones, or the folder of that version beside. */
  private static GameTables tablesOf(String version) {
    Path configured = GameTables.configuredDirectory().orElseThrow();
    Path folder =
        configured.getFileName().toString().equals(version)
            ? configured
            : configured.toAbsolutePath().resolveSibling(version);
    assumeTrue(Files.isDirectory(folder), "no game tables of " + version + " at " + folder);
    return GameTables.load(folder);
  }

  private static void check(String version, Path folder, ScenarioShape shape) throws IOException {
    GameTables tables = tablesOf(version);
    byte[] scenario = Files.readAllBytes(folder.resolve("scenario.json"));
    JsonNode reference = MAPPER.readTree(Files.readAllBytes(folder.resolve("reference.json")));
    SmokeSchema schema = SmokeSchema.ofManifest(reference).orElseThrow();
    int ticks = reference.path("ticks").asInt();

    ReplaySmokeRun.InProcessRun faithful =
        ReplaySmokeRun.runInProcess(
            schema, ticks, scenario, tables, shape, ImplementationMode.FAITHFUL);
    assertThat(faithful.status()).as("%s", faithful.manifest().get("error")).isEqualTo("completed");
    assertThat(faithful.trace()).isNotEmpty();

    for (ImplementationMode mode :
        List.of(ImplementationMode.OPTIMIZED, ImplementationMode.CHECKED)) {
      ReplaySmokeRun.InProcessRun run =
          ReplaySmokeRun.runInProcess(schema, ticks, scenario, tables, shape, mode);
      // A difference between the two implementations ends a checked run as invalid, with the
      // question and both answers as its error.
      assertThat(run.status())
          .as("%s: %s", mode, run.manifest().get("error"))
          .isEqualTo("completed");
      assertThat(run.manifest().get("trace_sha256"))
          .as("the trace in %s mode", mode)
          .isEqualTo(faithful.manifest().get("trace_sha256"));
      assertThat(run.trace()).isEqualTo(faithful.trace());
    }
  }
}
