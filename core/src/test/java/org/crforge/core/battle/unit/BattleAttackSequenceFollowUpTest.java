/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.pathfinding.combat.DamageResult;
import org.crforge.core.pathfinding.target.HitQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * An attack sequence entry's additional attack actions and its DamageSpecialOverride, as the
 * evolved Battle Ram's follow-up uses them: after a landed hit, the entry the hit read schedules
 * its additional action on the attacker with the target as cause, and a charged direct hit deals
 * the DamageSpecialOverride of the entry the index then selects in place of the row's
 * DamageSpecial.
 *
 * <p>The scene: a Prince, its row given KeepChargingAfterAttack so that every hit after its charge
 * is a charged one, walks at the top side's left princess tower, whose towers do not shoot, and
 * charges into it. The test reads the damage of its first hits on the tower. The sequence the scene
 * writes is hand-written: two entries in the order, the mode None, so only an action moves the
 * index, and a hand-written index-setting action.
 */
class BattleAttackSequenceFollowUpTest {

  /** The unit the scene plays. */
  private static final String UNIT = "Prince";

  /** The hand-written action that sets the attack sequence index to 1. */
  private static final String FOLLOW_UP = "TestUseFollowUp";

  /** A second hand-written index-setting action, setting it to 0. */
  private static final String OTHER = "TestUseFirst";

  /** A hand-written action of a class whose run after a hit is not established. */
  private static final String UNHELD = "TestTakeDamage";

  /** How many of the Prince's hits on the tower the test reads. */
  private static final int HITS = 3;

  /** Long enough for the deploy, the walk, the charge and the hits. */
  private static final int TICKS = 600;

