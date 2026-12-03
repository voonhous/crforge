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
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A counter's instigator action runs on the holder of the hit's source, and the game evaluates an
 * action's expressions on the owner of the holder it runs on: a condition in the instigator action
 * reads the source, not the owner of the counter. The Ronin's reflect leans on it in data version
 * 17.456.261206, whose stun is filtered by whether the source is a dashing Golden Knight.
 *
 * <p>The hand-written rows: a parrier whose starting action is a counter, its instigator action a
 * filter on {@code has_data(Test_striker)} that writes TestVariable 1 on its true branch and 2 on
 * its false branch, and a striker, a plain melee walker, that walks into it and hits it.
 */
class CounterInstigatorActionTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  private static final String PARRIER = "Test_parrier";

  private static final String STRIKER = "Test_striker";

  /** The configured tables with the parrier, the striker and the counter's rows. */
  private static GameTables tables(Path folder) throws IOException {
    GameData.altered(
        folder,
        "actions",
        actions -> {
          ObjectNode counter = WrittenRows.action(actions, "Test_parry", "ActionCounter");
          counter.put("Cooldown", 3500);
          counter.put("DefenseScalar", 0);
          counter.put("DeployActive", true);
          counter.putObject("InstigatorAction").put("action", "Test_answer");
          ObjectNode answer = WrittenRows.action(actions, "Test_answer", "ActionFilter");
          answer.put("Condition", "has_data(" + STRIKER + ")");
          answer.putObject("OnTrueAction").put("action", "Test_read_striker");
          answer.putObject("OnFalseAction").put("action", "Test_read_parrier");
          write(actions, "Test_read_striker", 1);
          write(actions, "Test_read_parrier", 2);
        });
    GameData.alterLoaded(
        folder,
        "characters",
        characters -> {
          WrittenRows.walker(characters, PARRIER).put("OnStartingAction", "Test_parry");
          WrittenRows.walker(characters, STRIKER);
        });
    GameData.addTestVariable(folder);
    return GameTables.load(folder);
  }

  /** A write of a constant to TestVariable on whoever the row runs on. */
  private static void write(ObjectNode actions, String name, int value) {
    ObjectNode fields = WrittenRows.action(actions, name, "ActionSetVariable");
    fields.put("Variable", GameData.TEST_VARIABLE);
    fields.put("Value", value);
  }

  @Test
  @DisplayName("a condition of a counter's instigator action reads the hit's source")
  void theInstigatorActionReadsTheSource(@TempDir Path folder) throws IOException {
    GameTables tables = tables(folder);
    BattleRecords records = new BattleRecords(tables);
    Standard1v1Battle match = new Standard1v1Battle(tables, LEVEL, false);
    CharacterEntity parrier =
        match.deploy(0, records.unit(PARRIER), LEVEL, 0, 3500, 14000, "parrier");
    CharacterEntity striker =
        match.deploy(0, records.unit(STRIKER), LEVEL, 1, 3500, 15200, "striker");
    int key = match.getWorld().variableKey(GameData.TEST_VARIABLE);
    for (int tick = 0; tick < 200 && striker.variable(key) == 0; tick++) {
      match.getBattle().step();
    }

    assertThat(striker.variable(key))
        .as("the filter ran on the striker's holder and read the striker's row")
        .isEqualTo(1);
    assertThat(parrier.variable(key)).as("nothing ran on the parrier").isZero();
  }
}
