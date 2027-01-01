/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.action.CountingRun;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An interval's ResetTimerCondition and MaxRepetitions: the run counts the times its counter ran
 * out, and once the count has reached MaxRepetitions the run ends on its next update, before its
 * counter moves. Without the column it never ends on its own; 0 ends it on its first update, before
 * it ever fires.
 *
 * <p>In the repetition tests the altered tables give the Mini Pekka a starting interval of 100 ms,
 * starting at 100 ms, that adds one to TestVariable on the Mini Pekka each time it fires. The
 * battle runs for 3 seconds, long enough for 30 firings.
 */
class BattleIntervalRepetitionsTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String START = "Test_repeat_start";

  private static final String COUNT = "Test_repeat_count";

  /** The steps the battle runs: 3 seconds. */
  private static final int STEPS = 60;

  /** An action row of a class, its fields to fill. */
  private static ObjectNode action(ObjectNode rows, String name, String type) {
    ObjectNode row = rows.putObject(name);
    row.put("class", "Logic" + type + "Data");
    row.put("ClassType", type);
    ObjectNode fields = row.putObject("fields");
    fields.put("ClassType", type);
    return fields;
  }

  /**
   * The configured tables with the Mini Pekka's counting interval.
   *
   * @param configure the changes to the interval for this test
   */
  private static GameTables countingInterval(Path folder, Consumer<ObjectNode> configure)
      throws IOException {
    GameData.altered(
        folder,
        "actions",
        actions -> {
          ObjectNode interval = action(actions, START, "ActionInterval");
          interval.put("Interval", 100);
          interval.put("StartCounterAt", 100);
          configure.accept(interval);
          interval.putObject("ActionToExecute").put("action", COUNT);
          ObjectNode count = action(actions, COUNT, "ActionSetVariable");
          count.put("Variable", GameData.TEST_VARIABLE);
          count.put("Value", GameData.TEST_VARIABLE + " + 1");
        });
    GameData.alterLoaded(
        folder,
        "characters",
        characters -> GameData.columns(characters, "MiniPekka").put("OnStartingAction", START));
    GameData.addTestVariable(folder);
    return GameTables.load(folder);
  }

  private static CharacterEntity playMiniPekka(Standard1v1Battle battle) {
    battle.play(1, battle.getWorld().getRecords().card("MiniPekka"), LEVEL, 0, 3500, 8000, "mp");
    while (battle.getBattle().getTick() <= STEPS) {
      battle.getBattle().step();
    }
    return battle.getWorld().getHolder().entities().stream()
        .filter(CharacterEntity.class::isInstance)
        .map(CharacterEntity.class::cast)
        .filter(unit -> unit.getData().name().equals("MiniPekka"))
        .findFirst()
        .orElseThrow();
  }

  /** Plays one Mini Pekka for the bottom side and answers how often its interval fired. */
  private static int firings(GameTables tables) {
    Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);
    return playMiniPekka(battle).variable(battle.getWorld().variableKey(GameData.TEST_VARIABLE));
  }

  @Test
  @DisplayName("a reset restores StartCounterAt and holds it until the condition clears")
  void resetRestartsTheCounter(@TempDir Path folder) throws IOException {
    GameTables tables =
        countingInterval(
            folder,
            row ->
                row.put("StartCounterAt", 150)
                    .put("MaxRepetitions", 2)
                    .put("PauseTag", "NO_MOVE")
                    .put("ResetTimerCondition", GameData.TEST_VARIABLE + " < 0"));
    Standard1v1Battle match = new Standard1v1Battle(tables);
    Battle battle = match.getBattle();
    BattleWorld world = match.getWorld();
    battle.step();
    TowerEntity king = world.kingTower(0);
    int key = world.variableKey(GameData.TEST_VARIABLE);
    var interval = world.getActions().build(START, world.binding(king));
    king.actionHolder().start(interval);
    var run =
        king.actionHolder().running().stream()
            .filter(instance -> instance.getAction() == interval)
            .findFirst()
            .orElseThrow();
    CountingRun clock = (CountingRun) run;
    battle.step();
    assertThat(clock.counter()).isEqualTo(100);
    long pause = world.getActions().tagMask("NO_MOVE");
    king.getView().setPendingFlags(king.getView().getPendingFlags() | pause);
    king.setVariable(key, -1);
    battle.step();
    assertThat(clock.counter()).as("a pause holds the counter before the reset").isEqualTo(100);
    for (int i = 0; i < 4; i++) {
      battle.step();
      assertThat(clock.counter()).isEqualTo(150);
    }
    assertThat(king.variable(key)).isEqualTo(-1);
    king.setVariable(key, 0);
    battle.step();
    battle.step();
    assertThat(king.variable(key)).isZero();
    assertThat(clock.counter()).isEqualTo(50);
    for (int i = 0; i < 6; i++) {
      battle.step();
    }
    assertThat(king.variable(key)).isEqualTo(2);
    assertThat(run.isFinished()).isTrue();
  }

  @Test
  @DisplayName("the charge clock waits through the restart tick before advancing the stage")
  void chargeClockRestarts() {
    String clock = "ZapMachine_EV1_Data_ChargeClock";
    GameTables tables = GameData.tables();
    assumeTrue(tables.hasAction(clock));
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    BattleWorld world = match.getWorld();
    Battle battle = match.getBattle();
    // Run just the shipped clock on a unit with targeting enabled.
    CharacterEntity unit = playMiniPekka(match);
    int stage = world.variableKey("ZapMachine_EV1_Data_ChargeStage");
    int restart = world.variableKey("ZapMachine_EV1_Data_ChargeRestartAt");
    unit.setVariable(restart, (battle.getTick() + 1) * Battle.STEP_MS);
    unit.actionHolder().start(world.getActions().build(clock, world.binding(unit)));
    battle.step();
    battle.step();
    assertThat(unit.variable(stage)).isZero();
    battle.step();
    assertThat(unit.variable(stage)).isOne();
  }

  @Test
  @DisplayName("MaxRepetitions 2 ends the run after its second firing")
  void theRunEndsAfterItsRepetitions(@TempDir Path folder) throws IOException {
    assertThat(firings(countingInterval(folder, row -> row.put("MaxRepetitions", 2)))).isEqualTo(2);
  }

  @Test
  @DisplayName("MaxRepetitions 0 ends the run before it ever fires")
  void zeroRepetitionsNeverFire(@TempDir Path folder) throws IOException {
    assertThat(firings(countingInterval(folder, row -> row.put("MaxRepetitions", 0)))).isZero();
  }

  @Test
  @DisplayName("without MaxRepetitions the run keeps firing every interval")
  void withoutTheColumnTheRunNeverEnds(@TempDir Path folder) throws IOException {
    assertThat(firings(countingInterval(folder, row -> {}))).isGreaterThan(10);
  }
}
