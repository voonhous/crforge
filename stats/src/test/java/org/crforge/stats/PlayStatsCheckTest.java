/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.Origin;
import org.crforge.stats.PlayStatsCheck.Difference;
import org.crforge.stats.PlayStatsCheck.HitFacts;
import org.crforge.stats.PlayStatsCheck.Numbers;
import org.crforge.stats.PlayStatsCheck.Play;
import org.junit.jupiter.api.Test;

/**
 * The reader of the game's per-play statistics and the check that holds crforge's stats to them, on
 * hand-written statistics and hand-made credits: no game data and no recorded battle.
 */
class PlayStatsCheckTest {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  /** A record of a statistics file: its counters are the sums of its events. */
  private static ObjectNode record(String card, int variant, int[]... events) {
    ObjectNode record = MAPPER.createObjectNode();
    record.put("card", card);
    record.put("card_id", 1);
    record.put("variant", variant);
    long[] counters = new long[GameCardStats.TYPES];
    ArrayNode list = record.putArray("events");
    for (int[] event : events) {
      list.addObject().put("type", event[0]).put("cast_id", event[1]).put("amount", event[2]);
      counters[event[0]] += event[2];
    }
    ArrayNode counterList = record.putArray("counters");
    for (long counter : counters) {
      counterList.add(counter);
    }
    return record;
  }

  private static JsonNode file(List<List<ObjectNode>> sides) {
    ObjectNode file = MAPPER.createObjectNode();
    file.put("tick", 1200);
    ArrayNode list = file.putArray("sides");
    for (int side = 0; side < sides.size(); side++) {
      ObjectNode entry = list.addObject();
      entry.put("side", side);
      entry.putArray("records").addAll(sides.get(side));
    }
    return file;
  }

  @Test
  void theReaderSumsEachPlaysEventsOverItsSidesRecords() {
    // Side 0: cast 0 has events in two records (two forms of one card), cast 1 only a play event.
    // Side 1: cast 0 killed a unit and a building and hit both kinds of crown tower.
    JsonNode file =
        file(
            List.of(
                List.of(
                    record("A", 0, new int[] {0, 0, 1}, new int[] {1, 0, 300}, new int[] {0, 1, 1}),
                    record("A", 1, new int[] {1, 0, 45}, new int[] {9, 0, 7})),
                List.of(
                    record(
                        "B",
                        0,
                        new int[] {1, 0, 900},
                        new int[] {2, 0, 1},
                        new int[] {3, 0, 1},
                        new int[] {29, 0, 120},
                        new int[] {30, 0, 380}))));

    GameCardStats stats = GameCardStats.read(file);

    assertThat(stats.tick()).isEqualTo(1200);
    assertThat(stats.plays())
        .containsExactly(
            Map.entry(new Play(0, 0), new Numbers(345, 0, 0)),
            Map.entry(new Play(0, 1), new Numbers(0, 0, 0)),
            Map.entry(new Play(1, 0), new Numbers(900, 2, 500)));
  }

  @Test
  void theReaderRefusesACounterThatIsNotTheSumOfItsEvents() {
    ObjectNode record = record("A", 0, new int[] {1, 0, 300});
    ((ArrayNode) record.get("counters")).set(1, 301);
    JsonNode file = file(List.of(List.of(record), List.of()));

    assertThatThrownBy(() -> GameCardStats.read(file))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("type 1");
  }

