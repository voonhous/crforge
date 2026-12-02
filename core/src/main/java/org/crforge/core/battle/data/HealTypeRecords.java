/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.data;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;
import org.crforge.core.battle.unit.HealType;

/** The inline LogicHealData shared by client 17's buff Heal and action HealData columns. */
final class HealTypeRecords {
  private static final Set<String> AMOUNTS =
      Set.of("BaseHealing", "TowerHealing", "MaxHealPercent");

  private HealTypeRecords() {}

  static HealType read(JsonNode value, String owner) {
    if (value == null || !value.isObject()) {
      throw new UnsupportedOperationException(owner + " has no inline healing type");
    }
    var fields = value.fields();
    while (fields.hasNext()) {
      var field = fields.next();
      boolean valid =
          AMOUNTS.contains(field.getKey())
              ? GameRow.isWhole(field.getValue())
              : field.getKey().equals("LevelScaling") && field.getValue().isBoolean();
      if (!valid) {
        throw new UnsupportedOperationException(
            owner + " has an unmodelled healing field: " + field.getKey());
      }
    }
    return new HealType(
        value.path("BaseHealing").asInt(0),
        value.path("TowerHealing").asInt(-1),
        value.path("MaxHealPercent").asInt(100),
        value.path("LevelScaling").asBoolean(true));
  }
}
