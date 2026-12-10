/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import java.util.List;
import java.util.function.IntSupplier;
import lombok.Builder;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.filter.GameObjectFilter;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * An action that claims target locks on the objects its target resolver finds and lists the ones it
 * claimed in its context, as the Barbarian King's pull claims the enemies around its area effect.
 *
 * <p>It does not last. When it starts with a context, the list of object ids under ResultKey in the
 * context's main board is kept as it is under Append (the default) or emptied without it. The
 * resolver then collects around the owner's position as {@link RunOnResolvedObjects} does - the
 * circle query of a Circle shape through the resolver's filter asked by the owner - and its
 * strategies rank what passed, up to Amount objects, as a many pick ranks them ({@link
 * RunOnResolvedObjects#ranked}). LockDurationExpression is read once, 1000 ms when the row leaves
 * it out. Each object found, in rank order, is asked for on lock channel 0 by the owner, at
 * LockPriority (1 when left out), with no flags and that duration as the lock's timeout; an object
 * whose request is taken (filed, or answered by a lock the owner holds under flag bit 1, which a
 * request with no flags never is) is appended to the list. The request is only filed: the lock is
 * granted at the next post-pass, and a request that loses there leaves its object listed with no
 * lock.
 *
 * <p>Without a context it does nothing at all. Refused as the row is built: a priority by distance,
 * custom position expressions and ignored ids, which no shipped row sets.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled line for line: nothing without a context, the list kept or emptied by Append,"
            + " the many pick at the owner's position, the duration read once, each found object"
            + " asked for on channel 0 at the row's priority with no flags and the duration as"
            + " its timeout, and the objects whose request was taken appended in rank order."
            + " Held by the Barbarian King's pull reference battles. Refused: a priority by"
            + " distance, custom positions and ignored ids, which no shipped row sets.")
public final class ClaimLocksOnResolvedObjects extends RowAction {

  /** The lock channel the claims are made on. */
  public static final int CHANNEL = 0;

  /** What the action asks of the battle about its owner, beyond the resolver's answers. */
  public interface Host {

    /** The resolver's answers about the owner: its candidates, its position and its id. */
    RunOnResolvedObjects.Host resolver();

    /**
     * Asks for a lock on an object as the owner, on channel 0 and with no flags.
     *
     * @param target the object's id
     * @param priority the request's priority
     * @param timeoutMs the lock's timeout
     * @return true when the request is taken
     */
    boolean requestLock(int target, int priority, int timeoutMs);
  }

  /**
   * The row's columns besides the shared ones.
   *
   * @param resolver the target resolver's row name
   * @param filter the resolver's filter
   * @param cone the resolver's Circle shape, as a cone that keeps every angle
   * @param strategies the resolver's strategies, as the data names them
   * @param amount the most objects the pick finds
   * @param key the key of the list in the main board: the hash of ResultKey
   * @param append true to keep what the list already holds, false to empty it first
   * @param priority the priority of each lock request
   * @param lockDuration the lock's timeout in milliseconds, read once as the action starts
   */
  @Builder
  public record Columns(
      String resolver,
      GameObjectFilter filter,
      ConeShape cone,
      List<String> strategies,
      int amount,
      int key,
      boolean append,
      int priority,
      IntSupplier lockDuration) {

    /** Copies the strategies. */
    public Columns {
      strategies = strategies == null ? List.of() : List.copyOf(strategies);
    }
  }

  private final Columns columns;

  /**
   * @param row the row's shared columns
   * @param columns its own columns
   */
  public ClaimLocksOnResolvedObjects(ActionRow row, Columns columns) {
    super(row);
    this.columns = columns;
  }

  /** The row's own columns. */
  public Columns columns() {
    return columns;
  }

  @Override
  public ActionInstance start(ActionHolder holder) {
    return start(holder, null, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator) {
    return start(holder, instigator, null);
  }

  @Override
  public ActionInstance start(ActionHolder holder, ActionHolder instigator, ActionContext context) {
    if (context == null) {
      return null;
    }
    Host host = holder.getOwner().claimLocksHost(this);
    List<Integer> claimed = context.objectList(false, columns.key(), !columns.append());
    RunOnResolvedObjects.Host resolver = host.resolver();
    List<SetIndicatorOnTarget.Candidate> pool =
        resolver.candidates(columns.filter(), columns.cone());
    List<SetIndicatorOnTarget.Candidate> found =
        RunOnResolvedObjects.ranked(
            resolver, pool, columns.strategies(), columns.amount(), name(), columns.resolver());
    int duration = columns.lockDuration() == null ? 1000 : columns.lockDuration().getAsInt();
    for (SetIndicatorOnTarget.Candidate candidate : found) {
      if (host.requestLock(candidate.id(), columns.priority(), duration)) {
        claimed.add(candidate.id());
      }
    }
    return null;
  }
}