  @Test
  void theReaderRefusesAFileOfAnotherShape() {
    ObjectNode record = record("A", 0, new int[] {1, 0, 300});
    ((ArrayNode) record.get("counters")).remove(0);

    assertThatThrownBy(() -> GameCardStats.read(file(List.of(List.of(record), List.of()))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("counters");
    assertThatThrownBy(() -> GameCardStats.read(MAPPER.createObjectNode()))
        .isInstanceOf(IllegalArgumentException.class);
    ObjectNode unknownType = record("A", 0);
    ((ArrayNode) unknownType.get("events"))
        .addObject()
        .put("type", 36)
        .put("cast_id", 0)
        .put("amount", 1);
    assertThatThrownBy(() -> GameCardStats.read(file(List.of(List.of(unknownType), List.of()))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown type");
  }

  /** Credits and the facts the rules read, one per credit, as a battle's would be. */
  private static final class Told {
    final List<Credit> credits = new ArrayList<>();
    final List<HitFacts> facts = new ArrayList<>();

    /** A hit that took its hit points from a target left with some. */
    Told hit(
        TowerEntity by, TowerEntity target, int damage, int shield, boolean crown, CardPlay play) {
      return add(
          credit(by, target, damage, shield, crown, false, play), damage + shield, 100, false, 0);
    }

    /** A credit with the facts given, of a hit that reached the target with what it asked. */
    Told add(Credit credit, int asked, int hitPointsAfter, boolean unkillable, int kamikazeTimeMs) {
      return add(credit, asked, asked, hitPointsAfter, unkillable, kamikazeTimeMs);
    }

    /** A credit with the facts given. */
    Told add(
        Credit credit,
        int asked,
        int reached,
        int hitPointsAfter,
        boolean unkillable,
        int kamikazeTimeMs) {
      credits.add(credit);
      facts.add(
          new HitFacts(
              credit.target(),
              credit.kill(),
              credit.kill() ? 0 : asked,
              credit.kill() ? 0 : reached,
              credit.kill() ? 0 : hitPointsAfter,
              unkillable,
              kamikazeTimeMs));
      return this;
    }

    /** A kill. */
    Told kill(TowerEntity by, TowerEntity target, CardPlay play, int kamikazeTimeMs) {
      return add(credit(by, target, 0, 0, false, true, play), 0, 0, false, kamikazeTimeMs);
    }

    Map<Play, Numbers> numbers() {
      return PlayStatsCheck.crforge(credits, facts);
    }
  }

  private static final CardPlay PLAY = new CardPlay(0, Origin.PLAY, 3, 2);

  @Test
  void crforgesNumbersAddTheToItselfPartAndLeaveOutObjectsWithNoDeckCard() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told =
        new Told()
            // A hit on a unit: its hit points and shield hit points.
            .hit(a, b, 100, 20, false, PLAY)
            // A hit on a crown tower: damage dealt and crown tower damage.
            .hit(a, b, 70, 0, true, PLAY)
            // Its kill.
            .kill(a, b, PLAY, 0)
            // An instant self-destruct: damage to itself and its own death count for the play.
            .hit(a, a, 50, 5, false, PLAY)
            .kill(a, a, PLAY, 0)
            // No source, no play, and a play with no deck slot credit nobody.
            .hit(null, b, 999, 0, true, null)
            .hit(b, a, 999, 0, true, new CardPlay(1, Origin.NO_PLAY, -1, -1))
            .kill(b, a, new CardPlay(1, Origin.PLAY, 4, -1), 0)
            // Another play of the other side.
            .hit(b, a, 10, 0, false, new CardPlay(1, Origin.PLAY, 0, 7));

    assertThat(told.numbers())
        .containsExactly(
            Map.entry(new Play(0, 3), new Numbers(245, 2, 70)),
            Map.entry(new Play(1, 0), new Numbers(10, 0, 0)));
  }

  @Test
  void aTimedSelfDestructCountsNothingItsDrainNorItsDeath() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told =
        new Told()
            .hit(a, b, 40, 0, false, PLAY)
            // Two drain steps on itself and the death they cause, of a row with a Kamikaze time.
            .add(credit(a, a, 85, 0, false, false, PLAY), 85, 73, false, 500)
            .add(credit(a, a, 73, 0, false, false, PLAY), 85, 0, false, 500)
            .kill(a, a, PLAY, 500)
            // A drain step that lands at 0 hit points is left out before the rule for such hits.
            .add(credit(a, a, 0, 0, false, false, PLAY), 85, 0, false, 500);

    assertThat(told.numbers()).containsExactly(Map.entry(new Play(0, 3), new Numbers(40, 0, 0)));
    assertThat(PlayStatsCheck.timedSelfDestruct(told.credits.get(1), told.facts.get(1))).isTrue();
    assertThat(PlayStatsCheck.timedSelfDestruct(told.credits.get(0), told.facts.get(0))).isFalse();
  }

  @Test
  void aHitOnAUnitHeldAtOneHitPointCountsOneMorePoint() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told =
        new Told()
            // From 407 to 1 under a 425 hit: 406 taken, the game counts 407.
            .add(credit(a, b, 406, 0, false, false, PLAY), 425, 1, true, 0)
            // At 1, a 65 hit takes nothing: the game counts 1.
            .add(credit(a, b, 0, 0, false, false, PLAY), 65, 1, true, 0)
            // A unit that can be killed, or one whose hit took no more than it asked, is not held.
            .add(credit(a, b, 30, 0, false, false, PLAY), 31, 1, false, 0)
            .add(credit(a, b, 30, 0, false, false, PLAY), 30, 1, true, 0)
            // A hit its shield took is not held either.
            .add(credit(a, b, 0, 20, false, false, PLAY), 65, 1, true, 0);

    assertThat(told.numbers())
        .containsExactly(Map.entry(new Play(0, 3), new Numbers(406 + 1 + 1 + 30 + 30 + 20, 0, 0)));
  }

  @Test
  void aHitOnATargetAlreadyAtZeroCountsItsAmount() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told =
        new Told()
            // The hit that kills: its hit points taken, the overkill left out.
            .add(credit(a, b, 60, 0, false, false, PLAY), 130, 0, false, 0)
            .kill(a, b, PLAY, 0)
            // A second hit of the same step on the dead target: its amount, 130.
            .add(credit(a, b, 0, 0, false, false, PLAY), 130, 0, false, 0)
            // On a destroyed crown tower it is crown tower damage as well.
            .add(credit(a, b, 0, 0, true, false, PLAY), 81, 0, false, 0)
            // A hit that takes nothing from a living target counts nothing.
            .add(credit(a, b, 0, 0, false, false, PLAY), 50, 10, false, 0);

    assertThat(told.numbers())
        .containsExactly(Map.entry(new Play(0, 3), new Numbers(60 + 130 + 81, 1, 81)));
  }

