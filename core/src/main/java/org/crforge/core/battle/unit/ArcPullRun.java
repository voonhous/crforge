/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import java.util.List;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.action.ActionContext;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.ActionInstance;
import org.crforge.core.battle.action.ArcPullToPosition;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.action.ClaimLocksOnResolvedObjects;
import org.crforge.core.battle.data.ActionBinding;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.GridEntity;
import org.crforge.core.pathfinding.GridEntityState;
import org.crforge.core.pathfinding.grid.TileMap;
import org.crforge.core.pathfinding.math.FixedMath;

/**
 * One run of an arc pull on a character: the Barbarian King's pull yanking an enemy to a ring
 * around the pull's area effect.
 *
 * <p>The run starts once its holder has listed it. A unit without a movement component, or one
 * switching lanes (the in-game pathfinding state), ends the run at once with nothing done. So does
 * a unit its cause holds no lock on (channel 0), when the cause is still in the battle. Otherwise a
 * unit in a jump, or dashing under a row with a jump height, is put down as a knock puts it down
 * (on the ground, asked to stand, its route emptied), and its pushback in flight is stopped. The
 * pull starts from where the unit stands. The destination is the cause's X and Y expressions, read
 * in the cause's context (the cause's own point for the King's pull), moved onto a ring: with
 * LandingSpread Ring, a radius of 1 or more and two or more objects in the context's list under
 * TargetListKey, the unit's place in that list gives it the angle SpreadAngleShift + place * 360 /
 * count (the division truncating), and the destination moves by the radius times that angle's
 * cosine and sine over 1024, each truncated toward zero. The landing check then holds the
 * destination inside the map, from 0 to the map's last unit along each axis; when the tile under it
 * is water (with AvoidWaterOnLanding) or blocked, a tile marked not placeable and nothing else
 * (with AvoidBlockedTilesOnLanding), the destination becomes the centre of the nearest tile within
 * five tiles each way that is neither, nearest by the approximate distance from the destination,
 * rows from the top and columns from the left, the first of equals kept. With no such tile the
 * destination stays where the pull starts. The duration is the cause's TimeExpression.
 * OnPullStartAction is scheduled on the unit with the cause as its cause, and a pull of no duration
 * lands at once.
 *
 * <p>Each update raises DISABLE_PHYSICAL_INTERACTIONS_WITH_OBJECTS on the unit for one step. A lock
 * lost by the cause, while the cause is in the battle, ends the pull as cut short; so does a unit
 * that has begun switching lanes, its pushback in flight stopped. Otherwise 50 ms more of the pull
 * have passed, and the unit is set at the start plus the way to the destination times the time
 * passed (at most the duration) over the duration, each axis truncating. With a peak height the arc
 * pushes a height of the peak times the sine of the time passed times 180 over the duration, over
 * 1024, with PeakHeightCap as its floor. Once the duration has passed the unit lands: set on the
 * destination, its route emptied, OnLandingAction scheduled on it with the cause as its cause, and
 * the run finishes. A pull cut short empties the route, schedules OnPullInterruptedAction the same
 * way and finishes, the unit left where it is.
 */
@Fidelity(
    status = FidelityStatus.TRACED,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled line for line on client 17.456.261206: the start's ends, the put-down, the"
            + " destination with its ring and landing check, the duration, the pull-start action,"
            + " each update's tag, lock and state checks, the step along the line and the arc's"
            + " height, the landing and the cut-short end. Held by the Barbarian King's pull"
            + " reference battles. A cause that has left the battle keeps the pull going with no"
            + " lock check, which no reference holds; a cause that is not in the battle as the"
            + " pull starts is refused.")
final class ArcPullRun extends ActionInstance {

  /** Milliseconds one update adds to the time passed. */
  private static final int STEP_MS = 50;

  /** How many tiles the landing check looks each way for a tile to land on. */
  private static final int SEARCH_TILES = 5;

  private final ArcPullToPosition row;
  private final CharacterEntity unit;

  /** The cause: the object that pulls (an area effect for the King's pull). */
  private final BattleEntity cause;

  /** What the cause's expressions read, which place the destination. */
  private final ActionBinding causeBinding;

