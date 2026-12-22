/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.stats;

import java.util.function.Function;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.WorldEntity;

/**
 * The keys {@link Tally} sums credits by: per object, and per side and name, both of the object a
 * credit counts for.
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

    /** The side and row name of an object. */
    public static SideAndName of(SpawnHost object) {
      return new SideAndName(object.side(), rowName(object));
    }
  }

  /** Per object: one Knight, one Zap. */
  public static Function<Credit, SpawnHost> perObject() {
    return Credit::by;
  }

  /** Per side and row name: every Knight of side 0 together. */
  public static Function<Credit, SideAndName> perSideAndName() {
    return credit -> SideAndName.of(credit.by());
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
