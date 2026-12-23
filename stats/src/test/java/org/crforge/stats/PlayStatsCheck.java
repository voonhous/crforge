/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import org.crforge.core.battle.unit.BattleWorld;
import org.crforge.core.battle.unit.CombatObserver;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.stats.Groupings.CardPlay;
import org.crforge.stats.Groupings.Origin;

/**
 * Holds crforge's stats of a battle to the game's own per-play statistics ({@link GameCardStats}):
 * per card play, the damage dealt, the kills and the crown tower damage, every play present on
 * either side compared, a play absent from one side counting 0 there.
 *
 * <p>crforge's numbers of a play are summed over the credits whose card play ({@link
 * Credit#cardPlay()}, read at the hit or the kill) has that side and cast id and a deck slot of 0
 * or more. An object with no deck card (a tower, its shots, a play with no deck slot) credits
 * nobody in the game; crforge sums it under a key of its own. Those credits are left out here, and
 * the comparison in both directions shows that the game has no play for them either.
 *
 * <p>Damage dealt is the hit points and the shield hit points the hits took, the overkill left out:
 * the game counts a hit on a shield as damage dealt. Crown tower damage is the hit points the crown
 * towers lost to the play's hits, the King tower's and the princess towers' together.
 *
 * <p>crforge's stats count the hit points a hit actually took. The game's statistics differ from
 * that in four ways, each a rule of this check, applied in this order to the credits of a play:
 *
 * <ol>
 *   <li>an instant self-destruct: damage a play's own object deals to itself and its death by its
 *       own hand are kept apart in crforge ({@link Tally#toItself()}); the game counts a Kamikaze
 *       unit's instant self-destruct for the play as damage dealt and a kill. They are added to the
 *       play here;
 *   <li>{@link #timedSelfDestruct}: a Kamikaze unit with a Kamikaze time drains its own hit points
 *       over that time, and the game counts none of the drain, its hits and the death they cause
 *       alike. Those to-itself credits are left out;
 *   <li>{@link #heldAtOneHitPoint}: a hit on a unit that cannot be killed takes it to 1 hit point
 *       at least; the game counts the amount as if the hit had taken it to 0, so 1 more point of
 *       damage dealt;
 *   <li>{@link #alreadyAtZero}: a hit on a target already at 0 hit points (killed earlier in the
 *       same step) takes nothing in crforge; the game counts the hit's amount as damage dealt, and
 *       as crown tower damage on a crown tower: the amount as it reached the target's hit points
 *       ({@link CombatObserver.Hit#reached()}), after the target's damage reduction, its source's
 *       damage percent and, on a crown tower, its source's crown tower percent lowered it, not the
 *       amount the hit asked for.
 * </ol>
 */
final class PlayStatsCheck {

  private PlayStatsCheck() {}

  /**
   * One card play of a battle: a side and its cast id, the side's count of card plays before it.
   *
   * @param side the side, 0 or 1
   * @param castId the play's cast id, from 0
   */
  record Play(int side, int castId) implements Comparable<Play> {

    @Override
    public int compareTo(Play other) {
      return side != other.side
          ? Integer.compare(side, other.side)
          : Integer.compare(castId, other.castId);
    }
  }

  /**
   * The numbers held of one play.
   *
   * @param damageDealt the hit points and shield hit points its hits took
   * @param kills the units and buildings its hits killed
   * @param crownTowerDamage the hit points the crown towers lost to its hits
   */
  record Numbers(long damageDealt, long kills, long crownTowerDamage) {

    /** No hit and no kill. */
    static final Numbers NONE = new Numbers(0, 0, 0);
  }

  /**
   * One number that differs.
   *
   * @param play the card play
   * @param statistic the number's name
   * @param game the game's number
   * @param crforge crforge's number
   */
  record Difference(Play play, String statistic, long game, long crforge) {

    @Override
    public String toString() {
      return "side "
          + play.side()
          + " cast id "
          + play.castId()
          + " "
          + statistic
          + ": game "
          + game
          + ", crforge "
          + crforge;
    }
  }

  /**
   * What a credit's rules read beyond the credit: the hit as it was told, or the death. Recorded by
   * {@link HitLog} beside {@link CombatStats}, one per credit, in the credits' order.
   *
   * @param target the entity hit or killed, the credit's target
   * @param kill whether it is a death, not a hit
   * @param asked a hit's amount before the target's own reduction and its shield; 0 for a death
   * @param reached a hit's amount as it reached the target's shield and hit points, after the
   *     target's damage reduction, its source's percents and the target's own runs changed it; 0
   *     for a death
   * @param hitPointsAfter the target's hit points after the hit; 0 for a death
   * @param unkillable whether the target could not be killed at the hit
   * @param kamikazeTimeMs the target row's Kamikaze time: above 0 for a unit that drains itself
   */
  record HitFacts(
      WorldEntity target,
      boolean kill,
      int asked,
      int reached,
      int hitPointsAfter,
      boolean unkillable,
      int kamikazeTimeMs) {}

  /**
   * Records the {@link HitFacts} of every hit and kill a world tells, in the order told. Attached
   * after {@link CombatStats}, it sees what the stats see, one entry per credit.
   */
  static final class HitLog implements CombatObserver {

    private final List<HitFacts> facts = new ArrayList<>();

    private HitLog() {}

    /** A hit log attached to a world, after the world's {@link CombatStats}. */
    static HitLog attach(BattleWorld world) {
      HitLog hitLog = new HitLog();
      world.addCombatObserver(hitLog);
      return hitLog;
    }

