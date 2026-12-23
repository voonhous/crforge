/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import java.util.Optional;
import java.util.function.Function;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.WorldEntity;

/**
 * The keys {@link Tally} sums credits by: per object and per side and name, of the object a credit
 * counts for ({@link CombatStats} gives the rule); per card play and per card, of the card play the
 * credit traces back to.
 *
 * <pre>{@code
 * Tally<DeckCard> perCard = stats.by(Groupings.perCard());
 * for (Map.Entry<DeckCard, Totals> entry : perCard.byKey().entrySet()) {
 *   String card = entry.getKey().name(battle).orElse("no card");
 *   long towerDamage = entry.getValue().towerDamage();
 * }
 * }</pre>
 *
 * <p>The card play is read from the identity every object carries ({@link PlayIdentity}), of the
 * object {@link #identifiedBy} names: what the hit came from, the credit's cause, when it has one
 * (for a kill, its killer), else the object it counts for. So a spell's projectile, whose dealer is
 * its side's king tower, counts for the spell's play, and what a death spawn or a periodic spawn
 * does counts for the play of the unit that made it. The identity is the game's own, read as the
 * hit lands or the kill is made: what a clone does counts for the Clone's play, what a deflected
 * projectile does from its deflection on for the deflector's play.
 *
 * <p>The game keeps the side on the object, not in the identity: a key's side is the side of the
 * object its identity is read from, at the hit or the kill as the identity is. That is the side of
 * the play: a deflected projectile and a hero Barbarian turned over take their new side's identity
 * with the side, a buff's death spawn made for the enemy side carries no play, and the Clone copies
 * units of its own side. The one exception is an object a buff that switches teams has moved: it
 * keeps its cast id and loses its deck slot for good, so what it does while moved counts for the
 * side it stands on, under the cast id of the other side's play and with deck slot -1.
 *
 * <p>An object no card play made (a tower, its shots, what a tower makes) sums under a key of its
 * own per side ({@link Origin}), never under a card, so that the keys still add up to every credit.
 * The no-source and to-itself buckets of {@link Tally} stay as they are.
 *
 * <p>An object whose card play identity the battle core does not model ({@link
 * PlayIdentity#NOT_MODELLED}) has no key: reading its card play is refused, and so is its hit as
 * the stats record it. No path of a battle makes such an object.
 */
public final class Groupings {

  private Groupings() {}

  /**
   * A side and the name of the game's row of an object: all of a side's Skeletons, say.
   *
   * @param side the side, 0 or 1
   * @param name the row's name: the unit's, the area effect's or the projectile's
   */
  public record SideAndName(int side, String name) {

    /** The side and row name of an object, as it stands now. */
    public static SideAndName of(SpawnHost object) {
      return new SideAndName(object.side(), rowName(object));
    }
  }

  /** Per object: one Knight, one Zap. */
  public static Function<Credit, SpawnHost> perObject() {
    return Credit::by;
  }

  /**
   * Per side and row name: every Knight of side 0 together. The side and the name are those of the
   * object a credit counts for at the hit or the kill.
   */
  public static Function<Credit, SideAndName> perSideAndName() {
    return Credit::sideAndName;
  }

  /**
   * What a key of the per-card groupings stands for: a card play, or an object no card play made.
   */
  public enum Origin {
    /** A card play: the object traces back to one play of a deck card. */
    PLAY,
    /**
     * No card play: a tower, a tower's shot, what a tower makes, a buff's death spawn made for the
     * enemy side.
     */
    NO_PLAY;

    /**
     * The origin of an identity.
     *
     * @throws UnsupportedOperationException for an identity the battle core does not model
     */
    static Origin of(PlayIdentity identity) {
      if (!identity.modelled()) {
        throw new UnsupportedOperationException(
            "the card play of an object made by a path that carries none is not modelled");
      }
      // No play is the one identity with no cast id: a play's cast id is its side's count of plays
      // before it, from 0, and one outside a match or a placement's is below -1.
      return identity.castId() == PlayIdentity.NO_PLAY.castId() ? NO_PLAY : PLAY;
    }
  }

