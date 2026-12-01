/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import java.nio.charset.StandardCharsets;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTable;

/** The identifiers used for table rows in replay headers and commands. */
final class ReplayDataIds {
  private ReplayDataIds() {}

  static int of(GameTable table, GameRow row) {
    // Client 17 locations retain their original IDs after rows are removed. Newly
    // introduced locations have no legacy ID and use their class/name hash.
    if (table.name().equals("locations") && row.columns().containsKey("LegacyGlobalId")) {
      int legacy = row.intValue("LegacyGlobalId");
      if (legacy != 0) {
        return legacy;
      }
      int hash = 0x811c9dc5;
      for (byte value : (row.className() + row.name()).getBytes(StandardCharsets.UTF_8)) {
        hash = (hash ^ (value & 0xff)) * 0x01000193;
      }
      return hash;
    }
    return Integer.parseInt(table.id()) * ReplayScenario.IDS_PER_TABLE + row.index();
  }
}
