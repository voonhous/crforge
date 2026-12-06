/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.crforge.core.battle.Shipped.number;
import static org.crforge.core.battle.Shipped.unitRow;

import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.presentation.DashFrame;
import org.crforge.presentation.DashMoment;
import org.crforge.presentation.DashTimerFrame;
import org.crforge.presentation.EntityFrame;
import org.crforge.presentation.EntityKind;
import org.crforge.presentation.EntityState;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TickFrame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The heights and dash timers a plugin's frames tell for characters, from battles. */
class TickLeapTest {

  private static final int LEVEL = 11;

  private static GameTables tables;

  @BeforeAll
  static void read() {
    tables = GameTables.loadConfigured();
  }

  /** What the core held for a character after a step: height, wind-up, flight time, hold. */
  private record Held(int height, int windupMs, int flightTimeLeftMs, int landingHoldMs) {}

  /**
   * A battle read as the host reads it: a frame after each step with the log's dashes, and what the
   * core itself held for each character after the same step.
   */
  private static final class Played {

    final Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);

    final BattleSession session = BattleSession.of(battle);

    final TickEventLog log = new TickEventLog();

    final List<TickFrame> frames = new ArrayList<>();

    final List<Map<Integer, Held>> held = new ArrayList<>();

    Played() {
      battle.getWorld().addObserver(log);
      session.setStepListener(
          () -> {
            frames.add(
                TickFrames.of(
                    BattleAdapter.frame(session),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    log.drainDashes(),
                    Map.of(),
                    Map.of()));
            Map<Integer, Held> now = new HashMap<>();
            for (var entity : battle.getWorld().getHolder().entities()) {
              if (entity instanceof CharacterEntity unit) {
                now.put(
                    unit.getId(),
                    new Held(
                        unit.getView().getZTotal(),
                        unit.getTargeting().getDashWindupMs(),
                        unit.getUnit().movement().getDashTimeMs(),
                        unit.getView().getBlockCountdownMs()));
              }
            }
            held.add(now);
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

    int idOf(String row, int side) {
      return frames.stream()
          .flatMap(frame -> frame.entities().stream())
          .filter(entity -> entity.name().equals(row) && entity.side() == side)
          .findFirst()
          .orElseThrow()
          .id();
    }

    /** Each frame's view of one entity, null where it does not stand. */
    List<EntityFrame> framesOf(int id) {
      List<EntityFrame> of = new ArrayList<>();
      for (TickFrame frame : frames) {
        of.add(
            frame.entities().stream().filter(entity -> entity.id() == id).findFirst().orElse(null));
      }
      return of;
    }

    /** The index of the frame that tells a moment of a character's, the nth of that moment. */
    int frameOf(int id, DashMoment moment, int nth) {
      int seen = 0;
      for (int i = 0; i < frames.size(); i++) {
        for (DashFrame dash : frames.get(i).dashes()) {
          if (dash.id() == id && dash.moment() == moment && seen++ == nth) {
            return i;
          }
        }
      }
      throw new AssertionError("not told: " + moment + " #" + nth + " of " + id);
    }

    /** Every frame's characters tell what the core held for them after the same step. */
    void assertFramesHoldTheCore() {
      for (int i = 0; i < frames.size(); i++) {
        for (EntityFrame entity : frames.get(i).entities()) {
          Held core = held.get(i).get(entity.id());
          if (core == null) {
            assertThat(entity.characterHeight())
                .as("tick %s: %s is no character", frames.get(i).tick(), entity.name())
                .isZero();
            assertThat(entity.dashTimers()).isEqualTo(DashTimerFrame.NONE);
            continue;
          }
          DashTimerFrame timers = entity.dashTimers();
          assertThat(
                  new Held(
                      entity.characterHeight(),
                      timers.windupMs(),
                      timers.flightTimeLeftMs(),
                      timers.landingHoldMs()))
              .as("tick %s: %s #%s", frames.get(i).tick(), entity.name(), entity.id())
              .isEqualTo(core);
        }
      }
    }
  }

  @Test
  @DisplayName(
      "a Mega Knight's frames tell its height rising over its dash to its JumpHeight and back to 0"
          + " as it lands, its flight time left from its DashConstantTime down, and its landing"
          + " hold rising after the landing while it stays DASHING; every character as the core"
          + " holds it")
  void megaKnightLeaps() {
    Played played =
        new Played()
            .play(1, "MegaKnight", 0, 4500, 9000)
            .play(60, "Golem", 1, 4500, 18000)
            .run(400);
    played.assertFramesHoldTheCore();

    int knight = played.idOf("MegaKnight", 0);
    List<EntityFrame> views = played.framesOf(knight);
    int windup = played.frameOf(knight, DashMoment.WINDUP_STARTED, 0);
    int started = played.frameOf(knight, DashMoment.STARTED, 0);
    int landed = played.frameOf(knight, DashMoment.LANDED, 0);

    assertThat(views.get(windup).dashTimers().windupMs())
        .as("the wind-up timer loaded and running as the wind-up starts")
        .isPositive();
    for (int i = windup; i < started; i++) {
      assertThat(views.get(i + 1).dashTimers().windupMs())
          .as("the wind-up runs down")
          .isLessThanOrEqualTo(views.get(i).dashTimers().windupMs());
      assertThat(views.get(i).characterHeight()).as("on the ground through the wind-up").isZero();
    }
    assertThat(views.get(started).dashTimers().windupMs())
        .as("a row with a landing time leaves the wind-up at 0 as the dash starts")
        .isZero();

    int peak = 0;
    for (int i = started; i < landed; i++) {
      peak = Math.max(peak, views.get(i).characterHeight());
      assertThat(views.get(i + 1).dashTimers().flightTimeLeftMs())
          .as("the flight time runs down")
          .isLessThan(views.get(i).dashTimers().flightTimeLeftMs());
    }
    assertThat(views.get(started).dashTimers().flightTimeLeftMs())
        .as("the flight time loaded as the dash starts")
        .isPositive();
    assertThat(peak)
        .as("in the air at its JumpHeight's height through the dash")
        .isEqualTo(number(unitRow("MegaKnight"), "JumpHeight"));
    assertThat(views.get(landed).characterHeight()).as("on the ground as it lands").isZero();

    assertThat(views.get(landed).dashTimers().landingHoldMs())
        .as("the landing hold loaded with 50 as it lands, and 50 more in the same tick's visit")
        .isEqualTo(100);
    assertThat(views.get(landed).dashTimers().flightTimeLeftMs())
        .as("the flight time one visit past 0 on the landing's frame")
        .isEqualTo(-50);
    int i = landed;
    while (views.get(i).dashTimers().landingHoldMs() > 0) {
      assertThat(views.get(i).state())
          .as("DASHING through its hold")
          .isEqualTo(EntityState.DASHING);
      if (views.get(i + 1).dashTimers().landingHoldMs() > 0) {
        assertThat(views.get(i + 1).dashTimers().landingHoldMs())
            .isEqualTo(views.get(i).dashTimers().landingHoldMs() + 50);
      }
      i++;
    }
    assertThat(views.get(i).state()).as("released from the hold").isNotEqualTo(EntityState.DASHING);
  }

  @Test
  @DisplayName(
      "a Bandit's frames tell its wind-up reloaded to its DashCooldown as its dash starts, a row"
          + " with no landing time, and cleared the tick after while it dashes, and no flight time;"
          + " a flyer's tell its flying height")
  void banditReloadsItsWindup() {
    Played played =
        new Played()
            .play(1, "Assassin", 0, 4500, 11000)
            .play(1, "Minions", 0, 13_500, 11000)
            .play(1, "Golem", 1, 4500, 15500)
            .run(200);
    played.assertFramesHoldTheCore();

    int bandit = played.idOf("Assassin", 0);
    List<EntityFrame> views = played.framesOf(bandit);
    int started = played.frameOf(bandit, DashMoment.STARTED, 0);
    int landed = played.frameOf(bandit, DashMoment.LANDED, 0);
    int cooldown = tables.table("characters").row("Assassin").intValue("DashCooldown");
    assertThat(views.get(started).dashTimers().windupMs())
        .as("the wind-up reloaded as the dash starts")
        .isEqualTo(cooldown);
    assertThat(views.get(started + 1).state()).isEqualTo(EntityState.DASHING);
    assertThat(views.get(started + 1).dashTimers().windupMs())
        .as("cleared by the next targeting visit while it dashes")
        .isZero();
    for (int i = started; i <= landed; i++) {
      assertThat(views.get(i).dashTimers().flightTimeLeftMs())
          .as("a dash with no constant time has no flight time")
          .isZero();
      assertThat(views.get(i).dashTimers().landingHoldMs()).as("nor a landing hold").isZero();
      assertThat(views.get(i).characterHeight()).as("and runs on the ground").isZero();
    }

    int flying = tables.table("characters").row("Minion").intValue("FlyingHeight");
    assertThat(flying).isPositive();
    assertThat(
            played.frames.get(played.frames.size() - 1).entities().stream()
                .filter(e -> e.name().equals("Minion") && e.kind() == EntityKind.TROOP))
        .as("a flyer stands at its flying height")
        .isNotEmpty()
        .allMatch(e -> e.characterHeight() == flying);
  }

  @Test
  @DisplayName(
      "a Hog Rider's frames tell its height off the ground as it jumps the river and on the ground"
          + " before and after, as the core holds it")
  void hogRiderJumpsTheRiver() {
    Played played = new Played().play(1, "HogRider", 0, 7000, 12000).run(120);
    played.assertFramesHoldTheCore();
    int hog = played.idOf("HogRider", 0);
    List<EntityFrame> views = played.framesOf(hog);
    assertThat(views)
        .as("in the air as it jumps")
        .anyMatch(e -> e != null && e.state() == EntityState.JUMPING && e.characterHeight() > 0);
    for (EntityFrame view : views) {
      if (view != null && view.characterHeight() > 0) {
        assertThat(view.y()).as("in the air over the river only").isBetween(13500, 18500);
      }
    }
    EntityFrame last = views.get(views.size() - 1);
    assertThat(last.characterHeight()).as("down again past the river").isZero();
  }

  /** Through the real host, as a plugin jar is found: a dash's height and timers reach a plugin. */
  @Test
  @DisplayName("the host tells a plugin a Mega Knight's height and dash timers")
  void throughTheHost(@TempDir Path services) throws IOException {
    Played played =
        new Played().play(1, "MegaKnight", 0, 4500, 9000).play(60, "Golem", 1, 4500, 18000);
    Path service = services.resolve("META-INF/services/" + PresentationPlugin.class.getName());
    Files.createDirectories(service.getParent());
    Files.writeString(service, TickPlaysTest.Recording.class.getName() + "\n");
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {services.toUri().toURL()}, TickLeapTest.class.getClassLoader())) {
      PresentationHost host = PresentationHost.discover(null, loader);
      host.follow(played.session);
      played.run(400);
      host.close();
    }
    List<EntityFrame> knight =
        TickPlaysTest.Recording.last.frames.stream()
            .flatMap(f -> f.entities().stream())
            .filter(e -> e.name().equals("MegaKnight"))
            .toList();
    assertThat(knight)
        .anyMatch(e -> e.characterHeight() == number(unitRow("MegaKnight"), "JumpHeight"))
        .anyMatch(e -> e.dashTimers().windupMs() > 0)
        .anyMatch(e -> e.dashTimers().flightTimeLeftMs() > 0)
        .anyMatch(e -> e.dashTimers().landingHoldMs() > 0);
  }
}
