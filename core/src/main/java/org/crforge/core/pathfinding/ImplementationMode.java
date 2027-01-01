/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding;

import org.crforge.core.pathfinding.grid.CheckedEndpointSelector;
import org.crforge.core.pathfinding.grid.CheckedRouteFinder;
import org.crforge.core.pathfinding.grid.EndpointSelector;
import org.crforge.core.pathfinding.grid.FaithfulEndpointSelector;
import org.crforge.core.pathfinding.grid.FaithfulRouteFinder;
import org.crforge.core.pathfinding.grid.OptimizedEndpointSelector;
import org.crforge.core.pathfinding.grid.OptimizedRouteFinder;
import org.crforge.core.pathfinding.grid.RouteFinder;

/**
 * Which implementation a battle runs for each part that has two: the faithful one, written as the
 * game's rule was traced, or the optimized one, written for speed and held to the faithful one.
 *
 * <p>The two give the same battle, step for step. A battle is built with one mode and keeps it; the
 * parts are made here, one set for each battle, since a part may keep state.
 */
public enum ImplementationMode {

  /** Every part runs its faithful implementation: the code the reference battles hold. */
  FAITHFUL,

  /** Every part runs its optimized implementation. This is what a battle runs unless told. */
  OPTIMIZED,

  /**
   * Every part runs both implementations on every question, uses the faithful answer and refuses
   * the battle when the optimized answer differs. Slower than either; for the checks.
   */
  CHECKED;

  /** A route finder of this mode, for one battle. */
  public RouteFinder routeFinder() {
    return switch (this) {
      case FAITHFUL -> new FaithfulRouteFinder();
      case OPTIMIZED -> new OptimizedRouteFinder();
      case CHECKED -> new CheckedRouteFinder(new FaithfulRouteFinder(), new OptimizedRouteFinder());
    };
  }

  /** An endpoint selector of this mode, for one battle. */
  public EndpointSelector endpointSelector() {
    return switch (this) {
      case FAITHFUL -> new FaithfulEndpointSelector();
      case OPTIMIZED -> new OptimizedEndpointSelector();
      case CHECKED ->
          new CheckedEndpointSelector(
              new FaithfulEndpointSelector(), new OptimizedEndpointSelector());
    };
  }
}
