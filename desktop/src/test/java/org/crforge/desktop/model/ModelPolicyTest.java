/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Random;
import org.crforge.core.battle.GameData;
import org.crforge.env.EnvConfig;
import org.crforge.env.Schema;
import org.crforge.env.VectorEnv;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The Java side of the model: ONNX Runtime run on an exported policy gives the numbers and picks
 * the actions the trainer's own path gives, and a model the environment would read differently is
 * refused.
 *
 * <p>The fixture ({@code synthetic-policy.onnx}, {@code synthetic-decisions.json}) is a small
 * network of random weights on the observation schema, exported as trained models are, with six
 * seats of the synthetic environment (no battle, no game data) and what the network gave on them
 * where it was trained: each seat's first choice log-probabilities, the tile log-probabilities of
 * its most likely slot, its value and win logit, and its most likely action. A change of the
 * observation schema fails {@link #theExportsSchemaIsTheEnvironments} until the fixture is made
 * again on the new schema.
 *
 * <p>{@code recurrent-policy.onnx} is built from {@code synthetic-policy.onnx} by adding float32
 * {@code (batch, 4)} tensors {@code memory_in} and {@code memory_out}, adding {@code
 * ReduceSum(memory_in)} to {@code value}, setting {@code memory_out = memory_in + 1}, and setting
 * {@code crforge.memory_size = 4} in metadata. The refusal and dynamic-width cases below patch
 * copies of these two fixtures in a {@link TempDir} instead of checking in extra ONNX files.
 */
class ModelPolicyTest {

  /** Float rounding of two runtimes and of the padded and packed encoders. */
  private static final float TOLERANCE = 1e-4f;

  private static final ObjectMapper JSON = new ObjectMapper();

  private static ModelPolicy policy;
  private static JsonNode seats;

  static Path fixture(String name) {
    try {
      return Paths.get(ModelPolicyTest.class.getResource(name).toURI());
    } catch (URISyntaxException e) {
      throw new IllegalStateException(e);
    }
  }

  /** The fixture's policy, for the other tests of the package. */
  static ModelPolicy fixturePolicy() throws IOException {
    return ModelPolicy.load(fixture("synthetic-policy.onnx"));
  }

  /** A fresh recurrent fixture policy (memory is mutable, so each test loads its own). */
  static ModelPolicy recurrentPolicy() throws IOException {
    return ModelPolicy.load(fixture("recurrent-policy.onnx"));
  }

  @BeforeAll
  static void load() throws IOException {
    policy = fixturePolicy();
    try (InputStream in = ModelPolicyTest.class.getResourceAsStream("synthetic-decisions.json")) {
      seats = JSON.readTree(in).get("seats");
    }
  }

  @AfterAll
  static void close() {
    policy.close();
  }

  private static int[] observation(JsonNode seat) {
    int[] observation = new int[Schema.SEAT_INTS];
    JsonNode written = seat.get("observation");
    for (int i = 0; i < written.size(); i++) {
      observation[i] = written.get(i).asInt();
    }
    return observation;
  }

  private static byte[] mask(JsonNode seat) {
    byte[] mask = new byte[Schema.ACTIONS];
    seat.get("open").forEach(a -> mask[a.asInt()] = 1);
    return mask;
  }

  private static int[] ints(JsonNode list) {
    int[] values = new int[list.size()];
    for (int i = 0; i < values.length; i++) {
      values[i] = list.get(i).asInt();
    }
    return values;
  }

  @Test
  void theMostLikelyActionsAndTheirNumbersAreTheTrainersOwn() {
    assertThat(seats.size()).isEqualTo(6);
    int plays = 0;
    for (JsonNode seat : seats) {
      ModelPolicy.Decision decision =
          policy.decide(observation(seat), mask(seat), ints(seat.get("other_header")), null);
      assertThat(decision.action()).isEqualTo(seat.get("action").asInt());
      plays += decision.action() == Schema.WAIT ? 0 : 1;
      JsonNode first = seat.get("first_logp");
      assertThat(decision.first()).hasSize(first.size());
      for (int i = 0; i < first.size(); i++) {
        float expected = (float) first.get(i).asDouble();
        if (expected > ModelPolicy.CLOSED) {
          assertThat(decision.first()[i]).isCloseTo(expected, within(TOLERANCE));
        } else {
          assertThat(decision.first()[i]).isLessThan(ModelPolicy.CLOSED);
        }
      }
      JsonNode tiles = seat.get("tile_logp");
      float[] ours = decision.tiles()[seat.get("slot").asInt()];
      for (int t = 0; t < Schema.TILES; t++) {
        float expected = (float) tiles.get(t).asDouble();
        if (expected > ModelPolicy.CLOSED) {
          assertThat(ours[t]).isCloseTo(expected, within(TOLERANCE));
        }
      }
      assertThat(decision.value())
          .isCloseTo((float) seat.get("value").asDouble(), within(TOLERANCE));
      assertThat(decision.winLogit())
          .isCloseTo((float) seat.get("win_logit").asDouble(), within(TOLERANCE));
    }
    assertThat(plays).as("the fixture's seats play as well as wait").isGreaterThan(2);
  }

  @Test
  void aDrawnActionIsAlwaysOpen() {
    Random random = new Random(5);
    JsonNode seat = seats.get(0);
    byte[] mask = mask(seat);
    int distinct = 0;
    int previous = -1;
    for (int i = 0; i < 40; i++) {
      int action = policy.decide(observation(seat), mask, null, random).action();
      assertThat(mask[action]).isEqualTo((byte) 1);
      distinct += action != previous ? 1 : 0;
      previous = action;
    }
    assertThat(distinct).as("drawn, not always the most likely").isGreaterThan(5);
  }

  @Test
  void atTemperatureOneTheDrawsAreThoseWithoutATemperature() {
    for (JsonNode seat : seats) {
      for (ModelPolicy.TemperatureMode mode : ModelPolicy.TemperatureMode.values()) {
        Random plain = new Random(11);
        Random tempered = new Random(11);
        for (int i = 0; i < 20; i++) {
          int expected = policy.decide(observation(seat), mask(seat), null, plain).action();
          assertThat(policy.decide(observation(seat), mask(seat), null, tempered, 1.0, mode))
              .extracting(ModelPolicy.Decision::action)
              .isEqualTo(expected);
        }
      }
    }
  }

  @Test
  void aTemperatureNearZeroTakesTheMostLikelyOnTheChosenChoices() {
    int acted = 0;
    int waited = 0;
    for (JsonNode seat : seats) {
      ModelPolicy.Decision greedy = policy.decide(observation(seat), mask(seat), null, null);
      // The most likely action given that the model acts: the wait closed, then the most likely.
      float[] acting = greedy.first().clone();
      acting[0] = -1e9f;
      int mostLikelyAct = ModelPolicy.pick(acting, greedy.tiles(), mask(seat), null);
      for (double temperature : new double[] {0.0, 1e-6}) {
        Random random = new Random(7);
        for (int i = 0; i < 30; i++) {
          int all =
              policy
                  .decide(
                      observation(seat),
                      mask(seat),
                      null,
                      random,
                      temperature,
                      ModelPolicy.TemperatureMode.ALL)
                  .action();
          assertThat(all).isEqualTo(greedy.action());
          int inner =
              policy
                  .decide(
                      observation(seat),
                      mask(seat),
                      null,
                      random,
                      temperature,
                      ModelPolicy.TemperatureMode.INNER)
                  .action();
          if (inner == Schema.WAIT) {
            waited++;
          } else {
            assertThat(inner).isEqualTo(mostLikelyAct);
            acted++;
          }
        }
      }
    }
    assertThat(acted).as("inner still draws whether to act").isPositive();
    assertThat(waited).isPositive();
  }

  @Test
  void innerKeepsTheProbabilityToActAndAClosedChoiceStaysClosed() {
    for (JsonNode seat : seats) {
      ModelPolicy.Decision decision = policy.decide(observation(seat), mask(seat), null, null);
      float[] first = decision.first();
      for (double temperature : new double[] {0.0, 0.25, 0.5, 0.75, 1.0, 2.0}) {
        float[] inner =
            ModelPolicy.atTemperature(first, temperature, ModelPolicy.TemperatureMode.INNER);
        assertThat(inner[0]).isEqualTo(first[0]);
        assertThat(probability(inner, 1)).isCloseTo(probability(first, 1), within(1e-5));
        float[] all =
            ModelPolicy.atTemperature(first, temperature, ModelPolicy.TemperatureMode.ALL);
        assertThat(probability(all, 0)).isCloseTo(1.0, within(1e-5));
        for (float[] tiles : decision.tiles()) {
          float[] sharper =
              ModelPolicy.atTemperature(tiles, temperature, ModelPolicy.TemperatureMode.ALL);
          for (int t = 0; t < tiles.length; t++) {
            if (tiles[t] < ModelPolicy.CLOSED) {
              assertThat(sharper[t]).isLessThan(ModelPolicy.CLOSED);
            }
          }
        }
        for (int i = 0; i < first.length; i++) {
          if (first[i] < ModelPolicy.CLOSED) {
            assertThat(inner[i]).isLessThan(ModelPolicy.CLOSED);
            assertThat(all[i]).isLessThan(ModelPolicy.CLOSED);
          }
        }
      }
    }
    // A sharper first choice in "all": probabilities squared at 0.5, normalised again.
    float[] logp = {(float) Math.log(0.6), (float) Math.log(0.3), (float) Math.log(0.1)};
    float[] all = ModelPolicy.atTemperature(logp, 0.5, ModelPolicy.TemperatureMode.ALL);
    assertThat(Math.exp(all[0])).isCloseTo(0.36 / 0.46, within(1e-5));
    float[] inner = ModelPolicy.atTemperature(logp, 0.5, ModelPolicy.TemperatureMode.INNER);
    assertThat(Math.exp(inner[0])).isCloseTo(0.6, within(1e-5));
    assertThat(Math.exp(inner[1])).isCloseTo(0.4 * 0.9, within(1e-5));
  }

  @Test
  void aBadTemperatureIsRefused() {
    float[] logp = {0f};
    assertThatThrownBy(() -> ModelPolicy.atTemperature(logp, -0.5, ModelPolicy.TemperatureMode.ALL))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("0 or more");
  }

  /** The summed probabilities of the open entries from {@code from} on. */
  private static double probability(float[] logp, int from) {
    double sum = 0;
    for (int i = from; i < logp.length; i++) {
      if (logp[i] >= ModelPolicy.CLOSED) {
        sum += Math.exp(logp[i]);
      }
    }
    return sum;
  }

  @Test
  void aPickTheMaskClosesIsTakenAsAWait() {
    float[] first = new float[1 + Schema.HAND_SLOTS + Schema.ABILITY_SLOTS];
    Arrays.fill(first, -1e9f);
    first[0] = -3f;
    first[1] = -0.1f;
    float[][] tiles = new float[Schema.HAND_SLOTS][Schema.TILES];
    byte[] mask = new byte[Schema.ACTIONS];
    mask[Schema.WAIT] = 1;
    assertThat(ModelPolicy.pick(first, tiles, mask, null)).isEqualTo(Schema.WAIT);
    mask[1] = 1;
    assertThat(ModelPolicy.pick(first, tiles, mask, null)).isEqualTo(1);
    first[5] = 0f;
    mask[Schema.FIRST_ABILITY] = 1;
    assertThat(ModelPolicy.pick(first, tiles, mask, null)).isEqualTo(Schema.FIRST_ABILITY);
  }

  @Test
  void theExportsSchemaIsTheEnvironments() {
    policy.checkSchema(VectorEnv.metadataJson(EnvConfig.DEFAULT, null));
    assertThat(policy.property("inputs")).isEqualTo("observations,masks,privileged");
    assertThat(policy.givesWinLogit()).isTrue();
  }

  @Test
  void aModelWithoutAVocabularyIsRefusedOnTheGameTables() {
    assertThatThrownBy(
            () -> policy.check(VectorEnv.vocabulary(GameData.tables()), policy.config(0, 0)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("carries no vocabulary");
  }

  @Test
  void aModelOfAnotherSchemaIsRefusedSayingWhatDiffers() throws IOException {
    JsonNode env = JSON.readTree(VectorEnv.metadataJson(EnvConfig.DEFAULT, null));
    ((ObjectNode) env.get("schema")).put("max_entities", 7);
    assertThatThrownBy(() -> policy.checkSchema(env.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("max_entities");
    ((ObjectNode) env.get("schema")).put("version", 99);
    assertThatThrownBy(() -> policy.checkSchema(env.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(
            "schema version " + Schema.VERSION + ", this environment writes version 99");
  }

  @Test
  void aFileThatIsNotAnExportedModelIsRefused(@TempDir Path folder) throws IOException {
    Path missing = folder.resolve("none.onnx");
    assertThatThrownBy(() -> ModelPolicy.load(missing))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("no model file");
    Path junk = Files.writeString(folder.resolve("junk.onnx"), "not a model");
    assertThatThrownBy(() -> ModelPolicy.load(junk)).isInstanceOf(IOException.class);
  }

  @Test
  void theSettingsComeFromTheModelUnlessGiven() {
    EnvConfig config = policy.config(0, 0);
    assertThat(config.decisionTicks()).isEqualTo(EnvConfig.DEFAULT.decisionTicks());
    assertThat(config.level()).isEqualTo(EnvConfig.DEFAULT.level());
    EnvConfig asked = policy.config(14, 0);
    assertThat(asked.level()).isEqualTo(14);
    assertThat(asked.towerLevel()).isEqualTo(14);
    assertThat(policy.config(14, 9).towerLevel()).isEqualTo(9);
  }

  @Test
  void aModelWithoutMemoryCarriesNone() {
    assertThat(policy.hasMemory()).isFalse();
    assertThat(policy.memorySize()).isZero();
    policy.resetMemory();
    assertThat(policy.memory(0)).isEmpty();
  }

  @Test
  void aRecurrentModelIsGivenItsLastMemoryAtItsNextDecision() throws IOException {
    JsonNode seat = seats.get(0);
    float plain = policy.decide(observation(seat), mask(seat), null, null).value();
    try (ModelPolicy recurrent = recurrentPolicy()) {
      assertThat(recurrent.hasMemory()).isTrue();
      assertThat(recurrent.memorySize()).isEqualTo(4);
      assertThat(recurrent.memory(0)).containsExactly(0f, 0f, 0f, 0f);
      // The fixture adds the sum of its memory to the synthetic policy's value, and adds 1 to
      // each of the memory's 4 entries before giving it back.
      for (int decision = 0; decision < 3; decision++) {
        float value = recurrent.decide(observation(seat), mask(seat), null, null, 0).value();
        assertThat(value).isCloseTo(plain + 4 * decision, within(TOLERANCE));
        float next = decision + 1;
        assertThat(recurrent.memory(0)).containsExactly(next, next, next, next);
      }
    }
  }

  @Test
  void eachSeatKeepsItsOwnMemory() throws IOException {
    JsonNode seat = seats.get(0);
    float plain = policy.decide(observation(seat), mask(seat), null, null).value();
    try (ModelPolicy recurrent = recurrentPolicy()) {
      recurrent.decide(observation(seat), mask(seat), null, null, 0);
      recurrent.decide(observation(seat), mask(seat), null, null, 0);
      // Seat 1 has not decided yet: its memory is still zeros.
      float first =
          recurrent
              .decide(
                  observation(seat),
                  mask(seat),
                  null,
                  null,
                  1.0,
                  ModelPolicy.TemperatureMode.ALL,
                  1)
              .value();
      assertThat(first).isCloseTo(plain, within(TOLERANCE));
      assertThat(recurrent.memory(0)).containsExactly(2f, 2f, 2f, 2f);
      assertThat(recurrent.memory(1)).containsExactly(1f, 1f, 1f, 1f);
      float third = recurrent.decide(observation(seat), mask(seat), null, null, 0).value();
      assertThat(third).isCloseTo(plain + 8, within(TOLERANCE));
    }
  }

  @Test
  void aResetZeroesTheMemory() throws IOException {
    JsonNode seat = seats.get(0);
    float plain = policy.decide(observation(seat), mask(seat), null, null).value();
    try (ModelPolicy recurrent = recurrentPolicy()) {
      for (int side : new int[] {0, 1}) {
        recurrent.decide(observation(seat), mask(seat), null, null, side);
        recurrent.decide(observation(seat), mask(seat), null, null, side);
      }
      recurrent.resetMemory(1);
      assertThat(recurrent.memory(0)).containsExactly(2f, 2f, 2f, 2f);
      assertThat(recurrent.memory(1)).containsExactly(0f, 0f, 0f, 0f);
      // Advance both seats before the full reset so it must zero both.
      recurrent.decide(observation(seat), mask(seat), null, null, 0);
      recurrent.decide(observation(seat), mask(seat), null, null, 1);
      assertThat(recurrent.memory(1)).containsExactly(1f, 1f, 1f, 1f);
      recurrent.resetMemory();
      assertThat(recurrent.memory(0)).containsExactly(0f, 0f, 0f, 0f);
      assertThat(recurrent.memory(1)).containsExactly(0f, 0f, 0f, 0f);
      float value = recurrent.decide(observation(seat), mask(seat), null, null, 0).value();
      assertThat(value).isCloseTo(plain, within(TOLERANCE));
    }
  }

  @Test
  void anOutOfRangeSeatIsRefused() throws IOException {
    JsonNode seat = seats.get(0);
    try (ModelPolicy recurrent = recurrentPolicy()) {
      assertThatThrownBy(() -> recurrent.resetMemory(2))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("seat");
      assertThatThrownBy(() -> recurrent.decide(observation(seat), mask(seat), null, null, -1))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("seat");
    }
  }

  @Test
  void aDecisionWithoutASeatRefusesAModelWithMemory() throws IOException {
    JsonNode seat = seats.get(0);
    try (ModelPolicy recurrent = recurrentPolicy()) {
      assertThatThrownBy(() -> recurrent.decide(observation(seat), mask(seat), null, null))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("has memory");
      assertThatThrownBy(
              () ->
                  recurrent.decide(
                      observation(seat),
                      mask(seat),
                      null,
                      null,
                      1.0,
                      ModelPolicy.TemperatureMode.ALL))
          .isInstanceOf(IllegalStateException.class)
          .hasMessageContaining("has memory");
    }
  }

  @Test
  void aModelWithOnlyOneMemoryTensorIsRefusedAtLoad(@TempDir Path folder) throws IOException {
    String recurrent = readLatin1(fixture("recurrent-policy.onnx"));
    Path inOnly =
        writeLatin1(folder, "in-only.onnx", recurrent.replace("memory_out", "memory_xut"));
    Path outOnly =
        writeLatin1(folder, "out-only.onnx", recurrent.replace("memory_in", "memory_ix"));
    assertThatThrownBy(() -> ModelPolicy.load(inOnly))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("takes memory_in but gives no memory_out");
    assertThatThrownBy(() -> ModelPolicy.load(outOnly))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("gives memory_out but takes no memory_in");
  }

  @Test
  void aMetadataMemorySizeThatDisagreesWithTheGraphIsRefusedAtLoad(@TempDir Path folder)
      throws IOException {
    String recurrent = readLatin1(fixture("recurrent-policy.onnx"));
    Path mismatch =
        writeLatin1(
            folder, "mismatch.onnx", withMetadataMemorySize(stripMemorySize(recurrent), "5"));
    assertThatThrownBy(() -> ModelPolicy.load(mismatch))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("memory is 4 wide")
        .hasMessageContaining("crforge.memory_size) says 5");

    String plain = readLatin1(fixture("synthetic-policy.onnx"));
    Path memorylessWithMeta =
        writeLatin1(folder, "plain-with-meta.onnx", withMetadataMemorySize(plain, "4"));
    assertThatThrownBy(() -> ModelPolicy.load(memorylessWithMeta))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("crforge.memory_size")
        .hasMessageContaining("4")
        .hasMessageContaining("neither memory_in nor memory_out");
  }

  @Test
  void aDynamicWidthMemoryReadsMetadataAndRefusesMissingOrInvalidSize(@TempDir Path folder)
      throws IOException {
    // Replace fixed (batch, 4) shape with dynamic (b0, dim) of the exact same 13-byte protobuf
    // length on both memory_in and memory_out.
    String recurrent = readLatin1(fixture("recurrent-policy.onnx"));
    String fixedShape = "\n\u0007\u0012\u0005batch\n\u0002\u0008\u0004";
    String dynamicShape = "\n\u0004\u0012\u0002b0\n\u0005\u0012\u0003dim";
    String dynamicWithMeta = recurrent.replace(fixedShape, dynamicShape);
    assertThat(dynamicWithMeta).isNotEqualTo(recurrent);

    Path withMeta = writeLatin1(folder, "dynamic-with-meta.onnx", dynamicWithMeta);
    JsonNode seat = seats.get(0);
    float plain = policy.decide(observation(seat), mask(seat), null, null).value();
    try (ModelPolicy loaded = ModelPolicy.load(withMeta)) {
      assertThat(loaded.hasMemory()).isTrue();
      assertThat(loaded.memorySize()).isEqualTo(4);
      float first = loaded.decide(observation(seat), mask(seat), null, null, 0).value();
      float second = loaded.decide(observation(seat), mask(seat), null, null, 0).value();
      assertThat(first).isCloseTo(plain, within(TOLERANCE));
      assertThat(second).isCloseTo(plain + 4, within(TOLERANCE));
      assertThat(loaded.memory(0)).containsExactly(2f, 2f, 2f, 2f);
    }

    String dynamicNoMeta = stripMemorySize(dynamicWithMeta);
    Path withoutMeta = writeLatin1(folder, "dynamic-no-meta.onnx", dynamicNoMeta);
    assertThatThrownBy(() -> ModelPolicy.load(withoutMeta))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("is not in its graph")
        .hasMessageContaining("crforge.memory_size");

    Path nonNumeric =
        writeLatin1(folder, "dynamic-abc.onnx", withMetadataMemorySize(dynamicNoMeta, "abc"));
    assertThatThrownBy(() -> ModelPolicy.load(nonNumeric))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("crforge.memory_size")
        .hasMessageContaining("abc");

    Path zero =
        writeLatin1(folder, "dynamic-zero.onnx", withMetadataMemorySize(dynamicNoMeta, "0"));
    assertThatThrownBy(() -> ModelPolicy.load(zero))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("crforge.memory_size")
        .hasMessageContaining("0");
  }

  @Test
  void mismatchedOrMalformedMemoryTensorsAreRefusedAtLoad(@TempDir Path folder) throws IOException {
    String recurrent = readLatin1(fixture("recurrent-policy.onnx"));
    String memInType =
        "memory_in\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0004";
    String memOutType =
        "memory_out\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0004";
    assertThat(recurrent).contains(memInType).contains(memOutType);

    // memory_in width 1, memory_out width 7: Add(memory_in [batch, 1], first_logp [batch, 7])
    // broadcasts cleanly to [batch, 7] so ONNX Runtime keeps both declared widths.
    String twoSizes =
        recurrent
            .replace("\n\tmemory_in\n\nmemory_one", "\n\tmemory_in\n\nfirst_logp")
            .replace(
                memInType,
                "memory_in\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0001")
            .replace(
                memOutType,
                "memory_out\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0007");
    Path twoSizesFile = writeLatin1(folder, "two-sizes.onnx", twoSizes);
    assertThatThrownBy(() -> ModelPolicy.load(twoSizesFile))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("takes a memory of 1 but gives one of 7");

    // non-float32 memory_in / memory_out (elem_type = 6, INT32): switch memory_one to INT32 and
    // point ReduceSum at tile_logp (9 bytes, float32) so ONNX Runtime accepts the graph and
    // ModelPolicy's own type check refuses it.
    String nonFloat =
        recurrent
            .replace("\n\tmemory_in\n\u000bmemory_axes", "\n\ttile_logp\n\u000bmemory_axes")
            .replace("\u0010\u0001B\nmemory_one", "\u0010\u0006B\nmemory_one")
            .replace(
                memInType,
                "memory_in\u0012\u0013\n\u0011\u0008\u0006\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0004")
            .replace(
                memOutType,
                "memory_out\u0012\u0013\n\u0011\u0008\u0006\u0012\r\n\u0007\u0012\u0005batch\n\u0002\u0008\u0004");
    Path nonFloatFile = writeLatin1(folder, "non-float.onnx", nonFloat);
    assertThatThrownBy(() -> ModelPolicy.load(nonFloatFile))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("a memory is float32 (batch, size)");

    // wrong rank memory_in: (b, 2, 4), rank 3, same 13-byte TensorShapeProto length
    String rank3 =
        recurrent.replace(
            memInType,
            "memory_in\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0003\u0012\u0001b\n\u0002\u0008\u0002\n\u0002\u0008\u0004");
    Path rank3File = writeLatin1(folder, "rank3.onnx", rank3);
    assertThatThrownBy(() -> ModelPolicy.load(rank3File))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("a memory is float32 (batch, size)");

    // fixed batch 2: (2, 4) using Dimension.denotation="fix" to preserve the 9-byte dim length
    String batch2 =
        recurrent.replace(
            memInType,
            "memory_in\u0012\u0013\n\u0011\u0008\u0001\u0012\r\n\u0007\u0008\u0002\u001a\u0003fix\n\u0002\u0008\u0004");
    Path batch2File = writeLatin1(folder, "batch2.onnx", batch2);
    assertThatThrownBy(() -> ModelPolicy.load(batch2File))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("has batch 2; a memory's batch is dynamic or 1");
  }

  private static String readLatin1(Path path) throws IOException {
    return new String(Files.readAllBytes(path), StandardCharsets.ISO_8859_1);
  }

  private static Path writeLatin1(Path folder, String name, String content) throws IOException {
    Path target = folder.resolve(name);
    Files.write(target, content.getBytes(StandardCharsets.ISO_8859_1));
    return target;
  }

  /** Strips the trailing {@code crforge.memory_size = 4} metadata_props entry from the fixture. */
  private static String stripMemorySize(String onnx) {
    String entry = "r\u0018\n\u0013crforge.memory_size\u0012\u00014";
    assertThat(onnx).endsWith(entry);
    return onnx.substring(0, onnx.length() - entry.length());
  }

  /** Appends a {@code crforge.memory_size} metadata_props entry (ModelProto field 14). */
  private static String withMetadataMemorySize(String onnx, String value) {
    String key = "crforge.memory_size";
    String entry = "\n" + (char) key.length() + key + "\u0012" + (char) value.length() + value;
    return onnx + "r" + (char) entry.length() + entry;
  }
}
