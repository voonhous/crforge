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
import java.util.Arrays;
import java.util.List;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchCard;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.pathfinding.EntityFlags;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.presentation.EntityFrame;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TickFrame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The WARP tag a plugin's frames tell, from the hero Mega Minion's flight to its mark. */
class TickWarpTest {

  private static final int LEVEL = 11;

  private static final String HERO = "MegaMinionHero";

  /** The hero's warp row: its run flies the hero and raises WARP on each step that moves it. */
  private static final String TELEPORT = "MegaMinion_hero_teleport_action";

  /** The Mega Minion first, in the hero slot, and seven other cards. */
  private static final List<String> DECK =
      List.of(
          "MegaMinion", "Archer", "Knight", "Giant", "Minions", "Musketeer", "Fireball", "Arrows");

  /** The other side's deck, which holds the Knight it plays. */
  private static final List<String> OTHER =
      List.of(
          "Knight", "Archer", "Giant", "Minions", "Musketeer", "Fireball", "Arrows", "MegaMinion");

  private static GameTables tables;

  @BeforeAll
  static void read() {
    tables = GameTables.loadConfigured();
  }

  @Test
  @DisplayName(
      "the hero Mega Minion's frames tell warping exactly while its WARP tag bit is set after the"
          + " tick, which its flight to its mark raises; no other entity, and the hero before and"
          + " after the flight, is told warping")
  void theHeroWarps() {
    BattleSession session = heroPlayed();
    Standard1v1Battle battle = session.getBattle();
    BattleRecords records = battle.getWorld().getRecords();
    EntityFlags bits = EntityFlags.of(tables);
    CharacterEntity hero = named(battle, HERO).get(0);
    int tick = battle.getBattle().getTick();
    battle.play(tick, records.card("Knight"), LEVEL, 1, 14500, 25500, "k");

    List<TickFrame> frames = new ArrayList<>();
    List<Boolean> tagged = new ArrayList<>();
    List<Boolean> flying = new ArrayList<>();
    session.setStepListener(
        () -> {
          frames.add(
              TickFrames.of(
                  BattleAdapter.frame(session), List.of(), List.of(), List.of(), List.of()));
          tagged.add((hero.getView().getFlags() & bits.warp()) != 0);
          flying.add(runs(hero).contains(TELEPORT));
        });

    // The mark takes the Knight; the ability then hands the hero over to it.
    LadderMatch match = battle.getMatch();
    for (int i = 0; i < 60 || match.side(0).wholeElixir() < 2; i++) {
      assertThat(session.step()).isTrue();
    }
    battle.useAbility(battle.getBattle().getTick(), 0, hero.getId(), "a");
    for (int i = 0; i < 160; i++) {
      assertThat(session.step()).isTrue();
    }
    assertThat(session.getHalted()).isNull();

    List<EntityFrame> heroFrames = new ArrayList<>();
    for (TickFrame frame : frames) {
      heroFrames.add(
          frame.entities().stream().filter(e -> e.id() == hero.getId()).findFirst().orElseThrow());
    }
    for (int i = 0; i < frames.size(); i++) {
      assertThat(heroFrames.get(i).warping())
          .as("tick %s: the hero's WARP bit after the tick", frames.get(i).tick())
          .isEqualTo(tagged.get(i));
    }
    assertThat(tagged).as("the flight raised WARP").contains(true);
    int first = tagged.indexOf(true);
    assertThat(flying.get(first)).as("the flight to the mark runs as WARP first shows").isTrue();
    // Each run of WARP is a flight: the hero moves on each of its ticks but the last.
    int flights = 0;
    for (int i = 0; i < tagged.size(); i++) {
      if (!tagged.get(i)) {
        continue;
      }
      flights++;
      int end = i;
      while (end + 1 < tagged.size() && tagged.get(end + 1)) {
        end++;
      }
      for (int k = i; k < end; k++) {
        EntityFrame now = heroFrames.get(k);
        EntityFrame next = heroFrames.get(k + 1);
        assertThat(now.x() != next.x() || now.y() != next.y())
            .as("tick %s: the hero flies on while WARP shows", frames.get(k).tick())
            .isTrue();
      }
      i = end;
    }
    assertThat(flights).as("the flight to the mark, and the flight back").isEqualTo(2);
    assertThat(tagged.get(tagged.size() - 1)).as("WARP is gone once the hero is back").isFalse();
    assertThat(frames.stream().flatMap(frame -> frame.entities().stream()))
        .as("nothing but the hero is told warping")
        .allMatch(e -> e.id() == hero.getId() || !e.warping());
  }

