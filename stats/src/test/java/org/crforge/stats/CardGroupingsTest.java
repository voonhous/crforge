/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.Standard1v1Battle.Play;
import org.crforge.core.battle.unit.TowerEntity;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.DeckCard;
import org.crforge.stats.Groupings.Origin;
import org.crforge.stats.Groupings.SideAndName;
import org.crforge.stats.Tally.Totals;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * What the credits of a Ladder match sum to per card play and per card: two plays of one deck card,
 * a spell whose projectile's dealer is the king tower, a building's spawns, a tower's own shots,
 * and the totals of both groupings beside those per object.
 */
class CardGroupingsTest {

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** Side 1's deck, which never plays. */
  private static final List<String> KNIGHTS = Collections.nCopies(8, "Knight");

  /** A Ladder match of side 0's deck against Knights, its stats attached. */
  private static final class Scene {
    final Standard1v1Battle battle;
    final CombatStats stats;
    int plays;

    Scene(List<String> deck, boolean towersAttack) {
      battle = new Standard1v1Battle(GameData.tables(), LEVEL, towersAttack);
      battle.startLadderMatch(deck, KNIGHTS, 0, 0);
      stats = CombatStats.attach(battle.getWorld());
    }

    LadderMatch match() {
      return battle.getMatch();
    }

    void step(int ticks) {
      for (int i = 0; i < ticks; i++) {
        battle.getBattle().step();
      }
    }

    /** Whether side 0 holds the card in its hand. */
    boolean inHand(String card) {
      MatchSide side = match().side(0);
      for (int index : side.getHand().slots()) {
        if (index >= 0 && side.deck().get(index).name().equals(card)) {
          return true;
        }
      }
      return false;
    }

    /**
     * Plays side 0's card at a point once the start cooldown is over and its elixir is there, and
     * steps until the play has run.
     *
     * @return the play
     */
    Play play(String card, int x, int y) {
      MatchSide side = match().side(0);
      int cost = side.deck().get(match().deckIndex(0, card)).cost();
      for (int i = 0; i < 2000 && side.wholeElixir() < cost; i++) {
        step(1);
      }
      assertThat(inHand(card)).as("%s in the hand", card).isTrue();
      int before = battle.getPlays().size();
      int tick = Math.max(battle.getBattle().getTick() + 1, match().getStartCooldownTicks());
      battle.play(tick, GameData.card(card), LEVEL, 0, x, y, card + "_" + plays++);
      for (int i = 0; i < 200 && battle.getPlays().size() == before; i++) {
        step(1);
      }
      Play play = battle.getPlays().get(battle.getPlays().size() - 1);
      assertThat(play.matchCode()).as("the play of %s passed the gates", card).isZero();
      assertThat(play.result().placed()).isTrue();
      return play;
    }

    /** A unit placed without a play, which does not move. */
    CharacterEntity still(int side, String row, int x, int y, String name) {
      CharacterEntity unit =
          battle.deploy(battle.getBattle().getTick(), GameData.unit(row), LEVEL, side, x, y, name);
      unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      return unit;
    }

    Tally<CardPlay> perCardPlay() {
      return stats.by(Groupings.perCardPlay());
    }

    Tally<DeckCard> perCard() {
      return stats.by(Groupings.perCard());
    }
  }

  private static int hitPoints(WorldEntity entity) {
    return entity.getHitPoints().getHitPoints();
  }

  /** The key of a side's play: its cast id and the deck slot it was made from. */
  private static CardPlay played(int side, Play play, int castId) {
    return new CardPlay(side, Origin.PLAY, castId, play.evolution().index());
  }

