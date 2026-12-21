/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;

/**
 * A play's packed item read field by field, built by the writer's builder and with a field replaced
 * as the run builds the item it expects, on hand-written words: every expected value comes from the
 * layout's own constants.
 */
class PackedItemTest {

  /** One field of the layout: its name, first bit, width mask and accessor. */
  private record Field(String name, int shift, int mask, ToIntFunction<PackedItem> read) {

    /** The field's bits in the word. */
    int bits() {
      return mask << shift;
    }
  }

  /** The fields, the cost's mask the four bits left above its first bit. */
  private static final List<Field> FIELDS =
      List.of(
          new Field("evolution", 0, PackedItem.FIELD_MASK, PackedItem::evolutionField),
          new Field(
              "option", PackedItem.OPTION_SHIFT, PackedItem.OPTION_MASK, PackedItem::optionField),
          new Field("count", PackedItem.COUNT_SHIFT, PackedItem.COUNT_MASK, PackedItem::countField),
          new Field("level", PackedItem.LEVEL_SHIFT, PackedItem.LEVEL_MASK, PackedItem::levelField),
          new Field(
              "cosmetic",
              PackedItem.COSMETIC_SHIFT,
              PackedItem.COSMETIC_MASK,
              PackedItem::cosmeticField),
          new Field(
              "slot flags",
              PackedItem.FLAGS_SHIFT,
              PackedItem.FLAGS_MASK,
              PackedItem::slotFlagsField),
          new Field(
              "deck index",
              PackedItem.INDEX_SHIFT,
              PackedItem.INDEX_MASK,
              PackedItem::deckIndexField),
          new Field("cost", PackedItem.COST_SHIFT, -1 >>> PackedItem.COST_SHIFT, PackedItem::cost));

  @Test
  void eachFieldIsReadBackFromAWordWithOnlyThatFieldSet() {
    for (Field set : FIELDS) {
      // The field's largest value and 1, each alone in the word.
      for (int value : new int[] {set.mask(), 1}) {
        PackedItem item = new PackedItem(value << set.shift());
        for (Field read : FIELDS) {
          assertThat(read.read().applyAsInt(item))
              .as(
                  "%s field of a word with only the %s field set to %d",
                  read.name(), set.name(), value)
              .isEqualTo(read == set ? value : 0);
        }
      }
    }
  }

  @Test
  void theFieldsBitsDoNotOverlapAndCoverTheWord() {
    int covered = 0;
    for (int i = 0; i < FIELDS.size(); i++) {
      for (int j = i + 1; j < FIELDS.size(); j++) {
        assertThat(FIELDS.get(i).bits() & FIELDS.get(j).bits())
            .as("%s and %s fields", FIELDS.get(i).name(), FIELDS.get(j).name())
            .isZero();
      }
      covered |= FIELDS.get(i).bits();
    }
    assertThat(covered).isEqualTo(-1);
  }

  @Test
  void aWordBuiltAsTheWriterBuildsItReadsBackItsFields() {
    int level = PackedItem.LEVEL_MASK - 1;
    int index = PackedItem.INDEX_MASK - 2;
    int flags = PackedItem.FLAGS_MASK - 1;
    int field = 2;
    int count = PackedItem.COUNT_MASK;
    int cost = (-1 >>> PackedItem.COST_SHIFT) - 3;

    // A Mirror's or a plain play's item: every field but the option and the cosmetic one.
    PackedItem item =
        PackedItem.builder()
            .levelField(level)
            .deckIndexField(index)
            .slotFlagsField(flags)
            .evolutionField(field)
            .countField(count)
            .cost(cost)
            .build();

    assertThat(item.levelField()).isEqualTo(level);
    assertThat(item.deckIndexField()).isEqualTo(index);
    assertThat(item.slotFlagsField()).isEqualTo(flags);
    assertThat(item.evolutionField()).isEqualTo(field);
    assertThat(item.countField()).isEqualTo(count);
    assertThat(item.cost()).isEqualTo(cost);
    assertThat(item.optionField()).isZero();
    assertThat(item.cosmeticField()).isZero();
    assertThat(item.word())
        .isEqualTo(
            (level << PackedItem.LEVEL_SHIFT)
                | (index << PackedItem.INDEX_SHIFT)
                | (flags << PackedItem.FLAGS_SHIFT)
                | field
                | (count << PackedItem.COUNT_SHIFT)
                | (cost << PackedItem.COST_SHIFT));

    // A variant card's item: the deck card's part built first, then the option and the cost.
    int option = PackedItem.OPTION_MASK;
    PackedItem fromDeck = PackedItem.builder().levelField(level).deckIndexField(index).build();
    PackedItem variant = fromDeck.toBuilder().optionField(option).cost(cost).build();

    assertThat(variant.levelField()).isEqualTo(level);
    assertThat(variant.deckIndexField()).isEqualTo(index);
    assertThat(variant.optionField()).isEqualTo(option);
    assertThat(variant.cost()).isEqualTo(cost);
    assertThat(variant.evolutionField()).isZero();
    assertThat(variant.countField()).isZero();
    assertThat(variant.slotFlagsField()).isZero();
    assertThat(fromDeck.word())
        .as("the builder leaves the item it started from as it was")
        .isEqualTo((level << PackedItem.LEVEL_SHIFT) | (index << PackedItem.INDEX_SHIFT));
  }

