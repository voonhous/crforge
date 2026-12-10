/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.deploy;

import java.util.ArrayList;
import java.util.List;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.unit.UnitData;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.grid.LaneAssignment;
import org.crforge.core.pathfinding.grid.TileMap;

/**
 * One card play worked out before anything is created: whether it is refused, where it lands, and
 * where, in which lane and in which state each of its units starts.
 *
 * <p>In the order the play runs: the map check on the raw point; the placement search over the
 * deploy mask; the column the placed point's units may stand in along the arena's length, from the
 * same mask built as if the card could not be placed on buildings; then, unit by unit in creation
 * order, the formation offset around the placed point - or, for a character of the card's list, its
 * own offset - the length clamped into the column unless the unit flies, the creation inset of 250
 * from every edge, the lane of the unit's own position with the placed point as the reference, and
 * whether it starts deploying or waits its turn.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "Settled: the order of the steps, the column interval and its two parities, the formation"
            + " radius chosen from the card, then the unit's spawn radius, then its collision"
            + " radius, the clamp into the column, the creation inset, the unit's lane from its"
            + " own position with the placed point as the reference, and its start; a spell card"
            + " placed with no unit, its point handed to the cast; a building card placed as a"
            + " troop card is, its unit a building; a card's list of characters after its groups,"
            + " each at its own offset, the bottom side's negated, the top side's across the"
            + " width on the right half when the card mirrors it; the first unit's radius, angle"
            + " shift and deploy time for every index. Not modelled: the elixir and the other"
            + " gates before the map check. A card whose first row tunnels hands its units to the"
            + " tunnel in place of a start, held by the reference battle card_Miner.")
public final class CardPlacement {

  /** How far from every edge of the arena a unit is created. */
  public static final int CREATION_INSET = 250;

  private CardPlacement() {
    // Utility class
  }

  /**
   * One unit of a placed card.
   *
   * @param index its place in the formation
   * @param unit its columns
   * @param dx its formation offset along the width
   * @param dy its formation offset along the length
   * @param x where it is created
   * @param y where it is created
   * @param lane its lane
   * @param start whether it deploys at once or waits, and how long; null for a unit that tunnels
   *     from its king tower, which has no start of its own
   */
  public record Unit(
      int index, UnitData unit, int dx, int dy, int x, int y, int lane, InitialDelay start) {

    /** True for a unit handed to its tunnel from its king tower in place of a start. */
    public boolean tunnels() {
      return start == null;
    }
  }

  /**
   * What a play came to.
   *
   * @param code 0 when placed, otherwise the command's refusal code
   * @param x the placed point, when placed
   * @param y the placed point, when placed
   * @param interval the column along the length the units are clamped into, or null for none
   * @param originLane the lane of the placed point
   * @param units the units in creation order; empty when refused
   */
  public record Result(int code, int x, int y, int[] interval, int originLane, List<Unit> units) {

    public boolean placed() {
      return code == 0;
    }
  }

  /** The command's code when no legal tile is found. */
  public static final int NO_POSITION = 0x17;

  /**
   * Works a play out.
   *
   * @param tileMap the arena's map
   * @param card the card
   * @param x requested x
   * @param y requested y
   * @param side the placing side
   * @param entities the battle's characters, the live list then the queued ones
   * @param symmetricalSnap whether the symmetrical snap applies
   * @param laneSequence whether the formation's lane sequence applies
   */
  public static Result place(
      TileMap tileMap,
      DeployCard card,
      int x,
      int y,
      int side,
      List<MaskEntity> entities,
      boolean symmetricalSnap,
      boolean laneSequence) {
    return place(tileMap, card, x, y, side, entities, symmetricalSnap, laneSequence, false);
  }

  /**
   * A placement with client 17's list mirroring rule: a mirrored list turns X by the lane alone.
   * Earlier clients always turn the bottom side's X, regardless of the lane.
   */
  public static Result place(
      TileMap tileMap,
      DeployCard card,
      int x,
      int y,
      int side,
      List<MaskEntity> entities,
      boolean symmetricalSnap,
      boolean laneSequence,
      boolean laneMirroredList) {
    int code = MapCheck.check(tileMap, card, x, y);
    if (code != MapCheck.OK) {
      return new Result(code, 0, 0, null, 0, List.of());
    }
    int[] placed = search(tileMap, card, x, y, side, entities, symmetricalSnap);
    if (placed == null) {
      return new Result(NO_POSITION, 0, 0, null, 0, List.of());
    }
    int px = placed[0];
    int py = placed[1];
    int w = tileMap.width();
    int h = tileMap.height();
    if (card.spell()) {
      // A spell places no unit: the cast takes the placed point.
      return new Result(0, px, py, null, 0, List.of());
    }
    // The column is read from the mask built as if the card could not be placed on buildings.
    DeployCard offBuildings =
        new DeployCard(
            card.name(),
            card.unit(),
            card.count(),
            card.secondary(),
            card.secondaryCount(),
            card.summonRadius(),
            card.summonWidth(),
            card.summonDeployDelayMs(),
            card.summonDeployDelaySecondMs(),
            card.canDeployOnEnemySide(),
            false,
            card.canPlaceOnWater(),
            card.fullLaneDeploy(),
            card.touchdownLimitedDeploy(),
            card.deployWTileMargin(),
            0,
            0,
            card.projectile(),
            card.areaEffect(),
            card.searchUnit(),
            card.spellAsDeploy(),
            card.radius(),
            card.multipleProjectiles(),
            card.projectileWaves(),
            card.projectileWaveIntervalMs(),
            card.projectileIntervalMs(),
            card.listed(),
            card.listOffsetsXMirrored(),
            card.group(),
            card.onExecuteAction(),
            card.namesCharacter());
    int[] interval =
        columnInterval(
            PlacementSearch.mask(tileMap, offBuildings, side, entities),
            w >> 1,
            h >> 1,
            px,
            side,
            h);
    int originLane = LaneAssignment.lane(tileMap, px, py, -1, 0);
    boolean firstIsBuilding = card.unit().building();
    // The construction reads the card's first row for every index: the formation's radius and
    // angle shift, the deploy time of the delay selection, and whether its units tunnel - each is
    // then handed to its tunnel from its king tower in place of the delay selection, as the Miner
    // and the Goblin Drill's dig are.
    UnitData first = card.unitAt(0);
    boolean tunnels = first.spawnPathfindSpeed() != 0;
    int groups = card.primaryCount() + card.secondaryTotal();
    List<Unit> units = new ArrayList<>();
    for (int k = 0; k < card.total(); k++) {
      UnitData unit = card.unitAt(k);
      int[] offset;
      if (k < groups) {
        int radius =
            card.summonRadius() != 0
                ? card.summonRadius()
                : first.spawnRadius() != 0 ? first.spawnRadius() : first.collisionRadius();
        // The formation is handed the second count as the row sets it, with or without its unit.
        offset =
            Formation.offset(
                k,
                card.count(),
                radius,
                card.summonWidth(),
                (side & 1) == 0 ? 1 : 0,
                originLane,
                first.spawnAngleShift(),
                card.secondaryCount(),
                true,
                laneSequence);
      } else {
        offset =
            listOffset(
                card.listed().get(k - groups),
                card.listOffsetsXMirrored(),
                side,
                px,
                w,
                laneMirroredList);
      }
      int ux = px + offset[0];
      int uy = py + offset[1];
      if (interval != null && unit.flyingHeight() <= 0) {
        uy = uy > interval[0] ? Math.min(uy, interval[1]) : interval[0];
      }
      int cx = Math.min(Math.max(ux, CREATION_INSET), w * 500 - CREATION_INSET);
      int cy = Math.min(Math.max(uy, CREATION_INSET), h * 500 - CREATION_INSET);
      int lane = LaneAssignment.lane(tileMap, cx, cy, px, card.fullLaneDeploy() ? 1 : 0);
      if (lane <= 0) {
        lane = originLane;
      }
      InitialDelay start =
          tunnels
              ? null
              : InitialDelay.select(
                  k,
                  card.count(),
                  first.deployTimeMs(),
                  card.summonDeployDelayMs(),
                  card.summonDeployDelaySecondMs(),
                  firstIsBuilding,
                  k < groups ? 0 : card.listed().get(k - groups).delayMs());
      units.add(new Unit(k, unit, offset[0], offset[1], cx, cy, lane, start));
    }
    return new Result(0, px, py, interval, originLane, units);
  }

  /**
   * The placement search of a play alone, with no map check before it: the deploy mask of the
   * placing side over the battle's characters, then the nearest legal tile around the requested
   * point ({@link PlacementSearch#find}). {@link #place} runs it after the map check; a player's
   * screen runs it on the point a card is dropped on and sends the tile it finds.
   *
   * @param tileMap the arena's map
   * @param card the card
   * @param x requested x
   * @param y requested y
   * @param side the placing side
   * @param entities the battle's characters, the live list then the queued ones
   * @param symmetricalSnap whether the symmetrical snap applies
   * @return the point found, or null when no legal tile is found
   */
  public static int[] search(
      TileMap tileMap,
      DeployCard card,
      int x,
      int y,
      int side,
      List<MaskEntity> entities,
      boolean symmetricalSnap) {
    boolean[] mask = PlacementSearch.mask(tileMap, card, side, entities);
    return PlacementSearch.find(tileMap, card, x, y, side, mask, symmetricalSnap);
  }

  /**
   * A listed character's offset from the placed point: the bottom side's play negates both, and the
   * top side's negates the one across the width when the card mirrors it and the placed point
   * stands on the right half of the arena, from its middle on.
   */
  static int[] listOffset(
      DeployCard.Listed listed, boolean mirrored, int side, int x, int widthCells) {
    return listOffset(listed, mirrored, side, x, widthCells, false);
  }

  static int[] listOffset(
      DeployCard.Listed listed,
      boolean mirrored,
      int side,
      int x,
      int widthCells,
      boolean laneMirroredList) {
    boolean bottom = (side & 1) == 0;
    // 17.456 selects the right lane when mirrored,
    // otherwise bottom. In 16 the two flags were combined with OR.
    boolean turnX =
        laneMirroredList && mirrored
            ? x >= widthCells * 250
            : bottom || mirrored && x >= widthCells * 250;
    return new int[] {
      turnX ? -listed.offsetX() : listed.offsetX(), bottom ? -listed.offsetY() : listed.offsetY()
    };
  }

  /**
   * The column along the length the placed point's units may stand in: over the open rows of the
   * point's tile column, from the lowest to the highest, the top side's shifted half a tile. None
   * when no row is open or the span is a quarter of the map's cells or more.
   */
  static int[] columnInterval(
      boolean[] mask, int stride, int rows, int x, int side, int heightCells) {
    int col = (x / 500) >> 1;
    boolean odd = (side & 1) != 0;
    int lo = Integer.MAX_VALUE;
    int hi = Integer.MIN_VALUE;
    boolean found = false;
    for (int r = 0; r < rows; r++) {
      if (mask[r * stride + col]) {
        lo = Math.min(lo, r * 1000 + (odd ? 500 : 0));
        hi = Math.max(hi, r * 1000 + (odd ? 0 : 500));
        found = true;
      }
    }
    if (odd) {
      lo -= 1;
    }
    if (!found || hi - lo >= heightCells * 250) {
      return null;
    }
    return new int[] {lo, hi};
  }
}