  @Test
  @DisplayName(
      "two plays of one deck card are two card plays and one card, the card's totals their sum")
  void twoPlaysOfOneCard() {
    Scene scene =
        new Scene(
            List.of(
                "Zap",
                "Skeletons",
                "Skeletons",
                "Skeletons",
                "Skeletons",
                "Skeletons",
                "Skeletons",
                "Skeletons"),
            false);
    CharacterEntity red = scene.still(1, "Knight", 14500, 20000, "red");
    scene.step(scene.match().getStartCooldownTicks());
    int zapSlot = scene.match().deckIndex(0, "Zap");

    // Zap is played, the Skeletons cycle it back to the hand, and it is played again.
    List<Play> zaps = new ArrayList<>();
    List<Integer> lost = new ArrayList<>();
    for (int i = 0; i < 4000 && zaps.size() < 2; i++) {
      if (scene.inHand("Zap")) {
        int before = hitPoints(red);
        zaps.add(scene.play("Zap", 14500, 20000));
        scene.step(30);
        lost.add(before - hitPoints(red));
      } else if (scene.inHand("Skeletons")) {
        scene.play("Skeletons", 3500, 3000);
      } else {
        // The hand refills an emptied slot after a cooldown.
        scene.step(1);
      }
    }
    assertThat(zaps).hasSize(2);

    assertThat(lost).allSatisfy(damage -> assertThat(damage).isPositive());
    // Each Zap's cast id is its side's count of plays before it.
    int first = scene.battle.getPlays().indexOf(zaps.get(0));
    int second = scene.battle.getPlays().indexOf(zaps.get(1));
    assertThat(second).isGreaterThan(first + 1);
    CardPlay firstZap = played(0, zaps.get(0), first);
    CardPlay secondZap = played(0, zaps.get(1), second);
    assertThat(firstZap.deckSlot()).isEqualTo(zapSlot);
    assertThat(secondZap.deckSlot()).isEqualTo(zapSlot);

    Tally<CardPlay> perCardPlay = scene.perCardPlay();
    assertThat(perCardPlay.of(firstZap)).isEqualTo(new Totals(lost.get(0), 0, 0, 0));
    assertThat(perCardPlay.of(secondZap)).isEqualTo(new Totals(lost.get(1), 0, 0, 0));
    DeckCard zap = new DeckCard(0, Origin.PLAY, zapSlot);
    assertThat(firstZap.card()).isEqualTo(zap);
    assertThat(secondZap.card()).isEqualTo(zap);
    assertThat(scene.perCard().of(zap)).isEqualTo(new Totals(lost.get(0) + lost.get(1), 0, 0, 0));
    assertThat(zap.name(scene.battle)).contains("Zap");
  }

  @Test
  @DisplayName("a spell's damage counts for the spell's play, not for the king tower that deals it")
  void aSpellCountsForItsPlay() {
    Scene scene = new Scene(Collections.nCopies(8, "Fireball"), false);
    CharacterEntity red = scene.still(1, "Knight", 14500, 18000, "red");
    scene.step(40);
    int before = hitPoints(red);

    Play fireball = scene.play("Fireball", 14500, 18000);
    scene.step(80);

    int lost = before - hitPoints(red);
    assertThat(lost).isPositive();
    // Per object the hit counts for its dealer, side 0's king tower.
    Tally<SpawnHost> perObject = scene.stats.by(Groupings.perObject());
    assertThat(perObject.byKey()).hasSize(1);
    SpawnHost dealer = perObject.byKey().keySet().iterator().next();
    assertThat(dealer).isInstanceOf(TowerEntity.class);
    assertThat(dealer.identity().castId()).isEqualTo(PlayIdentity.NO_PLAY.castId());

    // Per card play and per card it counts for the Fireball's play, and nothing for no play.
    CardPlay play = played(0, fireball, 0);
    assertThat(scene.perCardPlay().byKey()).isEqualTo(Map.of(play, new Totals(lost, 0, 0, 0)));
    assertThat(scene.perCard().byKey()).isEqualTo(Map.of(play.card(), new Totals(lost, 0, 0, 0)));
    assertThat(scene.perCard().of(DeckCard.of(dealer))).isEqualTo(Totals.NONE);
    assertThat(play.card().name(scene.battle)).contains("Fireball");
  }

