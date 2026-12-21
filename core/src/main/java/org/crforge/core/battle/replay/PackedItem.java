/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

/**
 * A play's packed item ({@code pd}), the word the player's client builds for it, read field by
 * field: the evolution field in bits 0..3, the option field 4..6, the count field 7..9, the level
 * field 10..16, the cosmetic field 17..18, the slot flags field 19..21, the deck index field 22..27
 * and the cost from bit 28.
 *
 * <p>A play's packed item ({@code pd}) is the word the player's client builds for it: the evolution
 * field in bits 0..3 (1 evolved, 2 the hero form), the option plus 1 in bits 4..6, the count plus 1
 * in bits 7..9 for a card in the deck's evolution slot, the level in bits 10..16, a cosmetic value
 * in bits 17..18, the deck card's slot flags in bits 19..21, the deck index plus 1 in bits 22..27
 * and the cost from bit 28. The parts the deck alone decides are checked as the scenario is read;
 * the evolution field, the count and the cost of a play whose item depends on the battle are
 * checked as the play runs, against the item the simulator builds ({@link ReplayBattle#checkItem}).
 * A Mirror's item also names the card it repeats ({@code fs}); that card, the level field and the
 * cost depend on the battle, and are checked against the Mirror item the simulator builds ({@link
 * ReplayBattle#checkMirrorItem}). A variant card's item names the option it is played as in the
 * option field and carries that option's cost; the player's client picks the option from an elixir
 * reading the replay does not time, and the play runs as the option the item names, as the game's
 * battle plays it, its item checked against the variant item the simulator builds ({@link
 * ReplayBattle#checkVariantItem}).
 *
 * <p>The reader ({@link ReplayScenario}) reads a play's fields through it, the run ({@link
 * ReplayBattle#checkItems}) builds the item it expects from a given one with the fields that depend
 * on the battle replaced ({@code with...}), and the writer ({@link ScenarioWriter}) builds a play's
 * item field by field ({@link #builder()}).
 *
 * @param word the packed item, as the play carries it
 */
record PackedItem(int word) {

  /** The evolution field of a play's packed item: bits 0..3. */
  static final int FIELD_MASK = 0xf;

  /** The option field of a play's packed item, the option plus 1: three bits from bit 4. */
  static final int OPTION_SHIFT = 4;

  static final int OPTION_MASK = 0x7;

  /**
   * The count field of a play's packed item, an evolution slot's count plus 1: three bits from bit
   * 7.
   */
  static final int COUNT_SHIFT = 7;

  static final int COUNT_MASK = 0x7;

  /** The level field of a play's packed item: seven bits from bit 10. */
  static final int LEVEL_SHIFT = 10;

  static final int LEVEL_MASK = 0x7f;

  /** The cosmetic field of a play's packed item: two bits from bit 17. */
  static final int COSMETIC_SHIFT = 17;

  static final int COSMETIC_MASK = 0x3;

  /** The slot flags field of a play's packed item, the deck card's: three bits from bit 19. */
  static final int FLAGS_SHIFT = 19;

  static final int FLAGS_MASK = 0x7;

  /** The deck index field of a play's packed item, the index plus 1: six bits from bit 22. */
  static final int INDEX_SHIFT = 22;

  static final int INDEX_MASK = 0x3f;

  /** The cost field of a play's packed item: the bits from bit 28. */
  static final int COST_SHIFT = 28;

  /** The evolution field: 1 evolved, 2 the hero form, else 0. */
  int evolutionField() {
    return word & FIELD_MASK;
  }

  /** The option field: a variant card's option plus 1, else 0. */
  int optionField() {
    return (word >>> OPTION_SHIFT) & OPTION_MASK;
  }

  /** The count field: an evolution slot's count plus 1, else 0. */
  int countField() {
    return (word >>> COUNT_SHIFT) & COUNT_MASK;
  }

  /** The level field. */
  int levelField() {
    return (word >>> LEVEL_SHIFT) & LEVEL_MASK;
  }