  /** The cause's holder, the cause of the actions the pull schedules. */
  private final ActionHolder causeHolder;

  private int startX;
  private int startY;
  private int destX;
  private int destY;
  private int elapsed;
  private int duration;

  /**
   * @param row the pull
   * @param unit the unit it pulls
   * @param cause the object that pulls
   * @param causeBinding what the cause's expressions read
   * @param causeHolder the cause's holder
   */
  ArcPullRun(
      ArcPullToPosition row,
      CharacterEntity unit,
      BattleEntity cause,
      ActionBinding causeBinding,
      ActionHolder causeHolder) {
    super(row);
    this.row = row;
    this.unit = unit;
    this.cause = cause;
    this.causeBinding = causeBinding;
    this.causeHolder = causeHolder;
  }

  @Override
  protected void startListed(ActionHolder holder) {
    GridEntity view = unit.getView();
    if (!unit.hasMovementComponent() || view.getState() == GridEntityState.INGAME_PATHFIND) {
      finish();
      return;
    }
    if (causePresent() && !locked()) {
      finish();
      return;
    }
    // The put-down a knock's start gives: a unit in a jump, or dashing under a row with a jump
    // height, is set on the ground, asked to stand and its route emptied.
    if (BattleWorld.inTheAir(unit)) {
      view.setZ(0);
      unit.requestState(GridEntityState.STANDING);
      unit.resetRoute();
    }
    unit.getUnit().movement().stopPushback();
    startX = view.getX();
    startY = view.getY();
    destX = startX;
    destY = startY;
    ArcPullToPosition.Columns columns = row.columns();
    int place = 0;
    int count = 1;
    ActionContext context = context();
    if (context != null && columns.targetListKey() != 0) {
      List<Integer> listed = context.readObjects(false, columns.targetListKey());
      if (listed != null && !listed.isEmpty()) {
        int at = listed.indexOf(unit.getId());
        if (at >= 0) {
          place = at;
          count = listed.size();
        }
      }
    }
    int radius = read(columns.spreadRadiusExpression(), 0);
    int x = read(columns.xExpression(), startX);
    int y = read(columns.yExpression(), startY);
    if (radius >= 1 && count >= 2) {
      int angle = columns.spreadAngleShift() + (int) ((long) place * 360 / count);
      x += FixedMath.sine1024(angle + 90) * radius / 1024;
      y += FixedMath.sine1024(angle) * radius / 1024;
    }
    int[] landing = {x, y};
    if (landingCheck(landing)) {
      destX = landing[0];
      destY = landing[1];
    }
    duration = read(columns.timeExpression(), 0);
    schedule(columns.onPullStartAction());
    if (duration <= 0) {
      land();
    }
    unit.world()
        .getEvents()
        .arcPullStarted(unit, row.name(), startX, startY, destX, destY, duration);
  }

  @Override
  protected void update(ActionHolder holder) {
    unit.raiseWatched(unit.getView().getFlagBits().disablePhysical());
    if (causePresent() && !locked()) {
      cutShort();
      return;
    }
    if (unit.getView().getState() == GridEntityState.INGAME_PATHFIND) {
      unit.getUnit().movement().stopPushback();
      cutShort();
      return;
    }
    if (duration <= 0) {
      land();
      return;
    }
    elapsed += STEP_MS;
    int t = Math.min(elapsed, duration);
    GridEntity view = unit.getView();
    view.setX(startX + (int) ((long) (destX - startX) * t / duration));
    view.setY(startY + (int) ((long) (destY - startY) * t / duration));
    ArcPullToPosition.Columns columns = row.columns();
    if (columns.peakHeight() != 0) {
      int height =
          FixedMath.sine1024((int) ((long) t * 180 / duration)) * columns.peakHeight() / 1024;
      int floor = columns.peakHeightCap() > 0 ? columns.peakHeightCap() : view.getZ() + height;
      unit.pushHeight(height, floor);
    }
    unit.world().getEvents().arcPullStepped(unit, row.name(), t, view.getX(), view.getY());
    if (t >= duration) {
      land();
    }
  }

  /** Whether the cause is still in the battle's live list, whose lock the pull checks. */
  private boolean causePresent() {
    return unit.world().liveObject(cause.getId()) == cause;
  }

