/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.CommandReader.givenTick;
import static org.crforge.core.battle.replay.CommandReader.side;
import static org.crforge.core.battle.replay.ReadingContext.required;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.match.SpellVariant;

/**
 * The reader of a replay's card plays, for a {@link CommandReader}: a play of a plain card, of the
 * Mirror ({@link #mirrorPlay}) or of a variant card ({@link #variantPlay}), read against both
 * sides' decks ({@link Decks}): the card must be in its side's deck, and the parts of its packed
 * item the deck decides are checked here. It holds the tables (their data version decides the
 * fields of a play), the battle's reading of the tables (a variant card's options), the replay
 * format, the rows the data ids name (the card played and the card a Mirror repeats) and the
 * reading's context, which its ledger lines and refusals go to.
 *
 * <p>Each play writes its bare pin ({@code sid}) as it is read; its ledger lines ({@link
 * #writeLedger}) are written after the last command, last of the commands' lines.
 */
final class PlayReader {

  /** The card row column that marks the Mirror, whose play repeats its side's last card. */
  private static final String MIRROR_COLUMN = "Mirror";

  /**
   * The card row column that names a card's custom class: a variant card's, played as one of its
   * options, is the only one a match models.
   */
  private static final String CUSTOM_CLASS_COLUMN = "CustomClassType";

  /** The game tables, whose data version decides the fields of a play. */
  private final GameTables tables;

  /** The battle's reading of the tables, which a variant card's options are read through. */
  private final BattleRecords records;

  /**
   * The fields of the tables' data version's replays or generated cases ({@link ReplayFormat}).
   * Null for a generated case of a version whose generated cases' fields are not established, and
   * then never read: the translation refuses such a scenario before it reads a command.
   */
  private final ReplayFormat format;

  /** The rows the scenario's data ids name ({@link ReplayRows}): the cards'. */
  private final ReplayRows replayRows;

  /** The reading's context, which the plays' ledger lines and refusals go to. */
  private final ReadingContext context;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /**
   * Whether the scenario's game mode is a best-of Duel ({@link Decks#bestOf}), set from the decks
   * at the start of each play.
   */
  private boolean bestOf;

  /**
   * @param tables the game tables the replay is read against
   * @param records the battle's reading of the tables, which a variant card's options are read
   *     through
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the plays' ledger lines and refusals go to
   */
  PlayReader(
      GameTables tables,
      BattleRecords records,
      ReplayFormat format,
      ReplayRows replayRows,
      ReadingContext context) {
    this.tables = tables;
    this.records = records;
    this.format = format;
    this.replayRows = replayRows;
    this.context = context;
    this.mapping = context.mapping();
  }

