/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ReplayBattle;
import org.crforge.core.battle.replay.ReplayScenario;
import org.crforge.core.battle.replay.ScenarioPlan;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.battle.unit.CombatObserver.Death;
import org.crforge.core.battle.unit.CombatObserver.Hit;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The combat facts of the public example battles (examples/{@literal <version>}/battles), each
 * played whole on the tables of its own data version, found beside the configured ones:
 *
 * <ul>
 *   <li>every hit point and shield hit point a crown tower loses over the battle is told once, as
 *       the sum of what the hits on it report: a tower takes no heal, decay or level change in
 *       these battles, so its hits are the only thing that lowers it;
 *   <li>every hit reports what it took, never less than nothing;
 *   <li>a death is told right after the hit that took the entity's last hit point, at 0 hit points,
 *       and once per entity;
 *   <li>every arena entity that leaves the battle, or stands at its end, with no hit points left is
 *       told dead exactly once, unless it died outside a hit (a lifetime's last step, a bomb's
 *       removal, a rider let go), which is never told.
 * </ul>
 */
class ExampleBattlesCombatTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TestFactory
  Stream<DynamicTest> everyHitPointATowerLosesAndEveryDeathIsToldOnce() throws IOException {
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
    JsonNode scenario = MAPPER.readTree(Files.readAllBytes(folder.resolve("scenario.json")));
    JsonNode reference = MAPPER.readTree(Files.readAllBytes(folder.resolve("reference.json")));
    ScenarioPlan plan = new ReplayScenario(tables, shape).translate(scenario);
    Standard1v1Battle battle = ReplayBattle.build(tables, plan);

    List<Hit> hits = new ArrayList<>();
    List<Death> deaths = new ArrayList<>();
    List<String> wrong = new ArrayList<>();
    Set<WorldEntity> seen = Collections.newSetFromMap(new IdentityHashMap<>());
    Set<WorldEntity> diedOutsideAHit = Collections.newSetFromMap(new IdentityHashMap<>());
    Map<TowerEntity, int[]> towersAtStart = new IdentityHashMap<>();
    battle
        .getWorld()
        .addCombatObserver(
            new CombatObserver() {
              @Override
              public void hit(Hit hit) {
                if (hit.hitPointsLost() < 0 || hit.shieldLost() < 0) {
                  wrong.add("a hit that took less than nothing: " + hit);
                }
                hits.add(hit);
              }

              @Override
              public void died(Death death) {
                Hit last = hits.isEmpty() ? null : hits.get(hits.size() - 1);
                if (last == null || last.target() != death.dying() || last.tick() != death.tick()) {
                  wrong.add("a death not right after its killing hit: " + death);
                }
                if (death.dying().getHitPoints().getHitPoints() != 0) {
                  wrong.add("a death with hit points left: " + death);
                }
                deaths.add(death);
              }
            });
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void afterPrePass(int tick, List<WorldEntity> present) {
                seen.addAll(present);
                for (WorldEntity entity : present) {
                  if (entity instanceof TowerEntity tower && !towersAtStart.containsKey(tower)) {
                    HitPoints hp = tower.getHitPoints();
                    towersAtStart.put(tower, new int[] {hp.getHitPoints(), hp.getShield()});
                  }
                }
              }

              @Override
              public void entityRemoved(int tick, WorldEntity removed) {
                seen.add(removed);
              }

              @Override
              public void decayDied(int tick, WorldEntity entity, int hitPointsBefore) {
                diedOutsideAHit.add(entity);
              }

              @Override
              public void diedAtRemoval(int tick, WorldEntity entity) {
                diedOutsideAHit.add(entity);
              }

              @Override
              public void parentLeft(int tick, CharacterEntity rider, CharacterEntity parent) {
                diedOutsideAHit.add(rider);
              }
            });

    int ticks = reference.path("executed_ticks").asInt();
    assertThat(ticks).isPositive();
    for (int tick = 0; tick < ticks; tick++) {
      battle.getBattle().step();
    }

    assertThat(wrong).isEmpty();
    assertThat(hits).isNotEmpty();
    // Every hit point and shield hit point a crown tower lost, told once.
    assertThat(towersAtStart).isNotEmpty();
    for (Map.Entry<TowerEntity, int[]> entry : towersAtStart.entrySet()) {
      TowerEntity tower = entry.getKey();
      int hitPointsTold = 0;
      int shieldTold = 0;
      for (Hit hit : hits) {
        if (hit.target() == tower) {
          hitPointsTold += hit.hitPointsLost();
          shieldTold += hit.shieldLost();
        }
      }
      assertThat(hitPointsTold)
          .as("hit points %s lost", tower.name())
          .isEqualTo(entry.getValue()[0] - tower.getHitPoints().getHitPoints());
      assertThat(shieldTold)
          .as("shield %s lost", tower.name())
          .isEqualTo(entry.getValue()[1] - tower.getHitPoints().getShield());
    }
    // Every death of a hit told once, and no other.
    Map<WorldEntity, Integer> told = new IdentityHashMap<>();
    for (Death death : deaths) {
      told.merge(death.dying(), 1, Integer::sum);
    }
    assertThat(told.values()).allMatch(count -> count == 1);
    for (WorldEntity entity : seen) {
      HitPoints hp = entity.getHitPoints();
      boolean down = hp != null && hp.getHitPoints() < 1;
      boolean ofAHit = down && !diedOutsideAHit.contains(entity);
      assertThat(told.containsKey(entity))
          .as("%s at %s hit points told dead", entity.name(), hp == null ? "no" : hp.getHitPoints())
          .isEqualTo(ofAHit);
    }
  }
}
