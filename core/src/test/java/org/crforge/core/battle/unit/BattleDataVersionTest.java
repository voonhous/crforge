/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.pathfinding.grid.TileMap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The battle models the rules of one game client: it plays tables of the data versions that client
 * runs and refuses any other, and its rules hold before any tables are loaded.
 */
class BattleDataVersionTest {

  /** The configured tables copied into a folder with every file's header naming a data version. */
  private static GameTables labelled(Path folder, String version) throws IOException {
    Path source = GameTables.configuredDirectory().orElseThrow();
    ObjectMapper mapper = new ObjectMapper();
    try (Stream<Path> files = Files.list(source)) {
      for (Path file : files.filter(f -> f.toString().endsWith(".json")).toList()) {
        ObjectNode document = (ObjectNode) mapper.readTree(file.toFile());
        document.put(GameTables.VERSION_FIELD, version);
        mapper.writeValue(folder.resolve(file.getFileName()).toFile(), document);
      }
    }
    return GameTables.load(folder);
  }

  @Test
  @DisplayName(
      "tables of a data version the modelled client has not run are refused as the battle loads"
          + " them, naming the version")
  void anotherDataVersionIsRefused(@TempDir Path folder) throws IOException {
    GameTables older = labelled(folder, "14.593.1");

    assertThatThrownBy(() -> new Standard1v1Battle(older))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("the battle models data versions")
        .hasMessageContaining("does not play tables of data version 14.593.1");
  }

  @Test
  @DisplayName("tables of 16.635.3, served only to the closed 16.635.1 range, are refused")
  void theClosedRangesDataVersionIsRefused(@TempDir Path folder) throws IOException {
    GameTables closed = labelled(folder, GameVersions.DATA_16_635_3);

    assertThatThrownBy(() -> new Standard1v1Battle(closed))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("the battle models data versions")
        .hasMessageContaining("does not play tables of data version 16.635.3");
  }

  @Test
  @DisplayName("tables of each data version the modelled client runs are played")
  void theClientsDataVersionsArePlayed() {
    // Every data version the battle plays whose tables this build made: the lock's compatible
    // versions, the configured one always among them.
    Path root = GameTables.configuredDirectory().orElseThrow().getParent();
    List<String> built =
        GameVersions.BATTLE_DATA.stream()
            .filter(version -> Files.isDirectory(root.resolve(version)))
            .sorted()
            .toList();
    assertThat(built).contains(GameData.tables().version());
    for (String version : built) {
      Standard1v1Battle battle = new Standard1v1Battle(GameTables.load(root.resolve(version)));
      battle.getBattle().step();
      assertThat(battle.getWorld().getRecords()).isNotNull();
    }
    assertThat(GameData.tables().version()).isIn(GameVersions.BATTLE_DATA);
  }

  @Test
  @DisplayName(
      "a battle world drops a unit's route at a pushback's end before any tables are loaded")
  void thePushbackRuleNeedsNoTables() {
    BattleWorld world = new BattleWorld(TileMap.standard1v1());
    assertThat(world.getMovementGlobals().pushbackEndDropsRoute()).isTrue();
  }
}
