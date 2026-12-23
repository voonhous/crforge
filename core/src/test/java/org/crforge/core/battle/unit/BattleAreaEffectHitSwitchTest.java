/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * An area effect row that sets an air or ground hit switch (HitsAir, HitsGround). No area effect
 * row of the client range sets either, so such a row is refused as it is read, naming the row and
 * the switch. A row with neither a filter nor a shape then hits nothing, so what its hit would do
 * is refused, while what such a row of the tables does - its lifetime, its radius and its hit
 * schedule - is not.
 */
class BattleAreaEffectHitSwitchTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The hand-written row; no configured table holds it. */
  private static final String ROW = "TestHitSwitchArea";

  /** A point on the bottom side's left, away from every tower. */
  private static final int X = 3500;

  private static final int Y = 11500;

  /**
   * The configured tables with one hand-written area effect row added after every configured one: a
   * circle of 2000 that lasts 1000 ms, with no filter and the given switch set.
   */
  private static GameTables withSwitch(Path folder, String column) throws IOException {
    return withRow(folder, columns -> columns.put(column, true));
  }

  /**
   * The configured tables with the hand-written row added after every configured one: a circle of
   * 2000 that lasts 1000 ms and hits every 100 ms, with no filter, and whatever the edit writes.
   */
  private static GameTables withRow(Path folder, Consumer<ObjectNode> edit) throws IOException {
    return GameData.altered(
        folder,
        "area_effect_objects",
        rows -> {
          int index = rows.size();
          ObjectNode row = rows.putObject(ROW);
          row.put("index", index);
          row.put("class", "LogicAreaEffectObjectData");
          ObjectNode columns = row.putObject("columns");
          columns.put("Rarity", "Common");
          columns.put("LifeDuration", 1000);
          columns.put("Radius", 2000);
          columns.put("HitSpeed", 100);
          edit.accept(columns);
        });
  }

  @ParameterizedTest
  @ValueSource(strings = {"HitsAir", "HitsGround"})
  @DisplayName("an area effect row that sets a hit switch is refused as it is read")
  void aHitSwitchIsRefused(String column, @TempDir Path folder) throws IOException {
    Standard1v1Battle match = new Standard1v1Battle(withSwitch(folder, column), LEVEL, false);
    match.placeAreaEffect(1, ROW, LEVEL, 0, X, Y, "area");

    assertThatThrownBy(
            () -> {
              for (int step = 0; step < 3; step++) {
                match.getBattle().step();
              }
            })
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessage(
            "the area effect "
                + ROW
                + " sets "
                + column
                + ", a hit switch that no area effect row of the client range sets, which is not"
                + " modelled");
  }

  @Test
  @DisplayName(
      "an area effect row with neither a filter nor a shape is refused by what its hit would do, and"
          + " read as it is without one")
  void aRowWithoutAFilterHitsNothing(@TempDir Path folder) throws IOException {
    GameTables configured = GameData.tables();
    GameRow zap = configured.table("area_effect_objects").row("Zap");
    GameRow delivery = configured.table("area_effect_objects").row("RoyalDeliveryArea");
    GameRow clone = configured.table("area_effect_objects").row("Clone");
    GameTables hitting =
        withRow(
            Files.createDirectories(folder.resolve("hitting")),
            columns -> {
              columns.put("Damage", 100);
              columns.put("Pushback", 500);
              columns.put("Buff", zap.string("Buff"));
              columns.put("BuffTime", 500);
              columns.put("Projectile", delivery.string("Projectile"));
              columns.put("OnHitAction", clone.string("OnHitAction"));
              columns.put("Clone", true);
            });
    assertThat(new BattleRecords(hitting).areaEffect(ROW).unmodelledColumns())
        .containsExactlyInAnyOrder(
            "Damage", "Pushback", "Buff", "Projectile", "OnHitAction", "Clone");

    GameTables plain = withRow(Files.createDirectories(folder.resolve("plain")), columns -> {});
    assertThat(new BattleRecords(plain).areaEffect(ROW).unmodelledColumns()).isEmpty();
    assertThat(new BattleRecords(plain).areaEffect(ROW).filterHits()).isFalse();
  }
}
