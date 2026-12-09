/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Everything a plugin can reach through the API is a value, with nothing of an engine in it. */
class PresentationApiTest {

  @Test
  @DisplayName(
      "every type a plugin can reach is a primitive, a string, an enum or a record of them")
  void readOnlyByConstruction() {
    Set<Class<?>> records = new HashSet<>();
    for (Method method : PresentationPlugin.class.getDeclaredMethods()) {
      for (Type type : method.getGenericParameterTypes()) {
        walk(type, records);
      }
      walk(method.getGenericReturnType(), records);
    }
    assertThat(records)
        .contains(
            BattleStart.class,
            TickFrame.class,
            EntityFrame.class,
            SideFrame.class,
            CardFrame.class,
            AbilityFrame.class,
            StatusFrame.class,
            DeathFrame.class,
            StrikeFrame.class,
            CardPlayFrame.class,
            TowerSkinFrame.class,
            PresentContext.class,
            ArenaProjection.class,
            CardCommand.Select.class,
            CardCommand.Play.class,
            CardCommand.Deselect.class,
            DeployArea.class,
            PlacementPreview.class,
            PlacementPreview.PlacedUnit.class);
  }

  @Test
  @DisplayName("a plugin reports no projection, names no pick and asks nothing unless it says so")
  void noProjectionByDefault() {
    PresentationPlugin plugin =
        new PresentationPlugin() {
          @Override
          public String id() {
            return "none";
          }

          @Override
          public void battleStarted(BattleStart battle) {}

          @Override
          public void tick(TickFrame frame) {}

          @Override
          public void present(PresentContext context) {}
        };
    assertThat(plugin.arenaProjection()).isNull();
    assertThat(plugin.entityAt(0, 0))
        .as("a plugin names no entity unless it picks on its own")
        .isEqualTo(PresentationPlugin.NO_ENTITY)
        .isNegative();
    assertThat(plugin.cardCommandAt(0, 0, false))
        .as("a press leaves the hand to the host")
        .isNull();
    assertThat(plugin.cardCommandAt(0, 0, true)).as("a release leaves it too").isNull();
    // A pointer the plugin does not follow is a no-op.
    plugin.pointerMoved(10, 20, true);
    plugin.pointerMoved(-5, 2000, false);
  }

  @Test
  @DisplayName("a hand card tells its hero form beside evolved, false for none")
  void heroForm() {
    CardFrame knight = new CardFrame("Knight", 3, 11, false, true, 0, 0, false, false);
    assertThat(knight.hero()).isFalse();
    assertThat(CardFrame.NONE.hero()).isFalse();
    CardFrame hero = new CardFrame("MegaMinion", 3, 11, false, true, 0, 0, false, true);
    assertThat(hero.hero()).isTrue();
    assertThat(hero.evolved()).isFalse();
    assertThat(hero)
        .isNotEqualTo(new CardFrame("MegaMinion", 3, 11, false, true, 0, 0, false, false));
  }

  @Test
  @DisplayName("a context or side told no deploy tiles or placement says none; told ones are kept")
  void contextWithoutDeployTiles() {
    PresentContext selected = new PresentContext(10, 20, 300, 400, 0, 1, 2, null, null);
    assertThat(selected.selectedArea()).isSameAs(DeployArea.NONE);
    assertThat(selected.placement()).isSameAs(PlacementPreview.NONE);
    assertThat(
            new PresentContext(10, 20, 300, 400, 0, 1, 2, DeployArea.NONE, PlacementPreview.NONE))
        .isEqualTo(selected);
    DeployArea area = new DeployArea(1, 2, 1, List.of(true, false));
    PlacementPreview placement = new PlacementPreview(0, 0, true, 500, 500, List.of());
    PresentContext told = new PresentContext(10, 20, 300, 400, 0, 1, 2, area, placement);
    assertThat(told.selectedArea()).isEqualTo(area);
    assertThat(told.placement()).isEqualTo(placement);
    SideFrame side = new SideFrame(0, 0, 0, 0, List.of(), CardFrame.NONE, List.of(), 0, null);
    assertThat(side.deployArea()).isSameAs(DeployArea.NONE);
    assertThat(
            new SideFrame(0, 0, 0, 0, List.of(), CardFrame.NONE, List.of(), 0, area).deployArea())
        .isEqualTo(area);
  }