  /** Through the real host, as a plugin jar is found: the WARP tag reaches a plugin's frames. */
  @Test
  @DisplayName("the host tells a plugin the hero Mega Minion warping")
  void throughTheHost(@TempDir Path services) throws IOException {
    BattleSession session = heroPlayed();
    Standard1v1Battle battle = session.getBattle();
    CharacterEntity hero = named(battle, HERO).get(0);
    battle.play(
        battle.getBattle().getTick(),
        battle.getWorld().getRecords().card("Knight"),
        LEVEL,
        1,
        14500,
        25500,
        "k");
    Path service = services.resolve("META-INF/services/" + PresentationPlugin.class.getName());
    Files.createDirectories(service.getParent());
    Files.writeString(service, TickPlaysTest.Recording.class.getName() + "\n");
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {services.toUri().toURL()}, TickWarpTest.class.getClassLoader())) {
      PresentationHost host = PresentationHost.discover(null, loader);
      host.follow(session);
      for (int i = 0; i < 60 || battle.getMatch().side(0).wholeElixir() < 2; i++) {
        assertThat(session.step()).isTrue();
      }
      battle.useAbility(battle.getBattle().getTick(), 0, hero.getId(), "a");
      for (int i = 0; i < 80; i++) {
        assertThat(session.step()).isTrue();
      }
      host.close();
    }
    assertThat(TickPlaysTest.Recording.last.frames.stream().flatMap(f -> f.entities().stream()))
        .anyMatch(e -> e.id() == hero.getId() && e.warping());
  }

  /**
   * A session of a battle with the hero Mega Minion played at (3500, 14000), one step after it
   * appears.
   */
  private static BattleSession heroPlayed() {
    Standard1v1Battle battle = null;
    LadderMatch match = null;
    for (int word = 0; match == null || !inHand(match, "MegaMinion"); word++) {
      battle = new Standard1v1Battle(tables);
      int[] slots = new int[8];
      slots[0] = MatchSide.HERO_SLOT;
      match = battle.startLadderMatch(DECK, OTHER, word, 0, slots, new int[8]);
    }
    BattleSession session = BattleSession.of(battle);
    BattleRecords records = battle.getWorld().getRecords();
    int cost = records.matchCard("MegaMinion").cost();
    while (battle.getBattle().getTick() < match.getStartCooldownTicks()
        || match.side(0).wholeElixir() < cost) {
      assertThat(session.step()).isTrue();
    }
    battle.play(
        battle.getBattle().getTick(), records.card("MegaMinion"), LEVEL, 0, 3500, 14000, "m");
    int limit = battle.getBattle().getTick() + 200;
    while (named(battle, HERO).isEmpty()) {
      assertThat(battle.getBattle().getTick()).isLessThan(limit);
      assertThat(session.step()).isTrue();
    }
    assertThat(session.step()).isTrue();
    return session;
  }

  private static boolean inHand(LadderMatch match, String card) {
    List<MatchCard> deck = match.side(0).deck();
    return Arrays.stream(match.side(0).getHand().slots())
        .anyMatch(index -> index >= 0 && deck.get(index).name().equals(card));
  }

  /** The names of the rows a unit's holder runs. */
  private static List<String> runs(CharacterEntity unit) {
    return unit.actionHolder().running().stream()
        .map(ActionInstance::getAction)
        .map(action -> action.name())
        .toList();
  }

  /** The characters of a row the holder lists, in its order. */
  private static List<CharacterEntity> named(Standard1v1Battle battle, String row) {
    return battle.getWorld().getHolder().entities().stream()
        .filter(CharacterEntity.class::isInstance)
        .map(CharacterEntity.class::cast)
        .filter(unit -> unit.getData().name().equals(row))
        .toList();
  }
}