  /** The damage of the Prince's first hits on the top side's left princess tower. */
  private static List<Integer> hits(GameTables tables) {
    BattleRecords records = new BattleRecords(tables);
    Standard1v1Battle match = new Standard1v1Battle(tables, Standard1v1Battle.DEFAULT_LEVEL, false);
    CharacterEntity prince = match.deploy(0, records.unit(UNIT), 11, 0, 3500, 18000);
    List<Integer> damage = new ArrayList<>();
    match
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void directHitDealt(
                  int tick, WorldEntity target, int amount, DamageResult result) {
                if (target instanceof TowerEntity && target.side() == 1) {
                  damage.add(amount);
                }
              }
            });
    for (int step = 0; step < TICKS && damage.size() < HITS; step++) {
      match.getBattle().step();
    }
    assertThat(prince.getUnit().movement().getChargeProgress())
        .as("the Prince is still charged after its hits")
        .isGreaterThanOrEqualTo(HitQueries.CHARGE_COMPLETE);
    assertThat(damage).as("the Prince's hits on the tower").hasSize(HITS);
    return damage;
  }

  /**
   * The tables with the Prince's row keeping its charge after an attack, the two hand-written
   * index-setting actions added, and the row's columns then edited.
   *
   * @param folder the folder to copy the tables into
   * @param prince what is written into the Prince's columns
   */
  private static GameTables tables(Path folder, Consumer<ObjectNode> prince) throws IOException {
    Files.createDirectories(folder);
    GameData.altered(
        folder,
        "characters",
        rows -> {
          ObjectNode columns = GameData.columns(rows, UNIT);
          columns.put("KeepChargingAfterAttack", true).put("AttackPushBack", 2000);
          prince.accept(columns);
        });
    GameData.alterLoaded(
        folder,
        "actions",
        rows -> {
          setIndex(rows, FOLLOW_UP, 1);
          setIndex(rows, OTHER, 0);
          ObjectNode damage = rows.putObject(UNHELD);
          damage.put("class", "LogicActionTakeDamageData");
          damage.put("ClassType", "ActionTakeDamage");
          damage
              .putObject("fields")
              .put("ClassType", "ActionTakeDamage")
              .putObject("Damage")
              .put("BaseDamage", 40);
        });
    return GameTables.load(folder);
  }

  /** Adds an index-setting action row. */
  private static void setIndex(ObjectNode rows, String name, int index) {
    ObjectNode row = rows.putObject(name);
    row.put("class", "LogicActionSetAttackSequenceIndexData");
    row.put("ClassType", "ActionSetAttackSequenceIndex");
    row.putObject("fields")
        .put("ClassType", "ActionSetAttackSequenceIndex")
        .put("AttackIndex", index);
  }

  /** Half the Prince's own DamageSpecial: the override the scenes write. */
  private static int override() {
    return GameData.tables().table("characters").row(UNIT).intValue("DamageSpecial") / 2;
  }

  /**
   * Writes the order [0, 1], the mode None and two entries: the first edited by {@code first}, the
   * second carrying the override.
   */
  private static Consumer<ObjectNode> sequence(Consumer<ObjectNode> first) {
    return columns -> {
      columns.put("AttackSequenceMode", "None");
      columns.putArray("AttackSequence").add(0).add(1);
      ArrayNode list = columns.putArray("AttackSequenceList");
      first.accept(list.addObject());
      list.addObject().put("DamageSpecialOverride", override());
    };
  }

  /** The hits of the Prince with only its charge kept, and with its DamageSpecial the override. */
  private static int[] plainAndOverridden(Path folder) throws IOException {
    int plain = hits(tables(folder.resolve("plain"), columns -> {})).get(0);
    int overridden =
        hits(tables(folder.resolve("overridden"), c -> c.put("DamageSpecial", override()))).get(0);
    assertThat(overridden).as("the override deals other damage").isNotEqualTo(plain);
    return new int[] {plain, overridden};
  }

  @Test
  @DisplayName(
      "the first entry's additional attack action moves the index after the hit, so the next"
          + " charged hits deal the second entry's DamageSpecialOverride")
  void theFollowUpDealsTheOverride(@TempDir Path folder) throws IOException {
    int[] expected = plainAndOverridden(folder);
    List<Integer> damage =
        hits(
            tables(
                folder.resolve("sequence"),
                sequence(
                    entry ->
                        entry
                            .put("AdditionalOnNormalAttackAction", FOLLOW_UP)
                            .put("AdditionalOnSpecialAttackAction", FOLLOW_UP))));
    assertThat(damage).containsExactly(expected[0], expected[1], expected[1]);
  }

  @Test
  @DisplayName("without an action moving the index the second entry's override is never read")
  void anEntryNotSelectedIsNotRead(@TempDir Path folder) throws IOException {
    int[] expected = plainAndOverridden(folder);
    List<Integer> damage = hits(tables(folder.resolve("sequence"), sequence(entry -> {})));
    assertThat(damage).containsOnly(expected[0]);
  }

  @Test
  @DisplayName(
      "a list of one entry's DamageSpecialOverride is read too, from the first charged hit")
  void anOrderOfOneReadsTheOverride(@TempDir Path folder) throws IOException {
    int[] expected = plainAndOverridden(folder);
    List<Integer> damage =
        hits(
            tables(
                folder.resolve("one"),
                columns ->
                    columns
                        .putArray("AttackSequenceList")
                        .addObject()
                        .put("DamageSpecialOverride", override())));
    assertThat(damage).containsOnly(expected[1]);
  }

  @Test
  @DisplayName(
      "an entry whose normal and special additional attack actions differ is refused, as is one"
          + " naming an action whose run after a hit is not established; one naming an index set"
          + " for both is read")
  void unheldAdditionalActionsAreRefused(@TempDir Path folder) throws IOException {
    assertThat(unmodelled(folder.resolve("differ"), FOLLOW_UP, OTHER))
        .contains("AttackSequenceList");
    assertThat(unmodelled(folder.resolve("unheld"), UNHELD, UNHELD)).contains("AttackSequenceList");
    assertThat(unmodelled(folder.resolve("held"), FOLLOW_UP, FOLLOW_UP))
        .doesNotContain("AttackSequenceList");
  }

  /** The Prince's unmodelled columns with the first entry naming the two additional actions. */
  private static List<String> unmodelled(Path folder, String normal, String special)
      throws IOException {
    GameTables tables =
        tables(
            folder,
            sequence(
                entry ->
                    entry
                        .put("AdditionalOnNormalAttackAction", normal)
                        .put("AdditionalOnSpecialAttackAction", special)));
    return new BattleRecords(tables).unit(UNIT).unmodelledColumns();
  }
}