    /** The facts so far, one per credit. */
    List<HitFacts> facts() {
      return facts;
    }

    @Override
    public void hit(Hit hit) {
      WorldEntity target = hit.target();
      facts.add(
          new HitFacts(
              target,
              false,
              hit.asked(),
              hit.reached(),
              target.actionHitPoints().getHitPoints(),
              target.unkillable(),
              target.getData().kamikazeTimeMs()));
    }

    @Override
    public void died(Death death) {
      WorldEntity dying = death.dying();
      facts.add(new HitFacts(dying, true, 0, 0, 0, false, dying.getData().kamikazeTimeMs()));
    }
  }

  /**
   * Rule 2 (rule 1 is the default: every other to-itself credit counts): a to-itself credit of a
   * unit with a Kamikaze time, a hit of its drain or the death it causes, counts nothing in the
   * game.
   */
  static boolean timedSelfDestruct(Credit credit, HitFacts facts) {
    return credit.toItself() && facts.kamikazeTimeMs() > 0;
  }

  /**
   * Rule 3: a hit on a target that could not be killed, left at 1 hit point with more asked than
   * taken and no shield lost, counts 1 more point of damage dealt in the game.
   */
  static boolean heldAtOneHitPoint(Credit credit, HitFacts facts) {
    return !credit.kill()
        && facts.unkillable()
        && facts.hitPointsAfter() == 1
        && credit.shieldDamage() == 0
        && facts.asked() > credit.damage();
  }

  /**
   * Rule 4: a hit that took no hit points and no shield from a target at 0 hit points or below
   * after it counts, in the game, its amount as it reached the target ({@link HitFacts#reached()}).
   */
  static boolean alreadyAtZero(Credit credit, HitFacts facts) {
    return !credit.kill()
        && credit.damage() == 0
        && credit.shieldDamage() == 0
        && facts.hitPointsAfter() <= 0;
  }

  /**
   * crforge's numbers per card play, with the game's rules of the class comment.
   *
   * @param credits the battle's credits, as {@link CombatStats#credits()} gives them
   * @param facts the {@link HitLog}'s facts of the same battle, one per credit in the same order
   * @return the numbers of each play some credit counts for
   * @throws IllegalArgumentException when the facts do not pair with the credits
   */
  static Map<Play, Numbers> crforge(List<Credit> credits, List<HitFacts> facts) {
    if (credits.size() != facts.size()) {
      throw new IllegalArgumentException(
          credits.size() + " credits but " + facts.size() + " hits and kills recorded");
    }
    Map<Play, Numbers> plays = new TreeMap<>();
    for (int i = 0; i < credits.size(); i++) {
      Credit credit = credits.get(i);
      HitFacts fact = facts.get(i);
      if (fact.target() != credit.target() || fact.kill() != credit.kill()) {
        throw new IllegalArgumentException("credit " + i + " is not the hit or kill recorded");
      }
      CardPlay cardPlay = credit.cardPlay();
      // No source, no play, or a play with no deck card: the game credits nobody.
      if (cardPlay == null || cardPlay.origin() != Origin.PLAY || cardPlay.deckSlot() < 0) {
        continue;
      }
      // Every to-itself credit counts for the play (rule 1) but a timed self-destruct's (rule 2).
      if (timedSelfDestruct(credit, fact)) {
        continue;
      }
      long dealt = credit.damage() + credit.shieldDamage();
      long towerDamage = credit.onCrownTower() && !credit.toItself() ? credit.damage() : 0;
      if (heldAtOneHitPoint(credit, fact)) {
        dealt += 1;
      }
      if (alreadyAtZero(credit, fact)) {
        dealt += fact.reached();
        if (credit.onCrownTower() && !credit.toItself()) {
          towerDamage += fact.reached();
        }
      }
      Numbers one = new Numbers(dealt, credit.kill() ? 1 : 0, towerDamage);
      plays.merge(
          new Play(cardPlay.side(), cardPlay.castId()),
          one,
          (a, b) ->
              new Numbers(
                  a.damageDealt() + b.damageDealt(),
                  a.kills() + b.kills(),
                  a.crownTowerDamage() + b.crownTowerDamage()));
    }
    return plays;
  }

  /**
   * Every number that differs, over every play of either side, in play order.
   *
   * @param game the game's numbers per play
   * @param crforge crforge's numbers per play
   * @return the differences, none when every number is equal
   */
  static List<Difference> compare(Map<Play, Numbers> game, Map<Play, Numbers> crforge) {
    TreeSet<Play> plays = new TreeSet<>(game.keySet());
    plays.addAll(crforge.keySet());
    List<Difference> differences = new ArrayList<>();
    for (Play play : plays) {
      Numbers g = game.getOrDefault(play, Numbers.NONE);
      Numbers c = crforge.getOrDefault(play, Numbers.NONE);
      add(differences, play, "damage dealt", g.damageDealt(), c.damageDealt());
      add(differences, play, "kills", g.kills(), c.kills());
      add(differences, play, "crown tower damage", g.crownTowerDamage(), c.crownTowerDamage());
    }
    return differences;
  }

  /** The plays compared: every play present on either side. */
  static int plays(Map<Play, Numbers> game, Map<Play, Numbers> crforge) {
    TreeSet<Play> plays = new TreeSet<>(game.keySet());
    plays.addAll(crforge.keySet());
    return plays.size();
  }

  private static void add(
      List<Difference> differences, Play play, String statistic, long game, long crforge) {
    if (game != crforge) {
      differences.add(new Difference(play, statistic, game, crforge));
    }
  }
}
