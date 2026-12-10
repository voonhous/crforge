/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that makes its owner use its own ability, as the evolved Archer Queen's ability does to
 * the rangers of her group: a character owner with an ability requests it, as its champion slot
 * would on a paid use, so it casts when its gate is open and is left pending otherwise. An owner
 * that is not a character, or a character without an ability, is left alone. A character a champion
 * slot of its king follows would have its ability paid for and used as a player's ability command
 * does, which no row asks for; it is refused. It reads no column of its own and does not last.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Traced on client 17.456.261206: a character owner with an ability requests it, a"
            + " character a champion slot follows is paid for instead (refused, no row reaches"
            + " it), any other owner is left alone. The rangers' request held by the"
            + " archer_queen_evo_ability_ladder battles.")
public final class UseAbility extends RowAction {

  /**
   * @param row the row's shared columns
   */
  public UseAbility(ActionRow row) {
    super(row);
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    ActionOwner owner = holder.getOwner();
    if (owner != null) {
      owner.useAbility(this);
    }
    return null;
  }
}