  /**
   * A card play. A plain play runs at the level its item carries (the level field plus 1), which
   * must be its deck card's level as the scenario gives it or, for a card below the card level
   * minimum, as the minimum raises it: the game runs a play at its item's level, whichever of the
   * two it carries. A Mirror's or a variant card's play of a card the minimum raises is
   * unsupported.
   */
  ScenarioPlan.Play play(JsonNode command, int index, Decks decks) {
    bestOf = decks.bestOf();
    String field = "cmd[" + index + "]";
    JsonNode body = required(command, "c");
    context.onlyFields(command, field, "ct", "c");
    if (GameVersions.CLIENT_17_456_DATA.contains(tables.version())) {
      context.onlyFields(
          body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel", "drag");
      // 17.456 command 153 writes this optional input-style flag, but its battle
      // executor does not read it. It does not change a card's play: the game played 200 of its
      // 17.456.261206 replays to the same trace with every drag turned.
      if (body.has("drag") && !body.get("drag").isBoolean()) {
        throw new IllegalArgumentException(field + ".c.drag must be a boolean");
      }
    } else {
      context.onlyFields(body, field + ".c", "t", "t2", "idHi", "idLo", "px", "py", "sid", "sel");
    }
    context.pin(body, "sid", "-1");
    int side = side(body, field, decks.accounts());
    JsonNode item = required(body, "sel");
    context.onlyFields(item, field + ".c.sel", "os", "fs", "pd");
    GameRow card = replayRows.cardRow(required(item, "os").asInt(), field + ".c.sel.os");
    int deckIndex = decks.cards().get(side).indexOf(card.name());
    if (deckIndex < 0) {
      throw new IllegalArgumentException(
          field + " plays " + card.name() + ", which is not in side " + side + "'s deck");
    }
    int level = decks.levels().get(side)[deckIndex];
    int raised = decks.raisedLevels().get(side)[deckIndex];
    int slots = decks.slotFlags().get(side)[deckIndex];
    int packed = required(item, "pd").asInt();
    if (raised != level
        && (card.bool(MIRROR_COLUMN) || !card.string(CUSTOM_CLASS_COLUMN).isEmpty())) {
      throw new UnsupportedScenarioException(
          "a play of "
              + card.name()
              + " at level "
              + level
              + ", which the card level minimum raises to "
              + raised
              + ": a Mirror's or a variant card's item level under the raise is in no reference",
          field + ".c.sel.pd=" + packed);
    }
    if (card.bool(MIRROR_COLUMN)) {
      return mirrorPlay(body, item, index, side, card, deckIndex, level, slots, packed);
    }
    // Only a Mirror's item names a card it repeats.
    if (item.has("fs")) {
      throw new UnsupportedScenarioException(
          "a repeated card on a play of " + card.name() + ", which is not the Mirror",
          field + ".c.sel.fs=" + item.get("fs"));
    }
    // A card of a custom class is a variant card, which the match reads its options from.
    if (!card.string(CUSTOM_CLASS_COLUMN).isEmpty()) {
      SpellVariant variant = records.matchCard(card.name()).variant();
      return variantPlay(body, index, side, card, deckIndex, level, slots, packed, variant);
    }
    PackedItem packedItem = new PackedItem(packed);
    int packedField = packedItem.evolutionField();
    int packedOption = packedItem.optionField();
    int packedCount = packedItem.countField();
    int packedLevel = packedItem.levelField();
    int packedCosmetic = packedItem.cosmeticField();
    int packedFlags = packedItem.slotFlagsField();
    int packedIndex = packedItem.deckIndexField();
    int packedCost = packedItem.cost();
    // A card outside the evolution slot has no count, and its item is the same on every play: the
    // hero form for a hero slot's card, else plain. An evolution slot's card carries its count plus
    // 1 and is evolved once the count reaches its evolved row's cost, which the run checks.
    int formField = (slots & MatchSide.HERO_SLOT) != 0 ? EvolutionItem.HERO : 0;
    boolean evolutionSlot = (slots & MatchSide.EVOLUTION_SLOT) != 0;
    boolean fieldAllowed =
        evolutionSlot
            ? (packedField == formField || packedField == EvolutionItem.EVOLVED) && packedCount >= 1
            : packedField == formField && packedCount == 0;
    // The play runs at its item's level: the deck card's as given or as the minimum raises it.
    int playLevel = packedLevel + 1;
    if ((playLevel != level && playLevel != raised)
        || packedIndex != itemIndex(deckIndex) + 1
        || packedFlags != slots
        || packedOption != 0
        || (packedCosmetic != 0 && !format.cosmeticCarried())
        || !fieldAllowed
        || (packedField == 0 && packedCost != card.intValue("ManaCost"))) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level
              + (raised != level ? " (raised to " + raised + " by the card level minimum)" : ""));
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        playLevel,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        null,
        null);
  }

  /**
   * The index a play's packed item carries for a deck card: its index in the battle's deck, or, in
   * a best-of Duel, in the one of the player's four decks that holds it.
   *
   * @param deckIndex the card's index among the deck's cards as the scenario lists them
   */
  private int itemIndex(int deckIndex) {
    return bestOf ? deckIndex % BestOfMatch.DECK_SIZE : deckIndex;
  }

  /**
   * A variant card's play. Its item is built by the player's client from the option it picks from
   * the king's elixir at a reading the replay does not time: the option field is the option's index
   * plus 1 and the cost is the option row's. The play runs as that option, as the game's battle
   * plays the item it is given. Checked here: the option field names one of the card's options, the
   * cost is that option's, the deck index and level fields are the card's, and there are no slot
   * flags and no evolution, count or cosmetic field; the run checks the item against the one the
   * simulator builds ({@link ReplayBattle#checkVariantItem}).
   *
   * <p>A variant card in a deck's evolution or hero slot is in no reference, and is refused.
   */
  private ScenarioPlan.Play variantPlay(
      JsonNode body,
      int index,
      int side,
      GameRow card,
      int deckIndex,
      int level,
      int slots,
      int packed,
      SpellVariant variant) {
    String field = "cmd[" + index + "]";
    if (slots != 0) {
      throw new UnsupportedScenarioException(
          "a variant card in a deck's evolution or hero slot, whose item no reference holds",
          "battle.deck" + side + ".sp[" + deckIndex + "].el=" + slots);
    }
    PackedItem packedItem = new PackedItem(packed);
    int optionField = packedItem.optionField();
    if (optionField < 1 || optionField > variant.options().size()) {
      throw new UnsupportedScenarioException(
          "a variant play whose option field names none of its card's options",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
              + ") for "
              + card.name()
              + ", which has "
              + variant.options().size()
              + " options");
    }
    SpellVariant.Option option = variant.options().get(optionField - 1);
    if (packedItem.evolutionField() != 0
        || packedItem.countField() != 0
        || packedItem.levelField() != level - 1
        || (packedItem.cosmeticField() != 0 && !format.cosmeticCarried())
        || packedItem.slotFlagsField() != 0
        || packedItem.deckIndexField() != itemIndex(deckIndex) + 1
        || packedItem.cost() != option.cost()) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level);
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        level,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        null,
        new ScenarioPlan.Option(optionField - 1, option.spell(), option.cost()));
  }

  /**
   * A Mirror's play. Its item is built by the player's client from the side's last card: {@code fs}
   * names the card it repeats, and {@code pd} carries the Mirror's own deck index, its level field
   * plus the level offset and its cost plus the repeated card's. The repeated card, the level field
   * and the cost depend on the battle, so they are checked as the play runs ({@link
   * ReplayBattle#checkMirrorItem}); the parts the deck decides are checked here: the deck index,
   * the slot flags, and no option or cosmetic field. A Mirror in no slot carries no evolution or
   * count field; one in the evolution slot carries its count plus 1 and is evolved or not, as any
   * evolution slot card's play, which the run checks; one in the hero slot carries the hero form
   * field and no count, as any hero slot card's play.
   *
   * <p>A Mirror item that names no repeated card, as one with nothing to repeat would be, and a
   * Mirror in a slot that is both the evolution and the hero slot are in no reference, and are
   * refused.
   */
  private ScenarioPlan.Play mirrorPlay(
      JsonNode body,
      JsonNode item,
      int index,
      int side,
      GameRow card,
      int deckIndex,
      int level,
      int slots,
      int packed) {
    String field = "cmd[" + index + "]";
    if (slots == (MatchSide.EVOLUTION_SLOT | MatchSide.HERO_SLOT)) {
      throw new UnsupportedScenarioException(
          "a Mirror in a slot that is both the evolution and the hero slot, whose item no"
              + " reference holds",
          "battle.deck" + side + ".sp[" + deckIndex + "].el=" + slots);
    }
    JsonNode repeats = item.get("fs");
    if (repeats == null) {
      throw new UnsupportedScenarioException(
          "a Mirror play whose item names no repeated card, which no reference holds",
          field + ".c.sel");
    }
    GameRow repeated = replayRows.row(repeats.asInt(), field + ".c.sel.fs");
    PackedItem packedItem = new PackedItem(packed);
    int packedField = packedItem.evolutionField();
    int packedCount = packedItem.countField();
    // An evolution slot's Mirror carries its count plus 1 and is evolved or not, which the run
    // checks; a hero slot's carries the hero form field and no count, as any hero slot card's
    // play; any other Mirror carries neither.
    boolean fieldAllowed =
        (slots & MatchSide.EVOLUTION_SLOT) != 0
            ? (packedField == 0 || packedField == EvolutionItem.EVOLVED) && packedCount >= 1
            : packedField == ((slots & MatchSide.HERO_SLOT) != 0 ? EvolutionItem.HERO : 0)
                && packedCount == 0;
    if (!fieldAllowed
        || packedItem.optionField() != 0
        || (packedItem.cosmeticField() != 0 && !format.cosmeticCarried())
        || packedItem.slotFlagsField() != slots
        || packedItem.deckIndexField() != itemIndex(deckIndex) + 1) {
      throw new UnsupportedScenarioException(
          "a play whose packed item is not one its deck card can carry",
          field
              + ".c.sel.pd="
              + packed
              + " ("
              + packedItem.describe()
              + ") for "
              + card.name()
              + " at deck index "
              + deckIndex
              + ", slot flags "
              + slots
              + " and level "
              + level);
    }
    return new ScenarioPlan.Play(
        index,
        givenTick(body, index),
        required(body, "t2").asInt(),
        side,
        card.name(),
        level,
        required(body, "px").asInt(),
        required(body, "py").asInt(),
        packed,
        new ScenarioPlan.Repeated(repeats.asInt(), repeated.name()),
        null);
  }

  /**
   * Writes the plays' ledger lines, after the last command: the requested point, the pin of {@code
   * sid}, the card played, its packed item and the card a Mirror repeats.
   */
  void writeLedger() {
    mapping.put("cmd[i].c.px/py", "consumed: the requested point in game units, as given");
    mapping.put("cmd[i].c.sid", "pinned: -1");
    mapping.put("cmd[i].c.sel.os", "consumed: the card row played, which must be in the deck");
    mapping.put(
        "cmd[i].c.sel.pd",
        "checked: the packed item's level field (bits 10..16) against the deck card's level index"
            + " plus its rarity's RelativeLevel"
            + (format.ladderEvents()
                ? " or, for a card below the card level minimum, against the minimum less 1, the"
                    + " play running at the level field plus 1"
                : "")
            + ", its deck index field (bits 22..27) against the"
            + " card's deck index plus 1, its slot flags field (bits 19..21) against the deck"
            + (format.cosmeticCarried()
                ? " card's, and its option field (bits 4..6) 0, its cosmetic field (bits 17..18)"
                    + " carried, the card's cosmetic, no battle input, on every play; its"
                : " card's, and its option (bits 4..6) and cosmetic (bits 17..18) fields 0; its")
            + " evolution field (bits 0..3), count field (bits 7..9) and cost field (bits 28..31)"
            + " against the item the simulator builds as the play runs, and as the scenario is"
            + " read for a card outside the evolution slot: the evolution field 2 for a hero"
            + " slot's card, else 0, no count, and a plain play's cost the card row's ManaCost. A"
            + " Mirror's: its deck index and slot flags fields as above, its option and"
            + " cosmetic fields 0, its evolution and count fields as any card's of its slot"
            + " (in the evolution slot its count plus 1, in the hero slot the evolution field 2),"
            + " and its level field (the Mirror's plus the level offset)"
            + " and cost (the Mirror's plus the repeated card's) against the Mirror item the"
            + " simulator builds as the play runs. A variant card's: its deck index and level"
            + " fields as above, its slot flags, evolution, count and cosmetic fields 0, its"
            + " option field one of the card's options plus 1 and its cost that option's"
            + " cost; the play runs as that option, as the game's battle plays it"
            + " (Standard1v1Battle.playVariant), and its option field, deck index field and cost"
            + " against the variant item the simulator builds as the play runs");
    mapping.put(
        "cmd[i].c.sel.fs",
        "checked (a Mirror's play only, where it is required): the card row the item repeats,"
            + " against the card the simulator's Mirror repeats as the play runs, its side's last"
            + " card; the play runs as Standard1v1Battle.playMirror. On any other play it is"
            + " unsupported");
  }
}
