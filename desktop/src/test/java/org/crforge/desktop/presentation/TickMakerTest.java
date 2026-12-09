/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.presentation;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleFrame;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.desktop.battle.EntityView;
import org.crforge.presentation.CardPlayFrame;
import org.crforge.presentation.EntityFrame;
import org.crforge.presentation.MakerFrame;
import org.crforge.presentation.MakerKind;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TickFrame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What made each character, as a plugin's frames tell it, from battles. */
class TickMakerTest {

  private static final int LEVEL = 11;

  private static GameTables tables;

  @BeforeAll
  static void read() {
    tables = GameTables.loadConfigured();
  }

  /**
   * A making the battle told its observers. The maker is kept, not its id: a carrier makes its
   * riders in a card play before it has one.
   */
  private record Made(
      int child, BattleEntity maker, String kind, String row, int index, int count) {}

  /** What the battle itself told its observers, to hold the frames to. */
  private static final class Heard implements WorldObserver {

    final List<Made> made = new ArrayList<>();

    final Set<Integer> spawned = new HashSet<>();

    @Override
    public void characterMade(
        int tick,
        BattleEntity maker,
        CharacterEntity child,
        org.crforge.core.battle.unit.MakerKind kind,
        String row,
        int index,
        int count) {
      made.add(new Made(child.getId(), maker, kind.name(), row, index, count));
    }

    @Override
    public void characterSpawned(
        int tick,
        org.crforge.core.battle.spawn.SpawnHost source,
        CharacterEntity child,
        int createdX,
        int createdY) {
      spawned.add(child.getId());
    }
  }

  /** A battle read as the host reads it: a frame after each step, with the log's events. */
  private static final class Played {

    final Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);

    final BattleSession session = BattleSession.of(battle);

    final TickEventLog log = new TickEventLog();

    final Heard heard = new Heard();

    final TickPlays plays = new TickPlays(battle);

    final List<TickFrame> frames = new ArrayList<>();

    Played() {
      battle.getWorld().addObserver(log);
      battle.getWorld().addObserver(heard);
      session.setStepListener(
          () -> {
            BattleFrame frame = BattleAdapter.frame(session);
            Set<Integer> present = new HashSet<>();
            for (EntityView view : frame.entities()) {
              present.add(view.id());
            }
            frames.add(
                TickFrames.of(
                    frame,
                    log.drainDeaths(),
                    log.drainStrikes(),
                    plays.drain(),
                    List.of(),
                    log.drainDashes(),
                    log.forcedAnimations(frame.tick(), present),
                    log.animationParameters(present),
                    log.drainAreaHitPasses(),
                    log.makers(frame.tick(), present)));
          });
    }

    Played play(int tick, String card, int side, int x, int y) {
      battle.play(
          tick,
          battle.getWorld().getRecords().card(card),
          LEVEL,
          side,
          x,
          y,
          card + "@" + tick + "/" + side);
      return this;
    }

    Played run(int ticks) {
      for (int i = 0; i < ticks && session.step(); i++) {
        assertThat(session.getHalted()).isNull();
      }
      assertThat(session.getHalted()).as("the battle played on").isNull();
      return this;
    }

    /** Each entity's first frame, by id, in the order first shown. */
    Map<Integer, EntityFrame> firstShown() {
      Map<Integer, EntityFrame> first = new LinkedHashMap<>();
      for (TickFrame frame : frames) {
        for (EntityFrame entity : frame.entities()) {
          first.putIfAbsent(entity.id(), entity);
        }
      }
      return first;
    }

    /** The first frames of the characters made by one kind, in the order first shown. */
    List<EntityFrame> madeBy(MakerKind kind) {
      return firstShown().values().stream().filter(e -> e.maker().kind() == kind).toList();
    }

    /** An entity's first frame. */
    EntityFrame first(int id) {
      return firstShown().get(id);
    }

    /** The ids of every unit a card play made. */
    Set<Integer> playUnits() {
      Set<Integer> ids = new HashSet<>();
      for (TickFrame frame : frames) {
        for (CardPlayFrame play : frame.plays()) {
          ids.addAll(play.unitIds());
        }
      }
      return ids;
    }

