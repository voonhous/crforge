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
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The enemy card play listener, as the Barbarian King's rage quest listens: each card play of the
 * other team schedules its action on the owner, a play of the owner's own team schedules nothing,
 * and once its stop gate holds the run leaves and hears no more plays.
 *
 * <p>The altered tables give the Knight a starting action that listens for enemy plays, counts each
 * into TestVariable and stops once the count is 2.
 */
class BattleRunOnCardDeployTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The start cooldown: the first tick a card play of a match may run. */
  private static final int OPEN = Shipped.startCooldownTicks();

  private static final String LISTEN = "Test_enemy_plays_listen";
  private static final String COUNT = "Test_enemy_plays_count";

  /** An action row of a class, its fields to fill. */
  private static ObjectNode action(ObjectNode rows, String name, String type) {
    ObjectNode row = rows.putObject(name);
    row.putNull("class");
    row.put("ClassType", type);
    ObjectNode fields = row.putObject("fields");
    fields.put("ClassType", type);
    return fields;
  }

  private static GameTables tables(Path folder) throws IOException {
    GameData.altered(
        folder,
        "actions",
        actions -> {
          ObjectNode listen = action(actions, LISTEN, "ActionRunOnCardDeploy");
          listen.put("AcceptedOwners", "EnemyOnly");
          listen.put("ActionToRunOnAcceptedCard", COUNT);
          listen.put("ForceStopIfTrue", GameData.TEST_VARIABLE + " >= 2");
          ObjectNode count = action(actions, COUNT, "ActionSetVariable");
          count.put("Variable", GameData.TEST_VARIABLE);
          count.put("Value", GameData.TEST_VARIABLE + " + 1");
        });
    GameData.alterLoaded(
        folder,
        "characters",
        characters -> GameData.columns(characters, "Knight").put("OnStartingAction", LISTEN));
    GameData.addTestVariable(folder);
    return GameTables.load(folder);
  }

  @Test
  @DisplayName(
      "each enemy play schedules the count on the owner, an own play schedules nothing, and the"
          + " run stops hearing once its stop gate holds")
  void theEnemyPlaysAreCountedUntilTheStop(@TempDir Path folder) throws IOException {
    GameTables tables = tables(folder);
    BattleRecords records = new BattleRecords(tables);
    Standard1v1Battle battle = new Standard1v1Battle(tables);
    List<String> heard = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void cardPlayHeard(
                  int tick,
                  WorldEntity owner,
                  String action,
                  int side,
                  String played,
                  String deployed,
                  int total,
                  String scheduled) {
                if (owner.name().equals("k_0")) {
                  heard.add(side + " " + played + " " + scheduled);
                }
              }
            });
    battle.play(OPEN, records.card("Knight"), LEVEL, 0, 3500, 8000, "k");
    battle.play(OPEN + 40, records.card("Archer"), LEVEL, 1, 3500, 24000, "a");
    battle.play(OPEN + 60, records.card("Archer"), LEVEL, 0, 14500, 8000, "b");
    battle.play(OPEN + 80, records.card("Archer"), LEVEL, 1, 14500, 24000, "c");
    battle.play(OPEN + 100, records.card("Archer"), LEVEL, 1, 3500, 26000, "d");
    while (battle.getBattle().getTick() < OPEN + 120) {
      battle.getBattle().step();
    }

    assertThat(heard).containsExactly("1 Archer " + COUNT, "0 Archer null", "1 Archer " + COUNT);
    CharacterEntity knight = knight(battle);
    assertThat(knight.variable(battle.getWorld().variableKey(GameData.TEST_VARIABLE))).isEqualTo(2);
  }

  /** The first Knight, the one side 0 played. */
  private static CharacterEntity knight(Standard1v1Battle battle) {
    for (var entity : battle.getWorld().getHolder().entities()) {
      if (entity instanceof CharacterEntity unit && unit.getData().name().equals("Knight")) {
        return unit;
      }
    }
    throw new AssertionError("no Knight on the field");
  }
}
