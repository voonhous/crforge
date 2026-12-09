/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The stop condition of a lasting effect row: the run pass asks it of the effect's run as it asks
 * it of every other run, and a run it stops leaves the holder, the last run moved into its place.
 * So an effect that shows nothing the battle reads still changes the order the holder steps its
 * other runs in, as the visual of the Giant Buffer's enchantment does when the enchantment ends.
 *
 * <p>The altered tables give the Mini Pekka a starting group of four parts, all at once: a looping
 * effect whose stop condition holds once TestStop is 1, two intervals that fire on every step, the
 * first writing 1 into TestVariable and the second 2, and, 300 ms later, a part that sets TestStop
 * to 1. The holder lists the effect first, then the two intervals, so TestVariable shows which
 * interval fired last on a step.
 */
class BattleEffectStopGateTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String START = "Test_stop_gate_start";
  private static final String EFFECT = "Test_stop_gate_effect";
  private static final String FIRST = "Test_stop_gate_first";
  private static final String SECOND = "Test_stop_gate_second";
  private static final String WRITE_FIRST = "Test_stop_gate_write_first";
  private static final String WRITE_SECOND = "Test_stop_gate_write_second";
  private static final String STOP = "Test_stop_gate_stop";

  /** The variable the effect's stop condition reads; no configured table declares it. */
  private static final String STOP_VARIABLE = "TestStop";

  /** An action row of a class, its fields to fill. */
  private static ObjectNode action(ObjectNode rows, String name, String type) {
    ObjectNode row = rows.putObject(name);
    row.put("class", "Logic" + type + "Data");
    row.put("ClassType", type);
    ObjectNode fields = row.putObject("fields");
    fields.put("ClassType", type);
    return fields;
  }

  /** An interval that fires on every step, writing a value into TestVariable. */
  private static void everyStep(ObjectNode rows, String name, String write, int value) {
    ObjectNode interval = action(rows, name, "ActionInterval");
    interval.put("Interval", 50);
    interval.put("StartCounterAt", 50);
    interval.putObject("ActionToExecute").put("action", write);
    ObjectNode set = action(rows, write, "ActionSetVariable");
    set.put("Variable", GameData.TEST_VARIABLE);
    set.put("Value", String.valueOf(value));
  }

  private static GameTables tables(Path folder) throws IOException {
    GameData.altered(
        folder,
        "actions",
        actions -> {
          ObjectNode group = action(actions, START, "ActionGroup");
          group.putArray("SubActions").addObject().put("action", EFFECT);
          group.withArray("SubActions").addObject().put("action", FIRST);
          group.withArray("SubActions").addObject().put("action", SECOND);
          group.withArray("SubActions").addObject().put("action", STOP);
          group.putArray("SubActionsDelay").add(0).add(0).add(0).add(300);
          ObjectNode effect = action(actions, EFFECT, "ActionPlayEffect");
          effect.put("Effect", "test_effect");
          effect.put("EffectFlags", "Looping");
          effect.put("ForceStopIfTrue", STOP_VARIABLE + " == 1");
          everyStep(actions, FIRST, WRITE_FIRST, 1);
          everyStep(actions, SECOND, WRITE_SECOND, 2);
          ObjectNode stop = action(actions, STOP, "ActionSetVariable");
          stop.put("Variable", STOP_VARIABLE);
          stop.put("Value", "1");
        });
    GameData.alterLoaded(
        folder,
        "characters",
        characters -> GameData.columns(characters, "MiniPekka").put("OnStartingAction", START));
    GameData.addTestVariable(folder);
    GameData.alterLoaded(
        folder,
        "variables",
        rows -> {
          int index = rows.size();
          ObjectNode row = rows.putObject(STOP_VARIABLE);
          row.put("index", index);
          row.put("class", "LogicVariableData");
          row.putObject("columns");
        });
    return GameTables.load(folder);
  }

  /** The Mini Pekka, the battle stepped until it is on the field. */
  private static CharacterEntity miniPekka(Standard1v1Battle battle) {
    while (true) {
      for (var entity : battle.getWorld().getHolder().entities()) {
        if (entity instanceof CharacterEntity unit && unit.getData().name().equals("MiniPekka")) {
          return unit;
        }
      }
      battle.getBattle().step();
    }
  }

  /** What an interval writes into TestVariable each time it fires. */
  private static int written(String interval) {
    return interval.equals(FIRST) ? 1 : 2;
  }

  /** The names of the rows of the runs a unit's holder lists, in its order. */
  private static List<String> running(CharacterEntity unit) {
    return ((ActionHolder) unit.actions())
        .running().stream().map(ActionInstance::getAction).map(a -> a.name()).toList();
  }

  @Test
  @DisplayName(
      "an effect's stop condition ends its run, and the last run takes its place in the order")
  void theEffectsStopReordersTheRuns(@TempDir Path folder) throws IOException {
    Standard1v1Battle battle = new Standard1v1Battle(tables(folder), LEVEL, false);
    battle.play(1, battle.getWorld().getRecords().card("MiniPekka"), LEVEL, 0, 3500, 8000, "mp");
    CharacterEntity unit = miniPekka(battle);
    int value = battle.getWorld().variableKey(GameData.TEST_VARIABLE);
    int stop = battle.getWorld().variableKey(STOP_VARIABLE);
    while (unit.variable(value) == 0) {
      battle.getBattle().step();
    }
    // The holder lists the effect first and the two intervals after it, in the order its pending
    // pass started them; the one listed last fires last on a step.
    List<String> listed = running(unit);
    assertThat(listed).hasSize(3);
    assertThat(listed.get(0)).isEqualTo(EFFECT);
    assertThat(listed.subList(1, 3)).containsExactlyInAnyOrder(FIRST, SECOND);
    String middle = listed.get(1);
    String last = listed.get(2);
    assertThat(unit.variable(value))
        .as("the interval listed last fires last")
        .isEqualTo(written(last));

    while (unit.variable(stop) == 0) {
      battle.getBattle().step();
    }
    for (int step = 0; step < 3; step++) {
      battle.getBattle().step();
    }
    assertThat(running(unit))
        .as("the effect's run left, the last interval moved into its place")
        .containsExactly(last, middle);
    assertThat(unit.variable(value))
        .as("the other interval now fires last")
        .isEqualTo(written(middle));
  }
}
