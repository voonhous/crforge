/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Predicate;
import lombok.Getter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that listens for its owner's side playing a card, as Goblinstein's monster does: its
 * run is listed for as long as its owner lives and does nothing in its steps.
 *
 * <p>The listener is made in its owner's pending pass, after the play that made the owner was sent,
 * so it never hears that play. A later card play of the owner's side that it hears tests the card -
 * the card the play put down, a Mirror's repeated card, an evolved or hero play's row or the option
 * a variant card was played as, with EvaluateDeployedCard, else the card played, the Mirror or the
 * variant card - against its card group: a row in the hero form against the group's heroes, any
 * other against its playable cards; a listener with no group takes every card. A row's form is its
 * card form column, else the hero form for a row of the hero forms (and the evolved form for a row
 * of the evolved cards, else the basic form). When the elixir the run has counted reaches the row's
 * cost before the play, the activation action is scheduled on the owner, the owner its cause, and
 * the cost taken off the count; below it, the played card's cost is added to the count. The effects
 * it shows are presentation.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "Settled line for line: the run listed from the owner's pending pass, after the play that"
            + " made it, so that play is not heard; the side test, the card tested, the group's"
            + " playable cards, the elixir count and the activation action; held by the reference"
            + " battles ability_goblinstein and card_Goblinstein. A hero play's row tested in"
            + " place of its deck card, and in the group's heroes, is held by the Goblins hero"
            + " banner going and the earlier hero goblins tagged at a new hero play. A count"
            + " below the cost, which no listener of a modelled card reaches, is held by a unit"
            + " test only. A Mirror's repeated card tested in place of the Mirror is reached by"
            + " the reference battle mirror_of_goblinstein_live, whose action sets a tag no"
            + " battle code reads, so the run shows nothing of it; an evolved play's row tested in"
            + " place of its deck card is translated but held by no run. A"
            + " variant card's play tested as the option it was played as, which no shipped"
            + " group lists, so the Goblins hero banner and goblins stand through a Merge Maiden"
            + " of either option. Refused: the elixir a heard variant play adds to a count below"
            + " the cost, which no shipped group reaches.")
public final class CardDeployListener extends RowAction {

  /** The card group whose plays the listener answers, empty for every card. */
  @Getter private final String cardGroup;

  /** The group's playable cards, or null for no group. */
  private final List<String> playableCards;

  /** The group's heroes, which a row in the hero form is looked for in, or null for no group. */
  private final List<String> heroes;

  /** True to test the card the play put down rather than the card played. */
  @Getter private final boolean evaluateDeployedCard;

  /** The elixir the count must reach before a play activates. */
  @Getter private final int elixirCost;

  /** The action a play schedules on the owner once the count reaches the cost, or null. */
  @Getter private final String onActivateAction;

  /**
   * @param row the row's shared columns
   * @param cardGroup the card group whose plays it answers, empty for every card
   * @param playableCards the group's playable cards, or null for no group
   * @param heroes the group's heroes, or null for no group
   * @param evaluateDeployedCard true to test the card the play put down
   * @param elixirCost the elixir the count must reach before a play activates
   * @param onActivateAction the action an activating play schedules on the owner, or null
   */
  public CardDeployListener(
      ActionRow row,
      String cardGroup,
      List<String> playableCards,
      List<String> heroes,
      boolean evaluateDeployedCard,
      int elixirCost,
      String onActivateAction) {
    super(row);
    this.cardGroup = cardGroup;
    this.playableCards = playableCards == null ? null : List.copyOf(playableCards);
    this.heroes = heroes == null ? null : List.copyOf(heroes);
    this.evaluateDeployedCard = evaluateDeployedCard;
    this.elixirCost = elixirCost;
    this.onActivateAction = onActivateAction;
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return new Run();
  }

  /** The listening run: listed, nothing in its steps, and the elixir it has counted. */
  public final class Run extends ActionInstance {

    /** The elixir the run has counted from the plays it heard. */
    @Getter private int total;

    private Run() {
      super(CardDeployListener.this);
    }

    @Override
    protected void update(ActionHolder holder) {}

    /**
     * Hears a card play.
     *
     * @param ownerSide the owner's side
     * @param side the side that played
     * @param deployed the card the play put down: a Mirror's repeated card, a variant's option
     * @param played the card played: the Mirror, the variant card
     * @param deployedCost the cost of the card the play put down, asked only when it is counted
     * @param heroForm tells whether a card row is in the hero form, asked only with a group
     * @return the action to schedule on the owner, or null for none
     */
    public String hear(
        int ownerSide,
        int side,
        String deployed,
        String played,
        IntSupplier deployedCost,
        Predicate<String> heroForm) {
      if ((side & 1) != (ownerSide & 1)) {
        return null;
      }
      String card = evaluateDeployedCard ? deployed : played;
      // The group's list is picked by the tested row's form: the heroes for the hero form.
      if (playableCards != null && !(heroForm.test(card) ? heroes : playableCards).contains(card)) {
        return null;
      }
      if (total >= elixirCost) {
        total -= elixirCost;
        return onActivateAction;
      }
      total += deployedCost.getAsInt();
      return null;
    }
  }
}