  /** Whether the cause holds the lock on the unit on the claim's channel. */
  private boolean locked() {
    return unit.world()
        .locks()
        .claim(cause.getId(), unit.getId(), ClaimLocksOnResolvedObjects.CHANNEL);
  }

  /** An expression of the row read in the cause's context, or a default for none. */
  private int read(String expression, int fallback) {
    if (expression == null) {
      return fallback;
    }
    return causeBinding.expression(expression).getAsInt();
  }

  /**
   * The landing check: the point held inside the map, then, on a tile the row avoids, moved to the
   * centre of the nearest tile within five each way it does not avoid.
   *
   * @param point the destination, changed in place
   * @return false when the point's tile is avoided and no tile nearby is not, the destination then
   *     left where the pull starts
   */
  private boolean landingCheck(int[] point) {
    TileMap map = unit.world().getTileMap();
    int lastX = map.width() * TileMap.CELL_UNITS - 1;
    int lastY = map.height() * TileMap.CELL_UNITS - 1;
    point[0] = point[0] > 0 ? Math.min(point[0], lastX) : 0;
    point[1] = point[1] > 0 ? Math.min(point[1], lastY) : 0;
    ArcPullToPosition.Columns columns = row.columns();
    if (!columns.avoidWater() && !columns.avoidBlocked()) {
      return true;
    }
    int col = point[0] / TileMap.CELL_UNITS;
    int row0 = point[1] / TileMap.CELL_UNITS;
    if (!avoided(map, col, row0)) {
      return true;
    }
    int best = Integer.MAX_VALUE;
    int bestX = 0;
    int bestY = 0;
    for (int dy = -SEARCH_TILES; dy <= SEARCH_TILES; dy++) {
      int r = row0 + dy;
      if (r < 0) {
        continue;
      }
      int centreY = r * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
      for (int dx = -SEARCH_TILES; dx <= SEARCH_TILES; dx++) {
        int c = col + dx;
        if (c < 0 || c >= map.width() || r >= map.height() || avoided(map, c, r)) {
          continue;
        }
        int centreX = c * TileMap.CELL_UNITS + TileMap.CELL_UNITS / 2;
        int distance = FixedMath.approxDistance(centreX - point[0], centreY - point[1]);
        if (distance < best) {
          best = distance;
          bestX = centreX;
          bestY = centreY;
        }
      }
    }
    if (best == Integer.MAX_VALUE) {
      return false;
    }
    point[0] = bestX;
    point[1] = bestY;
    return true;
  }

  /**
   * Whether the landing check avoids a tile: one outside the map, water under AvoidWaterOnLanding,
   * or blocked under AvoidBlockedTilesOnLanding, a blocked tile being one marked not placeable and
   * nothing else.
   */
  private boolean avoided(TileMap map, int col, int r) {
    if (!map.contains(col, r)) {
      return true;
    }
    ArcPullToPosition.Columns columns = row.columns();
    return (columns.avoidWater() && map.isWater(col, r))
        || (columns.avoidBlocked() && map.bits(col, r) == TileMap.NOT_PLACEABLE_BIT);
  }

  /** The landing: set on the destination, the route emptied, the landing action, the finish. */
  private void land() {
    unit.getView().setX(destX);
    unit.getView().setY(destY);
    unit.resetRoute();
    schedule(row.columns().onLandingAction());
    unit.world().getEvents().arcPullEnded(unit, row.name(), false);
    finish();
  }

  /** A pull cut short: the route emptied, the interruption's action, the finish. */
  private void cutShort() {
    unit.resetRoute();
    schedule(row.columns().onPullInterruptedAction());
    unit.world().getEvents().arcPullEnded(unit, row.name(), true);
    finish();
  }

  /**
   * Schedules a row on the unit, built for it, with the cause as its cause and the run's context.
   */
  private void schedule(String action) {
    if (action == null) {
      return;
    }
    BattleAction built = unit.world().getActions().build(action, unit.world().binding(unit));
    unit.actionHolder().schedule(built, ActionHolder.OWN_DELAY, false, causeHolder, context());
  }
}