  @Test
  void theBuilderAddsAValueAsGivenNotCutToItsField() {
    // One past the level field's width runs into the next field, as the writer always packed it.
    PackedItem item = PackedItem.builder().levelField(PackedItem.LEVEL_MASK + 1).build();

    assertThat(item.levelField()).isZero();
    assertThat(item.cosmeticField()).isEqualTo(1);
  }

  @Test
  void aReplacedFieldTakesTheValuesLowBitsAndLeavesTheOthers() {
    PackedItem all = new PackedItem(-1);

    assertThat(all.withEvolutionField(0).word()).isEqualTo(~PackedItem.FIELD_MASK);
    assertThat(all.withOptionField(0).word())
        .isEqualTo(~(PackedItem.OPTION_MASK << PackedItem.OPTION_SHIFT));
    assertThat(all.withCountField(0).word())
        .isEqualTo(~(PackedItem.COUNT_MASK << PackedItem.COUNT_SHIFT));
    assertThat(all.withLevelField(0).word())
        .isEqualTo(~(PackedItem.LEVEL_MASK << PackedItem.LEVEL_SHIFT));
    assertThat(all.withDeckIndexField(0).word())
        .isEqualTo(~(PackedItem.INDEX_MASK << PackedItem.INDEX_SHIFT));
    assertThat(all.withCost(0).word()).isEqualTo(~(-1 << PackedItem.COST_SHIFT));

    // A value wider than its field keeps only the field's bits.
    PackedItem none = new PackedItem(0);
    assertThat(none.withEvolutionField(-1).word()).isEqualTo(PackedItem.FIELD_MASK);
    assertThat(none.withOptionField(-1).optionField()).isEqualTo(PackedItem.OPTION_MASK);
    assertThat(none.withOptionField(-1).word())
        .isEqualTo(PackedItem.OPTION_MASK << PackedItem.OPTION_SHIFT);
    assertThat(none.withCountField(-1).word())
        .isEqualTo(PackedItem.COUNT_MASK << PackedItem.COUNT_SHIFT);
    assertThat(none.withLevelField(-1).word())
        .isEqualTo(PackedItem.LEVEL_MASK << PackedItem.LEVEL_SHIFT);
    assertThat(none.withDeckIndexField(-1).word())
        .isEqualTo(PackedItem.INDEX_MASK << PackedItem.INDEX_SHIFT);
    assertThat(none.withCost(-1).word()).isEqualTo(-1 << PackedItem.COST_SHIFT);
  }

  @Test
  void describeNamesEveryField() {
    assertThat(new PackedItem(0).describe())
        .isEqualTo(
            "evolution field 0, option field 0, count field 0, level field 0, cosmetic field 0,"
                + " slot flags field 0, deck index field 0, cost 0");

    int level = 3;
    int index = 2;
    int cost = 5;
    assertThat(
            new PackedItem(
                    (level << PackedItem.LEVEL_SHIFT)
                        | (index << PackedItem.INDEX_SHIFT)
                        | (cost << PackedItem.COST_SHIFT))
                .describe())
        .isEqualTo(
            "evolution field 0, option field 0, count field 0, level field "
                + level
                + ", cosmetic field 0, slot flags field 0, deck index field "
                + index
                + ", cost "
                + cost);

    assertThat(new PackedItem(-1).describe())
        .isEqualTo(
            "evolution field "
                + PackedItem.FIELD_MASK
                + ", option field "
                + PackedItem.OPTION_MASK
                + ", count field "
                + PackedItem.COUNT_MASK
                + ", level field "
                + PackedItem.LEVEL_MASK
                + ", cosmetic field "
                + PackedItem.COSMETIC_MASK
                + ", slot flags field "
                + PackedItem.FLAGS_MASK
                + ", deck index field "
                + PackedItem.INDEX_MASK
                + ", cost "
                + (-1 >>> PackedItem.COST_SHIFT));
  }
}
