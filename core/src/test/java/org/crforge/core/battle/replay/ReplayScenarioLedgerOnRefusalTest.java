/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.GameTables;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The reader's ledger after a read it stops at a refusal: the keys written before the refusal, in
 * their order, at each depth of the replay. A field's pinned value is checked before its line is
 * written, so the line of the refused field itself is never there; the lines of a section written
 * after its fields are read are not there when one of its fields is refused.
 */
class ReplayScenarioLedgerOnRefusalTest {

  private static GameTables tables;

  @BeforeAll
  static void loadTables() {
    tables = GameData.tables();
  }

  /** The keys a reader's ledger holds, in order. */
  private static List<String> keys(ReplayScenario reader) {
    return List.copyOf(reader.mapping().keySet());
  }

  /** The every-field replay's ledger keys written before a key. */
  private static List<String> before(String key) {
    return ReplayScenarioLedgerTest.everyField().keysBefore(key);
  }

  /** Reads a replay that is refused with the input given, and returns the reader. */
  private static ReplayScenario refused(ObjectNode scenario, String input) {
    ReplayScenario reader = new ReplayScenario(tables);
    assertThatThrownBy(() -> reader.translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageEndingWith(": " + input);
    return reader;
  }

  @Test
  void holdsTheCaptureBlocksLineWrittenBeforeItsChecks() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    scenario.put(ReplayCapture.FIELD, 5);

    ReplayScenario reader = refused(scenario, ReplayCapture.FIELD + "=5");

    assertThat(keys(reader)).containsExactly(ReplayCapture.FIELD);
  }

  @Test
  void holdsTheRootLinesBeforeARefusedRootPin() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    scenario.putArray("srs").add(1);

    ReplayScenario reader = refused(scenario, "srs=[1]");

    assertThat(keys(reader)).containsExactlyElementsOf(before("srs"));
  }

  @Test
  void holdsTheHeaderLinesBeforeARefusedHeaderPin() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ((ObjectNode) scenario.path("battle")).put("lvlcap", 1);

    ReplayScenario reader = refused(scenario, "lvlcap=1");

    assertThat(keys(reader)).containsExactlyElementsOf(before("lvlcap"));
  }

  @Test
  void holdsAPlayersPinLineButNoneOfThePlayersDataLinesWhenALaterSideIsRefused() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ((ObjectNode) scenario.at("/battle/hbd/0")).put("rgptwhl", -1);
    ((ObjectNode) scenario.at("/battle/hbd/1")).put(ReplayFormat.KING_LEVEL_FIELD, 0);

    ReplayScenario reader = refused(scenario, "battle.hbd[1].kt=0");

    // The pin's line is written as side 0's entry is read; the lines of the players' data are
    // written after both entries.
    List<String> expected = new ArrayList<>(before("battle.hbd[i]"));
    expected.add("battle.hbd[0].rgptwhl");
    assertThat(keys(reader)).containsExactlyElementsOf(expected);
  }

  @Test
  void holdsSide0sTowerLinesUpToTheRefusedLevelIndex() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ((ObjectNode) scenario.at("/battle/deck0/sc/0")).put("l", 1000);

    ReplayScenario reader = refused(scenario, "battle.deck0.sc[0].l=1000");

    assertThat(keys(reader)).containsExactlyElementsOf(before("battle.deckN.sc[0].d"));
  }

  @Test
  void holdsEverySideLineOfSide0WhenSide1IsRefused() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ((ObjectNode) scenario.at("/battle/avatar1")).put("zz", 1);

    ReplayScenario reader = refused(scenario, "battle.avatar1.zz");

    assertThat(keys(reader)).containsExactlyElementsOf(before("cardlvlmin"));
  }

  @Test
  void holdsNoCommandLineWhenACommandsTypeIsRefused() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ((ObjectNode) scenario.at("/cmd/0")).put("ct", -1);

    ReplayScenario reader = refused(scenario, "cmd[0].ct");

    assertThat(keys(reader)).containsExactlyElementsOf(before("sid"));
  }

  @Test
  void holdsThePlaysPinLineWhenItsItemIsRefused() {
    ObjectNode scenario = ReaderFixtures.everyField(tables);
    ObjectNode item = (ObjectNode) scenario.at("/cmd/0/c/sel");
    int packed = ScenarioItems.withDeckIndex(item.path("pd").asInt(), 5);
    item.put("pd", packed);

    ReplayScenario reader = new ReplayScenario(tables);
    assertThatThrownBy(() -> reader.translate(scenario))
        .isInstanceOf(UnsupportedScenarioException.class)
        .hasMessageStartingWith("a play whose packed item is not one its deck card can carry: ");

    // The play's sid is pinned before its item is read; the commands' lines come after them all.
    assertThat(keys(reader)).containsExactlyElementsOf(before("cmd[i].ct"));
  }
}
