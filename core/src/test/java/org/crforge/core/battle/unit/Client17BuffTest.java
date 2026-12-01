/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;

import org.crforge.core.battle.GameData;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionRow;
import org.crforge.core.battle.action.Heal;
import org.crforge.core.battle.data.GameVersions;
import org.junit.jupiter.api.Test;

/**
 * Client 17 native witnesses: per-hit amounts, one protection stage, and healing before damage. The
 * explicit typed rows select the new behavior even when the surrounding test tables are 16.
 */
class Client17BuffTest {
  private static Standard1v1Battle battle() {
    return new Standard1v1Battle(GameData.tables());
  }

  private static CharacterEntity knight(Standard1v1Battle battle) {
    CharacterEntity unit = battle.deploy(0, GameData.unit("Knight"), 11, 0, 3500, 10000);
    battle.getBattle().step();
    return unit;
  }

  private static BuffData damage(int frequency) {
    return BuffData.builder()
        .name("TypedDamage17")
        .rarity(GameData.unit("Knight").rarity())
        .hitFrequency(frequency)
        .damage(new BuffDamage(33, -1, 9, false))
        .build();
  }

  @Test
  void queuedHealingSavesAUnitBeforeEarlierQueuedLethalDamage() {
    Standard1v1Battle battle = battle();
    CharacterEntity unit = knight(battle);
    unit.getHitPoints().setHitPoints(20);
    // Both one-shot buffs are visited on the same tick. Native 17 queues 33 damage and 39
    // healing, then drains healing first: 20 + 39 - 33 = 26, with the unit still alive.
    unit.getBuffs().apply(damage(-1), 1000, 0, null, 1);
    unit.getBuffs()
        .apply(
            BuffData.builder()
                .name("TypedHeal17")
                .rarity(GameData.unit("Knight").rarity())
                .hitFrequency(-1)
                .heal(new HealType(39, -1, 100, true))
                .build(),
            1000,
            0,
            null,
            0);
    battle.getBattle().step();
    assertThat(unit.getHitPoints().getHitPoints()).isEqualTo(26);
    assertThat(battle.getWorld().liveEntity(unit.getId())).isSameAs(unit);
  }

  @Test
  void perHitDamageIsNotMultipliedByTheIntervalAndIsScaledAtTheBuffLevel() {
    Standard1v1Battle battle = battle();
    CharacterEntity unit = knight(battle);
    int before = unit.getHitPoints().getHitPoints();
    unit.getBuffs().apply(damage(550), 1000, 10, null, 1);
    for (int i = 0; i < 11; i++) {
      battle.getBattle().step();
    }
    // Native 10e73fc: 33 at Common packed level 10 is 84, regardless of the 550ms period.
    assertThat(before - unit.getHitPoints().getHitPoints()).isEqualTo(84);
  }

  @Test
  void typedDamageLosesProtectionOnlyOnce() {
    Standard1v1Battle battle = battle();
    CharacterEntity unit = knight(battle);
    int before = unit.getHitPoints().getHitPoints();
    unit.getBuffs()
        .apply(
            BuffData.builder()
                .name("Protection17")
                .rarity(GameData.unit("Knight").rarity())
                .damageReduction(50)
                .build(),
            1000,
            0,
            null,
            0);
    unit.getBuffs().apply(damage(-1), 1000, 0, null, 1);
    battle.getBattle().step();
    assertThat(before - unit.getHitPoints().getHitPoints()).isEqualTo(16);
  }

  @Test
  void actionHealingScalesItsBaseAndExpressionAtTheCausesLevel() {
    Standard1v1Battle battle = battle();
    CharacterEntity source = battle.deploy(0, GameData.unit("Knight"), 11, 0, 3500, 10000);
    CharacterEntity target = battle.deploy(0, GameData.unit("Knight"), 1, 0, 4500, 10000);
    battle.getBattle().step();
    target.getHitPoints().setHitPoints(20);
    target.queueHeal(source, new HealType(39, -1, 100, true), 1);
    assertThat(target.getHitPoints().getHitPoints()).isEqualTo(20);
    battle.getWorld().getHits().drainTypedHits();
    // Native 0x13033e8 with a Common packed-level-10 cause: scale(39 + 1) = 102.
    assertThat(target.getHitPoints().getHitPoints()).isEqualTo(122);
  }

  @Test
  void client17DrainsHealingQueuedByTheLastActionPassBeforeTheTickEnds() {
    Standard1v1Battle battle = battle();
    CharacterEntity unit = knight(battle);
    unit.getHitPoints().setHitPoints(20);
    Heal heal =
        new Heal(
            ActionRow.builder().name("LateHeal").phase(3).build(),
            () -> 0,
            new HealType(39, -1, 100, false));
    unit.actionHolder().schedule(heal, ActionHolder.OWN_DELAY);
    battle.getBattle().step();
    boolean sameTick = GameVersions.CLIENT_17_456_DATA.contains(GameData.tables().version());
    assertThat(unit.getHitPoints().getHitPoints()).isEqualTo(sameTick ? 59 : 20);
    battle.getBattle().step();
    assertThat(unit.getHitPoints().getHitPoints()).isEqualTo(59);
  }

  @Test
  void lowerCapHealingPreservesExistingOverheal() {
    Standard1v1Battle battle = battle();
    CharacterEntity unit = knight(battle);
    int maximum = unit.getHitPoints().getMaximum();
    unit.getHitPoints().setHitPoints(maximum + 10);
    unit.queueHeal(new HealType(39, -1, 100, false), 0);
    battle.getWorld().getHits().drainTypedHits();
    assertThat(unit.getHitPoints().getHitPoints()).isEqualTo(maximum + 10);
  }
}