  @Test
  @DisplayName("what a building's spawns do counts for the play of the building that made them")
  void spawnsCountForTheirMakersPlay() {
    Scene scene = new Scene(Collections.nCopies(8, "Tombstone"), false);
    scene.still(1, "Knight", 9000, 11500, "red");
    scene.step(40);

    Play tombstone = scene.play("Tombstone", 9000, 10000);
    scene.step(400);

    CharacterEntity building = tombstone.units().get(0);
    // Every hit and kill of side 0 counts for a unit the building made, never for the building.
    List<Credit> blue =
        scene.stats.credits().stream().filter(c -> c.by() != null && c.by().side() == 0).toList();
    assertThat(blue).isNotEmpty();
    assertThat(blue)
        .allSatisfy(
            credit -> {
              assertThat(credit.by()).isNotSameAs(building).isInstanceOf(CharacterEntity.class);
              assertThat(SideAndName.of(credit.by())).isNotEqualTo(SideAndName.of(building));
            });
    CardPlay play = played(0, tombstone, 0);
    assertThat(play).isEqualTo(CardPlay.of(building));
    Totals spawns = Tally.of(blue, Groupings.perObject()).credited();
    Tally<CardPlay> perCardPlay = scene.perCardPlay();
    assertThat(perCardPlay.byKey().keySet())
        .filteredOn(key -> key.side() == 0)
        .containsExactly(play);
    assertThat(perCardPlay.of(play)).isEqualTo(spawns);
    assertThat(scene.perCard().of(play.card())).isEqualTo(spawns);
    // What the Knight placed without a play does in return counts for a play with no deck slot.
    assertThat(perCardPlay.byKey().keySet())
        .filteredOn(key -> key.side() == 1)
        .allSatisfy(
            key -> {
              assertThat(key.origin()).isEqualTo(Origin.PLAY);
              assertThat(key.deckSlot()).isEqualTo(-1);
              assertThat(key.card().name(scene.battle)).isEmpty();
            });
  }

  @Test
  @DisplayName("a tower's own damage sums under its side's no-play key, which names no card")
  void aTowersDamageIsNoPlay() {
    Scene scene = new Scene(KNIGHTS, true);
    CharacterEntity red = scene.still(1, "Knight", 3500, 10500, "red");
    scene.step(1);
    int before = hitPoints(red);
    scene.step(140);

    int lost = before - hitPoints(red);
    assertThat(lost).isPositive();
    CardPlay noPlay = new CardPlay(0, Origin.NO_PLAY, -1, -1);
    DeckCard noCard = new DeckCard(0, Origin.NO_PLAY, -1);
    assertThat(noPlay.card()).isEqualTo(noCard);
    assertThat(scene.perCardPlay().byKey()).isEqualTo(Map.of(noPlay, new Totals(lost, 0, 0, 0)));
    assertThat(scene.perCard().byKey()).isEqualTo(Map.of(noCard, new Totals(lost, 0, 0, 0)));
    assertThat(noCard.name(scene.battle)).isEmpty();
  }

  @Test
  @DisplayName(
      "per card play and per card add up to the totals per object, with the same no-source and"
          + " to-itself buckets")
  void bothAddUpToPerObject() {
    Scene scene = new Scene(KNIGHTS, true);
    scene.still(1, "Knight", 3500, 14000, "red");
    CharacterEntity doomed = scene.still(1, "Knight", 14500, 22000, "doomed");
    CharacterEntity self = scene.still(1, "Knight", 9000, 22000, "self");
    scene.step(40);
    Play knight = scene.play("Knight", 3500, 12000);
    scene.step(200);
    int doomedHitPoints = hitPoints(doomed);
    int selfHitPoints = hitPoints(self);
    scene.battle.getWorld().getHits().kill(doomed, null);
    scene.battle.getWorld().getHits().kill(self, self);
    scene.step(201);

    Tally<SpawnHost> perObject = scene.stats.by(Groupings.perObject());
    Tally<CardPlay> perCardPlay = scene.perCardPlay();
    Tally<DeckCard> perCard = scene.perCard();
    assertThat(perObject.noSource()).isEqualTo(new Totals(doomedHitPoints, 0, 0, 1));
    assertThat(perObject.toItself()).isEqualTo(new Totals(selfHitPoints, 0, 0, 1));
    for (Tally<?> tally : List.of(perCardPlay, perCard)) {
      assertThat(tally.credited()).isEqualTo(perObject.credited());
      assertThat(tally.noSource()).isEqualTo(perObject.noSource());
      assertThat(tally.toItself()).isEqualTo(perObject.toItself());
      assertThat(tally.total()).isEqualTo(perObject.total());
    }
    // The Knight's play and the towers' no play.
    assertThat(perCardPlay.of(played(0, knight, 0)).damage()).isPositive();
    assertThat(perCardPlay.of(new CardPlay(0, Origin.NO_PLAY, -1, -1)).damage()).isPositive();
    // Every card play's totals summed by its card are the totals per card.
    Map<DeckCard, Totals> rolledUp = new LinkedHashMap<>();
    perCardPlay
        .byKey()
        .forEach((play, totals) -> rolledUp.merge(play.card(), totals, Totals::plus));
    assertThat(rolledUp).isEqualTo(perCard.byKey());
  }