  @Test
  @DisplayName(
      "a deploy area counts its tiles row after row from side 0's end, and refuses a grid its"
          + " flags do not fill")
  void deployArea() {
    // Three columns by two rows: row 0 open but its middle, row 1 closed but its middle.
    List<Boolean> flags = new ArrayList<>(List.of(true, false, true, false, true, false));
    DeployArea area = new DeployArea(0, 3, 2, flags);
    flags.clear();
    assertThat(area.tiles()).hasSize(6);
    assertThatThrownBy(() -> area.tiles().set(0, false))
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(area.open(0, 0)).isTrue();
    assertThat(area.open(1, 0)).isFalse();
    assertThat(area.open(1, 1)).isTrue();
    assertThat(area.open(2, 1)).isFalse();
    assertThat(area.open(-1, 0)).as("off the grid").isFalse();
    assertThat(area.open(3, 0)).isFalse();
    assertThat(area.open(0, 2)).isFalse();
    assertThat(area.openAt(1500, 1999)).as("the tile holding the position").isTrue();
    assertThat(area.openAt(1500, 999)).isFalse();
    assertThat(area.openAt(-1, 500)).isFalse();
    assertThat(area.openAt(Float.NaN, 500)).isFalse();
    assertThat(DeployArea.NONE.open(0, 0)).isFalse();
    assertThatThrownBy(() -> new DeployArea(0, 3, 2, List.of(true)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new DeployArea(0, -1, 0, List.of()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName("a placement preview keeps its own unmodifiable list of units")
  void placementPreviewIsDetached() {
    List<PlacementPreview.PlacedUnit> units =
        new ArrayList<>(List.of(new PlacementPreview.PlacedUnit("Knight", 4500, 10500)));
    PlacementPreview preview = new PlacementPreview(4, 10, true, 4500, 10500, units);
    units.clear();
    assertThat(preview.units())
        .containsExactly(new PlacementPreview.PlacedUnit("Knight", 4500, 10500));
    assertThatThrownBy(() -> preview.units().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(PlacementPreview.NONE.placed()).isFalse();
    assertThat(PlacementPreview.NONE.tileX()).isNegative();
  }

  @Test
  @DisplayName("a projection maps a pixel back to the position it draws there, on each axis")
  void projectionRoundTrip() {
    // Reversed across the arena and scaled differently along it, off the rectangle's corner.
    ArenaProjection projection = new ArenaProjection(612.5f, -41f, -0.0242f, 0.0299f);
    assertThat(projection.pixelX(9000)).isCloseTo(612.5f - 217.8f, within(1e-3f));
    assertThat(projection.pixelY(32000)).isCloseTo(-41f + 956.8f, within(1e-3f));
    for (float x : new float[] {0, 500, 9000, 17_500, 18_000}) {
      assertThat(projection.x(projection.pixelX(x))).isCloseTo(x, within(0.05f));
    }
    for (float y : new float[] {0, 500, 16_000, 31_500, 32_000}) {
      assertThat(projection.y(projection.pixelY(y))).isCloseTo(y, within(0.05f));
    }
  }

  @Test
  @DisplayName("a projection no point maps back through is refused")
  void projectionRefused() {
    assertThatThrownBy(() -> new ArenaProjection(0, 0, 0, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ArenaProjection(0, 0, 1, Float.NaN))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new ArenaProjection(Float.POSITIVE_INFINITY, 0, 1, 1))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  @DisplayName(
      "an entity tells its level and attack timing; no attack timing is AttackFrame.NONE, never"
          + " null")
  void levelAndAttackTiming() {
    assertThat(entity(1).level()).isEqualTo(EntityFrame.NO_LEVEL);
    assertThat(entity(1).attack()).isEqualTo(AttackFrame.NONE);
    assertThat(withLevel(entity(1), 11).level()).isEqualTo(11);
    assertThat(withLevel(entity(1), 11).attack()).isEqualTo(AttackFrame.NONE);
    AttackFrame attack = new AttackFrame(650, 0, 0, 1200, 700, 2);
    EntityFrame attacking = withAttack(withLevel(entity(1), 11), attack);
    assertThat(attacking.attack()).isEqualTo(attack);
    assertThat(attacking.level()).isEqualTo(11);
    assertThat(AttackFrame.NONE.sequenceIndex()).isEqualTo(AttackFrame.NO_SEQUENCE_STEP);
    assertThatThrownBy(() -> withAttack(entity(1), null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName(
      "an entity's animation parameters are copied and unmodifiable, empty for none; none is"
          + " null")
  void animationParameters() {
    EntityFrame rider = withCarrier(entity(1), 7);
    assertThat(rider.animationParameters()).isEmpty();
    List<AnimationParameterFrame> set =
        new ArrayList<>(
            List.of(
                new AnimationParameterFrame("Mode", 1), new AnimationParameterFrame("Other", 0)));
    EntityFrame prop = withParameters(rider, set);
    set.clear();
    assertThat(prop.animationParameters())
        .containsExactly(
            new AnimationParameterFrame("Mode", 1), new AnimationParameterFrame("Other", 0));
    assertThat(prop.carrierId()).isEqualTo(7);
    assertThatThrownBy(() -> prop.animationParameters().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThat(withParameters(rider, List.of())).isEqualTo(rider);
    assertThat(withParameters(rider, List.of(new AnimationParameterFrame("Mode", 1))))
        .isEqualTo(withParameters(rider, List.of(new AnimationParameterFrame("Mode", 1))))
        .isNotEqualTo(rider);
    assertThatThrownBy(() -> withParameters(rider, null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new AnimationParameterFrame(null, 0))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName(
      "a maker is its id, row name, kind and the unit's index and count in its batch, none of"
          + " them null; MakerFrame.NONE stands for none")
  void maker() {
    EntityFrame rider = withCarrier(entity(1), 7);
    EntityFrame parameters = withParameters(rider, List.of(new AnimationParameterFrame("Mode", 2)));
    assertThat(parameters.maker()).isEqualTo(MakerFrame.NONE);
    assertThat(MakerFrame.NONE.id()).isEqualTo(MakerFrame.NO_MAKER);
    assertThat(MakerFrame.NONE.kind()).isEqualTo(MakerKind.NONE);
    assertThat(MakerFrame.NONE.name()).isEmpty();
    MakerFrame witch = new MakerFrame(9, "Witch", MakerKind.SPAWN, 2, 4, "");
    EntityFrame skeleton = withMaker(parameters, witch);
    assertThat(skeleton.maker()).isEqualTo(witch);
    assertThat(skeleton.carrierId()).isEqualTo(7);
    assertThat(skeleton.animationParameters()).isEqualTo(parameters.animationParameters());
    assertThat(withMaker(parameters, MakerFrame.NONE)).isEqualTo(parameters);
    assertThat(skeleton).isNotEqualTo(parameters);
    assertThatThrownBy(() -> withMaker(parameters, null)).isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new MakerFrame(9, null, MakerKind.SPAWN, 0, 1, ""))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new MakerFrame(9, "Witch", null, 0, 1, ""))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("a maker's row is never null and is part of the maker; none is empty")
  void makerRow() {
    assertThat(MakerFrame.NONE.row()).isEmpty();
    MakerFrame curse =
        new MakerFrame(5, "Skeleton", MakerKind.BUFF_DEATH_SPAWN, 0, 1, "GoblinCurse");
    assertThat(curse.row()).isEqualTo("GoblinCurse");
    assertThat(curse)
        .isNotEqualTo(new MakerFrame(5, "Skeleton", MakerKind.BUFF_DEATH_SPAWN, 0, 1, ""));
    assertThatThrownBy(() -> new MakerFrame(9, "Witch", MakerKind.ACTION, 0, 1, null))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName(
      "an entity tells its character height and dash timers beside the WARP tag; none is 0 and"
          + " DashTimerFrame.NONE")
  void characterHeightAndDashTimers() {
    MakerFrame witch = new MakerFrame(9, "Witch", MakerKind.SPAWN, 2, 4, "");
    EntityFrame warping = withWarping(withMaker(withCarrier(entity(1), 7), witch), true);
    assertThat(warping.characterHeight()).isZero();
    assertThat(warping.dashTimers()).isEqualTo(DashTimerFrame.NONE);
    DashTimerFrame timers = new DashTimerFrame(0, 350, 0);
    EntityFrame leaping = withLeap(warping, 3000, timers);
    assertThat(leaping.characterHeight()).isEqualTo(3000);
    assertThat(leaping.dashTimers()).isEqualTo(timers);
    assertThat(leaping.height()).as("a projectile's height stays apart").isZero();
    assertThat(leaping.warping()).isTrue();
    assertThat(leaping.maker()).isEqualTo(witch);
    assertThat(withLeap(warping, 0, DashTimerFrame.NONE)).isEqualTo(warping);
    assertThat(leaping).isNotEqualTo(warping);
    assertThat(DashTimerFrame.NONE).isEqualTo(new DashTimerFrame(0, 0, 0));
    assertThatThrownBy(() -> withLeap(warping, 0, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("an entity tells whether it is warping beside its maker")
  void warping() {
    EntityFrame rider = withCarrier(entity(1), 7);
    EntityFrame parameters = withParameters(rider, List.of(new AnimationParameterFrame("Mode", 2)));
    MakerFrame witch = new MakerFrame(9, "Witch", MakerKind.SPAWN, 2, 4, "");
    EntityFrame made = withMaker(parameters, witch);
    assertThat(made.warping()).isFalse();
    EntityFrame flying = withWarping(made, true);
    assertThat(flying.warping()).isTrue();
    assertThat(flying.maker()).isEqualTo(witch);
    assertThat(flying.carrierId()).isEqualTo(7);
    assertThat(flying.animationParameters()).isEqualTo(parameters.animationParameters());
    assertThat(withWarping(made, false)).isEqualTo(made);
    assertThat(flying).isNotEqualTo(made);
  }

  @Test
  @DisplayName("the carrier is the id of the character ridden on, EntityFrame.NO_CARRIER for none")
  void carrier() {
    ForcedAnimationFrame forced =
        new ForcedAnimationFrame("ronin_play_deflect_animation", 1, 40, 500, 500);
    EntityFrame moving = withMotion(entity(1), 10_080, true, forced);
    assertThat(moving.carrierId()).isEqualTo(EntityFrame.NO_CARRIER);
    EntityFrame rider = withCarrier(moving, 7);
    assertThat(rider.carrierId()).isEqualTo(7);
    assertThat(rider.forcedAnimation()).isEqualTo(forced);
    assertThat(rider.chargeProgress()).isEqualTo(10_080);
    assertThat(withCarrier(moving, EntityFrame.NO_CARRIER)).isEqualTo(moving);
    assertThat(rider).isNotEqualTo(moving);
  }

  @Test
  @DisplayName(
      "an entity tells its charge and forced animation, a frame its dash moments, copied and"
          + " unmodifiable; none is null")
  void chargeForcedAnimationAndDashes() {
    ForcedAnimationFrame forced =
        new ForcedAnimationFrame("ronin_play_deflect_animation", 1, 40, 500, 500);
    EntityFrame old = entity(1);
    EntityFrame charging = withMotion(old, 10_080, true, forced);
    assertThat(charging.chargeProgress()).isEqualTo(10_080);
    assertThat(charging.charging()).isTrue();
    assertThat(charging.forcedAnimation()).isEqualTo(forced);
    assertThat(withMotion(old, 10_080, true, forced)).isEqualTo(charging);
    assertThatThrownBy(() -> withMotion(old, 0, false, null))
        .isInstanceOf(NullPointerException.class);
    assertThatThrownBy(() -> new ForcedAnimationFrame(null, 0, 0, 0, 0))
        .isInstanceOf(NullPointerException.class);
    assertThat(ForcedAnimationFrame.NONE.startTick()).isEqualTo(-1);
    assertThat(ForcedAnimationFrame.NONE.action()).isEmpty();

    List<DashFrame> dashes =
        new ArrayList<>(
            List.of(
                new DashFrame(1, DashMoment.WINDUP_STARTED),
                new DashFrame(1, DashMoment.STARTED),
                new DashFrame(1, DashMoment.LANDED)));
    TickFrame frame =
        new TickFrame(
            7,
            350,
            false,
            -1,
            List.of(charging),
            false,
            1,
            List.of(),
            0,
            0,
            0,
            0,
            0,
            List.of(),
            List.of(),
            List.of(),
            dashes,
            List.of());
    dashes.clear();
    assertThat(frame.dashes())
        .extracting(DashFrame::moment)
        .containsExactly(DashMoment.WINDUP_STARTED, DashMoment.STARTED, DashMoment.LANDED);
    assertThatThrownBy(() -> frame.dashes().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> new DashFrame(1, null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName(
      "a frame tells its area hit passes, copied and unmodifiable, empty for none; a pass's name is"
          + " never null")
  void areaHitPasses() {
    List<DashFrame> dashes = List.of(new DashFrame(1, DashMoment.STARTED));
    TickFrame before =
        new TickFrame(
            7, 350, false, -1, List.of(), false, 1, List.of(), 0, 0, 0, 0, 0, List.of(), List.of(),
            List.of(), dashes, List.of());
    assertThat(before.areaHitPasses()).isEmpty();

    List<AreaHitPassFrame> passes =
        new ArrayList<>(
            List.of(
                new AreaHitPassFrame(3, "Poison", 4500, 22_000),
                new AreaHitPassFrame(4, "Zap", 9000, 9000)));
    TickFrame frame =
        new TickFrame(
            7, 350, false, -1, List.of(), false, 1, List.of(), 0, 0, 0, 0, 0, List.of(), List.of(),
            List.of(), dashes, passes);
    passes.clear();
    assertThat(frame.areaHitPasses()).extracting(AreaHitPassFrame::id).containsExactly(3, 4);
    assertThat(frame.areaHitPasses().get(0).name()).isEqualTo("Poison");
    assertThat(frame.dashes()).isEqualTo(dashes);
    assertThat(frame).isNotEqualTo(before);
    assertThatThrownBy(() -> frame.areaHitPasses().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> new AreaHitPassFrame(1, null, 0, 0))
        .isInstanceOf(NullPointerException.class);
  }

  @Test
  @DisplayName("a start keeps its own unmodifiable tower skins, and each its own lists")
  void towerSkinsAreDetached() {
    List<Integer> os = new ArrayList<>(List.of(101, 201));
    List<Integer> ss = new ArrayList<>(List.of(201, 201));
    TowerSkinFrame skin = new TowerSkinFrame(1, os, ss, 201, true);
    List<TowerSkinFrame> skins = new ArrayList<>(List.of(skin));
    BattleStart start = new BattleStart(18_000, 32_000, 0, skins, 1131, true);
    os.clear();
    ss.clear();
    skins.clear();

    assertThat(start.towerSkins()).containsExactly(skin);
    assertThat(skin.os()).containsExactly(101, 201);
    assertThat(skin.ss()).as("repeats kept").containsExactly(201, 201);
    assertThatThrownBy(() -> start.towerSkins().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> skin.os().clear()).isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  @DisplayName("a card play keeps its own unmodifiable list of units, and counts them")
  void cardPlayIsDetached() {
    List<Integer> units = new ArrayList<>(List.of(1_000_007, 1_000_008, 1_000_009));
    CardPlayFrame play = new CardPlayFrame(1, "SkeletonArmy", CardForm.EVOLVED, 9000, 22500, units);
    TickFrame frame =
        new TickFrame(
            7,
            350,
            false,
            -1,
            List.of(),
            false,
            1,
            List.of(),
            0,
            0,
            0,
            0,
            0,
            List.of(),
            List.of(),
            new ArrayList<>(List.of(play)),
            List.of(),
            List.of());
    units.clear();

    assertThat(play.unitIds()).containsExactly(1_000_007, 1_000_008, 1_000_009);
    assertThat(play.unitCount()).isEqualTo(3);
    assertThat(frame.plays()).containsExactly(play);
    assertThatThrownBy(() -> play.unitIds().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> frame.plays().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    CardPlayFrame spell = new CardPlayFrame(0, "Fireball", CardForm.BASIC, 9000, 25000, List.of());
    assertThat(spell.unitCount()).as("a spell makes no unit").isZero();
  }

  @Test
  @DisplayName("a frame's statuses and events are copied and cannot be changed")
  void statusesAndEventsAreCopied() {
    List<StatusFrame> statuses = new ArrayList<>(List.of(new StatusFrame("Freeze", 500, 4000, 1)));
    List<DeathFrame> deaths =
        new ArrayList<>(List.of(new DeathFrame(1, "Knight", 0, 10, 20, DeathCause.KILLED)));
    List<StrikeFrame> strikes = new ArrayList<>(List.of(new StrikeFrame(1, 2, true)));
    EntityFrame entity = withStatuses(entity(1), statuses);
    TickFrame frame =
        new TickFrame(
            7, 350, false, -1, List.of(), false, 1, List.of(), 0, 0, 0, 0, 0, deaths, strikes,
            List.of(), List.of(), List.of());
    statuses.clear();
    deaths.clear();
    strikes.clear();
    assertThat(entity.statuses()).hasSize(1);
    assertThat(frame.deaths()).hasSize(1);
    assertThat(frame.strikes()).hasSize(1);
    assertThatThrownBy(() -> frame.deaths().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }

  /** Follows a type, failing on any that is not a value of this package or the language. */
  private static void walk(Type type, Set<Class<?>> records) {
    if (type instanceof ParameterizedType generic) {
      assertThat(generic.getRawType()).as("the only generic type").isEqualTo(List.class);
      walk(generic.getActualTypeArguments()[0], records);
      return;
    }
    Class<?> value = (Class<?>) type;
    // A boxed int or boolean is as much a value as the primitive: a list of ids, or of a deploy
    // area's tile flags, holds them.
    if (value.isPrimitive()
        || value == String.class
        || value == Integer.class
        || value == Boolean.class) {
      return;
    }
    assertThat(value.getPackageName()).as("%s", value).isEqualTo("org.crforge.presentation");
    if (value.isEnum()) {
      return;
    }
    if (value.isSealed()) {
      // A choice of values, such as a command: each of its kinds is a record of them.
      for (Class<?> kind : value.getPermittedSubclasses()) {
        walk(kind, records);
      }
      return;
    }
    assertThat(value.isRecord()).as("%s is a record", value).isTrue();
    if (records.add(value)) {
      for (RecordComponent component : value.getRecordComponents()) {
        walk(component.getGenericType(), records);
      }
    }
  }

  @Test
  @DisplayName("a frame keeps its own unmodifiable list of entities")
  void frameIsDetached() {
    List<EntityFrame> entities = new ArrayList<>();
    entities.add(entity(1));
    TickFrame frame = frame(entities, List.of());

    entities.add(entity(2));

    assertThat(frame.entities()).extracting(EntityFrame::id).containsExactly(1);
    assertThatThrownBy(() -> frame.entities().add(entity(3)))
        .isInstanceOf(UnsupportedOperationException.class);
  }

  @Test
  @DisplayName("a frame keeps its own unmodifiable lists of sides, and a side its hand and slots")
  void sidesAreDetached() {
    List<CardFrame> hand = new ArrayList<>();
    hand.add(CardFrame.NONE);
    List<AbilityFrame> abilities = new ArrayList<>();
    abilities.add(AbilityFrame.NONE);
    SideFrame side =
        new SideFrame(0, 50_000, 5, 1, hand, CardFrame.NONE, abilities, 0, DeployArea.NONE);
    List<SideFrame> sides = new ArrayList<>();
    sides.add(side);
    TickFrame frame = frame(List.of(), sides);

    hand.add(CardFrame.NONE);
    abilities.add(AbilityFrame.NONE);
    sides.clear();

    assertThat(frame.sides()).containsExactly(side);
    assertThat(side.hand()).hasSize(1);
    assertThat(side.abilities()).hasSize(1);
    assertThatThrownBy(() -> frame.sides().clear())
        .isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> side.hand().clear()).isInstanceOf(UnsupportedOperationException.class);
    assertThatThrownBy(() -> side.abilities().clear())
        .isInstanceOf(UnsupportedOperationException.class);
  }

  private static EntityFrame withStatuses(EntityFrame old, List<StatusFrame> statuses) {
    return copy(
        old,
        statuses,
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withLevel(EntityFrame old, int level) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        level,
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withAttack(EntityFrame old, AttackFrame attack) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        attack,
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withMotion(
      EntityFrame old, int chargeProgress, boolean charging, ForcedAnimationFrame forced) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        chargeProgress,
        charging,
        forced,
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withCarrier(EntityFrame old, int carrierId) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        carrierId,
        old.animationParameters(),
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withParameters(
      EntityFrame old, List<AnimationParameterFrame> parameters) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        parameters,
        old.maker(),
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withMaker(EntityFrame old, MakerFrame maker) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        maker,
        old.warping(),
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withWarping(EntityFrame old, boolean warping) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        warping,
        old.characterHeight(),
        old.dashTimers());
  }

  private static EntityFrame withLeap(
      EntityFrame old, int characterHeight, DashTimerFrame dashTimers) {
    return copy(
        old,
        old.statuses(),
        old.isClone(),
        old.level(),
        old.attack(),
        old.chargeProgress(),
        old.charging(),
        old.forcedAnimation(),
        old.carrierId(),
        old.animationParameters(),
        old.maker(),
        old.warping(),
        characterHeight,
        dashTimers);
  }

  /**
   * The entity with the fields told after its position and height, built with the record's own
   * constructor.
   */
  private static EntityFrame copy(
      EntityFrame old,
      List<StatusFrame> statuses,
      boolean isClone,
      int level,
      AttackFrame attack,
      int chargeProgress,
      boolean charging,
      ForcedAnimationFrame forcedAnimation,
      int carrierId,
      List<AnimationParameterFrame> animationParameters,
      MakerFrame maker,
      boolean warping,
      int characterHeight,
      DashTimerFrame dashTimers) {
    return new EntityFrame(
        old.id(),
        old.kind(),
        old.side(),
        old.name(),
        old.x(),
        old.y(),
        old.radius(),
        old.hitPoints(),
        old.maxHitPoints(),
        old.shield(),
        old.maxShield(),
        old.air(),
        old.king(),
        old.state(),
        old.deploying(),
        old.hidden(),
        old.hasTarget(),
        old.targetX(),
        old.targetY(),
        old.headingX(),
        old.headingY(),
        old.aimX(),
        old.aimY(),
        old.height(),
        statuses,
        isClone,
        level,
        attack,
        chargeProgress,
        charging,
        forcedAnimation,
        carrierId,
        animationParameters,
        maker,
        warping,
        characterHeight,
        dashTimers);
  }

  private static TickFrame frame(List<EntityFrame> entities, List<SideFrame> sides) {
    return new TickFrame(
        7, 350, false, -1, entities, false, 1, sides, 0, 0, 0, 0, 0, List.of(), List.of(),
        List.of(), List.of(), List.of());
  }

  /** A standing troop that tells nothing past its position: every later field is its none. */
  private static EntityFrame entity(int id) {
    return new EntityFrame(
        id,
        EntityKind.TROOP,
        0,
        "Knight",
        0,
        0,
        0,
        0,
        0,
        0,
        0,
        false,
        false,
        EntityState.STANDING,
        false,
        false,
        false,
        0,
        0,
        0,
        0,
        0,
        0,
        0,
        List.of(),
        false,
        EntityFrame.NO_LEVEL,
        AttackFrame.NONE,
        EntityFrame.NO_CHARGE,
        false,
        ForcedAnimationFrame.NONE,
        EntityFrame.NO_CARRIER,
        List.of(),
        MakerFrame.NONE,
        false,
        0,
        DashTimerFrame.NONE);
  }
}
