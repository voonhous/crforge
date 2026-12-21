/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.match.MirrorItem;
import org.crforge.core.battle.match.VariantItem;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * The battle a translated replay scenario gives ({@link ScenarioPlan}), built on the battle core,
 * and the check of each play's item as the battle runs it. A conformance run and the replay viewer
 * build and check a replay's battle the same way, through this class.
 */
public final class ReplayBattle {

  private ReplayBattle() {
    // Utility class
  }

  /**
   * Builds the battle a translated scenario gives, before its first step: the towers (their
   * princess rows raised by the card level minimum, {@link ScenarioPlan#raisedTowers}), the seed,
   * each player's data, the Ladder match between the two decks, and every command queued in the
   * scenario's order, each play, ability command and deck pick named {@code cmd<index>} after its
   * index in the scenario, with the tick it was given on and the tick it runs on as the scenario
   * states them.
   *
   * @param tables the game tables
   * @param plan the translated scenario
   * @return the battle, not yet stepped
   */
  public static Standard1v1Battle build(GameTables tables, ScenarioPlan plan) {
    // The towers stand at their levels raised by the card level minimum, the king at its own. A
    // best-of Duel's battle is built with its kings only: its princess towers come at the deck
    // pick's end.
    Standard1v1Battle battle =
        new Standard1v1Battle(tables, plan.raisedTowers(), true, plan.bestOf());
    battle.getWorld().seed(plan.seed());
    // Each player's data is handed over before the decks are dealt, in the scenario's order.
    for (int choices : plan.playerDataChoices()) {
      battle.addPlayerData(choices);
    }
    // A player's word, which joins its deck shuffle's draw, is the low word of its account id. Each
    // deck card comes with its slot flags, and each side with the evolutions its player's data
    // excludes from the battle, which an evolved Mirror's repeat reads.
    if (plan.bestOf()) {
      // A best-of Duel: four decks a side, each with its own slot flags, the first dealt now and
      // again at the pick's end; the header's game mode type, which the series' end reads, and the
      // decks each player's data lists as the ones it may pick.
      battle.startBestOfMatch(
          plan.pickDecks().get(0),
          plan.pickDecks().get(1),
          plan.accounts().get(0)[1],
          plan.accounts().get(1)[1],
          plan.pickSlotFlags().get(0),
          plan.pickSlotFlags().get(1),
          plan.gameModeType(),
          plan.pickableDecks());
    } else {
      battle.startLadderMatch(
          plan.decks().get(0),
          plan.decks().get(1),
          plan.accounts().get(0)[1],
          plan.accounts().get(1)[1],
          plan.slotFlags().get(0),
          plan.slotFlags().get(1),
          plan.excludedEvolutions());
    }
    // The commands are queued in the scenario's order, plays, ability commands and deck picks
    // alike: within a tick they run in the order they were queued.
    Map<Integer, ScenarioPlan.Play> playsByIndex = new HashMap<>();
    Map<Integer, ScenarioPlan.Ability> abilitiesByIndex = new HashMap<>();
    Map<Integer, ScenarioPlan.Pick> picksByIndex = new HashMap<>();
    plan.plays().forEach(play -> playsByIndex.put(play.index(), play));
    plan.abilities().forEach(ability -> abilitiesByIndex.put(ability.index(), ability));
    plan.picks().forEach(pick -> picksByIndex.put(pick.index(), pick));
    int commands = plan.plays().size() + plan.abilities().size() + plan.picks().size();
    for (int index = 0; index < commands; index++) {
      ScenarioPlan.Play play = playsByIndex.get(index);
      ScenarioPlan.Ability ability = abilitiesByIndex.get(index);
      ScenarioPlan.Pick pick = picksByIndex.get(index);
      if (pick != null) {
        battle.pickDeck(pick.givenTick(), pick.runTick(), pick.side(), pick.deck(), "cmd" + index);
      } else if (play != null) {
        if (play.repeats() != null) {
          // A Mirror's play repeats its side's last card, as the battle's Mirror builds it.
          battle.playMirror(
              play.givenTick(),
              play.runTick(),
              play.card(),
              play.level(),
              play.side(),
              play.x(),
              play.y(),
              "cmd" + index);
        } else if (play.option() != null) {
          // A variant card's play runs as the option its item carries, as the game's battle plays
          // it: the player's client picked it from an elixir reading the replay does not time.
          battle.playVariant(
              play.givenTick(),
              play.runTick(),
              play.card(),
              play.option().index(),
              play.level(),
              play.side(),
              play.x(),
              play.y(),
              "cmd" + index);
        } else {
          battle.play(
              play.givenTick(),
              play.runTick(),
              battle.getWorld().getRecords().card(play.card()),
              play.level(),
              play.side(),
              play.x(),
              play.y(),
              "cmd" + index);
        }
      } else {
        battle.useAbility(
            ability.givenTick(),
            ability.runTick(),
            ability.side(),
            ability.objectId(),
            "cmd" + index);
      }
    }
    return battle;
  }