  @Test
  @DisplayName(
      "a hit of an object whose card play identity is not modelled is refused, never summed under"
          + " a key of its own")
  void aHitOfAnObjectWhoseIdentityIsNotModelledIsRefused() {
    Scene scene = new Scene(KNIGHTS, true);
    CharacterEntity unknown = scene.still(1, "Knight", 9000, 24000, "unknown");
    CharacterEntity victim = scene.still(0, "Knight", 14500, 3000, "victim");
    scene.step(40);
    // The identity of what made this unit is not modelled: no path of a battle makes one.
    unknown.setIdentity(PlayIdentity.NOT_MODELLED);

    assertThatThrownBy(() -> CardPlay.of(unknown))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("not modelled");
    assertThatThrownBy(() -> DeckCard.of(unknown))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("not modelled");
    // Its hit refuses the battle's step, as the stats read the card play at the hit.
    scene.battle.getWorld().getHits().dealDirectHit(unknown, victim.getTargetView(), 100, 0, 1000);
    assertThatThrownBy(() -> scene.step(1))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("not modelled");
  }

  @Test
  @DisplayName(
      "a hit keeps the side, the name and the card play of the time it landed, whatever becomes"
          + " of the object it counts for")
  void aHitKeepsTheKeysOfTheTimeItLanded() {
    Scene scene = new Scene(Collections.nCopies(8, "Knight"), false);
    CharacterEntity red = scene.still(1, "Knight", 3500, 14000, "red");
    scene.step(scene.match().getStartCooldownTicks());
    int before = hitPoints(red);

    Play play = scene.play("Knight", 3500, 12000);
    CharacterEntity knight = play.units().get(0);
    for (int i = 0; i < 400 && hitPoints(red) == before; i++) {
      scene.step(1);
    }
    int lost = before - hitPoints(red);
    assertThat(lost).isPositive();
    Totals hit = new Totals(lost, 0, 0, 0);
    CardPlay knightPlay = played(0, play, 0);
    SideAndName blueKnight = new SideAndName(0, "Knight");
    assertThat(scene.perCardPlay().of(knightPlay)).isEqualTo(hit);
    assertThat(scene.stats.by(Groupings.perSideAndName()).of(blueKnight)).isEqualTo(hit);

    // The Knight goes over to side 1 and carries no play from then on, as a hero Barbarian turned
    // over does.
    knight.getView().setSide(1);
    knight.setIdentity(PlayIdentity.NO_PLAY);

    // Its hit still counts for side 0's Knights, for the play that made it and for its card.
    assertThat(scene.stats.by(Groupings.perSideAndName()).of(blueKnight)).isEqualTo(hit);
    assertThat(scene.perCardPlay().of(knightPlay)).isEqualTo(hit);
    assertThat(scene.perCard().of(knightPlay.card())).isEqualTo(hit);
    assertThat(scene.perCardPlay().of(new CardPlay(1, Origin.NO_PLAY, -1, -1)))
        .isEqualTo(Totals.NONE);
    // Read from the object now, the keys are those of where it stands.
    assertThat(SideAndName.of(knight)).isEqualTo(new SideAndName(1, "Knight"));
    assertThat(CardPlay.of(knight)).isEqualTo(new CardPlay(1, Origin.NO_PLAY, -1, -1));
  }
}