  @Test
  void aHitOnATargetAlreadyAtZeroCountsTheAmountThatReachedItNotTheAmountAsked() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told =
        new Told()
            .add(credit(a, b, 60, 0, false, false, PLAY), 130, 0, false, 0)
            .kill(a, b, PLAY, 0)
            // A hit of 130 the target's damage reduction lowers to 52 on its way: the game counts
            // 52.
            .add(credit(a, b, 0, 0, false, false, PLAY), 130, 52, 0, false, 0)
            // A hit of 81 its source's crown tower percent lowers to 41 on a destroyed crown tower.
            .add(credit(a, b, 0, 0, true, false, PLAY), 81, 41, 0, false, 0);

    assertThat(told.numbers())
        .containsExactly(Map.entry(new Play(0, 3), new Numbers(60 + 52 + 41, 1, 41)));
  }

  @Test
  void factsThatDoNotPairWithTheCreditsAreRefused() {
    List<TowerEntity> towers = towers();
    TowerEntity a = towers.get(0);
    TowerEntity b = towers.get(1);
    Told told = new Told().hit(a, b, 10, 0, false, PLAY);

    assertThatThrownBy(() -> PlayStatsCheck.crforge(told.credits, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                PlayStatsCheck.crforge(
                    told.credits, List.of(new HitFacts(a, false, 10, 10, 100, false, 0))))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theComparisonCoversEveryPlayOfEitherSide() {
    Map<Play, Numbers> game =
        Map.of(new Play(0, 0), new Numbers(10, 1, 0), new Play(0, 1), new Numbers(0, 0, 0));
    Map<Play, Numbers> crforge =
        Map.of(new Play(0, 0), new Numbers(10, 1, 0), new Play(1, 2), new Numbers(5, 0, 5));

    List<Difference> differences = PlayStatsCheck.compare(game, crforge);

    assertThat(PlayStatsCheck.plays(game, crforge)).isEqualTo(3);
    assertThat(differences)
        .containsExactly(
            new Difference(new Play(1, 2), "damage dealt", 0, 5),
            new Difference(new Play(1, 2), "crown tower damage", 0, 5));
    assertThat(PlayStatsCheck.compare(game, game)).isEmpty();
    assertThat(PlayStatsCheck.compare(crforge, game))
        .extracting(Difference::play)
        .containsOnly(new Play(1, 2));
  }

  private static Credit credit(
      TowerEntity by,
      TowerEntity target,
      int damage,
      int shield,
      boolean crownTower,
      boolean kill,
      CardPlay play) {
    return new Credit(1, by, by, target, damage, shield, crownTower, kill, null, play);
  }

  /** Two entities to stand in a credit: the towers of a battle that never steps. */
  private static List<TowerEntity> towers() {
    Standard1v1Battle battle =
        new Standard1v1Battle(GameData.tables(), Standard1v1Battle.DEFAULT_LEVEL, false);
    List<TowerEntity> towers = new ArrayList<>();
    for (BattleEntity entity : battle.getBattle().getHolder().entities()) {
      if (entity instanceof TowerEntity tower) {
        towers.add(tower);
      }
    }
    assertThat(towers).hasSizeGreaterThanOrEqualTo(2);
    return towers;
  }
}