  /**
   * Checks the items of the plays that ran since the last check against the scenario's.
   *
   * @param battle the battle {@link #build} built from the plan
   * @param plan the translated scenario
   * @param checked how many of the battle's plays have been checked
   * @return how many have been checked now
   * @throws UnsupportedScenarioException for a play whose item is not the one the battle built
   */
  public static int checkItems(Standard1v1Battle battle, ScenarioPlan plan, int checked) {
    List<Standard1v1Battle.Play> run = battle.getPlays();
    if (checked == run.size()) {
      return checked;
    }
    Map<String, ScenarioPlan.Play> planned = new HashMap<>();
    plan.plays().forEach(play -> planned.put("cmd" + play.index(), play));
    for (int i = checked; i < run.size(); i++) {
      Standard1v1Battle.Play play = run.get(i);
      ScenarioPlan.Play given = planned.get(play.name());
      if (given == null) {
        throw new IllegalStateException(
            "the battle ran a play the scenario does not give: " + play);
      }
      if (given.repeats() != null) {
        checkMirrorItem(given, play.mirror());
        continue;
      }
      if (given.option() != null) {
        checkVariantItem(given, play.variant());
        continue;
      }
      EvolutionItem built = play.evolution();
      checkItem(
          given,
          built == null ? plan.slotFlagsOf(given) : dealtSlotFlags(battle, given, built),
          built);
    }
    return run.size();
  }

  /**
   * The slot flags of the card a play ran as, in the deck its side was dealt for the round: the
   * card at the item's deck index, which the item's slot flags must be. The game's play takes the
   * card at its item's deck index in the round's deck and cycles that hand slot. A best-of Duel's
   * player may hold a card in more than one of its four decks, each time at an index and with slot
   * flags of its own, so a play's item is checked against the deck the round dealt: an item whose
   * index names another card of it, whose hand slot the game would cycle while the simulator cycles
   * the played card's, is not modelled. A Ladder deck holds each card once, at the index and with
   * the slot flags its item carries, as the scenario was read.
   *
   * @param battle the battle the play ran in, its round's match the one it ran in
   * @param play the play as the scenario gives it
   * @param built the item the simulator built as the play ran
   * @throws UnsupportedScenarioException for an item whose deck index or slot flags are not those
   *     of the played card in the round's deck
   */
  static int dealtSlotFlags(Standard1v1Battle battle, ScenarioPlan.Play play, EvolutionItem built) {
    PackedItem item = new PackedItem(play.item());
    String field = "cmd[" + play.index() + "].c.sel.pd=" + play.item();
    if (item.deckIndexField() != built.index() + 1) {
      throw new UnsupportedScenarioException(
          "a play whose item's deck index names another card of the deck dealt for the round than"
              + " the one it plays: the game cycles the hand slot the index names, which is not"
              + " modelled",
          field
              + " ("
              + item.describe()
              + ") for "
              + play.card()
              + " at deck index "
              + built.index()
              + " of the round's deck");
    }
    int flags = battle.getMatch().side(play.side()).slotFlags(built.index());
    if (item.slotFlagsField() != flags) {
      throw new UnsupportedScenarioException(
          "a play whose item's slot flags are not its card's in the deck dealt for the round",
          field + " (" + item.describe() + ") for " + play.card() + " with slot flags " + flags);
    }
    return flags;
  }

