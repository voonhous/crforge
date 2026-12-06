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
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchCard;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.presentation.CardFrame;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.SideFrame;
import org.crforge.presentation.TickFrame;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Whether a hand card's next play is its hero form, as a plugin's frames tell it. */
class TickHeroCardTest {

  private static final int LEVEL = 11;

  /** The Mega Minion first, in the hero slot, and seven other cards. */
  private static final List<String> DECK =
      List.of(
          "MegaMinion", "Archer", "Knight", "Giant", "Minions", "Musketeer", "Fireball", "Arrows");

  private static final List<String> OTHER =
      List.of(
          "Knight", "Archer", "Giant", "Minions", "Musketeer", "Fireball", "Arrows", "MegaMinion");

  private static GameTables tables;

  @BeforeAll
  static void read() {
    tables = GameTables.loadConfigured();
  }

  /** A battle whose side 0 holds the Mega Minion in its hero slot and in its first hand. */
  private static Standard1v1Battle heroInHand() {
    for (int word = 0; ; word++) {
      Standard1v1Battle battle = new Standard1v1Battle(tables);
      int[] slots = new int[8];
      slots[0] = MatchSide.HERO_SLOT;
      LadderMatch match = battle.startLadderMatch(DECK, OTHER, word, 0, slots, new int[8]);
      List<MatchCard> deck = match.side(0).deck();
      if (Arrays.stream(match.side(0).getHand().slots())
          .anyMatch(index -> index >= 0 && deck.get(index).name().equals("MegaMinion"))) {
        return battle;
      }
    }
  }

  @Test
  @DisplayName(
      "each frame's hand and next card tell hero exactly when the side's card item for its deck"
          + " index carries the hero field: the hero slot's Mega Minion, through its play and back"
          + " into the hand; no other card, and never with evolved")
  void theHeroSlotsCard() {
    Standard1v1Battle battle = heroInHand();
    BattleSession session = BattleSession.of(battle);
    MatchSide side = battle.getMatch().side(0);
    List<TickFrame> frames = new ArrayList<>();
    List<List<Boolean>> core = new ArrayList<>();
    session.setStepListener(
        () -> {
          frames.add(
              TickFrames.of(
                  BattleAdapter.frame(session), List.of(), List.of(), List.of(), List.of()));
          List<Boolean> heroes = new ArrayList<>();
          for (int index : side.getHand().slots()) {
            heroes.add(index >= 0 && side.item(index).field() == EvolutionItem.HERO);
          }
          int next = side.getHand().queue().get(0);
          heroes.add(side.item(next).field() == EvolutionItem.HERO);
          core.add(heroes);
        });
    // Play the hero in, then cycle the hand until it comes back into it.
    int cost = battle.getWorld().getRecords().matchCard("MegaMinion").cost();
    boolean played = false;
    for (int i = 0; i < 1200 && session.step(); i++) {
      if (!played
          && battle.getBattle().getTick() >= battle.getMatch().getStartCooldownTicks()
          && side.wholeElixir() >= cost) {
        battle.play(
            battle.getBattle().getTick(),
            battle.getWorld().getRecords().card("MegaMinion"),
            LEVEL,
            0,
            3500,
            9000,
            "m");
        played = true;
      } else if (played && side.wholeElixir() >= 9) {
        // Cycle a cheap card that is not the hero.
        for (int slot = 0; slot < 4; slot++) {
          int index = side.getHand().slots()[slot];
          String name = index < 0 ? "" : side.deck().get(index).name();
          if (!name.isEmpty() && !name.equals("MegaMinion")) {
            battle.play(
                battle.getBattle().getTick(),
                battle.getWorld().getRecords().card(name),
                LEVEL,
                0,
                9000,
                6000,
                "c" + i);
            break;
          }
        }
      }
    }
    assertThat(session.getHalted()).isNull();
    assertThat(played).isTrue();

    boolean heroTold = false;
    boolean heroLeftTheHand = false;
    boolean heroBackInHand = false;
    for (int i = 0; i < frames.size(); i++) {
      SideFrame frame = frames.get(i).sides().get(0);
      List<CardFrame> cards = new ArrayList<>(frame.hand());
      cards.add(frame.next());
      List<Boolean> heroes = new ArrayList<>();
      for (CardFrame card : cards) {
        heroes.add(card.hero());
        assertThat(card.hero() && card.evolved()).isFalse();
        if (card.hero()) {
          assertThat(card.name()).isEqualTo("MegaMinion");
        }
      }
      assertThat(heroes).as("tick %s", frames.get(i).tick()).isEqualTo(core.get(i));
      boolean inHand = frame.hand().stream().anyMatch(c -> c.name().equals("MegaMinion"));
      heroTold |= frame.hand().stream().anyMatch(CardFrame::hero);
      heroLeftTheHand |= heroTold && !inHand;
      heroBackInHand |= heroLeftTheHand && inHand;
      if (inHand) {
        assertThat(frame.hand())
            .filteredOn(c -> c.name().equals("MegaMinion"))
            .allMatch(CardFrame::hero);
      }
    }
    assertThat(heroTold).as("the hero slot's card told hero in hand").isTrue();
    assertThat(heroLeftTheHand).as("played out of the hand").isTrue();
    assertThat(heroBackInHand).as("and cycled back into it, still hero").isTrue();
  }

