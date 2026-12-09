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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.SpawnedChampionTables;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A champion played as the first unit of a group, on rows the tests write: a group card summons
 * {@link #QUEEN} and two {@link #MEMBER}s, chained in that order. The queen's ability sets
 * RefundUntilGroupDelivered: its cost rides on her, marked as the group's, until an
 * ActionAbilityDelivered runs on any unit of the group. A unit that leaves with the marked cost
 * hands it on to the group's first unit, or to the next unit when it is the first; the last unit
 * left gives it back. An ActionRunOnMatchingUnitsInGroup whose filter lists the kind Self runs an
 * ActionUseAbility on the members only, and each member casts its own ability. An evolved form of
 * the card, which summons another champion, is taken by the champion slot that holds the basic
 * form's champion.
 */
class BattleGroupAbilityTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The group's first unit, a champion. */
  private static final String QUEEN = "Test_Group_Queen";

  /** The group's other two units, with an ability of their own that no slot pays for. */
  private static final String MEMBER = "Test_Group_Member";

  /** The champion the evolved form of the group card summons instead. */
  private static final String EVOLVED_QUEEN = "Test_Group_Queen_Evolved";

  /** Another champion, of a card of its own. */
  private static final String OTHER = "Test_Group_Other_Champion";

  /**
   * The queen's ability, with RefundUntilGroupDelivered; the evolved queen and the other share it.
   */
  private static final String QUEEN_ABILITY = "Test_Group_Queen_Ability";

  /** The members' ability, free, whose activation delivers. */
  private static final String MEMBER_ABILITY = "Test_Group_Member_Ability";

  /** The queen ability's cost, in whole elixir. */
  private static final int ABILITY_COST = 1;

  private static final String GROUP_CARD = "Test_Group_Card";
  private static final String EVOLVED_CARD = "Test_Group_Card_Evolved";
  private static final String OTHER_CARD = "Test_Group_Other_Card";

  /** An ActionAbilityDelivered with no column of its own. */
  private static final String DELIVERED = "Test_Group_Delivered";

  /** An action group with no part: a cast that does nothing and delivers nothing. */
  private static final String NOTHING = "Test_Group_Nothing";

  /** An ActionUseAbility. */
  private static final String USE_ABILITY = "Test_Group_Use_Ability";

  /** The use run on the group's units the filter lets through: the owner's friends, not it. */
  private static final String RUN_IN_GROUP = "Test_Group_Run_In_Group";

  /**
   * The configured tables with the rows written; the queen's ability activates the given action, or
   * nothing for null.
   */
  private static GameTables tables(Path folder, String queenActivation) throws IOException {
    SpawnedChampionTables.writeRows(folder);
    GameData.alterLoaded(
        folder,
        "characters",
        rows -> {
          WrittenRows.walker(rows, QUEEN).put("Ability", QUEEN_ABILITY);
          WrittenRows.walker(rows, MEMBER).put("Ability", MEMBER_ABILITY);
          WrittenRows.walker(rows, EVOLVED_QUEEN).put("Ability", QUEEN_ABILITY);
          WrittenRows.walker(rows, OTHER).put("Ability", QUEEN_ABILITY);
        });
    GameData.alterLoaded(
        folder,
        "character_abilities",
        rows -> {
          WrittenRows.row(rows, QUEEN_ABILITY, "CharacterAbility")
              .put("Name", QUEEN_ABILITY)
              .put("IsChampion", true)
              .put("ManaCost", ABILITY_COST)
              .put("RefundWindow", 50)
              .put("TriggerDelay", 0)
              .put("CastTime", 0)
              .put("RefundUntilGroupDelivered", true)
              .put("OnActivationAction", queenActivation);
          WrittenRows.row(rows, MEMBER_ABILITY, "CharacterAbility")
              .put("Name", MEMBER_ABILITY)
              .put("TriggerDelay", 0)
              .put("CastTime", 0)
              .put("OnActivationAction", DELIVERED);
        });
    GameData.addTestFilter(folder, columns -> ((ArrayNode) columns.get("Filters")).add("Self"));
    GameData.alterLoaded(
        folder,
        "actions",
        rows -> {
          WrittenRows.action(rows, DELIVERED, "ActionAbilityDelivered");
          WrittenRows.group(rows, NOTHING, new int[0]);
          WrittenRows.action(rows, USE_ABILITY, "ActionUseAbility");
          ObjectNode run =
              WrittenRows.action(rows, RUN_IN_GROUP, "ActionRunOnMatchingUnitsInGroup");
          run.put("ObjectFilter", GameData.TEST_FILTER);
          run.putObject("ActionToRun").put("action", USE_ABILITY);
        });
    GameData.alterLoaded(
        folder,
        "spells_characters",
        rows -> {
          ObjectNode group =
              WrittenRows.card(rows, GROUP_CARD, SpawnedChampionTables.CARD_COST)
                  .put("IsAGroup", true)
                  .put("ForceToStartingHand", true);
          group.putArray("SummonCharactersList").add(QUEEN).add(MEMBER).add(MEMBER);
          group.putArray("SummonCharactersOffsetsX").add(0).add(-1500).add(1500);
          group.putArray("SummonCharactersOffsetsY").add(0).add(0).add(0);
          group.putArray("SummonCharactersDelayList").add(0).add(0).add(0);
          group.putArray("EvolvedSpells").add(EVOLVED_CARD);
          WrittenRows.card(rows, OTHER_CARD, SpawnedChampionTables.CARD_COST)
              .put("SummonCharacter", OTHER)
              .put("SummonNumber", 1);
        });
    GameData.alterLoaded(
        folder,
        "spells_evolved",
        rows ->
            WrittenRows.row(rows, EVOLVED_CARD, "Spell")
                .put("Name", EVOLVED_CARD)
                .put("Rarity", "Common")
                .put("ManaCost", SpawnedChampionTables.CARD_COST)
                .put("DarkElixirCost", 1)
                .put("SummonCharacter", EVOLVED_QUEEN)
                .put("SummonNumber", 1));
    return GameTables.load(folder);
  }

  /** A battle of the group card and fillers against fillers, with its ability events listed. */
  private static final class Scene {
    final Standard1v1Battle battle;
    final LadderMatch match;
    final List<String> requested = new ArrayList<>();
    final List<String> fired = new ArrayList<>();
    final List<String> handedOn = new ArrayList<>();
    final List<String> returned = new ArrayList<>();

    Scene(GameTables tables, List<String> deck, int[] slots) {
      battle = new Standard1v1Battle(tables, LEVEL, false);
      match =
          battle.startLadderMatch(deck, SpawnedChampionTables.fillers(), 0, 0, slots, new int[8]);
      battle
          .getWorld()
          .addObserver(
              new WorldObserver() {
                @Override
                public void abilityRequested(int tick, CharacterEntity unit, boolean now) {
                  requested.add(unit.name());
                }

                @Override
                public void abilityFired(int tick, CharacterEntity unit) {
                  fired.add(unit.name());
                }

                @Override
                public void undeliveredCostHandedOn(
                    int tick, CharacterEntity unit, CharacterEntity heir, int mana) {
                  handedOn.add(unit.name() + " " + heir.name() + " " + mana);
                }

                @Override
                public void undeliveredCostReturned(
                    int tick, CharacterEntity unit, int mana, int before, int after) {
                  returned.add(unit.name() + " " + mana);
                }
              });
    }

    Scene(GameTables tables) {
      this(tables, SpawnedChampionTables.deck(GROUP_CARD), new int[8]);
    }

    /**
     * Plays the group card on the first tick side 0 holds its cost and the ability's, keeps its
     * units where they stand, steps past their deploy and uses the queen's ability; it pays.
     */
    List<CharacterEntity> playAndUse() {
      while (battle.getBattle().getTick() < match.getStartCooldownTicks()
          || match.side(0).wholeElixir() < SpawnedChampionTables.CARD_COST + ABILITY_COST) {
        battle.getBattle().step();
      }
      int tick = battle.getBattle().getTick();
      battle.play(
          tick, battle.getWorld().getRecords().card(GROUP_CARD), LEVEL, 0, 9000, 10000, "q");
      run(tick);
      Standard1v1Battle.Play play = battle.getPlays().get(battle.getPlays().size() - 1);
      assertThat(play.matchCode()).isZero();
      List<CharacterEntity> units = play.units();
      assertThat(units).extracting(CharacterEntity::name).containsExactly("q_0", "q_1", "q_2");
      for (CharacterEntity unit : units) {
        unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      }
      step(25);
      int use = battle.getBattle().getTick();
      battle.useAbility(use, 0, "q_0", "a");
      run(use);
      List<Standard1v1Battle.AbilityUse> uses = battle.getAbilityUses();
      AbilityCommand.Outcome outcome = uses.get(uses.size() - 1).outcome();
      assertThat(outcome.code()).isEqualTo(AbilityCommand.OK);
      return units;
    }

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        battle.getBattle().step();
      }
    }

    void run(int lastTick) {
      while (battle.getBattle().getTick() <= lastTick) {
        battle.getBattle().step();
      }
    }

    /** Kills a unit, which lands at the damage drain of the next step, and steps until it left. */
    void kill(CharacterEntity unit) {
      battle.getWorld().getHits().kill(unit, null);
      step(4);
      assertThat(HitPoints.alive(unit.getHitPoints())).isFalse();
      assertThat(battle.getWorld().getHolder().isListed(unit)).isFalse();
    }
  }

  @Test
  @DisplayName(
      "an undelivered group cost is handed on as the queen leaves, to the next unit as the first"
          + " leaves, and given back only as the last unit of the group leaves")
  void theGroupCostIsHandedOnAndGivenBackByTheLast(@TempDir Path folder) throws IOException {
    Scene scene = new Scene(tables(folder, NOTHING));
    List<CharacterEntity> units = scene.playAndUse();
    scene.step(10);
    assertThat(units.get(0).getUndeliveredCost()).isEqualTo(ABILITY_COST);
    assertThat(units.get(0).isUndeliveredGroupCost()).isTrue();

    scene.kill(units.get(0));
    assertThat(scene.handedOn).containsExactly("q_0 q_1 " + ABILITY_COST);
    assertThat(scene.returned).isEmpty();
    assertThat(units.get(1).getUndeliveredCost()).isEqualTo(ABILITY_COST);

    // q_1 is now the chain's first unit: its cost goes to the unit after it.
    scene.kill(units.get(1));
    assertThat(scene.handedOn).containsExactly("q_0 q_1 1", "q_1 q_2 1");
    assertThat(scene.returned).isEmpty();

    int before = scene.battle.getWorld().elixir(0);
    scene.kill(units.get(2));
    assertThat(scene.returned).containsExactly("q_2 " + ABILITY_COST);
    // Four steps of regeneration at most beside the cost given back.
    assertThat(scene.battle.getWorld().elixir(0) - before)
        .isBetween(ABILITY_COST * KingElixir.SCALE, 2 * ABILITY_COST * KingElixir.SCALE - 1);
  }

  @Test
  @DisplayName(
      "the queen's use runs ActionUseAbility on the members only, each casts its own ability, and"
          + " a member's delivery takes the group's cost off the queen: nothing is handed on or"
          + " given back")
  void aMembersDeliveryTakesTheGroupCostOffTheQueen(@TempDir Path folder) throws IOException {
    Scene scene = new Scene(tables(folder, RUN_IN_GROUP));
    List<CharacterEntity> units = scene.playAndUse();
    scene.step(10);
    // The queen asked once, by the command; the Self kind kept her out of the group run.
    assertThat(scene.requested).containsExactly("q_0", "q_1", "q_2");
    assertThat(scene.fired).containsExactlyInAnyOrder("q_0", "q_1", "q_2");
    assertThat(units.get(0).getUndeliveredCost()).isZero();
    assertThat(units.get(0).isUndeliveredGroupCost()).isFalse();

    for (CharacterEntity unit : units) {
      scene.kill(unit);
    }
    assertThat(scene.handedOn).isEmpty();
    assertThat(scene.returned).isEmpty();
  }

  @Test
  @DisplayName(
      "an evolved play whose champion no slot holds goes to the slot that holds the basic form's"
          + " champion, not to the slot an earlier play left behind")
  void anEvolvedPlayGoesToTheSlotOfItsBasicForm(@TempDir Path folder) throws IOException {
    List<String> deck = new ArrayList<>(SpawnedChampionTables.deck(GROUP_CARD));
    deck.set(1, OTHER_CARD);
    int[] slots = new int[8];
    slots[0] = MatchSide.EVOLUTION_SLOT;
    Scene scene = new Scene(tables(folder, NOTHING), deck, slots);
    TowerEntity king = scene.battle.getWorld().kingTower(0);
    // The deck pass from the last card: the other champion in the first slot, the queen second.
    assertThat(king.championSlot(1).getChampion().name()).isEqualTo(OTHER);
    assertThat(king.championSlot(2).getChampion().name()).isEqualTo(QUEEN);

    MatchSide side = scene.match.side(0);
    List<Standard1v1Battle.Play> groupPlays = new ArrayList<>();
    // The group card whenever it is in the hand, else a filler, until it was played twice: the
    // first play plain, which counts, the second evolved.
    for (int tick = scene.match.getStartCooldownTicks() + 20; groupPlays.size() < 2; tick += 60) {
      assertThat(tick).isLessThan(5000);
      scene.run(tick - 1);
      int pick = -1;
      for (int index : side.getHand().slots()) {
        if (index == 0) {
          pick = 0;
          break;
        }
        if (pick < 0 && index >= 2) {
          pick = index;
        }
      }
      String card = side.deck().get(pick).name();
      scene.battle.play(
          tick, scene.battle.getWorld().getRecords().card(card), LEVEL, 0, 9000, 10000, "p" + tick);
      scene.run(tick);
      Standard1v1Battle.Play play = scene.battle.getPlays().get(scene.battle.getPlays().size() - 1);
      assertThat(play.matchCode()).as(card).isZero();
      if (pick == 0) {
        groupPlays.add(play);
      }
    }
    assertThat(groupPlays.get(1).units())
        .extracting(unit -> unit.getData().name())
        .containsExactly(EVOLVED_QUEEN);
    assertThat(king.championSlot(2).getChampion().name()).isEqualTo(EVOLVED_QUEEN);
    assertThat(king.championSlot(1).getChampion().name()).isEqualTo(OTHER);
  }
}