  /**
   * Checks a play's packed item against the item the simulator built as the play ran: the evolution
   * field, the count field (the count plus 1 for an evolution slot's card, else 0) and the cost
   * must be the built item's. The simulator builds the item from its own count, so a play given
   * with another item is one it does not model.
   *
   * @param play the play as the scenario gives it
   * @param slotFlags the slot flags of the play's deck card
   * @param built the item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  static void checkItem(ScenarioPlan.Play play, int slotFlags, EvolutionItem built) {
    String field = "cmd[" + play.index() + "].c.sel.pd=" + play.item();
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a play the simulator ran without building its deck card's item", field);
    }
    // The count field holds three bits of the count plus 1, as the client packs it.
    int count = (slotFlags & MatchSide.EVOLUTION_SLOT) != 0 ? built.count() + 1 : 0;
    // The parts the deck decides are as given, checked as the scenario was read.
    int expected =
        new PackedItem(play.item())
            .withEvolutionField(built.field())
            .withCountField(count)
            .withCost(built.cost())
            .word();
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + " ("
              + new PackedItem(play.item()).describe()
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + new PackedItem(expected).describe()
              + ")");
    }
  }

  /**
   * Checks a Mirror play's item against the Mirror item the simulator built as the play ran: the
   * card it repeats ({@code fs}) must be the one the simulator's Mirror repeats, and the packed
   * item's level field, deck index and cost the built item's, and so must its evolution field and
   * count field (the count plus 1 for a Mirror in the evolution slot, else 0). The simulator builds
   * the item from its side's last card and count, so a play given with another item is one it does
   * not model.
   *
   * @param play the Mirror play as the scenario gives it
   * @param built the Mirror item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  static void checkMirrorItem(ScenarioPlan.Play play, MirrorItem built) {
    String field = "cmd[" + play.index() + "].c.sel";
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a Mirror play the simulator ran without building its item",
          field + ".pd=" + play.item());
    }
    String repeated = built.repeats() == null ? null : built.repeats().name();
    if (!play.repeats().name().equals(repeated)) {
      throw new UnsupportedScenarioException(
          "a Mirror play whose repeated card is not the one the simulator's Mirror repeats",
          field
              + ".fs="
              + play.repeats().id()
              + " ("
              + play.repeats().name()
              + "), where the simulator "
              + (repeated == null ? "has nothing to repeat" : "repeats " + repeated));
    }
    // The slot flags were checked as the scenario was read; the count field holds an evolution
    // slot's count plus 1, as the client packs it.
    int slotFlags = new PackedItem(play.item()).slotFlagsField();
    int count = (slotFlags & MatchSide.EVOLUTION_SLOT) != 0 ? built.count() + 1 : 0;
    // The parts the deck decides are as given, checked as the scenario was read.
    int expected =
        new PackedItem(play.item())
            .withEvolutionField(built.field())
            .withCountField(count)
            .withLevelField(built.levelField())
            .withDeckIndexField(built.index() + 1)
            .withCost(built.cost())
            .word();
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + ".pd="
              + play.item()
              + " ("
              + new PackedItem(play.item()).describe()
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + new PackedItem(expected).describe()
              + ")");
    }
  }

  /**
   * Checks a variant card's play item against the variant item the simulator built as the play ran:
   * the packed item's option field must be the option the simulator played plus 1, and its deck
   * index and cost the built item's. The simulator plays the option the item names, so the check
   * holds the deck index and the cost to the ones the battle builds for it.
   *
   * @param play the variant card's play as the scenario gives it
   * @param built the variant item the simulator built as the play ran, or null if it built none
   * @throws UnsupportedScenarioException for an item other than the built one
   */
  static void checkVariantItem(ScenarioPlan.Play play, VariantItem built) {
    String field = "cmd[" + play.index() + "].c.sel";
    if (built == null) {
      throw new UnsupportedScenarioException(
          "a variant play the simulator ran without building its item",
          field + ".pd=" + play.item());
    }
    // The parts the deck decides are as given, checked as the scenario was read.
    int expected =
        new PackedItem(play.item())
            .withOptionField(built.option() + 1)
            .withDeckIndexField(built.index() + 1)
            .withCost(built.cost())
            .word();
    if (expected != play.item()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not the item the simulator builds as it runs",
          field
              + ".pd="
              + play.item()
              + " ("
              + new PackedItem(play.item()).describe()
              + ") for "
              + play.card()
              + ", where the simulator builds "
              + expected
              + " ("
              + new PackedItem(expected).describe()
              + ")");
    }
  }

  /**
   * Whether a play's item depends on the battle, so that only the run can check its evolution
   * field, count and cost: a Mirror's play, a variant card's, a play of an evolution slot's card,
   * or one with an evolution field.
   *
   * @param play the play as the scenario gives it
   * @param slotFlags the slot flags of the play's deck card
   */
  public static boolean dependsOnBattle(ScenarioPlan.Play play, int slotFlags) {
    return play.repeats() != null
        || play.option() != null
        || (slotFlags & MatchSide.EVOLUTION_SLOT) != 0
        || new PackedItem(play.item()).evolutionField() != 0;
  }
}
