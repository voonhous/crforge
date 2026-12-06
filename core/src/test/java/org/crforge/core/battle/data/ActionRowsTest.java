/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.crforge.core.battle.Shipped.actionName;
import static org.crforge.core.battle.Shipped.actionNames;
import static org.crforge.core.battle.Shipped.number;
import static org.crforge.core.battle.Shipped.numbers;
import static org.crforge.core.battle.Shipped.text;
import static org.crforge.core.battle.Shipped.texts;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionOwner;
import org.crforge.core.battle.action.AirToGround;
import org.crforge.core.battle.action.AnimationModifier;
import org.crforge.core.battle.action.BarbBarrelHeroReRoll;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.action.Berserk;
import org.crforge.core.battle.action.BossBanditAbility;
import org.crforge.core.battle.action.CannonBarrage;
import org.crforge.core.battle.action.CannonProjectileSpawn;
import org.crforge.core.battle.action.CaptureCharacter;
import org.crforge.core.battle.action.ChangeGameObjectData;
import org.crforge.core.battle.action.Clone;
import org.crforge.core.battle.action.CreateParallelProjectiles;
import org.crforge.core.battle.action.DamageType;
import org.crforge.core.battle.action.DamagingPushBack;
import org.crforge.core.battle.action.DoPushbackFromInstigator;
import org.crforge.core.battle.action.ExecutionerEvoProjectile;
import org.crforge.core.battle.action.ForcedAnimation;
import org.crforge.core.battle.action.GhostEvo;
import org.crforge.core.battle.action.Group;
import org.crforge.core.battle.action.Hide;
import org.crforge.core.battle.action.InertAction;
import org.crforge.core.battle.action.Knockback;
import org.crforge.core.battle.action.LaserBall;
import org.crforge.core.battle.action.MegaMinionHeroAbility;
import org.crforge.core.battle.action.OverrideAbilityButtonState;
import org.crforge.core.battle.action.PlayAnimationIfHasTarget;
import org.crforge.core.battle.action.PopBalloons;
import org.crforge.core.battle.action.ProjectileDeflected;
import org.crforge.core.battle.action.ReadyChampionAbility;
import org.crforge.core.battle.action.ResetPath;
import org.crforge.core.battle.action.ResetTarget;
import org.crforge.core.battle.action.RollingProjectile;
import org.crforge.core.battle.action.RunActionOnInstigatorDeath;
import org.crforge.core.battle.action.SetIndicatorOnTarget;
import org.crforge.core.battle.action.ShapeSelector;
import org.crforge.core.battle.action.SpawnBuff;
import org.crforge.core.battle.action.SpawnGuard;
import org.crforge.core.battle.action.TargetIndicatorAttack;
import org.crforge.core.battle.action.Taunt;
import org.crforge.core.battle.action.TimerQuest;
import org.crforge.core.battle.action.WarpCharacter;
import org.crforge.core.battle.spawn.SpawnAreaEffect;
import org.crforge.core.battle.spawn.SpawnCharacters;
import org.crforge.core.battle.spawn.SpawnProjectile;
import org.crforge.core.battle.unit.ChampionController;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.TowerEntity;
import org.crforge.core.pathfinding.EntityFlags;
import org.crforge.core.pathfinding.combat.HitPoints;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The battle's actions built from the game's action rows: each class from its columns, the actions
 * a row names built in turn, game tags as their bits, expressions compiled for the entity, and
 * every row of the data either built or refused by name.
 */
class ActionRowsTest {

  /** Which bit of a tag word each flag is, as the configured tables number the game tags. */
  private static final EntityFlags BITS = EntityFlags.of(GameData.tables());

