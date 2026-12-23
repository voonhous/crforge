/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ReplayBattle;
import org.crforge.core.battle.replay.ReplayScenario;
import org.crforge.core.battle.replay.ScenarioPlan;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.stats.PlayStatsCheck.Difference;
import org.crforge.stats.PlayStatsCheck.Numbers;
import org.crforge.stats.PlayStatsCheck.Play;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * crforge's stats held to the game's own per-play statistics, on every reference battle that
 * carries them ({@code card_stats.json} beside its trace) in the references folder the {@code
 * crforge.references} property names: each battle played on the configured tables to its last
 * observation with {@link CombatStats} attached, and per card play its damage dealt, kills and
 * crown tower damage compared with the game's ({@link PlayStatsCheck} gives the rules). Run by
 * {@code :stats:referenceTest -Pcrforge.references=<dir>}; skipped without the property, and never
 * part of {@code ./gradlew test}.
 */
@Tag("reference")
class CardStatsReferenceTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** The file of a reference battle that holds the game's per-play statistics. */
  private static final String FILE = "card_stats.json";

  /** One listed reference battle that carries the statistics, and the shape of its scenario. */
  private record Battle(String name, Path folder, ScenarioShape shape) {}

  @Test
  void everyCardPlayOfEveryBattleWithTheGamesStatisticsMatchesThem() throws IOException {
    String property = System.getProperty("crforge.references");
    assumeTrue(property != null && !property.isBlank(), "no crforge.references folder named");
    Path references = Path.of(property);
    GameTables tables = GameTables.loadConfigured();
    List<Battle> battles = battles(references, tables);
    assertThat(battles).as("battles with the game's statistics in %s", references).isNotEmpty();

    List<String> failures = new ArrayList<>();
    int plays = 0;
    for (Battle battle : battles) {
      List<Difference> differences = new ArrayList<>();
      plays += check(battle, tables, differences);
      for (Difference difference : differences) {
        failures.add(battle.name() + ": " + difference);
      }
    }
    System.out.printf(
        "card statistics of %s: %d battles, %d card plays, %d numbers compared, %d differ%n",
        tables.version(), battles.size(), plays, 3 * plays, failures.size());
    assertThat(failures).as("numbers that differ from the game's").isEmpty();
  }

  /**
   * Every listed battle of the folder that carries the statistics, each once, in listing order;
   * every listing of them must be of the configured tables' data version.
   */
  private static List<Battle> battles(Path references, GameTables tables) throws IOException {
    Set<Path> seen = new LinkedHashSet<>();
    List<Battle> battles = new ArrayList<>();
    try (Stream<Path> listings = Files.list(references.resolve("corpora"))) {
      for (Path listing : listings.filter(p -> p.toString().endsWith(".json")).sorted().toList()) {
        JsonNode corpus = MAPPER.readTree(Files.readAllBytes(listing));
        ScenarioShape shape =
            ScenarioShape.of(corpus.path("scenario_shape").asText(ScenarioShape.REPLAY.id()));
        for (JsonNode listed : corpus.path("cases")) {
          Path folder = references.resolve(listed.path("reference").asText());
          if (!Files.exists(folder.resolve(FILE)) || !seen.add(folder.toAbsolutePath())) {
            continue;
          }
          assertThat(corpus.path("content_version").asText())
              .as("the data version of %s", listing.getFileName())
              .isEqualTo(tables.version());
          battles.add(new Battle(listed.path("id").asText(), folder, shape));
        }
      }
    }
    return battles;
  }

  /**
   * Plays one battle and compares its card plays; adds what differs.
   *
   * @return the card plays compared
   */
  private static int check(Battle entry, GameTables tables, List<Difference> differences)
      throws IOException {
    JsonNode reference =
        MAPPER.readTree(Files.readAllBytes(entry.folder().resolve("reference.json")));
    byte[] file = Files.readAllBytes(entry.folder().resolve(FILE));
    assertThat(sha256(file))
        .as("the digest of %s's statistics", entry.name())
        .isEqualTo(reference.path("card_stats_sha256").asText());
    GameCardStats game = GameCardStats.read(MAPPER.readTree(file));
    // The statistics stand after the last observation: the executed steps of a terminal-aware
    // reference, else its horizon.
    int ticks = reference.path("executed_ticks").asInt(reference.path("ticks").asInt());
    assertThat(game.tick()).as("the tick of %s's statistics", entry.name()).isEqualTo(ticks);

    JsonNode scenario =
        MAPPER.readTree(Files.readAllBytes(entry.folder().resolve("scenario.json")));
    ScenarioPlan plan = new ReplayScenario(tables, entry.shape()).translate(scenario);
    Standard1v1Battle battle = ReplayBattle.build(tables, plan);
    CombatStats stats = CombatStats.attach(battle.getWorld());
    PlayStatsCheck.HitLog hitLog = PlayStatsCheck.HitLog.attach(battle.getWorld());
    for (int tick = 0; tick < ticks; tick++) {
      battle.getBattle().step();
    }
    Map<Play, Numbers> crforge = PlayStatsCheck.crforge(stats.credits(), hitLog.facts());
    differences.addAll(PlayStatsCheck.compare(game.plays(), crforge));
    return PlayStatsCheck.plays(game.plays(), crforge);
  }

  private static String sha256(byte[] bytes) {
    try {
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}
