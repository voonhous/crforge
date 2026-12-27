/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Path;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.filter.GameObjectFilter;
import org.crforge.core.battle.unit.BuffData;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A battle's records build each buff and each game object filter from its row once: a later ask
 * answers the same record, and a row that is refused is refused at every ask. The rows are written
 * by the test.
 */
class BuffAndFilterReadOnceTest {

  private static final String REFUSED_FILTER = "RefusedFilter";

  @Test
  @DisplayName("a buff is built once and answers its own row; a refused one is refused each time")
  void buffs(@TempDir Path folder) throws IOException {
    BattleRecords records =
        new BattleRecords(
            GameData.altered(
                folder,
                "character_buffs",
                rows -> {
                  WrittenRows.row(rows, "SlowBuff", "CharacterBuff")
                      .put("Rarity", "Common")
                      .put("SpeedMultiplier", -35);
                  WrittenRows.row(rows, "FastBuff", "CharacterBuff")
                      .put("Rarity", "Common")
                      .put("SpeedMultiplier", 40)
                      .put("NoSuchColumn", 1);
                  WrittenRows.row(rows, "RefusedBuff", "CharacterBuff")
                      .put("Rarity", "NoSuchRarity");
                }));

    BuffData slow = records.buff("SlowBuff");
    BuffData fast = records.buff("FastBuff");

    assertThat(slow.speedMultiplier()).isEqualTo(-35);
    assertThat(fast.speedMultiplier()).isEqualTo(40);
    assertThat(fast.unmodelledColumns()).containsExactly("NoSuchColumn");
    assertThat(records.buff("SlowBuff")).isSameAs(slow);
    assertThat(records.buff("FastBuff")).isSameAs(fast);
    for (int ask = 0; ask < 2; ask++) {
      assertThatThrownBy(() -> records.buff("RefusedBuff"))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("no published rarity NoSuchRarity");
    }
  }

  @Test
  @DisplayName("a filter is built once; one that sets an unread column is refused each time")
  void filters(@TempDir Path folder) throws IOException {
    GameData.altered(
        folder,
        "game_object_filters",
        rows ->
            WrittenRows.row(rows, REFUSED_FILTER, "GameObjectFilter").put("NoSuchColumn", true));
    GameData.addTestFilter(folder, columns -> {});
    BattleRecords records = new BattleRecords(GameTables.load(folder));

    GameObjectFilter filter = records.filter(GameData.TEST_FILTER);

    assertThat(filter.isMatchTypeCharacters()).isTrue();
    assertThat(records.filter(GameData.TEST_FILTER)).isSameAs(filter);
    for (int ask = 0; ask < 2; ask++) {
      assertThatThrownBy(() -> records.filter(REFUSED_FILTER))
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessage(
              "the game object filter "
                  + REFUSED_FILTER
                  + " sets columns not modelled: [NoSuchColumn]");
    }
  }
}
