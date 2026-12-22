/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * The credits of a battle summed by a key: one line of totals per key, and two lines apart that no
 * key gets, so that the three add up to every credit.
 *
 * <p>The key is any function of a credit, usually of the object it counts for; {@link Groupings}
 * has two. Another grouping is another such function, and the sum stays as it is.
 *
 * @param byKey the totals of each key, in the order the keys were first credited
 * @param noSource the totals of the hits and kills with no source
 * @param toItself the totals of the hits and kills that count for their own target: damage an
 *     entity dealt to itself, and its death by its own hand, which count for no key
 * @param <K> the key
 */
public record Tally<K>(Map<K, Totals> byKey, Totals noSource, Totals toItself) {

  /**
   * The totals of one key, or of one bucket.
   *
   * @param damage the hit points the hits took
   * @param shieldDamage the shield hit points the hits took
   * @param towerDamage the part of {@code damage} whose target is a crown tower
   * @param kills the kills
   */
  public record Totals(long damage, long shieldDamage, long towerDamage, int kills) {

    /** No hit and no kill. */
    public static final Totals NONE = new Totals(0, 0, 0, 0);

    /** These totals and the other's. */
    public Totals plus(Totals other) {
      return new Totals(
          damage + other.damage,
          shieldDamage + other.shieldDamage,
          towerDamage + other.towerDamage,
          kills + other.kills);
    }

    /** These totals and one credit. */
    Totals plus(Credit credit) {
      return new Totals(
          damage + credit.damage(),
          shieldDamage + credit.shieldDamage(),
          towerDamage + (credit.onCrownTower() ? credit.damage() : 0),
          kills + (credit.kill() ? 1 : 0));
    }
  }

  /**
   * Sums credits by a key. A credit with no source, or one that counts for its own target, goes to
   * its own bucket and is never handed to the key.
   *
   * @param credits the credits, as {@link CombatStats#credits()} gives them
   * @param key the key of a credit
   * @return the totals by key, and the two buckets
   */
  public static <K> Tally<K> of(
      Collection<Credit> credits, Function<? super Credit, ? extends K> key) {
    Map<K, Totals> byKey = new LinkedHashMap<>();
    Totals noSource = Totals.NONE;
    Totals toItself = Totals.NONE;
    for (Credit credit : credits) {
      if (credit.noSource()) {
        noSource = noSource.plus(credit);
      } else if (credit.toItself()) {
        toItself = toItself.plus(credit);
      } else {
        byKey.merge(key.apply(credit), Totals.NONE.plus(credit), Totals::plus);
      }
    }
    return new Tally<>(Collections.unmodifiableMap(byKey), noSource, toItself);
  }

  /** The totals of a key, none for a key never credited. */
  public Totals of(K key) {
    return byKey.getOrDefault(key, Totals.NONE);
  }

  /** The totals of every key together, without the two buckets. */
  public Totals credited() {
    return byKey.values().stream().reduce(Totals.NONE, Totals::plus);
  }

  /** Everything: every key, the hits and kills with no source and those that count for itself. */
  public Totals total() {
    return credited().plus(noSource).plus(toItself);
  }
}
