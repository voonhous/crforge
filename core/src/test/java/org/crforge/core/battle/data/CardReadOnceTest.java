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
import org.crforge.core.battle.deploy.DeployCard;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A battle's records build each card, and find its family's champions, once: a later play of the
 * card answers the same, and a card that is refused is refused at every ask. The cards are written
 * by the test.
 */
class CardReadOnceTest {

  private static final String WALKER = "WrittenWalker";
  private static final String CARD = "WrittenCard";
  private static final String REFUSED = "RefusedCard";

  @Test
  @DisplayName("a card and its family are read once; a refused card is refused each time")
  void cards(@TempDir Path folder) throws IOException {
    GameData.altered(folder, "characters", rows -> WrittenRows.walker(rows, WALKER));
    GameData.alterLoaded(
        folder,
        "spells_characters",
        rows -> {
          WrittenRows.card(rows, CARD, 3).put("SummonCharacter", WALKER);
          WrittenRows.card(rows, REFUSED, 3)
              .put("SummonCharacter", WALKER)
              .put("AreaEffectObject", "NoSuchArea");
        });
    BattleRecords records = new BattleRecords(GameTables.load(folder));

    DeployCard card = records.card(CARD);

    assertThat(card.unit().name()).isEqualTo(WALKER);
    assertThat(records.card(CARD)).isSameAs(card);
    assertThat(records.familyChampions(CARD)).isEmpty();
    assertThat(records.familyChampions(CARD)).isSameAs(records.familyChampions(CARD));
    for (int ask = 0; ask < 2; ask++) {
      assertThatThrownBy(() -> records.card(REFUSED))
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageStartingWith(REFUSED + " makes an area effect as well as a unit");
      assertThatThrownBy(() -> records.familyChampions(REFUSED))
          .isInstanceOf(UnsupportedOperationException.class);
    }
  }
}