  /**
   * One play of a card by a side: the third card side 0 played, say. The key of an object no play
   * made is its origin and side alone, with a cast id and a deck slot of -1: one such key per side.
   *
   * <p>The card id an object carries is not part of the key: within one play the characters and
   * area effects carry the row the play is placed as and the cast's projectiles the deck card, so
   * it would split the play. The deck slot names the card ({@link DeckCard#name}).
   *
   * @param side the side that made the play: the side of the object its identity is read from (for
   *     an object a buff that switches teams holds on the other side, the side it stands on)
   * @param origin a play or no play
   * @param castId the play's cast id, the side's count of card plays before it; -1 for no play
   * @param deckSlot the deck slot of the card the play was made from (a Mirror's play the Mirror's
   *     own); -1 for a play with none and for no play
   */
  public record CardPlay(int side, Origin origin, int castId, int deckSlot) {

    /**
     * The card play an object traces back to, from its identity and its side as they stand now.
     *
     * @throws UnsupportedOperationException for an object whose card play identity the battle core
     *     does not model
     */
    public static CardPlay of(SpawnHost object) {
      PlayIdentity identity = object.identity();
      Origin origin = Origin.of(identity);
      return origin == Origin.PLAY
          ? new CardPlay(object.side(), origin, identity.castId(), identity.deckSlot())
          : new CardPlay(object.side(), origin, -1, -1);
    }

    /** The deck card the play was made from, the key of all its plays. */
    public DeckCard card() {
      return new DeckCard(side, origin, deckSlot);
    }
  }

  /**
   * A deck card of a side, every play of it together: side 0's Golem, however often it was played.
   * The key of an object no play made is its origin and side alone, with a deck slot of -1. A play
   * outside a match and a unit placed without a play have no deck slot either, nor has an object a
   * buff that switches teams has moved, from its move on: they sum together under deck slot -1 of
   * their side, which names no card.
   *
   * @param side the side that made the plays: the side of the object its identity is read from
   * @param origin a play or no play
   * @param deckSlot the card's index in its side's deck; -1 for a play with none and for no play
   */
  public record DeckCard(int side, Origin origin, int deckSlot) {

    /**
     * The deck card an object traces back to, from its identity and its side as they stand now.
     *
     * @throws UnsupportedOperationException for an object whose card play identity the battle core
     *     does not model
     */
    public static DeckCard of(SpawnHost object) {
      return CardPlay.of(object).card();
    }

    /**
     * The name of the card, as the deck of the battle's match holds it: the card row's name.
     *
     * @param battle the battle the credits were recorded in
     * @return the name, or none for a key that is not a play, a play with no deck slot, or a battle
     *     with no match
     */
    public Optional<String> name(Standard1v1Battle battle) {
      LadderMatch match = battle.getMatch();
      if (origin != Origin.PLAY || deckSlot < 0 || match == null) {
        return Optional.empty();
      }
      return Optional.of(match.side(side).deck().get(deckSlot).name());
    }
  }

  /**
   * Per card play: one play of a card by a side, all it made and all they made. The play is the one
   * the object {@link #identifiedBy} names traced back to at the hit or the kill.
   */
  public static Function<Credit, CardPlay> perCardPlay() {
    return Credit::cardPlay;
  }

  /** Per card: every play of one deck card of a side together, each play read as per card play. */
  public static Function<Credit, DeckCard> perCard() {
    return credit -> credit.cardPlay().card();
  }

  /**
   * The object whose card play identity a credit takes: what the hit came from, its cause, when it
   * has one (for a kill, its killer), else the object it counts for.
   *
   * @param credit a credit with a source
   * @return the object
   */
  public static SpawnHost identifiedBy(Credit credit) {
    return credit.cause() != null ? credit.cause() : credit.by();
  }

  /** The name of the game's row an object was made from. */
  static String rowName(SpawnHost object) {
    if (object instanceof WorldEntity entity) {
      return entity.getData().name();
    }
    if (object instanceof AreaEffectEntity areaEffect) {
      return areaEffect.getData().name();
    }
    if (object instanceof ProjectileEntity projectile) {
      return projectile.getData().name();
    }
    return object.name();
  }
}