    /**
     * Every character shown tells, on every frame it stands in, the making the battle told for it,
     * and a card play's unit tells none.
     */
    void holdsTheBattle() {
      Map<Integer, Made> told = new LinkedHashMap<>();
      for (Made made : heard.made) {
        assertThat(told.put(made.child(), made)).as("told once: " + made).isNull();
      }
      assertThat(told.keySet()).as("every spawn told").containsAll(heard.spawned);
      Set<Integer> playUnits = playUnits();
      for (TickFrame frame : frames) {
        for (EntityFrame entity : frame.entities()) {
          Made made = told.get(entity.id());
          if (made == null) {
            assertThat(entity.maker()).as(entity.name()).isEqualTo(MakerFrame.NONE);
            continue;
          }
          assertThat(playUnits).doesNotContain(entity.id());
          MakerFrame maker = entity.maker();
          assertThat(maker.kind().name()).as(entity.name()).isEqualTo(made.kind());
          assertThat(maker.id()).isEqualTo(made.maker().getId());
          assertThat(maker.index()).isEqualTo(made.index());
          assertThat(maker.count()).isEqualTo(made.count());
          assertThat(maker.row()).as(entity.name()).isEqualTo(made.row());
          assertThat(maker.index()).isBetween(0, maker.count() - 1);
        }
      }
    }
  }

  @Test
  @DisplayName(
      "a Witch's Skeletons tell the Witch as their spawner, each firing a batch indexed from 0;"
          + " the Witch, a card play's unit, tells none")
  void witchSpawns() {
    Played played = new Played().play(1, "Witch", 0, 9000, 6000).run(260);
    played.holdsTheBattle();
    EntityFrame witch =
        played.firstShown().values().stream()
            .filter(e -> e.name().equals("Witch"))
            .findFirst()
            .orElseThrow();
    assertThat(witch.maker()).isEqualTo(MakerFrame.NONE);
    List<EntityFrame> skeletons = played.madeBy(MakerKind.SPAWN);
    assertThat(skeletons).isNotEmpty();
    int count = skeletons.get(0).maker().count();
    assertThat(count).isGreaterThan(1);
    for (int i = 0; i < skeletons.size(); i++) {
      MakerFrame maker = skeletons.get(i).maker();
      assertThat(maker.id()).isEqualTo(witch.id());
      assertThat(maker.name()).isEqualTo("Witch");
      assertThat(maker.row()).as("a spawner's firing runs no row of its own").isEmpty();
      assertThat(maker.count()).isEqualTo(count);
      assertThat(maker.index()).as("made in order, a batch at a time").isEqualTo(i % count);
    }
  }

  @Test
  @DisplayName(
      "a Battle Ram's Barbarians tell the dying ram and their place in its death spawn, after it"
          + " has left")
  void battleRamDeathSpawn() {
    Played played = new Played().play(1, "BattleRam", 0, 3500, 14_000).run(300);
    played.holdsTheBattle();
    List<EntityFrame> barbarians = played.madeBy(MakerKind.DEATH_SPAWN);
    assertThat(barbarians).hasSizeGreaterThanOrEqualTo(2);
    MakerFrame first = barbarians.get(0).maker();
    assertThat(first.name()).isEqualTo("BattleRam");
    assertThat(barbarians).extracting(e -> e.maker().index()).startsWith(0, 1);
    assertThat(barbarians).allMatch(e -> e.maker().id() == first.id());
    TickFrame last = played.frames.get(played.frames.size() - 1);
    assertThat(last.entities()).noneMatch(e -> e.id() == first.id());
    assertThat(last.entities())
        .filteredOn(e -> e.maker().kind() == MakerKind.DEATH_SPAWN)
        .allMatch(e -> e.maker().id() == first.id(), "held for the barbarians' life");
  }

  @Test
  @DisplayName("a Goblin Barrel's Goblins tell the barrel's projectile and their formation index")
  void goblinBarrelImpact() {
    Played played = new Played().play(1, "GoblinBarrel", 0, 3500, 25_000).run(120);
    played.holdsTheBattle();
    List<EntityFrame> goblins = played.madeBy(MakerKind.IMPACT);
    assertThat(goblins).hasSizeGreaterThan(1);
    MakerFrame maker = goblins.get(0).maker();
    assertThat(goblins).extracting(e -> e.maker().index()).containsExactly(0, 1, 2);
    assertThat(goblins).allMatch(e -> e.maker().count() == goblins.size());
    assertThat(played.firstShown().values())
        .anyMatch(e -> e.id() == maker.id() && e.name().equals(maker.name()));
  }

  @Test
  @DisplayName("a Ram Rider's rider tells its carrier as maker and carrier alike")
  void rider() {
    Played played = new Played().play(1, "RamRider", 0, 3500, 8000).run(60);
    played.holdsTheBattle();
    List<EntityFrame> riders = played.madeBy(MakerKind.RIDER);
    assertThat(riders).hasSize(1);
    EntityFrame rider = riders.get(0);
    assertThat(rider.maker().id()).isEqualTo(rider.carrierId());
    assertThat(rider.maker().index()).isZero();
    assertThat(rider.maker().count()).isEqualTo(1);
  }

  @Test
  @DisplayName(
      "a Graveyard's Skeletons tell its area effect, whose timed spawn rows each make a batch of"
          + " one")
  void graveyardSpawns() {
    Played played = new Played().play(1, "Graveyard", 0, 3500, 25_000).run(300);
    played.holdsTheBattle();
    List<EntityFrame> skeletons = played.madeBy(MakerKind.ACTION);
    assertThat(skeletons).hasSizeGreaterThan(2);
    MakerFrame first = skeletons.get(0).maker();
    EntityFrame area = played.first(first.id());
    assertThat(area.kind()).isEqualTo(org.crforge.presentation.EntityKind.AREA_EFFECT);
    assertThat(first.name()).isEqualTo(area.name());
    assertThat(skeletons).allMatch(e -> e.maker().id() == area.id() && e.maker().count() == 1);
    assertThat(skeletons)
        .as("each tells the spawn row its area ran")
        .allMatch(e -> e.maker().row().matches("Graveyard_rework_Spawn_Skeleton_\\d+"));
  }

  @Test
  @DisplayName(
      "a Goblin Curse's goblins tell the cursed Skeleton that died as their maker and the curse's"
          + " buff row as the row its death spawn ran")
  void goblinCurseDeathSpawn() {
    Played played =
        new Played()
            .play(20, "Skeletons", 1, 14500, 23000)
            .play(24, "GoblinCurse", 0, 14500, 23000)
            .run(220);
    played.holdsTheBattle();
    List<EntityFrame> goblins = played.madeBy(MakerKind.BUFF_DEATH_SPAWN);
    assertThat(goblins).isNotEmpty();
    for (EntityFrame goblin : goblins) {
      MakerFrame maker = goblin.maker();
      assertThat(maker.name()).isEqualTo("Skeleton");
      assertThat(maker.row()).startsWith("GoblinCurse");
      assertThat(maker.count()).isEqualTo(1);
      assertThat(goblin.side()).as("the curse's side").isEqualTo(0);
    }
  }

  @Test
  @DisplayName("a Goblin Drill that surfaces tells the unit it was morphed from")
  void goblinDrillMorph() {
    Played played = new Played().play(1, "GoblinDrill", 0, 3500, 25_000).run(200);
    played.holdsTheBattle();
    List<EntityFrame> morphed = played.madeBy(MakerKind.MORPH);
    assertThat(morphed).hasSize(1);
    MakerFrame maker = morphed.get(0).maker();
    assertThat(played.playUnits()).contains(maker.id());
    assertThat(maker.count()).isEqualTo(1);
  }

  @Test
  @DisplayName("a making never shown is let go a few ticks on; a shown one is held until it leaves")
  void unshownMakingLetGo() {
    Played played = new Played().play(1, "Witch", 0, 9000, 6000).run(200);
    TickEventLog log = new TickEventLog();
    CharacterEntity unshown =
        played.battle.getWorld().present().stream()
            .filter(CharacterEntity.class::isInstance)
            .map(CharacterEntity.class::cast)
            .findFirst()
            .orElseThrow();
    int shownId = unshown.getId();
    log.characterMade(10, unshown, unshown, org.crforge.core.battle.unit.MakerKind.SPAWN, 0, 1);
    assertThat(log.makers(11, Set.of(shownId))).containsKey(shownId);
    assertThat(log.makers(50, Set.of(shownId))).containsKey(shownId);
    assertThat(log.makers(51, Set.of())).isEmpty();
    log.characterMade(20, unshown, unshown, org.crforge.core.battle.unit.MakerKind.SPAWN, 0, 1);
    assertThat(log.makers(23, Set.of())).containsKey(shownId);
    assertThat(log.makers(24, Set.of())).isEmpty();
  }

  @Test
  @DisplayName("a stopped log tells no maker")
  void stopped() {
    Played played = new Played();
    played.log.stop();
    played.play(1, "Witch", 0, 9000, 6000).run(200);
    assertThat(played.frames)
        .allMatch(f -> f.entities().stream().allMatch(e -> e.maker() == MakerFrame.NONE));
  }

  /** Through the real host, as a plugin jar is found: the makers reach a plugin's frames. */
  @Test
  @DisplayName("the host tells a plugin what made each character")
  void throughTheHost(@TempDir Path services) throws IOException {
    Played played =
        new Played().play(1, "Witch", 0, 9000, 6000).play(1, "Tombstone", 1, 9000, 24_000);
    Path service = services.resolve("META-INF/services/" + PresentationPlugin.class.getName());
    Files.createDirectories(service.getParent());
    Files.writeString(service, TickPlaysTest.Recording.class.getName() + "\n");
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {services.toUri().toURL()}, TickMakerTest.class.getClassLoader())) {
      PresentationHost host = PresentationHost.discover(null, loader);
      host.follow(played.session);
      played.run(300);
      host.close();
    }
    List<TickFrame> heard = TickPlaysTest.Recording.last.frames;
    Set<String> makers = new HashSet<>();
    heard.stream()
        .flatMap(f -> f.entities().stream())
        .filter(e -> e.maker().kind() == MakerKind.SPAWN)
        .forEach(e -> makers.add(e.maker().name()));
    assertThat(makers).contains("Witch", "Tombstone");
  }
}
