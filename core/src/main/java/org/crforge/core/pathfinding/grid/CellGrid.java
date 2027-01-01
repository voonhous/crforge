/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import lombok.Getter;
import lombok.Setter;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * Per-match routing state of one arena: the static cell map together with the dynamic cost overlay
 * that buildings stamp into.
 *
 * <p>This is a plain data holder. The overlay builder writes {@link #getCurrent()}, {@link
 * #getFootprints()}, {@link #getHash()}, {@link #getChanged()} and {@link #getActive()}; the cell
 * tests, route preparation and the grid move read them. No routing rule lives here.
 *
 * <p>Two overlays are kept. {@code current} is the one being built or just built for this tick and
 * {@code previous} is the one from the tick before; route preparation compares them to decide
 * whether a cached route is still good. {@link #swap()} performs the end-of-tick rotation.
 *
 * <p>{@code hash} and {@code changed} hold one entry per side (0 and 1): the hash summarises which
 * occluding entities of that side were stamped, and the changed flag says whether that hash differs
 * from the previous build's. {@code changeFlags} is the copy of {@code changed} taken once the
 * build is finished, which is what readers during the tick see.
 *
 * <p>Overlay arrays are row-major with one entry per cell, so a cell's slot is {@code row * width +
 * column}, the same id space routes use.
 *
 * <p>{@link #overlayVersion()} numbers the content of the current overlay, so that an answer worked
 * out from the overlay can be kept for as long as the overlay stays the same. It is bookkeeping
 * beside the overlay and changes nothing the overlay's readers see.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_16_402_17,
    note =
        "Settled: the overlay's two buffers and their rotation, the per-side hash and change"
            + " flags. Not checked against a recorded battle: a tick on which the set of"
            + " occluders actually changes.")
public final class CellGrid {

  /** One entry per side of the match. */
  private static final int SIDES = 2;

  /**
   * What {@link #overlayVersion()} answers while the content of the current overlay is not known.
   */
  public static final int OVERLAY_UNKNOWN = -1;

  /** The arena's static cell map. */
  @Getter private final TileMap tileMap;

  /** Number of columns, taken from the tile map. */
  @Getter private final int width;

  /** Number of rows, taken from the tile map. */
  @Getter private final int height;

  /** Whether buildings stamp their footprints into the overlay at all. */
  @Getter private final boolean dynamicOcclusionsEnabled;

  /** Overlay cost stamped over the cells a building occupies. */
  @Getter private final int buildingCost;

  /** Overlay cost of each cell for the current tick, row-major. */
  @Getter @Setter private int[] current;

  /** Overlay cost of each cell for the previous tick, row-major. */
  @Getter @Setter private int[] previous;

  /** Per-side summary of the occluding entities stamped by the last build. */
  @Getter @Setter private int[] hash;

  /** Per-side flag saying whether that side's hash differs from the previous build's. */
  @Getter @Setter private int[] changed;

  /** Copy of {@link #changed} taken once the build finished, read during the rest of the tick. */
  @Getter @Setter private int[] changeFlags;

  /** Packed footprints stamped by the last build, one per occluding entity that fitted the grid. */
  @Getter @Setter private List<Integer> footprints;

  /**
   * Counter the overlay builder resets to zero at the start of every build that stamps footprints.
   * Nothing on the build path increments it, so its exact role is not established; it is kept so
   * the builder can reproduce the reset.
   */
  @Getter @Setter private int footprintCounter;

  /** 1 once a build with occlusions enabled has run this tick, 0 otherwise. */
  @Getter @Setter private int active;

  /**
   * The route search's working arrays for this arena, reused by every search the battle runs, one
   * at a time.
   */
  @Getter private final RouteSearch.Buffers searchBuffers = new RouteSearch.Buffers();

  /**
   * How many finished builds left the overlay different from the finished build before: the number
   * {@link #overlayVersion()} answers while the overlay is known.
   */
  private int overlayVersion;

  /** Whether the current overlay is still the one the last finished build left. */
  private boolean overlayKnown;

  /**
   * Every box stamped since the current overlay was last all zero, two entries a box: its packed
   * cell bounds and the cost stamped. Together they decide the overlay's whole content.
   */
  private int[] stamps = new int[16];

  /** How many entries of {@link #stamps} are in use. */
  private int stampCount;

  /** The entries of {@link #stamps} as the last finished build left them. */
  private int[] builtStamps = new int[0];

  /** {@link #active} as the last finished build left it. */
  private int builtActive;

  /**
   * Creates a grid over the given cell map with zeroed overlays, no footprints and an inactive
   * build.
   *
   * @param tileMap the arena's static cell map
   * @param dynamicOcclusions whether buildings stamp footprints into the overlay
   * @param buildingCost overlay cost stamped over a building's cells
   */
  public CellGrid(TileMap tileMap, boolean dynamicOcclusions, int buildingCost) {
    this.tileMap = tileMap;
    this.width = tileMap.width();
    this.height = tileMap.height();
    this.dynamicOcclusionsEnabled = dynamicOcclusions;
    this.buildingCost = buildingCost;
    this.current = new int[width * height];
    this.previous = new int[width * height];
    this.hash = new int[SIDES];
    this.changed = new int[SIDES];
    this.changeFlags = new int[SIDES];
    this.footprints = new ArrayList<>();
    this.footprintCounter = 0;
    this.active = 0;
  }

  /** {@link #isDynamicOcclusionsEnabled()} as the 0 or 1 the overlay tests compare against. */
  public int dynamicEnabled() {
    return dynamicOcclusionsEnabled ? 1 : 0;
  }

  /** Routing flag word of a cell, from the static cell map. */
  public int tiles(int col, int row) {
    return tileMap.bits(col, row);
  }

  /** 1 when a cell is water, 0 otherwise. */
  public int water(int col, int row) {
    return (tileMap.bits(col, row) >> 5) & 1;
  }

  /** Row-major cell id of a column and row. */
  public int index(int col, int row) {
    return row * width + col;
  }

  /**
   * Rotates the overlays at the end of a tick: the overlay just built becomes the previous one and
   * the older one, zeroed, becomes the current overlay, ready for the next build. The two arrays
   * are reused tick after tick, so the rotation allocates nothing; a reader that keeps an overlay
   * past the next rotation sees it cleared.
   */
  public void swap() {
    int[] older = previous;
    previous = current;
    Arrays.fill(older, 0);
    current = older;
    stampCount = 0;
    overlayKnown = false;
  }

  /**
   * A number for the content of the current overlay together with {@link #getActive()}, for a
   * reader that keeps answers worked out from them: while two calls answer the same number, other
   * than {@link #OVERLAY_UNKNOWN}, every cell of the overlay and the active flag are the same for
   * both. A number is never given to two different contents.
   *
   * <p>The number is known from the end of a build until the overlay is next written: it is {@link
   * #OVERLAY_UNKNOWN} after a rotation until the next build finishes, and after a box stamped
   * outside a build. A build that stamps the boxes the build before it stamped, at the same costs
   * and in the same order, keeps the number; any other build takes a new one.
   *
   * <p>It follows the writes made through {@link FootprintOverlay} and {@link #swap()}, which are
   * the only ones a battle makes. A cell written straight into {@link #getCurrent()} is not seen.
   */
  public int overlayVersion() {
    return overlayKnown ? overlayVersion : OVERLAY_UNKNOWN;
  }

  /**
   * Notes one box stamped into the current overlay. The overlay builder calls it for every box it
   * records, whether or not the box covers a cell.
   *
   * @param packed the box's packed cell bounds
   * @param cost the cost stamped into its cells
   */
  public void overlayStamped(int packed, int cost) {
    if (stampCount + 2 > stamps.length) {
      stamps = Arrays.copyOf(stamps, stamps.length * 2);
    }
    stamps[stampCount++] = packed;
    stamps[stampCount++] = cost;
    overlayKnown = false;
  }

  /**
   * Notes that a build of the overlay has finished, which makes {@link #overlayVersion()} known
   * again: the same number as after the build before when the boxes stamped since the overlay was
   * last all zero, their costs and the active flag are what that build left, a new number
   * otherwise.
   */
  public void overlayBuilt() {
    boolean same =
        active == builtActive
            && stampCount == builtStamps.length
            && Arrays.equals(stamps, 0, stampCount, builtStamps, 0, stampCount);
    if (!same) {
      overlayVersion++;
      builtStamps = Arrays.copyOf(stamps, stampCount);
      builtActive = active;
    }
    overlayKnown = true;
  }
}
