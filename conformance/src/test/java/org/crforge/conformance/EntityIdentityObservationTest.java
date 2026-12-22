/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.conformance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.crforge.conformance.ReferenceSuite.CaseResult;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ContentFields;
import org.crforge.core.battle.replay.ReplayBattle;
import org.crforge.core.battle.replay.ReplayScenario;
import org.crforge.core.battle.replay.ScenarioItems;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.battle.replay.Scenarios;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The observation schema that carries every object's card play identity: its two scopes, the four
 * fields it adds to every entity and nothing else, its references in both forms, and the refusal of
 * an object whose identity is not modelled.
 */
class EntityIdentityObservationTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private static final List<String> IDENTITY_FIELDS =
      List.of("deck_slot", "cast_id", "variant", "card_id");

  @TempDir Path folder;

  @Test
  void theIdentitySchemaHasAnExactHorizonAndATerminalAwareScope() {
    String id = "crforge.native-battle-smoke.v3";

    SmokeSchema exact = SmokeSchema.of(id, SmokeSchema.V1.observationScope() + "/entity-identity");
    SmokeSchema terminal =
        SmokeSchema.of(id, SmokeSchema.V2.observationScope() + "/entity-identity");

    assertThat(exact.id()).isEqualTo(id);
    assertThat(exact.terminal()).isFalse();
    assertThat(exact.identity()).isTrue();
    assertThat(terminal.id()).isEqualTo(id);
    assertThat(terminal.terminal()).isTrue();
    assertThat(terminal.identity()).isTrue();
    assertThat(SmokeSchema.V1.identity()).isFalse();
    assertThat(SmokeSchema.V2.identity()).isFalse();
  }

  @Test
  void anIdentityRunAddsTheFourFieldsToEveryEntityAndNothingElse() throws IOException {
    GameTables tables = GameTables.loadConfigured();
    byte[] scenario = MAPPER.writeValueAsBytes(ScenarioItems.fitted(Scenarios.knight(), tables));
    SmokeSchema exact = identitySchema(false);

    ReplaySmokeRun.InProcessRun plain =
        ReplaySmokeRun.runInProcess(SmokeSchema.V1, 260, scenario, tables);
    ReplaySmokeRun.InProcessRun withIdentity =
        ReplaySmokeRun.runInProcess(exact, 260, scenario, tables);

    assertThat(withIdentity.status()).isEqualTo("completed");
    String[] plainLines = new String(plain.trace(), StandardCharsets.UTF_8).split("\n");
    String[] identityLines = new String(withIdentity.trace(), StandardCharsets.UTF_8).split("\n");
    assertThat(identityLines).hasSameSizeAs(plainLines);
    int towers = 0;
    int knights = 0;
    for (int i = 0; i < plainLines.length; i++) {
      ObjectNode line = (ObjectNode) MAPPER.readTree(identityLines[i]);
      for (JsonNode entity : line.path("entities")) {
        assertThat(entity.has("deck_slot")).isTrue();
        for (String field : IDENTITY_FIELDS) {
          assertThat(entity.path(field).isInt()).as(field).isTrue();
        }
        String row = entity.path("row").asText();
        if (row.endsWith("Tower")) {
          // No play made a tower.
          assertThat(identity(entity)).containsExactly(-1, -1, 0, -1);
          towers++;
        } else if (row.equals("Knight")) {
          // The side's first play, of its deck's first card, in no evolved form.
          assertThat(identity(entity)).containsExactly(0, 0, 0, knightCardId(tables));
          knights++;
        }
        for (String field : IDENTITY_FIELDS) {
          ((ObjectNode) entity).remove(field);
        }
      }
      assertThat(ReplaySmokeRun.OBSERVATION_WRITER.writeValueAsString(line))
          .isEqualTo(plainLines[i]);
      assertThat(plainLines[i]).doesNotContain("\"cast_id\"");
    }
    assertThat(towers).isPositive();
    assertThat(knights).isPositive();
  }

  @Test
  void anIdentityReferenceIsReadInTheFormItsTerminalFieldsName() throws IOException {
    GameTables tables = GameTables.loadConfigured();
    byte[] scenario = MAPPER.writeValueAsBytes(ScenarioItems.fitted(Scenarios.knight(), tables));
    // One reference of each form: a terminal-aware one carries its executed steps and termination,
    // an exact-horizon one carries neither.
    for (boolean terminal : List.of(true, false)) {
      ReplaySmokeRun.InProcessRun recorded =
          ReplaySmokeRun.runInProcess(identitySchema(terminal), 260, scenario, tables);
      writeReference(terminal ? "terminal" : "exact", scenario, recorded);
    }
    ObjectNode corpus = MAPPER.createObjectNode();
    corpus.put("corpus", "identity");
    corpus.put("schema", "crforge.native-battle-smoke.v3");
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
    MAPPER.writeValue(folder.resolve("corpora/identity.json").toFile(), corpus);

    List<CaseResult> results =
        ReferenceSuite.runAll(ReferenceSuite.load(folder).cases(), tables, 1);

    assertThat(results).extracting(CaseResult::outcome).containsOnly("diagnostic_match");
    assertThat(results).hasSize(2);
  }

  @Test
  void anObjectWhoseIdentityIsNotModelledRefusesTheIdentityObservation() throws IOException {
    GameTables tables = GameTables.loadConfigured();
    JsonNode scenario =
        MAPPER.readTree(MAPPER.writeValueAsBytes(ScenarioItems.fitted(Scenarios.knight(), tables)));
    Standard1v1Battle battle =
        ReplayBattle.build(
            tables, new ReplayScenario(tables, ScenarioShape.REPLAY).translate(scenario));
    List<TowerEntity> towers = new ArrayList<>();
    for (BattleEntity entity : battle.getBattle().getHolder().entities()) {
      if (entity instanceof TowerEntity tower) {
        towers.add(tower);
      }
    }
    towers.get(0).setIdentity(PlayIdentity.NOT_MODELLED);

    // The schemas without the identity observe it as before.
    assertThat(SmokeObserver.observe(battle, SmokeSchema.V1).path("entities")).isNotEmpty();
    assertThatThrownBy(() -> SmokeObserver.observe(battle, identitySchema(false)))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("identity")
        .hasMessageContaining("not modelled");
  }

  private static SmokeSchema identitySchema(boolean terminal) {
    return SmokeSchema.of(
        "crforge.native-battle-smoke.v3",
        (terminal ? SmokeSchema.V2 : SmokeSchema.V1).observationScope() + "/entity-identity");
  }

  private static List<Integer> identity(JsonNode entity) {
    List<Integer> values = new ArrayList<>();
    for (String field : IDENTITY_FIELDS) {
      values.add(entity.path(field).asInt());
    }
    return values;
  }

  /** The Knight card row's id, read from the tables: its table's number and its index. */
  private static int knightCardId(GameTables tables) {
    return Integer.parseInt(tables.table("spells_characters").id()) * 1_000_000
        + tables.table("spells_characters").row("Knight").index();
  }

  /** Writes a reference battle folder in the published layout, from a run of this process. */
  private void writeReference(String name, byte[] scenario, ReplaySmokeRun.InProcessRun run)
      throws IOException {
    Path battle = Files.createDirectories(folder.resolve("battles").resolve(name));
    Files.write(battle.resolve("scenario.json"), scenario);
    try (OutputStream out =
        new ZstdOutputStream(Files.newOutputStream(battle.resolve("observations.jsonl.zst")))) {
      out.write(run.trace());
    }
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