  /** The Knight first, in both an evolution slot and the hero slot, and seven other cards. */
  private static final List<String> KNIGHT_FIRST =
      List.of(
          "Knight", "Archer", "MegaMinion", "Giant", "Minions", "Musketeer", "Fireball", "Arrows");

  @Test
  @DisplayName(
      "a card in both an evolution slot and the hero slot tells its evolved row's need in hand and"
          + " as the next card, beside hero, with the count the king keeps for it")
  void aCardInBothSlotsTellsItsNeed() {
    Standard1v1Battle battle = null;
    for (int word = 0; battle == null; word++) {
      Standard1v1Battle candidate = new Standard1v1Battle(tables);
      int[] slots = new int[8];
      slots[0] = MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT;
      LadderMatch match =
          candidate.startLadderMatch(KNIGHT_FIRST, OTHER, word, 0, slots, new int[8]);
      if (Arrays.stream(match.side(0).getHand().slots()).anyMatch(index -> index == 0)) {
        battle = candidate;
      }
    }
    MatchSide side = battle.getMatch().side(0);
    MatchCard knight = side.deck().get(0);
    int need = knight.formRow(MatchCard.EVO_FORM).darkElixirCost();
    assertThat(need).isPositive();
    BattleSession session = BattleSession.of(battle);
    List<TickFrame> frames = new ArrayList<>();
    List<Integer> counts = new ArrayList<>();
    session.setStepListener(
        () -> {
          frames.add(
              TickFrames.of(
                  BattleAdapter.frame(session), List.of(), List.of(), List.of(), List.of()));
          counts.add(side.evolutionCount(0));
        });
    // Play the Knight, then cycle the other cards until it is the next card and back in hand.
    boolean played = false;
    for (int i = 0; i < 1200 && session.step(); i++) {
      if (battle.getBattle().getTick() < battle.getMatch().getStartCooldownTicks()
          || side.wholeElixir() < 9) {
        continue;
      }
      for (int slot = 0; slot < 4; slot++) {
        int index = side.getHand().slots()[slot];
        if (index < 0 || (index == 0) == played) {
          continue;
        }
        battle.play(
            battle.getBattle().getTick(),
            battle.getWorld().getRecords().card(side.deck().get(index).name()),
            LEVEL,
            0,
            index == 0 ? 3500 : 9000,
            index == 0 ? 9000 : 6000,
            "p" + i);
        played |= index == 0;
        break;
      }
    }
    assertThat(session.getHalted()).isNull();
    assertThat(played).isTrue();

    boolean inHand = false;
    boolean next = false;
    for (int i = 0; i < frames.size(); i++) {
      SideFrame frame = frames.get(i).sides().get(0);
      List<CardFrame> cards = new ArrayList<>(frame.hand());
      cards.add(frame.next());
      for (CardFrame card : cards) {
        if (card.name().equals("Knight")) {
          assertThat(card.evolutionNeed()).as("tick %s", frames.get(i).tick()).isEqualTo(need);
          assertThat(card.evolutionCount()).isEqualTo(counts.get(i));
          assertThat(card.hero()).isNotEqualTo(card.evolved());
        } else {
          assertThat(card.evolutionNeed()).isZero();
        }
      }
      inHand |= frame.hand().stream().anyMatch(c -> c.name().equals("Knight"));
      next |= frame.next().name().equals("Knight");
    }
    assertThat(inHand).as("told in hand").isTrue();
    assertThat(next).as("told as the next card").isTrue();
  }

  /** Through the real host, as a plugin jar is found: the hero form reaches a plugin's frames. */
  @Test
  @DisplayName("the host tells a plugin the hero slot's card's hero form")
  void throughTheHost(@TempDir Path services) throws IOException {
    BattleSession session = BattleSession.of(heroInHand());
    Path service = services.resolve("META-INF/services/" + PresentationPlugin.class.getName());
    Files.createDirectories(service.getParent());
    Files.writeString(service, TickPlaysTest.Recording.class.getName() + "\n");
    try (URLClassLoader loader =
        new URLClassLoader(
            new URL[] {services.toUri().toURL()}, TickHeroCardTest.class.getClassLoader())) {
      PresentationHost host = PresentationHost.discover(null, loader);
      host.follow(session);
      for (int i = 0; i < 20; i++) {
        assertThat(session.step()).isTrue();
      }
      host.close();
    }
    List<CardFrame> hand = TickPlaysTest.Recording.last.frames.get(0).sides().get(0).hand();
    assertThat(hand).anyMatch(c -> c.name().equals("MegaMinion") && c.hero());
    assertThat(hand).filteredOn(c -> !c.name().equals("MegaMinion")).noneMatch(CardFrame::hero);
  }
}
