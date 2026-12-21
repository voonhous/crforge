/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;

import org.crforge.core.battle.data.GameVersions;
import org.junit.jupiter.api.Test;

/** The command type numbers of each data version, established from that version's replays. */
class CommandTypesTest {

  @Test
  void dataVersion14_593_1PlaysWith124AndTapsAbilitiesWith178() {
    CommandTypes types = CommandTypes.of(GameVersions.DATA_14_593_1).orElseThrow();

    assertThat(types.play()).isEqualTo(124);
    assertThat(types.ability()).isEqualTo(178);
    assertThat(types.dataVersion()).isEqualTo(GameVersions.DATA_14_593_1);
  }

  @Test
  void dataVersion16_402_18PlaysWith153AndTapsAbilitiesWith189() {
    CommandTypes types = CommandTypes.of(GameVersions.DATA_16_402_18).orElseThrow();

    assertThat(types.play()).isEqualTo(153);
    assertThat(types.ability()).isEqualTo(189);
    // The numbers of 14.593.1 are no command of this version.
    assertThat(types.describe(124)).isNull();
    assertThat(types.describe(178)).isNull();
  }

  @Test
  void dataVersion16_402_19OfTheSameClientPlaysWith153AndTapsAbilitiesWith189() {
    // Client 16.402.17 ran 16.402.18 and then 16.402.19: the numbers are the client's.
    CommandTypes types = CommandTypes.of(GameVersions.DATA_16_402_19).orElseThrow();

    assertThat(types.play()).isEqualTo(153);
    assertThat(types.ability()).isEqualTo(189);
    assertThat(types.dataVersion()).isEqualTo(GameVersions.DATA_16_402_19);
    assertThat(types.describe(124)).isNull();
  }

  @Test
  void everyDataVersionOfClient16_635_1PlaysWith153AndTapsAbilitiesWith189() {
    // Client 16.635.1 builds a play for 153 and an ability command for 189, as 16.402.17 does, and
    // no command for 124 or 178.
    for (String version : GameVersions.CLIENT_16_635_13_DATA) {
      CommandTypes types = CommandTypes.of(version).orElseThrow();

      assertThat(types.dataVersion()).isEqualTo(version);
      assertThat(types.play()).isEqualTo(153);
      assertThat(types.ability()).isEqualTo(189);
      assertThat(types.describe(124)).isNull();
      assertThat(types.describe(178)).isNull();
    }
  }

  @Test
  void everyDataVersionOfClient17_456PicksADuelsDeckWith15() {
    // Client 17.456.261206 adds 15, a best-of Duel's deck pick; client 16.635.13's data version
    // has none established.
    for (String version : GameVersions.CLIENT_17_456_DATA) {
      CommandTypes types = CommandTypes.of(version).orElseThrow();

      assertThat(types.deckPick()).isEqualTo(15);
      assertThat(types.describe(15)).isEqualTo("a deck pick");
    }
    CommandTypes older = CommandTypes.of(GameVersions.DATA_16_635_8).orElseThrow();
    assertThat(older.deckPick()).isEqualTo(CommandTypes.NONE);
    assertThat(older.describe(15)).isNull();
    assertThat(older.describe(CommandTypes.NONE)).isNull();
  }

  @Test
  void aDataVersionWhoseCommandTypesAreNotEstablishedHasNone() {
    assertThat(CommandTypes.of("9.1.0")).isEmpty();
    assertThat(CommandTypes.of(null)).isEmpty();
  }

  @Test
  void namesWhatEachTypeIs() {
    CommandTypes types = CommandTypes.of(GameVersions.DATA_14_593_1).orElseThrow();

    assertThat(types.describe(124)).isEqualTo("a card play");
    assertThat(types.describe(178)).isEqualTo("an ability command");
    assertThat(types.describe(153)).isNull();
  }
}