  /** A binding that compiles nothing: every expression answers 0, every variable its hash. */
  private static final ActionBinding INERT_BINDING =
      new ActionBinding() {
        @Override
        public IntSupplier expression(String text) {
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

  private static List<String> queue(ActionHolder holder) {
    return holder.queued().stream().map(q -> q.action().name() + " " + q.ticks()).toList();
  }

  @Test
  @DisplayName("a group row schedules its parts at their own delays, each built from its row")
  void aGroupOfSpawns() {
    String row = "SuspiciousBush_SpawnBushGoblin";
    BattleAction group = GameData.actions().build(row, INERT_BINDING);
    ActionHolder holder = new ActionHolder();
    holder.schedule(group, ActionHolder.OWN_DELAY);
    // Each part waits its own delay in whole 50 ms ticks, the remainder dropped.
    List<String> parts = actionNames(row, "SubActions");
    List<Integer> delays = numbers(row, "SubActionsDelay");
    List<String> expected = new ArrayList<>(List.of(row + " 0"));
    for (int i = 0; i < parts.size(); i++) {
      expected.add(parts.get(i) + " " + delays.get(i) / 50);
    }
    assertThat(queue(holder)).containsExactlyElementsOf(expected);
    assertThat(holder.queued().get(1).action()).isInstanceOf(SpawnCharacters.class);
  }

  @Test
  @DisplayName("a Clone's action clones for its default duration and spawns its buff first")
  void theCloneRows() {
    BattleAction clone = GameData.actions().build("CloneAction", INERT_BINDING);
    assertThat(clone).isInstanceOf(Clone.class);
    assertThat(((Clone) clone).getCloneDurationMs()).isEqualTo(500);
    assertThat(GameData.actions().build("SpawnCloneBufAction", INERT_BINDING))
        .isInstanceOf(SpawnBuff.class);
  }

  @Test
  @DisplayName(
      "Dark Magic's laser ball reads its query, its rate and its three buff spawns, each written"
          + " inline, and its count picks the first list at or above it, else the last")
  void aLaserBallIsBuilt() {
    BattleAction built =
        GameData.actions().build("DarkMagicAOE_OnStartingAction_SubActions1", INERT_BINDING);
    assertThat(built).isInstanceOf(LaserBall.class);
    LaserBall laser = (LaserBall) built;
    LaserBall.Columns columns = laser.getColumns();
    String row = "DarkMagicAOE_OnStartingAction_SubActions1";
    assertThat(columns.detectionRadius()).isEqualTo(number(row, "DetectionRadius"));
    assertThat(columns.firstHitDelayMs()).isEqualTo(number(row, "FirstHitDelay"));
    assertThat(columns.hitFrequencyMs()).isEqualTo(number(row, "HitFrequency"));
    assertThat(columns.hitFilter()).isNotNull();
    List<Integer> lists = numbers(row, "MaxUnitPerActionList");
    assertThat(columns.maxUnitPerActionList()).containsExactlyElementsOf(lists);
    assertThat(columns.onDetectedUnitActionList())
        .allSatisfy(action -> assertThat(action).isInstanceOf(SpawnBuff.class))
        .extracting(BattleAction::name)
        .containsExactly(
            "DarkMagicAOE_OnStartingAction_SubActions1_OnDetectedUnitActionList0",
            "DarkMagicAOE_OnStartingAction_SubActions1_OnDetectedUnitActionList1",
            "DarkMagicAOE_OnStartingAction_SubActions1_OnDetectedUnitActionList2");
    assertThat(columns.onDetectedUnitActionList().get(0).nextAction().name())
        .isEqualTo(
            "DarkMagicAOE_OnStartingAction_SubActions1_OnDetectedUnitActionList0_NextAction");
    // A count picks the first list whose limit is at or above it, else the last.
    List<Integer> counts = List.of(0, 1, 2, 3, 4, 5, 9);
    List<Integer> picks = new ArrayList<>();
    for (int count : counts) {
      int pick = lists.size();
      for (int i = 0; i < lists.size() && pick == lists.size(); i++) {
        if (count <= lists.get(i)) {
          pick = i;
        }
      }
      picks.add(pick);
    }
    assertThat(counts.stream().map(laser::pick).toList()).containsExactlyElementsOf(picks);
  }

  @Test
  @DisplayName(
      "the Golden Knight's charge selector reads its circle, its filter, its scoring by distance,"
          + " its delay and the row of its action, and picks each object once")
  void aShapeSelectorIsBuilt() {
    BattleAction built = GameData.actions().build("GoldenKnight_Charge_Target", INERT_BINDING);
    assertThat(built).isInstanceOf(ShapeSelector.class);
    ShapeSelector.Columns columns = ((ShapeSelector) built).getColumns();
    String row = "GoldenKnight_Charge_Target";
    assertThat(columns.oncePerTarget()).isTrue();
    assertThat(columns.targetSelectionMode()).isEqualTo(ShapeSelector.CLOSEST);
    assertThat(columns.targetFilter()).isNotNull();
    assertThat(columns.shapeRadius())
        .isEqualTo(number(Shipped.row("shapes", text(row, "Shape")), "Radius"));
    assertThat(columns.delaysMs()).containsExactlyElementsOf(numbers(row, "Delays"));
    assertThat(columns.actions()).containsExactlyElementsOf(actionNames(row, "Actions"));
    assertThat(columns.waitForTarget()).isTrue();
  }

  @Test
  @DisplayName(
      "a shape selector that waits at most a while, scores by maximum hit points, has fewer"
          + " actions than delays, has no filter or a shape other than a circle is refused")
  void aShapeSelectorIsRefused(@TempDir Path folder) throws IOException {
    String row = "GiantHero_Target_Selector";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "sets MaxWaitTimeForTarget", f -> f.put("MaxWaitTimeForTarget", 1000),
            "scores by HighestMaxHp", f -> f.put("TargetSelectionMode", "HighestMaxHp"),
            "fewer actions than delays", f -> f.putArray("Delays").add(0).add(50),
            "without a filter", f -> f.remove("TargetFilter"),
            "is a Rectangle", f -> f.put("Shape", "BabyDragon_EV1_wind_aeo_shape"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "the Giant hero form's slap selector reads its wait, its pause tags, its tags and its two"
          + " side actions on the owner")
  void theSlapSelectorIsBuilt() {
    ShapeSelector slap =
        (ShapeSelector) GameData.actions().build("GiantHero_Target_Selector", INERT_BINDING);
    ShapeSelector.Columns columns = slap.getColumns();
    assertThat(columns.waitForTarget()).isTrue();
    assertThat(columns.pauseTags())
        .isEqualTo(GameData.actions().tagMask("COMBAT_DISABLED,CAPTURED"))
        .isNotZero();
    assertThat(slap.tags())
        .isEqualTo(GameData.actions().tagMask("UNIT_CUSTOM_TAG_1,ABILITY_COOLDOWN_PAUSED"));
    String row = "GiantHero_Target_Selector";
    assertThat(columns.actionOnSelfLeft())
        .isEqualTo(actionName(row, "ActionOnSelfWhenTriggeredLeft"));
    assertThat(columns.actionOnSelfRight())
        .isEqualTo(actionName(row, "ActionOnSelfWhenTriggeredRight"));
    assertThat(columns.shapeRadius())
        .isEqualTo(number(Shipped.row("shapes", text(row, "Shape")), "Radius"));
    assertThat(columns.delaysMs()).containsExactlyElementsOf(numbers(row, "Delays"));
    assertThat(columns.actions()).containsExactlyElementsOf(actionNames(row, "Actions"));
  }

  @Test
  @DisplayName(
      "the slap's push from its cause reads its delay, strength, mode, tags, switches and three"
          + " actions, the switches it leaves out at the loader's defaults")
  void theSlapPushIsBuilt() {
    DoPushbackFromInstigator push =
        (DoPushbackFromInstigator)
            GameData.actions().build("GiantHero_Slap_Pushback", INERT_BINDING);
    DoPushbackFromInstigator.Columns columns = push.getColumns();
    String row = "GiantHero_Slap_Pushback";
    int delay = number(row, "PushbackDelay");
    assertThat(columns.delayMs()).isEqualTo(delay);
    // Due its delay in whole ticks after the tick it is started on.
    assertThat(push.dueTick(321)).isEqualTo(321 + delay / 50);
    assertThat(columns.strength()).isEqualTo(number(row, "PushbackStrength"));
    assertThat(columns.directionalOffset()).isEqualTo(50);
    assertThat(columns.disallowTags())
        .isEqualTo(
            GameData.actions()
                .tagMask(
                    "NO_PUSHBACK,UNTARGETABLE,DASHING,DISABLE_PHYSICAL_INTERACTIONS_WITH_OBJECTS"));
    assertThat(columns.forced()).isTrue();
    assertThat(columns.resetIfStronger()).isTrue();
    assertThat(columns.resetAvoidance()).isTrue();
    assertThat(columns.attack()).isFalse();
    assertThat(columns.proportional()).isFalse();
    assertThat(columns.invisible()).isFalse();
    assertThat(columns.successAction()).isEqualTo(actionName(row, "SuccessAction"));
    assertThat(columns.successOnInstigator())
        .isEqualTo(actionName(row, "SuccessActionOnInstigator"));
    assertThat(columns.failureOnInstigator())
        .isEqualTo(actionName(row, "FailureActionOnInstigator"));
    Knockback knock =
        (Knockback) GameData.actions().build("GiantHero_Slap_Knockback", INERT_BINDING);
    assertThat(knock.getLandingAction())
        .isEqualTo(actionName("GiantHero_Slap_Knockback", "ActionOnLanding"));
    assertThat(knock.isPassInstigator()).isTrue();
  }

  @Test
  @DisplayName(
      "a field of another shape than its reader reads, or an update phase the battle does not read,"
          + " is refused naming the row, the field and the shape")
  void aFieldOfAnotherShapeIsRefused(@TempDir Path folder) throws IOException {
    String row = "GiantHero_Slap_Pushback";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "sets PushbackStrength to a table of BaseDamage where a number is read",
            f -> f.putObject("PushbackStrength").put("BaseDamage", 23000),
            "sets ForcedPushback to the text \"yes\" where a boolean is read",
            f -> f.put("ForcedPushback", "yes"),
            "sets DirectionMode to the number 3 where a text is read",
            f -> f.put("DirectionMode", 3),
            "sets UpdatePhase to the text \"PostComponentTick\" where a phase name the battle"
                + " reads is read",
            f -> f.put("UpdatePhase", "PostComponentTick"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(Integer.toString(change.getKey().hashCode()));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessage(row + " " + change.getKey() + ", which is not modelled");
    }
  }

  @Test
  @DisplayName(
      "a push from its cause with no delay, in another mode or skipping the request's checks is"
          + " refused")
  void aPushFromItsCauseIsRefused(@TempDir Path folder) throws IOException {
    String row = "GiantHero_Slap_Pushback";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "sets no PushbackDelay", f -> f.remove("PushbackDelay"),
            "sets DirectionMode FromInstigator", f -> f.put("DirectionMode", "FromInstigator"),
            "sets IgnorePushbackChecks", f -> f.put("IgnorePushbackChecks", true));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "the hero Elite Archer decoy's hit threshold, which runs only its forced animation, is built"
          + " as a run that lasts and shows something; one that runs on an attack, or runs an"
          + " action that changes the battle, is refused")
  void theDecoysHitThresholdIsInert(@TempDir Path folder) throws IOException {
    String row = "EliteArcherHero_Dummy_Hit_Threshold";
    BattleAction threshold = GameData.actions().build(row, INERT_BINDING);
    assertThat(threshold).isInstanceOf(InertAction.class);
    assertThat(((InertAction) threshold).isLasting()).isTrue();
    ActionHolder holder = new ActionHolder();
    holder.start(threshold);
    assertThat(holder.running()).hasSize(1);
    assertThat(GameData.actions().build("EliteArcherHero_Dummy_Start_Group", INERT_BINDING))
        .isNotNull();
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "sets TriggerOnAttacked",
            f -> f.put("TriggerOnAttacked", true),
            "sets ActionToRun to EliteArcherHero_Destroy_Dummy",
            f -> f.putObject("ActionToRun").put("action", "EliteArcherHero_Destroy_Dummy"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "the hero Elite Archer's triple shot reads its projectile row, its count and its spread; one"
          + " that names a shooter row is refused")
  void theTripleShotReadsItsRowCountAndSpread(@TempDir Path folder) throws IOException {
    String row = "EliteArcherHero_Triple_Shot_Action";
    BattleAction action = GameData.actions().build(row, INERT_BINDING);
    assertThat(action).isInstanceOf(CreateParallelProjectiles.class);
    CreateParallelProjectiles shot = (CreateParallelProjectiles) action;
    assertThat(shot.getProjectile()).isEqualTo(text(row, "ProjectileType"));
    assertThat(shot.getCount()).isEqualTo(number(row, "ProjectileCount"));
    assertThat(shot.getDistance()).isEqualTo(number(row, "ProjectileDistance"));
    GameTables altered =
        GameData.altered(
            folder,
            "actions",
            rows -> ((ObjectNode) rows.get(row).get("fields")).put("ShooterData", "Archer"));
    ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
    assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("sets ShooterData");
  }

  @Test
  @DisplayName(
      "the hero Mini Pekka's ability level timer builds the timer's run; one with an action after"
          + " its last interval, a segmented bar or fewer upgrades than intervals is refused")
  void theHeroMiniPekkaTimerIsRefusedForWhatItDoesNotReach(@TempDir Path folder)
      throws IOException {
    String row = "MiniPekkaHero_run_timer_continuous";
    assertThat(GameData.actions().build(row, INERT_BINDING)).isInstanceOf(TimerQuest.class);
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "sets OnMaxResetsReachedAction",
            f ->
                f.putObject("OnMaxResetsReachedAction")
                    .put("action", "MiniPekkaHero_increase_level"),
            "sets Type Segmental",
            f -> f.put("Type", "Segmental"),
            "lists upgrades",
            f -> f.putArray("AmountToIncreaseOnUpgradeBarList").add(8000).add(8000));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "Vines' air-to-ground row reads its two durations and its ground tag; a column it leaves out"
          + " takes the loader's default")
  void anAirToGroundIsBuilt(@TempDir Path folder) throws IOException {
    AirToGround vines =
        (AirToGround) GameData.actions().build("Vines_Air_To_Ground", INERT_BINDING);
    assertThat(vines.getTransitionDurationMs())
        .isEqualTo(number("Vines_Air_To_Ground", "TransitionDuration"));
    assertThat(vines.getTotalDurationMs())
        .isEqualTo(number("Vines_Air_To_Ground", "TotalDuration"));
    assertThat(vines.isAllowIsGroundTagOnIdle()).isTrue();
    assertThat(vines.isResetPathAtEnd()).isTrue();
    assertThat(vines.singleton()).isTrue();

    Files.createDirectories(folder);
    GameTables bare =
        GameData.altered(
            folder,
            "actions",
            rows -> {
              ObjectNode f = (ObjectNode) rows.get("Vines_Air_To_Ground").get("fields");
              f.remove("TransitionDuration");
              f.remove("TotalDuration");
              f.remove("AllowIsGroundTagOnIdle");
            });
    AirToGround defaults =
        (AirToGround)
            new ActionRows(bare, new BattleRecords(bare))
                .build("Vines_Air_To_Ground", INERT_BINDING);
    assertThat(defaults.getTransitionDurationMs()).isEqualTo(200);
    assertThat(defaults.getTotalDurationMs()).isEqualTo(1000);
    assertThat(defaults.isAllowIsGroundTagOnIdle()).isFalse();
  }

  @Test
  @DisplayName(
      "the evolved Furnace's spawn behind it is a projectile from 6000 high, the evolved Wall"
          + " Breaker's barrel one of the plain class and the hero Musketeer turret's knockback one"
          + " of the location class from its cause with no aim; a count and a character spawn with"
          + " a start height are refused, while a character spawn's aim, which only the projectile"
          + " branch reads, is built and not read")
  void aProjectileSpawnIsBuilt(@TempDir Path folder) throws IOException {
    SpawnProjectile left =
        (SpawnProjectile) GameData.actions().build("Furnace_EV1_Spawn_Behind_Left", INERT_BINDING);
    assertThat(left.getProjectile()).isEqualTo(text("Furnace_EV1_Spawn_Behind_Left", "SpawnData"));
    assertThat(left.getStartHeight())
        .isEqualTo(number("Furnace_EV1_Spawn_Behind_Left", "StartPositionZOffset"));
    assertThat(left.isSpawnClass()).isFalse();
    SpawnProjectile barrel =
        (SpawnProjectile)
            GameData.actions().build("WallBreaker_EV1_SpawnMini_NextAction", INERT_BINDING);
    assertThat(barrel.getProjectile())
        .isEqualTo(text("WallBreaker_EV1_SpawnMini_NextAction", "SpawnData"));
    assertThat(barrel.getStartHeight()).isZero();
    assertThat(barrel.isSpawnClass()).isTrue();
    assertThat(barrel.isParentGoAsSource()).isTrue();
    SpawnProjectile knockback =
        (SpawnProjectile) GameData.actions().build("MusketeerTurret_SpawnKnockBack", INERT_BINDING);
    assertThat(knockback.getProjectile())
        .isEqualTo(text("MusketeerTurret_SpawnKnockBack", "SpawnData"));
    assertThat(knockback.getStartHeight()).isZero();
    assertThat(knockback.isSpawnClass()).isFalse();
    // Its source is its cause, checked against the owner as it starts.
    assertThat(knockback.isParentGoAsSource()).isFalse();

    Map<String, Consumer<ObjectNode>> refused =
        Map.of(
            "sets Count",
            f -> f.put("Count", 2),
            "and sets SpawnRadius",
            f -> {
              f.put("ClassType", "ActionSpawn");
              f.put("SpawnRadius", 500);
            });
    for (Map.Entry<String, Consumer<ObjectNode>> change : refused.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_').replace("'", ""));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> {
                ObjectNode row = (ObjectNode) rows.get("Furnace_EV1_Spawn_Behind_Left");
                ObjectNode f = (ObjectNode) row.get("fields");
                change.getValue().accept(f);
                if (f.has("ClassType")) {
                  row.put("ClassType", f.get("ClassType").asText());
                }
              });
      assertThatThrownBy(
              () ->
                  new ActionRows(altered, new BattleRecords(altered))
                      .build("Furnace_EV1_Spawn_Behind_Left", INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }

    Path characters = folder.resolve("characters");
    Files.createDirectories(characters);
    GameTables raised =
        GameData.altered(
            characters,
            "actions",
            rows ->
                ((ObjectNode) rows.get("Furnace_rework_spawn_forward").get("fields"))
                    .put("StartPositionZOffset", 6000));
    assertThatThrownBy(
            () ->
                new ActionRows(raised, new BattleRecords(raised))
                    .build("Furnace_rework_spawn_forward", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("spawns characters and sets StartPositionZOffset");

    // The aim expressions are the projectile branch's alone: a character spawn that sets them
    // spawns where it would without them.
    Path aimedFolder = folder.resolve("aimed");
    Files.createDirectories(aimedFolder);
    GameTables aimed =
        GameData.altered(
            aimedFolder,
            "actions",
            rows -> {
              ObjectNode f = (ObjectNode) rows.get("Furnace_rework_spawn_forward").get("fields");
              f.put("TargetExprX", "x");
              f.put("TargetExprY", "y");
            });
    assertThat(
            new ActionRows(aimed, new BattleRecords(aimed))
                .build("Furnace_rework_spawn_forward", INERT_BINDING))
        .isInstanceOf(SpawnCharacters.class);
  }

  @Test
  @DisplayName(
      "the evolved Executioner's controller reads its two damages, its range, the loader's 3000"
          + " when it is left out, its push and its strong hit's action; an action on a plain hit"
          + " and a push below 1 are refused")
  void anAxeControllerIsBuilt(@TempDir Path folder) throws IOException {
    ExecutionerEvoProjectile controller =
        (ExecutionerEvoProjectile)
            GameData.actions().build("AxeMan_EV1_Projectile_Controller", INERT_BINDING);
    String row = "AxeMan_EV1_Projectile_Controller";
    assertThat(controller.getDamage()).isEqualTo(number(row, "Damage"));
    assertThat(controller.getStrongDamage()).isEqualTo(number(row, "StrongDamage"));
    assertThat(controller.getStrongDamageRange()).isEqualTo(number(row, "StrongDamageRange"));
    assertThat(controller.getFirstStrongHitPushback())
        .isEqualTo(number(row, "FirstStrongHitPushback"));
    assertThat(controller.getStrongHitAction().name())
        .isEqualTo(actionName(row, "StrongHitAction"));

    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "range",
            f -> f.remove("StrongDamageRange"),
            "an action on a plain hit",
            f -> f.put("hitAction", "AxeMan_EV1_Projectile_StrongHit"),
            "by less than 1",
            f -> f.put("FirstStrongHitPushback", 0));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows ->
                  change
                      .getValue()
                      .accept(
                          (ObjectNode) rows.get("AxeMan_EV1_Projectile_Controller").get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      if (change.getKey().equals("range")) {
        assertThat(
                ((ExecutionerEvoProjectile)
                        rows.build("AxeMan_EV1_Projectile_Controller", INERT_BINDING))
                    .getStrongDamageRange())
            .isEqualTo(3000);
      } else {
        assertThatThrownBy(() -> rows.build("AxeMan_EV1_Projectile_Controller", INERT_BINDING))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessageContaining(change.getKey());
      }
    }
  }

  @Test
  @DisplayName(
      "the evolved Snowball's roll, capture, hide and wait read their columns, the hide stopping"
          + " with its hider when the row leaves it empty; the evolved Goblin Cage's capture reads"
          + " its own; a capture without a filter and a roll without a buff are refused")
  void theSnowballActionsAreBuilt(@TempDir Path folder) throws IOException {
    RollingProjectile roll =
        (RollingProjectile)
            GameData.actions().build("SnowballSpell_EV1_rolling_projectile", INERT_BINDING);
    String rollRow = "SnowballSpell_EV1_rolling_projectile";
    assertThat(roll.getColumns().speed()).isEqualTo(number(rollRow, "Speed"));
    assertThat(roll.getColumns().distanceY()).isEqualTo(number(rollRow, "DistanceY"));
    assertThat(roll.getColumns().distanceX()).isEqualTo(number(rollRow, "DistanceX"));
    assertThat(roll.getColumns().radius()).isEqualTo(number(rollRow, "Radius"));
    assertThat(roll.getColumns().buffOnHit()).isEqualTo(text(rollRow, "BuffOnHit"));
    assertThat(roll.getColumns().buffTimeMs()).isEqualTo(number(rollRow, "BuffTime"));
    assertThat(roll.getColumns().targetFilter()).isNotNull();

    CaptureCharacter capture =
        (CaptureCharacter)
            GameData.actions().build("SnowballSpell_EV1_capture_unit", INERT_BINDING);
    CaptureCharacter.Columns c = capture.getColumns();
    String captureRow = "SnowballSpell_EV1_capture_unit";
    assertThat(c.captureRadius()).isEqualTo(number(captureRow, "CaptureRadius"));
    assertThat(c.numberOfUnitsToCapture()).isEqualTo(number(captureRow, "NumberOfUnitsToCapture"));
    assertThat(c.capturePriority()).isEqualTo(number(captureRow, "CapturePriority"));
    assertThat(c.captureDragTimeMs()).isEqualTo(number(captureRow, "CaptureDragTime"));
    assertThat(c.hideDistance()).isEqualTo(number(captureRow, "HideDistance"));
    assertThat(c.hitFrequencyMs()).isEqualTo(number(captureRow, "HitFrequency"));
    assertThat(c.hideAction()).isEqualTo(actionName(captureRow, "HideAction"));
    assertThat(c.onFirstCaptureAction()).isEqualTo(actionName(captureRow, "OnFirstCaptureAction"));
    assertThat(c.actionOnCapturedObject())
        .isEqualTo(actionName(captureRow, "ActionOnCapturedObject"));
    assertThat(c.buffDuringCapture()).isEqualTo(text(captureRow, "BuffDuringCapture"));

    Hide hide =
        (Hide) GameData.actions().build("SnowballSpell_EV1_hide_captured_unit", INERT_BINDING);
    assertThat(hide.getDurationMs()).isZero();
    assertThat(hide.isStopWhenHiderDies()).isTrue();
    assertThat(hide.singleton()).isTrue();
    RunActionOnInstigatorDeath release =
        (RunActionOnInstigatorDeath)
            GameData.actions().build("snowball_spell_ev1_run_action_on_release", INERT_BINDING);
    assertThat(release.getActionToRun().name())
        .isEqualTo(actionName("snowball_spell_ev1_run_action_on_release", "ActionToRun"));
    // The evolved Goblin Cage's capture: a drag delay and a pause, a pull centre, a cooldown, an
    // action per completed capture, damage per hit and a capture buff; its animation labels, the
    // pull frames and the grab point only show something.
    CaptureCharacter cage =
        (CaptureCharacter) GameData.actions().build("GoblinCage_EV1_CaptureUnit", INERT_BINDING);
    CaptureCharacter.Columns g = cage.getColumns();
    String cageRow = "GoblinCage_EV1_CaptureUnit";
    assertThat(g.captureRadius()).isEqualTo(number(cageRow, "CaptureRadius"));
    assertThat(g.numberOfUnitsToCapture()).isEqualTo(number(cageRow, "NumberOfUnitsToCapture"));
    assertThat(g.damagePerHit()).isEqualTo(number(cageRow, "DamagePerHit"));
    assertThat(g.hitFrequencyMs()).isEqualTo(number(cageRow, "HitFrequency"));
    assertThat(g.dragDelayMs()).isEqualTo(number(cageRow, "DragDelay"));
    assertThat(g.timePausedWhenGrabbingMs()).isEqualTo(number(cageRow, "TimePausedWhenGrabbing"));
    assertThat(g.captureDragTimeMs()).isEqualTo(number(cageRow, "CaptureDragTime"));
    assertThat(g.hideDistance()).isEqualTo(number(cageRow, "HideDistance"));
    assertThat(g.pullCenterOffsetX()).isEqualTo(number(cageRow, "PullCenterOffsetX"));
    assertThat(g.pullCenterOffsetY()).isEqualTo(number(cageRow, "PullCenterOffsetY"));
    assertThat(g.captureCooldownMs()).isEqualTo(number(cageRow, "CaptureCooldown"));
    assertThat(g.onCaptureAction()).isEqualTo(actionName(cageRow, "OnCaptureAction"));
    assertThat(g.hideAction()).isEqualTo(actionName(cageRow, "HideAction"));
    assertThat(g.buffDuringCapture()).isEqualTo(text(cageRow, "BuffDuringCapture"));
    assertThat(g.onFirstCaptureAction()).isNull();
    assertThat(g.actionOnCapturedObject()).isNull();
    assertThat(g.heightModifier()).as("the loader's default").isEqualTo(-15000);
    assertThat(g.heightModifierCap()).isZero();
    assertThat(c.heightModifier()).as("the loader's default").isEqualTo(-15000);

    record Change(String row, String expected, Consumer<ObjectNode> change) {}
    List<Change> changes =
        List.of(
            new Change(
                "SnowballSpell_EV1_capture_unit", "TargetFilter", f -> f.remove("TargetFilter")),
            new Change(
                "SnowballSpell_EV1_rolling_projectile", "BuffOnHit", f -> f.remove("BuffOnHit")),
            new Change(
                "SnowballSpell_EV1_hide_captured_unit",
                "stops",
                f -> f.put("StopWhenHiderDies", false)));
    for (Change change : changes) {
      Path dir = folder.resolve(change.expected());
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.change().accept((ObjectNode) rows.get(change.row()).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      if (change.expected().equals("stops")) {
        assertThat(((Hide) rows.build(change.row(), INERT_BINDING)).isStopWhenHiderDies())
            .isFalse();
      } else {
        assertThatThrownBy(() -> rows.build(change.row(), INERT_BINDING))
            .isInstanceOf(UnsupportedOperationException.class)
            .hasMessageContaining(change.expected());
      }
    }
  }

  @Test
  @DisplayName(
      "a projectile row's swap is built for a row the battle models; one that also sets a"
          + " character's row is refused")
  void aProjectileSwapIsBuilt(@TempDir Path folder) throws IOException {
    assertThat(
            GameData.actions()
                .build("AxeMan_EV1_WaitToChangeProjectile1_OnActivateAction", INERT_BINDING))
        .isInstanceOf(ChangeGameObjectData.class);

    Files.createDirectories(folder);
    GameTables both =
        GameData.altered(
            folder,
            "actions",
            rows ->
                ((ObjectNode)
                        rows.get("AxeMan_EV1_WaitToChangeProjectile1_OnActivateAction")
                            .get("fields"))
                    .put("NewCharacterData", "Knight"));
    assertThatThrownBy(
            () ->
                new ActionRows(both, new BattleRecords(both))
                    .build("AxeMan_EV1_WaitToChangeProjectile1_OnActivateAction", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("swaps a projectile's row and sets a character's");
  }

  @Test
  @DisplayName(
      "the evolved Cannon's barrage reads its nine bombs; a bomb without an absolute offset is"
          + " refused, and its drop reads its projectile and height")
  void aBarrageIsBuilt(@TempDir Path folder) throws IOException {
    CannonBarrage barrage =
        (CannonBarrage) GameData.actions().build("Cannon_EV1_barrage", INERT_BINDING);
    List<String> bombs = texts("Cannon_EV1_barrage", "BombAreaEffectObjects");
    assertThat(barrage.getAreaEffects()).containsExactlyElementsOf(bombs);
    assertThat(barrage.getAbsoluteHorizontalOffsets())
        .containsExactlyElementsOf(numbers("Cannon_EV1_barrage", "BombAbsoluteHorizontalOffsets"));
    assertThat(barrage.getVerticalOffsets())
        .containsExactlyElementsOf(numbers("Cannon_EV1_barrage", "BombVerticalOffsets"));
    CannonProjectileSpawn drop =
        (CannonProjectileSpawn)
            GameData.actions().build("Cannon_EV1_spawn_projectile_JULIO", INERT_BINDING);
    assertThat(drop.getProjectile())
        .isEqualTo(text("Cannon_EV1_spawn_projectile_JULIO", "BombProjectile"));
    assertThat(drop.getHeight())
        .isEqualTo(number("Cannon_EV1_spawn_projectile_JULIO", "BombZOffset"));

    Files.createDirectories(folder);
    GameTables relative =
        GameData.altered(
            folder,
            "actions",
            rows ->
                ((ObjectNode) rows.get("Cannon_EV1_barrage").get("fields"))
                    .withArray("BombAbsoluteHorizontalOffsets")
                    .set(4, -1));
    assertThatThrownBy(
            () ->
                new ActionRows(relative, new BattleRecords(relative))
                    .build("Cannon_EV1_barrage", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("by its relative offset");
  }

  @Test
  @DisplayName(
      "the evolved Royal Ghost's row reads its distance, areas and delay, the loader's distance"
          + " 250 when it is left out")
  void theGhostEvoRowIsBuilt(@TempDir Path folder) throws IOException {
    String row = "Ghost_EV1_Spawn_Summons_Action";
    GhostEvo ghost = (GhostEvo) GameData.actions().build(row, INERT_BINDING);
    assertThat(ghost.getColumns().summonDistance()).isEqualTo(number(row, "SummonDistance"));
    assertThat(ghost.getColumns().damageArea()).isEqualTo(text(row, "DamageAEO"));
    assertThat(ghost.getColumns().damageAreaDelayMs())
        .isEqualTo(number(row, "DamageAEOSpawnDelay"));
    assertThat(ghost.getColumns().leftArea()).isEqualTo(text(row, "LeftSummonAreaType"));
    assertThat(ghost.getColumns().rightArea()).isEqualTo(text(row, "RightSummonAreaType"));
    assertThat(ghost.getColumns().summon().name()).isEqualTo(actionName(row, "SummonActionData"));

    Files.createDirectories(folder);
    GameTables bare =
        GameData.altered(
            folder,
            "actions",
            rows -> ((ObjectNode) rows.get(row).get("fields")).remove("SummonDistance"));
    GhostEvo defaults =
        (GhostEvo) new ActionRows(bare, new BattleRecords(bare)).build(row, INERT_BINDING);
    assertThat(defaults.getColumns().summonDistance()).isEqualTo(250);
  }

  @Test
  @DisplayName(
      "an evolved Royal Ghost's summon row that hits at once, runs an action on its summons or"
          + " spawns them without their deploy is refused, as is a shared column no row sets")
  void aGhostEvoRowIsRefused(@TempDir Path folder) throws IOException {
    String row = "Ghost_EV1_Spawn_Summons_Action";
    String summon = "Ghost_EV1_Area_Spawn_Summons_Action";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "instant",
            f -> f.put("InstantHitForSummons", true),
            "action",
            f -> f.put("ActionOnSummons", "Ghost_EV1_Hide_Glow_Filter"),
            "deploy",
            f -> f.put("UseDeployForSummons", false));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey());
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(summon).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining("hits at once, runs an action on its summons");
    }
    Path dir = folder.resolve("singleton");
    Files.createDirectories(dir);
    GameTables singleton =
        GameData.altered(
            dir,
            "actions",
            rows -> ((ObjectNode) rows.get(row).get("fields")).put("Singleton", true));
    ActionRows rows = new ActionRows(singleton, new BattleRecords(singleton));
    assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("Singleton");
  }

  @Test
  @DisplayName(
      "an air-to-ground row's action once on the ground and its tags are built; one with a landing"
          + " action, a landing end action or a path reset at landing is refused")
  void anAirToGroundIsRefused(@TempDir Path folder) throws IOException {
    BattleAction built = GameData.actions().build("RoyalHog_EV1_To_Ground", INERT_BINDING);
    assertThat(built).isInstanceOf(AirToGround.class);
    AirToGround fall = (AirToGround) built;
    String row = "RoyalHog_EV1_To_Ground";
    assertThat(fall.getTransitionDurationMs()).isEqualTo(number(row, "TransitionDuration"));
    assertThat(fall.getTotalDurationMs()).isEqualTo(number(row, "TotalDuration"));
    assertThat(fall.singleton()).isTrue();
    assertThat(fall.tags()).isEqualTo(GameData.actions().tagMask(text(row, "GameTagsToSet")));
    assertThat(fall.getOnGround()).isInstanceOf(Group.class);
    assertThat(fall.getOnGround().name()).isEqualTo(actionName(row, "ActionOnGround"));
    assertThat(
            ((AirToGround) GameData.actions().build("Vines_Air_To_Ground", INERT_BINDING))
                .getOnGround())
        .isNull();
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "ResetPathAtLanding", f -> f.put("ResetPathAtLanding", true),
            "ActionOnLanding",
                f -> f.putObject("ActionOnLanding").put("action", "RoyalHog_EV1_Reset_Path"),
            "ActionOnLandingEnd",
                f -> f.putObject("ActionOnLandingEnd").put("action", "RoyalHog_EV1_Reset_Path"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey());
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows ->
                  change
                      .getValue()
                      .accept((ObjectNode) rows.get("Vines_Air_To_Ground").get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build("Vines_Air_To_Ground", INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining("sets " + change.getKey());
    }
  }

  @Test
  @DisplayName("a path reset row is built and reads no column of its own")
  void aPathResetIsBuilt() {
    assertThat(GameData.actions().build("RoyalHog_EV1_Reset_Path", INERT_BINDING))
        .isInstanceOf(ResetPath.class);
    assertThat(GameData.actions().build("BarbLog_hero_reset_path", INERT_BINDING))
        .isInstanceOf(ResetPath.class);
  }

  @Test
  @DisplayName(
      "a laser ball that keeps its detection, resets it after a hit, cools down after one, runs a"
          + " list on its owner or has no filter is refused")
  void aLaserBallIsRefused(@TempDir Path folder) throws IOException {
    String row = "DarkMagicAOE_OnStartingAction_SubActions1";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "PermanentDetection", f -> f.put("PermanentDetection", true),
            "ResetDetetcedUnitsAfterHit", f -> f.put("ResetDetetcedUnitsAfterHit", true),
            "DetectionCooldownAfterHit", f -> f.put("DetectionCooldownAfterHit", 500),
            "OnAttackActionList",
                f ->
                    f.putArray("OnAttackActionList")
                        .addObject()
                        .put("action", "DarkMagicAOE_OnLifeTimeEndAction"),
            "a filter", f -> f.remove("HitFilter"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "the evolved Battle Ram's carried push reads its push, its damage, its side push, its offset"
          + " and both filters, with its delay and stop gate shared")
  void aCarriedPushIsBuilt() {
    String row = "BattleRam_EV1_PushBack";
    BattleAction built = GameData.actions().build(row, INERT_BINDING);
    assertThat(built).isInstanceOf(DamagingPushBack.class);
    assertThat(built.delayMs()).isEqualTo(number(row, "ActionDelay"));
    assertThat(built.forceStopIf()).isNotNull();
    assertThat(built.singleton()).isFalse();
    DamagingPushBack.Columns columns = ((DamagingPushBack) built).getColumns();
    assertThat(columns.pushBackStrength()).isEqualTo(number(row, "PushBackStrength"));
    assertThat(columns.pushBackRadius()).isEqualTo(number(row, "PushBackRadius"));
    assertThat(columns.continuousPushBack()).isTrue();
    assertThat(columns.distanceProportionalPush()).isFalse();
    // The push damage is a damage type: a whole number, or written inline with its BaseDamage.
    JsonNode damage = Shipped.fields(row).get("PushBackDamage");
    assertThat(columns.pushBackDamage())
        .isEqualTo(damage.isObject() ? damage.path("BaseDamage").asInt() : damage.asInt());
    assertThat(columns.pushToSide()).isTrue();
    assertThat(columns.pushRadiusDirectionalOffset())
        .isEqualTo(number(row, "PushRadiusDirectionalOffset"));
    assertThat(columns.gameObjectFilter()).isNotNull();
    assertThat(columns.pushFilter()).isNotNull();
  }

  @Test
  @DisplayName(
      "the Little Prince's guard spawn reads its guard, where it appears and charges to, the area"
          + " effect its run makes, and the tags of its run on the guard")
  void aGuardSpawnIsBuilt() {
    String row = "Spawn_ChampionGuardCharge";
    BattleAction built = GameData.actions().build(row, INERT_BINDING);
    assertThat(built).isInstanceOf(SpawnGuard.class);
    assertThat(built.delayMs()).isEqualTo(number(row, "ActionDelay"));
    SpawnGuard.Columns columns = ((SpawnGuard) built).getColumns();
    assertThat(columns.spawnData()).isEqualTo(text(row, "SpawnData"));
    assertThat(columns.appearBehindAtDistance()).isEqualTo(number(row, "AppearBehindAtDistance"));
    assertThat(columns.targetRadius()).isEqualTo(number(row, "TargetRadius"));
    assertThat(columns.spawnAeo()).isEqualTo(text(row, "SpawnAEO"));
    assertThat(columns.guardTags())
        .isEqualTo(GameData.actions().tagMask("NO_CHECKCOLLISIONS,NO_CHECKAVOIDANCE,NO_BUFFS"));
    assertThat(columns.shadowTag()).isEqualTo(GameData.actions().tagMask("NO_SHADOW"));
  }

  @Test
  @DisplayName(
      "a guard spawn that sets tags, is a singleton, chains a next action, has a gate or a phase of"
          + " its own is refused; one whose target radius is left out takes the default 1000")
  void aGuardSpawnIsRefused(@TempDir Path folder) throws IOException {
    String row = "Spawn_ChampionGuardCharge";
    Map<String, Consumer<ObjectNode>> changes =
        Map.of(
            "GameTagsToSet", f -> f.put("GameTagsToSet", "NO_MOVE"),
            "Singleton", f -> f.put("Singleton", true),
            "NextAction", f -> f.putObject("NextAction").put("action", "LittlePrinceWaitGuard"),
            "ExecuteIfTrue", f -> f.put("ExecuteIfTrue", "1"),
            "UpdatePhase", f -> f.put("UpdatePhase", 2));
    for (Map.Entry<String, Consumer<ObjectNode>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
    Path dir = folder.resolve("default_radius");
    Files.createDirectories(dir);
    GameTables altered =
        GameData.altered(
            dir,
            "actions",
            rows -> ((ObjectNode) rows.get(row).get("fields")).remove("TargetRadius"));
    SpawnGuard guard =
        (SpawnGuard) new ActionRows(altered, new BattleRecords(altered)).build(row, INERT_BINDING);
    assertThat(guard.getColumns().targetRadius()).isEqualTo(1000);
  }

  @Test
  @DisplayName(
      "the Boss Bandit's ability reads its warp and lock delays, its release delay and its warp"
          + " row, waits while dashing by default, and its warp reads its offset, the four resets"
          + " and avoidances on by default, and the target reset")
  void aBossBanditAbilityAndItsWarpAreBuilt() {
    BattleAction built = GameData.actions().build("BossBandit_ability_action", INERT_BINDING);
    assertThat(built).isInstanceOf(BossBanditAbility.class);
    BossBanditAbility.Columns columns = ((BossBanditAbility) built).getColumns();
    String row = "BossBandit_ability_action";
    assertThat(columns.warpDelayMs()).isEqualTo(number(row, "WarpDelay"));
    assertThat(columns.lockDelayMs()).isEqualTo(number(row, "LockDelay"));
    assertThat(columns.releaseLockDelayMs()).isEqualTo(number(row, "ReleaseLockDelay"));
    assertThat(columns.waitForDashToFinish()).isTrue();
    assertThat(columns.warpAction()).isInstanceOf(WarpCharacter.class);
    WarpCharacter warp = (WarpCharacter) columns.warpAction();
    String warpRow = actionName(row, "WarpAction");
    assertThat(warp.name()).isEqualTo(warpRow);
    assertThat(warp.nextAction().name()).isEqualTo(actionName(warpRow, "NextAction"));
    assertThat(warp.getColumns())
        .isEqualTo(
            WarpCharacter.Columns.builder()
                .warpX(number(warpRow, "WarpX"))
                .warpY(number(warpRow, "WarpY"))
                .resetPath(true)
                .resetTarget(true)
                .avoidWater(true)
                .avoidBlocked(true)
                .resetPendingDamage(true)
                .build());
  }

  @Test
  @DisplayName(
      "the Mega Minion hero's teleport is a flying warp to an injected target: its speed, its"
          + " acceleration, no offsets, the target kept on arrival and its end action's name, the"
          + " route and pending damage resets on by default; started by the runner it is refused")
  void theMegaMinionHeroTeleportIsAFlyingWarp() {
    BattleAction built = GameData.actions().build("MegaMinion_hero_teleport_action", INERT_BINDING);
    assertThat(built).isInstanceOf(WarpCharacter.class);
    WarpCharacter warp = (WarpCharacter) built;
    String row = "MegaMinion_hero_teleport_action";
    assertThat(warp.singleton()).isTrue();
    assertThat(warp.getFlight())
        .isEqualTo(
            WarpCharacter.Flight.builder()
                .speedPerStep(number(row, "Speed"))
                .acceleration(number(row, "Acceleration"))
                .offsetX(number(row, "OffsetX"))
                .offsetY(number(row, "OffsetY"))
                .forceKeepTarget(true)
                .onWarpEnd(actionName(row, "OnWarpEndAction"))
                .build());
    assertThat(warp.getColumns().resetPath()).isTrue();
    assertThat(warp.getColumns().resetTarget()).isFalse();
    assertThat(warp.getColumns().resetPendingDamage()).isTrue();
    assertThatThrownBy(() -> new ActionHolder().start(warp))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("no injected target");
  }

  @Test
  @DisplayName(
      "a flying warp with no speed, a tower offset, a step of untargetability, a next action or a"
          + " start gate is refused, and so is a relative warp with an end action")
  void aFlyingWarpOutsideTheShippedOneIsRefused(@TempDir Path folder) throws IOException {
    String teleport = "MegaMinion_hero_teleport_action";
    Map<String, Map.Entry<String, Consumer<ObjectNode>>> changes =
        Map.of(
            "no Speed",
            Map.entry(teleport, f -> f.remove("Speed")),
            "OffsetToTargetConsideringDirectionToTower",
            Map.entry(teleport, f -> f.put("OffsetToTargetConsideringDirectionToTower", 500)),
            "MakeUntargetableForTickAfterWarp",
            Map.entry(teleport, f -> f.put("MakeUntargetableForTickAfterWarp", true)),
            "NextAction",
            Map.entry(
                teleport,
                f -> f.putObject("NextAction").put("action", "MegaMinion_hero_first_hit")),
            "OnWarpEndAction",
            Map.entry(
                "BossBandit_ability_warp",
                f -> f.putObject("OnWarpEndAction").put("action", "MegaMinion_hero_first_hit")),
            "ExecuteIfTrue",
            Map.entry(teleport, f -> f.put("ExecuteIfTrue", "1")));
    for (Map.Entry<String, Map.Entry<String, Consumer<ObjectNode>>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      String row = change.getValue().getKey();
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows ->
                  change.getValue().getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "a Boss Bandit ability that sets tags, chains a next action, asks its unit's speeds, has no"
          + " warp row or releases its lock in the warp's step is refused, and so is a warp in"
          + " another mode, with a speed or that waits as a next action")
  void aBossBanditAbilityOrItsWarpIsRefused(@TempDir Path folder) throws IOException {
    Map<String, Map.Entry<String, Consumer<ObjectNode>>> changes =
        Map.of(
            "GameTagsToSet",
            Map.entry("BossBandit_ability_action", f -> f.put("GameTagsToSet", "NO_MOVE")),
            "NextAction",
            Map.entry(
                "BossBandit_ability_action",
                f -> f.putObject("NextAction").put("action", "BossBandit_ability_effect")),
            "speeds",
            Map.entry(
                "BossBandit_ability_action", f -> f.put("AllowWarpWhenAttackSpeedZero", false)),
            "no warp row",
            Map.entry("BossBandit_ability_action", f -> f.remove("WarpAction")),
            "in the warp's own step",
            Map.entry("BossBandit_ability_action", f -> f.put("ReleaseLockDelay", 0)),
            "mode AbsoluteWarp",
            Map.entry("BossBandit_ability_warp", f -> f.put("WarpMode", "AbsoluteWarp")),
            "Speed",
            Map.entry("BossBandit_ability_warp", f -> f.put("Speed", 1500)),
            "NextActionWait",
            Map.entry("BossBandit_ability_warp", f -> f.put("NextActionWait", true)));
    for (Map.Entry<String, Map.Entry<String, Consumer<ObjectNode>>> change : changes.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_').replace("'", ""));
      Files.createDirectories(dir);
      String row = change.getValue().getKey();
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows ->
                  change.getValue().getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
  }

  @Test
  @DisplayName(
      "the Goblin Machine's rocket reads its clock, its ring, its signal, its projectile and where"
          + " it starts, the tag a shot sets and the two actions it runs on its owner")
  void aTargetIndicatorAttackIsBuilt() {
    BattleAction built = GameData.actions().build("goblin_machine_rocket", INERT_BINDING);
    assertThat(built).isInstanceOf(TargetIndicatorAttack.class);
    TargetIndicatorAttack.Columns columns = ((TargetIndicatorAttack) built).getColumns();
    String row = "goblin_machine_rocket";
    assertThat(columns.loadTimeMs()).isEqualTo(number(row, "LoadTime"));
    assertThat(columns.attackDelayMs()).isEqualTo(number(row, "AttackDelay"));
    assertThat(columns.attackCooldownMs()).isEqualTo(number(row, "AttackCooldown"));
    assertThat(columns.range()).isEqualTo(number(row, "Range"));
    assertThat(columns.minimumRange()).isEqualTo(number(row, "MinimumRange"));
    assertThat(columns.targetFilter()).isNotNull();
    assertThat(columns.targetAoE()).isEqualTo(text(row, "TargetAoE"));
    assertThat(columns.projectile()).isEqualTo(text(row, "Projectile"));
    assertThat(columns.projectileStartZ()).isEqualTo(number(row, "ProjectileStartZ"));
    assertThat(columns.lookOffset())
        .isEqualTo(number(row, "ProjectileOffsetToCharacterLookDirection"));
    assertThat(columns.stopTags())
        .isEqualTo(GameData.actions().tagMask(text(row, "GameTagsToSetToStopTargetIndication")));
    assertThat(columns.targetStartIndicationAction().name())
        .isEqualTo(actionName(row, "TargetStartIndicationAction"));
    assertThat(columns.onProjectileShootAction().name())
        .isEqualTo(actionName(row, "OnProjectileShootAction"));
  }

  @Test
  @DisplayName(
      "a target indicator attack with an indication delay, a negative attack delay, no minimum"
          + " range, a next action, a following signal or a homing projectile is refused")
  void aTargetIndicatorAttackIsRefused(@TempDir Path folder) throws IOException {
    String row = "goblin_machine_rocket";
    Map<String, Consumer<ObjectNode>> actions =
        Map.of(
            "sets TargetIndicatorDelay", f -> f.put("TargetIndicatorDelay", 100),
            "a negative AttackDelay", f -> f.put("AttackDelay", -50),
            "a MinimumRange below 1", f -> f.put("MinimumRange", 0),
            "sets NextAction", f -> f.put("NextAction", "goblin_machine_rocket_hide"));
    for (Map.Entry<String, Consumer<ObjectNode>> change : actions.entrySet()) {
      Path dir = folder.resolve(change.getKey().replace(' ', '_'));
      Files.createDirectories(dir);
      GameTables altered =
          GameData.altered(
              dir,
              "actions",
              rows -> change.getValue().accept((ObjectNode) rows.get(row).get("fields")));
      ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
      assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
          .as(change.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(change.getKey());
    }
    Path following = folder.resolve("following");
    Files.createDirectories(following);
    GameTables signal =
        GameData.altered(
            following,
            "area_effect_objects",
            rows ->
                GameData.columns(rows, "goblin_machine_rocket_target_signal")
                    .put("FollowBehaviour", "FollowParent"));
    assertThatThrownBy(
            () -> new ActionRows(signal, new BattleRecords(signal)).build(row, INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("which follows something");
    Path homing = folder.resolve("homing");
    Files.createDirectories(homing);
    GameTables rocket =
        GameData.altered(
            homing,
            "projectiles",
            rows -> GameData.columns(rows, "GoblinMachineRocketProjectile").put("Homing", true));
    assertThatThrownBy(
            () -> new ActionRows(rocket, new BattleRecords(rocket)).build(row, INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("which homes");
  }

  @Test
  @DisplayName("game tags are the bits of their rows, a list of them the bits of all")
  void gameTags() {
    ActionRows rows = GameData.actions();
    // A tag's bit is its row's index in the game tags table.
    long inactive = 1L << Shipped.row("game_tags", "INACTIVE").index();
    long activating = 1L << Shipped.row("game_tags", "ACTIVATING").index();
    assertThat(inactive).isNotEqualTo(activating);
    assertThat(rows.tagMask("INACTIVE")).isEqualTo(inactive);
    assertThat(rows.tagMask("ACTIVATING")).isEqualTo(activating);
    assertThat(rows.tagMask("INACTIVE, ACTIVATING")).isEqualTo(inactive | activating);
    assertThatThrownBy(() -> rows.tagMask("NO_SUCH_TAG"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("NO_SUCH_TAG");
  }

  @Test
  @DisplayName("a set-variable row writes its value to the variable the battle declares")
  void aVariableRow() {
    Standard1v1Battle match =
        new Standard1v1Battle(GameData.tables(), Standard1v1Battle.DEFAULT_LEVEL, false);
    TowerEntity tower = (TowerEntity) match.getBattle().getHolder().entities().get(0);
    BattleAction row =
        GameData.actions()
            .build("MiniPekkaHero_set_ability_played", match.getWorld().binding(tower));
    tower.actionHolder().start(row);
    int key = match.getWorld().binding(tower).variableKey("MiniPekkaHero_ability_played");
    assertThat(tower.variable(key)).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "a button state override reads its champion, its state by its exact name, its refill and"
          + " whether it lasts, which it does unless the row says otherwise")
  void theButtonOverrideReadsItsColumns() {
    OverrideAbilityButtonState shown =
        (OverrideAbilityButtonState)
            GameData.actions().build("GoblinHero_Show_Disabled_Button", INERT_BINDING);
    assertThat(shown.getChampion())
        .isEqualTo(text("GoblinHero_Show_Disabled_Button", "ChampionCharacterData"));
    assertThat(shown.getState()).isEqualTo(ChampionController.NO_YET_AVAILABLE);
    assertThat(shown.isPersistent()).isTrue();
    assertThat(shown.isResetCharges()).isFalse();
    OverrideAbilityButtonState reset =
        (OverrideAbilityButtonState)
            GameData.actions().build("GoblinHero_Reset_Ability_Charges", INERT_BINDING);
    assertThat(reset.getState()).isZero();
    assertThat(reset.isResetCharges()).isTrue();
    assertThat(reset.isPersistent()).isFalse();
    assertThat(ChampionController.stateNamed("ChampionPending"))
        .isEqualTo(ChampionController.PENDING);
    assertThat(ChampionController.stateNamed("championpending")).isZero();
  }

  @Test
  @DisplayName(
      "an animation modifier reads its parameter and value, keeps no run and only tells its owner"
          + " as it starts")
  void anAnimationModifierTellsItsOwner() {
    for (String row :
        List.of(
            "ElectroWizardHero_Enable_Prop_Animations",
            "ElectroWizardHero_Enable_Default_Animations",
            "AngryBarbarian_EV1_set_prop_state",
            "AngryBarbarian_EV1_set_normal_state",
            "BarbLog_hero_set_pro_modifier",
            "BarbLog_hero_set_origin_modifier")) {
      AnimationModifier built = (AnimationModifier) GameData.actions().build(row, INERT_BINDING);
      assertThat(built.getParameter()).as(row).isEqualTo(text(row, "Parameter"));
      assertThat(built.getValue()).as(row).isEqualTo(number(row, "Value"));
    }
    AnimationModifier prop =
        (AnimationModifier)
            GameData.actions().build("AngryBarbarian_EV1_set_prop_state", INERT_BINDING);
    List<AnimationModifier> told = new ArrayList<>();
    ActionOwner owner =
        new ActionOwner() {
          @Override
          public HitPoints actionHitPoints() {
            return null;
          }

          @Override
          public int variable(int key) {
            return 0;
          }

          @Override
          public void setVariable(int key, int value) {}

          @Override
          public void killBy(ActionOwner killer) {}

          @Override
          public void queueTypedHit(ActionOwner source, int amount, DamageType type) {}

          @Override
          public void animationModifier(AnimationModifier action) {
            told.add(action);
          }
        };
    ActionHolder holder = new ActionHolder(owner);
    holder.start(prop);
    assertThat(told).containsExactly(prop);
    assertThat(holder.running()).as("no run kept").isEmpty();
    new ActionHolder().start(prop);
  }

  @Test
  @DisplayName(
      "a forced animation's run reads its custom state and durations, 0 for an empty column, and a"
          + " stop reads none; each keeps no run and only tells its owner as it starts")
  void aForcedAnimationTellsItsOwner() {
    ForcedAnimation deflect =
        (ForcedAnimation) GameData.actions().build("ronin_play_deflect_animation", INERT_BINDING);
    for (String row :
        List.of(
            "ronin_play_deflect_animation",
            "Tombstone_hero_play_break_animation",
            "DarkPrinceHero_Mount_ForceCustomAnimationState")) {
      ForcedAnimation run = (ForcedAnimation) GameData.actions().build(row, INERT_BINDING);
      assertThat(run.isStop()).as(row).isFalse();
      assertThat(run.getCustomState()).as(row).isEqualTo(number(row, "CustomStateNumber"));
      assertThat(run.getPlaybackDurationMs())
          .as(row + ", as the row gives it, 0 for an empty column")
          .isEqualTo(number(row, "PlaybackDuration"));
      assertThat(run.getForcedDurationMs()).as(row).isEqualTo(number(row, "ForcedDuration"));
    }
    ForcedAnimation stop =
        (ForcedAnimation)
            GameData.actions().build("ValkyrieHero_Stop_Whirlwind_Animation", INERT_BINDING);
    assertThat(stop.isStop()).isTrue();

    List<ForcedAnimation> told = new ArrayList<>();
    ActionOwner owner =
        new ActionOwner() {
          @Override
          public HitPoints actionHitPoints() {
            return null;
          }

          @Override
          public int variable(int key) {
            return 0;
          }

          @Override
          public void setVariable(int key, int value) {}

          @Override
          public void killBy(ActionOwner killer) {}

          @Override
          public void queueTypedHit(ActionOwner source, int amount, DamageType type) {}

          @Override
          public void forcedAnimation(ForcedAnimation action) {
            told.add(action);
          }
        };
    ActionHolder holder = new ActionHolder(owner);
    holder.start(deflect);
    holder.start(stop);
    assertThat(told).containsExactly(deflect, stop);
    assertThat(holder.running()).as("no run kept").isEmpty();
    new ActionHolder().start(deflect);
  }

  @Test
  @DisplayName(
      "an animation modifier, which reaches only a character's presentation, is built as one that"
          + " only tells, and the hero barbarian's starting actions that lead to it are built")
  void anAnimationModifierIsInert() {
    assertThat(GameData.actions().build("BarbLog_hero_set_origin_modifier", INERT_BINDING))
        .isInstanceOf(AnimationModifier.class);
    assertThat(GameData.actions().build("BarbLog_hero_set_pro_modifier", INERT_BINDING))
        .isInstanceOf(AnimationModifier.class);
    assertThat(GameData.actions().build("BarbLog_hero_starting_actions", INERT_BINDING))
        .isNotNull();
  }

  @Test
  @DisplayName(
      "the Mega Minion hero's mark reads its resolver, tags, pause and delay, and its next action"
          + " is the hand-over with its two deploy actions")
  void theMarkReadsItsColumns() {
    SetIndicatorOnTarget mark =
        (SetIndicatorOnTarget)
            GameData.actions().build("MegaMinion_hero_mark_target", INERT_BINDING);
    SetIndicatorOnTarget.Columns columns = mark.columns();
    String row = "MegaMinion_hero_mark_target";
    String resolver = text(row, "TargetResolver");
    assertThat(columns.resolver()).isEqualTo(resolver);
    assertThat(columns.filter()).isNotNull();
    assertThat(columns.filter().isMatchTeamEnemy()).isTrue();
    assertThat(columns.filter().isFilterTowers()).isTrue();
    assertThat(columns.strategies())
        .containsExactlyElementsOf(
            Shipped.texts(Shipped.row("target_resolvers", resolver), "StrategyList"));
    assertThat(columns.onPickNewTarget().name())
        .isEqualTo(actionName(row, "OnPickNewTargetAction"));
    assertThat(columns.onTargetDied()).isInstanceOf(ReadyChampionAbility.class);
    assertThat(columns.onTargetDied().name()).isEqualTo(actionName(row, "OnTargetDiedAction"));
    assertThat(((ReadyChampionAbility) columns.onTargetDied()).isForceCooldown()).isTrue();
    assertThat(columns.tagsWithoutTarget()).isEqualTo(BITS.abilityDisabled());
    assertThat(columns.tagsWithTarget()).isZero();
    assertThat(columns.pauseIfInCooldown()).isTrue();
    assertThat(columns.delayBeforeSearchMs())
        .isEqualTo(number(row, "DelayBeforeSearchForNextTarget"));
    assertThat(mark.singleton()).isTrue();
    assertThat(mark.forceStopIf()).isNotNull();
    MegaMinionHeroAbility handOver = (MegaMinionHeroAbility) mark.nextAction();
    String handOverRow = actionName(row, "NextAction");
    assertThat(handOver.name()).isEqualTo(handOverRow);
    assertThat(handOver.nextActionWait()).isFalse();
    assertThat(mark.nextActionWait()).isFalse();
    assertThat(handOver.columns().markRow())
        .isEqualTo(actionName(handOverRow, "ActionToGetTargetFrom"));
    assertThat(handOver.columns().actionToExecute())
        .isEqualTo(actionName(handOverRow, "ActionToExecute"));
    OverrideAbilityButtonState disable =
        (OverrideAbilityButtonState) handOver.columns().noTargetOnDeploy();
    assertThat(disable.getState()).isEqualTo(ChampionController.DISABLED);
    OverrideAbilityButtonState enable =
        (OverrideAbilityButtonState) handOver.columns().hasTargetOnDeploy();
    assertThat(enable.getState()).isEqualTo(ChampionController.READY);
  }

  @Test
  @DisplayName("a row whose tree reaches a class the battle does not have is refused, naming it")
  void anUnmodelledClassIsRefused(@TempDir Path folder) throws IOException {
    String row = "SnowballSpell_EV1_deflect";
    String unknown = "ActionNotInTheBattle";
    GameTables altered =
        GameData.altered(
            folder,
            "actions",
            rows -> {
              ObjectNode node = (ObjectNode) rows.get(row);
              node.put("ClassType", unknown);
              ((ObjectNode) node.get("fields")).put("ClassType", unknown);
            });
    ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
    assertThatThrownBy(() -> rows.build(row, INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining(unknown);
  }

  @Test
  @DisplayName("the evolved Snowball's own deflection action builds as a projectile's deflection")
  void theSnowballsDeflectionBuilds() {
    String row =
        GameData.tables()
            .table("projectiles")
            .row("SnowballSpell_EV1_Rolling")
            .string("CustomDeflectAction");
    assertThat(GameData.actions().build(row, INERT_BINDING))
        .isInstanceOf(ProjectileDeflected.class);
  }

  @Test
  @DisplayName(
      "the hero Barbarian Barrel's reroll builds with its columns, and its end group with the"
          + " target reset")
  void theRerollBuilds() {
    BattleAction reroll = GameData.actions().build("BarbLogHero_spawn_reroll", INERT_BINDING);
    assertThat(reroll).isInstanceOf(BarbBarrelHeroReRoll.class);
    BarbBarrelHeroReRoll.Columns columns = ((BarbBarrelHeroReRoll) reroll).getColumns();
    String row = "BarbLogHero_spawn_reroll";
    assertThat(columns.offsetY()).isEqualTo(number(row, "OffsetY"));
    assertThat(columns.spawnDelayMs()).isEqualTo(number(row, "SpawnDelay"));
    assertThat(columns.deployDurationMs()).isEqualTo(number(row, "DeployDuration"));
    assertThat(columns.reRollProjectile()).isEqualTo(text(row, "ReRollProjectile"));
    assertThat(columns.rollingTags())
        .isEqualTo(
            GameData.actions()
                .tagMask(
                    "NO_GIANTBUFFER_CHEF_ENCHANTMENT,NO_CLONE,NO_ATTACK,UNTARGETABLE,"
                        + "DISABLE_PHYSICAL_INTERACTIONS_WITH_OBJECTS,NO_DAMAGE"));
    assertThat(columns.onReRollStartAction().name())
        .isEqualTo(actionName(row, "OnReRollStartAction"));
    assertThat(columns.onReRollEndAction().name()).isEqualTo(actionName(row, "OnReRollEndAction"));
    assertThat(columns.onDeflectedAction().name()).isEqualTo(actionName(row, "OnDeflectedAction"));
    assertThat(GameData.actions().build("BarbLog_hero_reset_target", INERT_BINDING))
        .isInstanceOf(ResetTarget.class);
  }

  @Test
  @DisplayName("the Skeleton Barrel's pop keeps a run that is stepped doing nothing")
  void thePopRunLasts() {
    BattleAction pop = GameData.actions().build("skeleton_balloon_pop_balloons", INERT_BINDING);
    assertThat(pop).isInstanceOf(PopBalloons.class);
    ActionHolder holder = new ActionHolder();
    holder.start(pop);
    for (int tick = 1; tick <= 100; tick++) {
      holder.runPass(tick);
    }
    assertThat(holder.running()).as("still listed after a hundred steps").hasSize(1);
    assertThat(holder.running().get(0).isFinished()).isFalse();
  }

  @Test
  @DisplayName(
      "the evolved Skeleton Balloon's singleton pop, which drops containers, is built; one with"
          + " more balloons than containers is refused")
  void aContainerPopIsBuiltWithinItsLists(@TempDir Path folder) throws IOException {
    assertThat(GameData.actions().build("skeleton_balloon_evo_pop_balloon", INERT_BINDING))
        .isInstanceOf(PopBalloons.class);
    GameTables more =
        GameData.altered(
            folder,
            "actions",
            rows ->
                ((ObjectNode) rows.get("skeleton_balloon_evo_pop_balloon").get("fields"))
                    .put("TotalBalloons", 3));
    ActionRows rows = new ActionRows(more, new BattleRecords(more));
    assertThatThrownBy(() -> rows.build("skeleton_balloon_evo_pop_balloon", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessage(
            "skeleton_balloon_evo_pop_balloon has 3 balloons for 2 containers and 2 / 2 offsets,"
                + " whose index would fall outside the lists; not modelled");
  }

  @Test
  @DisplayName("the Goblin Cage's shake keeps a run that is stepped doing nothing")
  void theShakeRunLasts() {
    BattleAction shake = GameData.actions().build("goblin_cage_shake_when_target", INERT_BINDING);
    assertThat(shake).isInstanceOf(PlayAnimationIfHasTarget.class);
    ActionHolder holder = new ActionHolder();
    holder.start(shake);
    for (int tick = 1; tick <= 100; tick++) {
      holder.runPass(tick);
    }
    assertThat(holder.running()).as("still listed after a hundred steps").hasSize(1);
    assertThat(holder.running().get(0).isFinished()).isFalse();
  }

  @Test
  @DisplayName(
      "a Goblin Cage shake that sets tags, stops on a gate, is a singleton or chains an action is"
          + " refused for that column")
  void aShakeWithSomethingToDoIsRefused(@TempDir Path folder) throws IOException {
    Map<String, Consumer<ObjectNode>> columns =
        Map.of(
            "GameTagsToSet", f -> f.put("GameTagsToSet", "UNIT_CUSTOM_TAG_1"),
            "ForceStopIfTrue", f -> f.put("ForceStopIfTrue", "UNIT_CUSTOM_TAG_1"),
            "Singleton", f -> f.put("Singleton", true),
            "NextAction", f -> f.put("NextAction", "skeleton_balloon_pop_balloons"));
    for (Map.Entry<String, Consumer<ObjectNode>> column : columns.entrySet()) {
      ActionRows rows = shakeRows(folder.resolve(column.getKey()), column.getValue());
      assertThatThrownBy(() -> rows.build("goblin_cage_shake_when_target", INERT_BINDING))
          .as(column.getKey())
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining(column.getKey());
    }
    // A singleton written as false is no singleton, and the row is built.
    assertThat(
            shakeRows(folder.resolve("false"), f -> f.put("Singleton", false))
                .build("goblin_cage_shake_when_target", INERT_BINDING))
        .isInstanceOf(PlayAnimationIfHasTarget.class);
  }

  /** The rows of tables whose Goblin Cage shake has one column set by the given edit. */
  private static ActionRows shakeRows(Path folder, Consumer<ObjectNode> edit) throws IOException {
    Files.createDirectories(folder);
    GameTables altered =
        GameData.altered(
            folder,
            "actions",
            rows ->
                edit.accept((ObjectNode) rows.get("goblin_cage_shake_when_target").get("fields")));
    return new ActionRows(altered, new BattleRecords(altered));
  }

  /**
   * An owner that keeps only an attack sequence index, stored below the length of its order, and
   * whether the last store was asked to ignore the targeting component.
   */
  private static final class IndexOwner implements ActionOwner {
    private final int orderLength;
    private int index;
    private boolean ignoredComponent;

    private IndexOwner(int orderLength, int index) {
      this.orderLength = orderLength;
      this.index = index;
    }

    @Override
    public void setAttackSequenceIndex(int index, boolean evenIfCombatDisabled) {
      ignoredComponent = evenIfCombatDisabled;
      if (orderLength > index) {
        this.index = index;
      }
    }

    @Override
    public int attackSequenceIndex() {
      return index;
    }

    @Override
    public HitPoints actionHitPoints() {
      return null;
    }

    @Override
    public int variable(int key) {
      return 0;
    }

    @Override
    public void setVariable(int key, int value) {}

    @Override
    public void killBy(ActionOwner killer) {}

    @Override
    public void queueTypedHit(ActionOwner source, int amount, DamageType type) {}
  }

  @Test
  @DisplayName(
      "the Berserker's starting action sets the index to 0 as it starts, and every landed attack"
          + " flips it: one up from 0, back to 0 from above")
  void theBerserkRunTogglesTheIndex() {
    BattleAction berserk = GameData.actions().build("Berserker_OnStartingAction", INERT_BINDING);
    assertThat(berserk).isInstanceOf(Berserk.class);
    IndexOwner owner = new IndexOwner(3, 2);
    ActionHolder holder = new ActionHolder(owner);
    holder.start(berserk);
    assertThat(owner.index).as("the start's index").isZero();
    assertThat(owner.ignoredComponent).as("stored with the component's bit ignored").isTrue();
    List<Integer> indices = new ArrayList<>();
    for (int hit = 0; hit < 4; hit++) {
      holder.attackEnded();
      indices.add(owner.index);
    }
    assertThat(indices).containsExactly(1, 0, 1, 0);
    // From 2, which another action may have set, the next notice goes back to 0.
    owner.index = 2;
    holder.attackEnded();
    assertThat(owner.index).isZero();
    for (int tick = 1; tick <= 100; tick++) {
      holder.runPass(tick);
    }
    assertThat(holder.running()).as("still listed after a hundred steps").hasSize(1);
    assertThat(holder.running().get(0).isFinished()).isFalse();
  }

  @Test
  @DisplayName("a Berserker row that sets any column besides its class is refused for that column")
  void aBerserkWithAColumnIsRefused(@TempDir Path folder) throws IOException {
    Files.createDirectories(folder);
    GameTables altered =
        GameData.altered(
            folder,
            "actions",
            rows ->
                ((ObjectNode) rows.get("Berserker_OnStartingAction").get("fields"))
                    .put("ActionDelay", 100));
    ActionRows rows = new ActionRows(altered, new BattleRecords(altered));
    assertThatThrownBy(() -> rows.build("Berserker_OnStartingAction", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("ActionDelay");
  }

  @Test
  @DisplayName("an area-effect spawn is built from its area effect alone")
  void anAreaEffectSpawnIsBuilt() {
    assertThat(GameData.actions().build("GoblinCurseCore", INERT_BINDING))
        .isInstanceOf(SpawnAreaEffect.class);
    assertThat(GameData.actions().build("SpawnCancelTauntAEO", INERT_BINDING))
        .as("an area effect that follows its parent and taunts")
        .isInstanceOf(SpawnAreaEffect.class);
  }

  @Test
  @DisplayName("a taunt is built from its valid duration and buff")
  void aTauntIsBuilt() {
    BattleAction built = GameData.actions().build("ResetTauntEffect", INERT_BINDING);
    assertThat(built).isInstanceOf(Taunt.class);
    Taunt taunt = (Taunt) built;
    assertThat(taunt.getValidDurationMs()).isEqualTo(number("ResetTauntEffect", "ValidDuration"));
    assertThat(taunt.getValidTargetBuff()).isEqualTo(text("ResetTauntEffect", "ValidTargetBuff"));
  }

  @Test
  @DisplayName(
      "a taunt reads its columns with the loader's defaults; one with the end by a stun or a buff"
          + " not modelled is refused")
  void aTauntIsRefused(@TempDir Path folder) throws IOException {
    Taunt knight = (Taunt) GameData.actions().build("Knight_hero_ApplyTaunt", INERT_BINDING);
    assertThat(knight.isResetsOnDistance()).isFalse();
    assertThat(knight.isResetOnExpiration()).isTrue();
    assertThat(knight.isAllowBuildingRetargeting()).isTrue();
    assertThat(knight.getValidDurationMs())
        .isEqualTo(number("Knight_hero_ApplyTaunt", "ValidDuration"));
    assertThat(knight.getCrownTowerDurationMs())
        .isEqualTo(number("Knight_hero_ApplyTaunt", "CrownTowerDuration"));
    assertThat(knight.getCrownTowerBuff())
        .isEqualTo(text("Knight_hero_ApplyTaunt", "CrownTowerBuff"));
    assertThat(knight.isRemoveBuffOnDeath()).isTrue();
    Taunt reset = (Taunt) GameData.actions().build("ResetTauntEffect", INERT_BINDING);
    assertThat(reset.isResetsOnDistance()).isTrue();
    assertThat(reset.getCrownTowerBuff()).isNull();

    Files.createDirectories(folder.resolve("stun"));
    GameTables stun =
        GameData.altered(
            folder.resolve("stun"),
            "actions",
            rows ->
                ((ObjectNode) rows.get("ResetTauntEffect").get("fields")).put("ResetOnStun", true));
    ActionRows stunRows = new ActionRows(stun, new BattleRecords(stun));
    assertThatThrownBy(() -> stunRows.build("ResetTauntEffect", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining(" sets ");

    Files.createDirectories(folder.resolve("buff"));
    GameTables buff =
        GameData.altered(
            folder.resolve("buff"),
            "actions",
            rows ->
                ((ObjectNode) rows.get("ResetTauntEffect").get("fields"))
                    .put("ValidTargetBuff", "ShieldBoost"));
    ActionRows buffRows = new ActionRows(buff, new BattleRecords(buff));
    assertThatThrownBy(() -> buffRows.build("ResetTauntEffect", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("ShieldBoost, which sets columns not modelled");
  }

  @Test
  @DisplayName(
      "an area-effect spawn to a location, with another spawn column, written inline or of an area"
          + " effect not modelled is refused")
  void anAreaEffectSpawnIsRefused(@TempDir Path folder) throws IOException {
    assertThatThrownBy(() -> GameData.actions().build("ElectroWizardAOE", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("to a location");
    // The Ice Golemite hero form's damage and slow circles are held.
    for (String held :
        List.of("IceGolemiteHero_Spawn_Damage_AEO", "IceGolemiteHero_Spawn_Slow_AEO")) {
      assertThat(GameData.actions().build(held, INERT_BINDING)).as(held).isNotNull();
    }

    // The hero Wizard's air shot spawns its two area effects with an offset along the length.
    assertThat(GameData.actions().build("WizardHeroAbilityProjectile_spawn_tornado", INERT_BINDING))
        .isNotNull();

    Files.createDirectories(folder.resolve("counted"));
    GameTables counted =
        GameData.altered(
            folder.resolve("counted"),
            "actions",
            rows -> ((ObjectNode) rows.get("GoblinCurseCore").get("fields")).put("Count", 2));
    ActionRows countedRows = new ActionRows(counted, new BattleRecords(counted));
    assertThatThrownBy(() -> countedRows.build("GoblinCurseCore", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("sets Count");

    Files.createDirectories(folder.resolve("inline"));
    GameTables inline =
        GameData.altered(
            folder.resolve("inline"),
            "actions",
            rows -> {
              ObjectNode fields = (ObjectNode) rows.get("GoblinCurseCore").get("fields");
              fields.putObject("SpawnData").put("Radius", 3000);
            });
    ActionRows inlineRows = new ActionRows(inline, new BattleRecords(inline));
    assertThatThrownBy(() -> inlineRows.build("GoblinCurseCore", INERT_BINDING))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("written inline");
  }

  @Test
  @DisplayName("a Berserker run started beside an enchanting buff is refused")
  void aBerserkBesideAnEnchantingBuffIsRefused() {
    ActionHolder holder = new ActionHolder(new IndexOwner(3, 0));
    holder.start(GameData.actions().build("giantbuffer_enchanting_buff", INERT_BINDING));
    assertThat(holder.running()).hasSize(1);
    BattleAction berserk = GameData.actions().build("Berserker_OnStartingAction", INERT_BINDING);
    assertThatThrownBy(() -> holder.start(berserk))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("enchanting");
  }

  @Test
  @DisplayName("an effect row that loops keeps a run that never finishes by itself")
  void aLoopingEffectLasts() {
    BattleAction effect = GameData.actions().build("goblin_machine_signal_core", INERT_BINDING);
    ActionHolder holder = new ActionHolder();
    holder.start(effect);
    assertThat(holder.running()).hasSize(1);
    for (int tick = 1; tick <= 100; tick++) {
      holder.runPass(tick);
    }
    assertThat(holder.running()).as("still listed after a hundred steps").hasSize(1);
    assertThat(holder.running().get(0).isFinished()).isFalse();
  }

  @Test
  @DisplayName("an effect row without a lasting flag has no run, so a tag it names never applies")
  void aPlainEffectHasNoRun() {
    ActionHolder plain = new ActionHolder();
    plain.start(GameData.actions().build("GoblinQueen_ActivationEffect", INERT_BINDING));
    assertThat(plain.running()).isEmpty();

    ActionHolder tagged = new ActionHolder();
    tagged.start(
        GameData.actions().build("GoblinHero_Flag_About_To_Disappear_Effect", INERT_BINDING));
    assertThat(tagged.running()).isEmpty();
    assertThat(tagged.tags()).as("the row's tag never reaches its owner").isZero();
  }

  @Test
  @DisplayName("the king's starting group builds from its rows, the effect filter included")
  void theKingsStartingGroupBuilds() {
    BattleAction group = GameData.actions().build("KingTower_StartingGroup", INERT_BINDING);
    ActionHolder holder = new ActionHolder();
    holder.schedule(group, ActionHolder.OWN_DELAY);
    List<String> expected = new ArrayList<>(List.of("KingTower_StartingGroup 0"));
    List<Integer> delays = numbers("KingTower_StartingGroup", "SubActionsDelay");
    List<String> parts = actionNames("KingTower_StartingGroup", "SubActions");
    for (int i = 0; i < parts.size(); i++) {
      expected.add(parts.get(i) + " " + delays.get(i) / 50);
    }
    assertThat(queue(holder)).containsExactlyElementsOf(expected);
  }

  @Test
  @DisplayName("every row of the data is built or refused by name, never failed")
  void everyRowIsBuiltOrRefused() {
    ActionRows rows = GameData.actions();
    int built = 0;
    Map<String, Integer> refusals = new TreeMap<>();
    List<String> failures = new ArrayList<>();
    for (String name : GameData.tables().actionNames()) {
      try {
        rows.build(name, INERT_BINDING);
        built++;
      } catch (UnsupportedOperationException e) {
        String message = e.getMessage();
        String reason =
            message.contains(" is an ")
                ? "class"
                : message.contains(" sets ")
                    ? "column"
                    : message.contains(" spawns ")
                        ? "spawn type"
                        : message.contains(" the game tables do not hold")
                            ? "missing row"
                            : message.contains(" whose shape ")
                                ? "shape"
                                : message.contains(" inline, as ") ? "inline row" : "other";
        refusals.merge(reason, 1, Integer::sum);
        if (reason.equals("other")) {
          failures.add(name + ": " + message);
        }
      } catch (RuntimeException e) {
        failures.add(name + ": " + e);
      }
    }
    assertThat(failures).as("rows that fail instead of being built or refused").isEmpty();
    assertThat(built + refusals.values().stream().mapToInt(Integer::intValue).sum())
        .isEqualTo(GameData.tables().actionNames().size());
    // The rest are refused for their class, a column the battle does not model, a spawn type
    // other than characters, buffs and area effects, a spawned buff or area effect the battle
    // does not model, a row they name that the tables do not hold, a target resolver whose shape
    // the battle does not model, or a hook written as an inline row; how many of each is the
    // data's, which a new version moves.
    assertThat(refusals.keySet())
        .isSubsetOf("class", "column", "spawn type", "missing row", "shape", "inline row");
    assertThat(built).as("rows built").isPositive();
  }
}