  /** The cosmetic field. */
  int cosmeticField() {
    return (word >>> COSMETIC_SHIFT) & COSMETIC_MASK;
  }

  /** The slot flags field: the deck card's slot flags. */
  int slotFlagsField() {
    return (word >>> FLAGS_SHIFT) & FLAGS_MASK;
  }

  /** The deck index field: the deck card's index plus 1. */
  int deckIndexField() {
    return (word >>> INDEX_SHIFT) & INDEX_MASK;
  }

  /** The cost: the bits from bit 28. */
  int cost() {
    return word >>> COST_SHIFT;
  }

  /** This item with its evolution field replaced by the value's low four bits. */
  PackedItem withEvolutionField(int value) {
    return new PackedItem((word & ~FIELD_MASK) | (value & FIELD_MASK));
  }

  /** This item with its option field replaced by the value's low three bits. */
  PackedItem withOptionField(int value) {
    return new PackedItem(
        (word & ~(OPTION_MASK << OPTION_SHIFT)) | ((value & OPTION_MASK) << OPTION_SHIFT));
  }

  /** This item with its count field replaced by the value's low three bits. */
  PackedItem withCountField(int value) {
    return new PackedItem(
        (word & ~(COUNT_MASK << COUNT_SHIFT)) | ((value & COUNT_MASK) << COUNT_SHIFT));
  }

  /** This item with its level field replaced by the value's low seven bits. */
  PackedItem withLevelField(int value) {
    return new PackedItem(
        (word & ~(LEVEL_MASK << LEVEL_SHIFT)) | ((value & LEVEL_MASK) << LEVEL_SHIFT));
  }

  /** This item with its deck index field replaced by the value's low six bits. */
  PackedItem withDeckIndexField(int value) {
    return new PackedItem(
        (word & ~(INDEX_MASK << INDEX_SHIFT)) | ((value & INDEX_MASK) << INDEX_SHIFT));
  }

  /** This item with its cost replaced: every bit from bit 28 is the value's. */
  PackedItem withCost(int value) {
    return new PackedItem((word & ~(-1 << COST_SHIFT)) | (value << COST_SHIFT));
  }

  /** A packed item's fields, by name. */
  String describe() {
    return "evolution field "
        + evolutionField()
        + ", option field "
        + optionField()
        + ", count field "
        + countField()
        + ", level field "
        + levelField()
        + ", cosmetic field "
        + cosmeticField()
        + ", slot flags field "
        + slotFlagsField()
        + ", deck index field "
        + deckIndexField()
        + ", cost "
        + cost();
  }

  /** A builder of a packed item from no field set. */
  static Builder builder() {
    return new Builder(0);
  }

  /** A builder of a packed item from this item's fields. */
  Builder toBuilder() {
    return new Builder(word);
  }

  /**
   * Builds a packed item field by field, as the player's client packs one: each value is shifted to
   * its field's first bit and added to the word as given, not cut to its field's width.
   */
  static final class Builder {

    private int word;

    private Builder(int word) {
      this.word = word;
    }

    /** Adds the evolution field. */
    Builder evolutionField(int value) {
      word |= value;
      return this;
    }

    /** Adds the option field, the option plus 1. */
    Builder optionField(int value) {
      word |= value << OPTION_SHIFT;
      return this;
    }

    /** Adds the count field, an evolution slot's count plus 1. */
    Builder countField(int value) {
      word |= value << COUNT_SHIFT;
      return this;
    }

    /** Adds the level field. */
    Builder levelField(int value) {
      word |= value << LEVEL_SHIFT;
      return this;
    }

    /** Adds the slot flags field. */
    Builder slotFlagsField(int value) {
      word |= value << FLAGS_SHIFT;
      return this;
    }

    /** Adds the deck index field, the index plus 1. */
    Builder deckIndexField(int value) {
      word |= value << INDEX_SHIFT;
      return this;
    }

    /** Adds the cost. */
    Builder cost(int value) {
      word |= value << COST_SHIFT;
      return this;
    }

    /** The packed item. */
    PackedItem build() {
      return new PackedItem(word);
    }
  }
}
