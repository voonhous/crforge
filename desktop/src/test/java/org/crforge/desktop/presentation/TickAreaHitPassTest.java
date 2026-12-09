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
import java.util.List;
import java.util.Set;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleFrame;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.desktop.battle.EntityView;
import org.crforge.presentation.AreaHitPassFrame;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TickFrame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The area effects' hit passes a plugin's frames tell, from battles. */
class TickAreaHitPassTest {

  private static final int LEVEL = 11;

  private static GameTables tables;

  @BeforeAll
  static void read() {
    tables = GameTables.loadConfigured();
  }

  /** An update of an area effect the battle told its observers. */
  private record Update(int tick, int id, String name, int hits, int x, int y) {}

  /** What the battle itself told its observers, to hold the frames to. */
  private static final class Heard implements WorldObserver {

    final List<Update> updates = new ArrayList<>();

    @Override
    public void areaEffectUpdated(
        int tick,
        AreaEffectEntity areaEffect,
        int before,
        int after,
        int hits,
        int radius,
        List<Integer> damages) {
      updates.add(
          new Update(
              tick,
              areaEffect.getId(),
              areaEffect.getData().name(),
              hits,
              areaEffect.getX(),
              areaEffect.getY()));
    }

    /** The updates of one area effect, by its row name. */
    List<Update> of(String name) {
      return updates.stream().filter(u -> u.name().equals(name)).toList();
    }
  }

  /** A battle read as the host reads it: a frame after each step, with the log's events. */
  private static final class Played {

    final Standard1v1Battle battle = new Standard1v1Battle(tables, LEVEL, false);

    final BattleSession session = BattleSession.of(battle);

    final TickEventLog log = new TickEventLog();

    final Heard heard = new Heard();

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
                    List.of(),
                    List.of(),
                    log.drainDashes(),
                    log.forcedAnimations(frame.tick(), present),
                    log.animationParameters(present),
                    log.drainAreaHitPasses()));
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

    /** Each pass told, with the tick of the frame that told it. */
    List<int[]> passesOf(String name) {
      List<int[]> passes = new ArrayList<>();
      for (TickFrame frame : frames) {
        for (AreaHitPassFrame pass : frame.areaHitPasses()) {
          if (pass.name().equals(name)) {
            passes.add(new int[] {frame.tick(), pass.id(), pass.x(), pass.y()});
          }
        }
      }
      return passes;
    }
  }

  @Test
  @DisplayName(
      "a Poison tells one hit pass for each update the battle hit on, in the frame after that"
          + " update's tick, whether or not anything stood in its reach, and none for the updates"
          + " between")
  void poisonPasses() {
    // Cast on open ground of the enemy's half, nothing in reach.
    Played played = new Played().play(1, "Poison", 0, 4500, 22_000).run(300);
    List<Update> updates = played.heard.of("Poison");
    List<Update> hit = updates.stream().filter(u -> u.hits() >= 1).toList();
    assertThat(hit).as("the Poison hits more than once").hasSizeGreaterThan(1);
    assertThat(updates.size()).as("and updates between its hits").isGreaterThan(hit.size());
    assertThat(hit).allMatch(u -> u.hits() == 1, "the filter form hits once in an update");

    List<int[]> passes = played.passesOf("Poison");
    assertThat(passes).as("one pass for each update with a hit").hasSize(hit.size());
    for (int i = 0; i < hit.size(); i++) {
      Update update = hit.get(i);
      int[] pass = passes.get(i);
      assertThat(pass[0]).as("the frame after the tick it ran in").isEqualTo(update.tick() + 1);
      assertThat(pass[1]).isEqualTo(update.id());
      assertThat(pass[2]).isEqualTo(update.x());
      assertThat(pass[3]).isEqualTo(update.y());
    }
  }

  @Test
  @DisplayName("a Zap, a single pass, is told once; a frame of a battle with no area tells none")
  void zapOnce() {
    Played played = new Played().play(1, "Zap", 0, 4500, 22_000).run(60);
    assertThat(played.passesOf("Zap")).hasSize(1);
    assertThat(new Played().run(20).frames).allMatch(frame -> frame.areaHitPasses().isEmpty());
  }

  @Test
  @DisplayName("a stopped log tells no hit pass")
  void stopped() {
    Played played = new Played();
    played.log.stop();
    played.play(1, "Zap", 0, 4500, 22_000).run(60);
    assertThat(played.frames).allMatch(frame -> frame.areaHitPasses().isEmpty());
  }

  /** Through the real host, as a plugin jar is found: the passes reach a plugin's frames. */
  @Test
  @DisplayName("the host tells a plugin each area hit pass, none on the first frame")
  void throughTheHost(@TempDir Path services) throws IOException {
    Played played = new Played().play(1, "Poison", 0, 4500, 22_000);
    Path service = services.resolve("META-INF/services/" + PresentationPlugin.class.getName());
    Files.createDirectories(service.getParent());
    Files.writeString(service, TickPlaysTest.Recording.class.getName() + "\n");
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {services.toUri().toURL()}, TickAreaHitPassTest.class.getClassLoader())) {
      PresentationHost host = PresentationHost.discover(null, loader);
      host.follow(played.session);
      played.run(300);
      host.close();
    }
    List<TickFrame> heard = TickPlaysTest.Recording.last.frames;
    assertThat(heard.get(0).areaHitPasses()).as("the first frame tells none").isEmpty();
    long passes =
        heard.stream()
            .flatMap(frame -> frame.areaHitPasses().stream())
            .filter(pass -> pass.name().equals("Poison"))
            .count();
    assertThat(passes)
        .as("each pass the battle ran")
        .isEqualTo(played.heard.of("Poison").stream().filter(u -> u.hits() >= 1).count());
  }
}
