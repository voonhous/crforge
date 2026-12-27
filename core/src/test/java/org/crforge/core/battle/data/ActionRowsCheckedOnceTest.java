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
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.action.BattleAction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The checks of an action row that read the tables alone run once for a row that passes them: its
 * action is still built anew for every owner, and a row that is refused is refused at every build,
 * whatever was built before it. The rows are written by the test.
 */
class ActionRowsCheckedOnceTest {

  /** A binding that notes every expression it is asked to compile. */
  private static ActionBinding noting(List<String> compiled) {
    return new ActionBinding() {
      @Override
      public IntSupplier expression(String text) {
        compiled.add(text);
        return () -> 0;
      }

      @Override
      public int variableKey(String name) {
        return name.hashCode();
      }

      @Override
      public LongSupplier tags() {
        return () -> 0;
      }
    };
  }

  /** The tables with a waiting row, a row of an unread column and two rows that chain in a loop. */
  private static ActionRows rows(Path folder) throws IOException {
    GameTables tables =
        GameData.altered(
            folder,
            "actions",
            rows -> {
              WrittenRows.action(rows, "Waits", "ActionWaitToActivate").put("Condition", "7");
              WrittenRows.action(rows, "Refused", "ActionGroup").put("NoSuchColumn", 1);
              WrittenRows.action(rows, "Loops", "ActionGroup")
                  .putObject("NextAction")
                  .put("action", "LoopsBack");
              WrittenRows.action(rows, "LoopsBack", "ActionGroup")
                  .putObject("NextAction")
                  .put("action", "Loops");
            });
    return new ActionRows(tables, new BattleRecords(tables));
  }

  @Test
  @DisplayName("a row built twice gives each owner its own action, its expressions its own")
  void eachOwnerHasItsOwnAction(@TempDir Path folder) throws IOException {
    ActionRows rows = rows(folder);
    List<String> first = new ArrayList<>();
    List<String> second = new ArrayList<>();

    BattleAction one = rows.build("Waits", noting(first));
    BattleAction two = rows.build("Waits", noting(second));

    assertThat(two).isNotSameAs(one);
    assertThat(first).containsExactly("7");
    assertThat(second).containsExactly("7");
  }

  @Test
  @DisplayName("a refused row is refused at every build, with the same reason")
  void aRefusedRowIsRefusedEveryTime(@TempDir Path folder) throws IOException {
    ActionRows rows = rows(folder);
    rows.build("Waits", noting(new ArrayList<>()));
    for (int build = 0; build < 2; build++) {
      assertThatThrownBy(() -> rows.build("Refused", noting(new ArrayList<>())))
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessage("Refused sets NoSuchColumn, which is not modelled");
      assertThatThrownBy(() -> rows.build("Loops", noting(new ArrayList<>())))
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageStartingWith("Loops chains NextAction back to itself");
    }
  }
}
