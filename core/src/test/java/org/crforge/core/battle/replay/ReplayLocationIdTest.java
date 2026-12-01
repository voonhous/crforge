/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.crforge.core.battle.GameData;
import org.junit.jupiter.api.Test;

class ReplayLocationIdTest {
  @Test
  void aLocationKeepsItsWireIdAfterEarlierRowsWereRemoved() {
    var tables = GameData.tables();
    var locations = tables.table("locations");
    var row = locations.row("PvP_shocktober");
    int id = ReplayDataIds.of(locations, row);
    assertThat(id).isEqualTo(15000207);
    assertThat(new ReplayScenario(tables).find(id)).contains(row);
    if (GameData.client17()) {
      assertThat(row.index()).isNotEqualTo(id % 1_000_000);
    }
  }

  @Test
  void aNewLocationUsesItsNativeClassAndNameHash() {
    assumeTrue(GameData.client17());
    var tables = GameData.tables();
    var locations = tables.table("locations");
    var row = locations.row("PvP_fightholidayspirit");
    assertThat(row.intValue("LegacyGlobalId")).isZero();
    // Exact wire identifier observed from the current native location row.
    int id = 1473399674;
    assertThat(ReplayDataIds.of(locations, row)).isEqualTo(id);
    assertThat(new ReplayScenario(tables).find(id)).contains(row);
    var scenario = Scenarios.knightWithEveryField();
    ((com.fasterxml.jackson.databind.node.ObjectNode) scenario.path("battle")).put("location", id);
    assertThat(new ReplayScenario(tables).survey(ScenarioItems.fitted(scenario, tables))).isEmpty();
  }
}
