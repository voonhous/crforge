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
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.replay.ReplayBattle;
import org.crforge.core.battle.replay.ReplayScenario;
import org.crforge.core.battle.replay.ScenarioPlan;
import org.crforge.core.battle.replay.ScenarioShape;
import org.crforge.core.battle.unit.CombatObserver;
import org.crforge.core.battle.unit.CombatObserver.Death;
import org.crforge.core.battle.unit.CombatObserver.Hit;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.DeckCard;
import org.crforge.stats.Groupings.Origin;
import org.crforge.stats.Tally.Totals;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * The stats of the public example battles (examples/{@literal <version>}/battles), each played
 * whole on the tables of its own data version, found beside the configured ones. For each grouping,
 * per object, per side and name, per card play and per card:
 *
 * <ul>
 *   <li>every crown tower's lost hit points equal the tower damage on it summed over every key plus
 *       the no-source bucket, and none of it counts for the tower itself;
 *   <li>the keys, the no-source bucket and the bucket of damage to itself add up to every hit point
 *       and shield hit point the hits told took, and to every death told, as kills;
 *   <li>the sum over the keys is the same in every grouping.
 * </ul>
 *
 * <p>And beside them:
 *
 * <ul>
 *   <li>a kill counts for the one its killing hit counts for, and for the same card play;
 *   <li>the totals of the card plays summed by their card are the totals per card;
 *   <li>every card play of a match has a deck slot, and its card a name in its side's deck.
 * </ul>
 */
class ExampleBattlesStatsTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  @TestFactory
  Stream<DynamicTest> theStatsOfEachExampleBattleAddUp() throws IOException {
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

    CombatStats stats = CombatStats.attach(battle.getWorld());
    // What the battle told, beside the stats, to hold them to.
    List<Hit> hits = new ArrayList<>();
    List<Death> deaths = new ArrayList<>();
    Map<TowerEntity, Integer> towersAtStart = new IdentityHashMap<>();
    battle
        .getWorld()
        .addCombatObserver(
            new CombatObserver() {
              @Override
              public void hit(Hit hit) {
                hits.add(hit);
              }

              @Override
              public void died(Death death) {
                deaths.add(death);
              }
            });
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void afterPrePass(int tick, List<WorldEntity> present) {
                for (WorldEntity entity : present) {
                  if (entity instanceof TowerEntity tower
                      && tower.getTargetView().isCrownTowerTarget()) {
                    towersAtStart.putIfAbsent(tower, tower.getHitPoints().getHitPoints());
                  }
                }
              }
            });

    int ticks = reference.path("executed_ticks").asInt();
    assertThat(ticks).isPositive();
    for (int tick = 0; tick < ticks; tick++) {
      battle.getBattle().step();
    }

    List<Credit> credits = stats.credits();
    Totals told =
        new Totals(
            hits.stream().mapToLong(Hit::hitPointsLost).sum(),
            hits.stream().mapToLong(Hit::shieldLost).sum(),
            hits.stream()
                .filter(h -> h.target().getTargetView().isCrownTowerTarget())
                .mapToLong(Hit::hitPointsLost)
                .sum(),
            deaths.size());
    assertThat(told.damage()).isPositive();
    assertThat(towersAtStart).isNotEmpty();
    long towersLost = 0;
    for (Map.Entry<TowerEntity, Integer> entry : towersAtStart.entrySet()) {
      towersLost += entry.getValue() - entry.getKey().getHitPoints().getHitPoints();
    }
    assertThat(told.towerDamage()).isEqualTo(towersLost);

    List<Function<Credit, ?>> groupings =
        List.of(
            Groupings.perObject(),
            Groupings.perSideAndName(),
            Groupings.perCardPlay(),
            Groupings.perCard());
    Totals credited = null;
    for (Function<Credit, ?> grouping : groupings) {
      Tally<?> tally = Tally.of(credits, grouping);
      // Each crown tower's lost hit points: the tower damage on it over every key and no source.
      for (Map.Entry<TowerEntity, Integer> entry : towersAtStart.entrySet()) {
        TowerEntity tower = entry.getKey();
        Tally<?> onTower =
            Tally.of(credits.stream().filter(c -> c.target() == tower).toList(), grouping);
        assertThat(onTower.toItself().towerDamage()).isZero();
        assertThat(onTower.credited().towerDamage() + onTower.noSource().towerDamage())
            .as("hit points %s lost", tower.name())
            .isEqualTo(entry.getValue() - tower.getHitPoints().getHitPoints());
      }
      // The keys and the two buckets add up to everything told.
      assertThat(tally.total()).isEqualTo(told);
      // The sum over the keys is the same in every grouping.
      if (credited == null) {
        credited = tally.credited();
      }
      assertThat(tally.credited()).isEqualTo(credited);
    }

    // A kill counts for the one its killing hit, told just before it, counts for.
    for (int i = 0; i < credits.size(); i++) {
      Credit kill = credits.get(i);
      if (kill.kill()) {
        Credit killing = credits.get(i - 1);
        assertThat(killing.kill()).isFalse();
        assertThat(killing.target()).isSameAs(kill.target());
        assertThat(kill.by()).as("the kill of %s", kill.target().name()).isSameAs(killing.by());
        // And for the card play its killing hit counts for.
        if (!kill.noSource() && !kill.toItself()) {
          assertThat(Groupings.perCardPlay().apply(kill))
              .as("the kill of %s", kill.target().name())
              .isEqualTo(Groupings.perCardPlay().apply(killing));
        }
      }
    }

    // The card plays summed by their card are the cards, and each card play names a deck card.
    Tally<CardPlay> perCardPlay = stats.by(Groupings.perCardPlay());
    Tally<DeckCard> perCard = stats.by(Groupings.perCard());
    Map<DeckCard, Totals> rolledUp = new LinkedHashMap<>();
    perCardPlay
        .byKey()
        .forEach((play, totals) -> rolledUp.merge(play.card(), totals, Totals::plus));
    assertThat(rolledUp).isEqualTo(perCard.byKey());
    for (CardPlay play : perCardPlay.byKey().keySet()) {
      if (play.origin() == Origin.PLAY) {
        assertThat(play.deckSlot()).as("%s", play).isNotNegative();
        assertThat(play.card().name(battle)).as("%s", play).isPresent();
      } else {
        assertThat(play.card().name(battle)).as("%s", play).isEmpty();
      }
    }
  }
}
