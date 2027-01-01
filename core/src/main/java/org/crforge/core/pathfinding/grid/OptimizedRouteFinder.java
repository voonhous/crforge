/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding.grid;

import java.util.Arrays;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * The route query written for speed. It must answer every question as {@link FaithfulRouteFinder}
 * does; where the two differ, this class is wrong and the faithful one is right.
 *
 * <p>It is not the place to change what the game does. A change to the route rule goes into the
 * traced classes the faithful finder calls, and this class is then made to follow, or removed.
 *
 * <p>Three things make it faster, none of which may change an answer:
 *
 * <ul>
 *   <li><b>Cell costs are kept.</b> The faithful search prices each cell it reads from the unit's
 *       cost lookup, anew for every search. A cell's cost depends only on the unit's state, lane
 *       and two water permissions, on the static cell map and on the building overlay, so the costs
 *       priced for one such unit are kept in a table and read again by the next search for a unit
 *       like it, for as long as the overlay stays the same ({@link CellGrid#overlayVersion()}). The
 *       costs themselves still come from {@link CellCostField#costLookup}, cell by cell, the first
 *       time a cell is read.
 *   <li><b>The search is written out for the standard settings.</b> It is the loop of {@link
 *       RouteSearch} with the settings the game runs fixed (open nodes refreshed, closed nodes
 *       never reopened, no budget, no accumulating heuristic), the same eight neighbours in the
 *       same order, the same step factors, the same heuristic and a heap that moves its nodes
 *       exactly as {@link RouteSearchHeap} does, so ties fall the same way. What differs is the
 *       bookkeeping only: the working arrays are not cleared between searches (a cell's entry
 *       counts only when it carries the number of the search in progress), and the heap keeps each
 *       node's position, so a refreshed node is found without a scan.
 *   <li><b>Routes are remembered.</b> A route depends only on the cost table, the start cell and
 *       the goal cell, so the last routes found are kept and handed out again, as copies, to a unit
 *       asking the same while the overlay stays the same.
 * </ul>
 *
 * <p>Whatever falls outside what the loop is written for is passed to the faithful finder: a start
 * or goal outside the map, a goal the unit may not enter (which the faithful query moves to a
 * nearby cell), an overlay whose content is not known, and search settings other than the standard
 * ones.
 *
 * <p>Everything kept belongs to this instance, which serves one battle's grid; a copied battle
 * carries a copy of it.
 *
 * <p>The approach is the one of crcore (https://github.com/Saulildo/crcore), a C++ port of crforge,
 * which showed what keeping the costs and the routes is worth.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Not written against the game: written to answer as FaithfulRouteFinder does, and held"
            + " to it on every route question of the reference battles, which run both and"
            + " refuse a difference, and on random questions by OptimizedRouteFinderTest. It is"
            + " as settled as the faithful finder and open where that one is open.")
public final class OptimizedRouteFinder implements RouteFinder {

  /** Whether the game's search settings are the ones this class's own loop is written for. */
  private static final boolean STANDARD_SEARCH =
      PathfindingGlobals.NEW_PATHFINDING_CODE
          && PathfindingGlobals.PATHFINDING_REFRESH_OPENNODES
          && !PathfindingGlobals.PATHFINDING_REOPEN_CLOSEDNODES;

  /** The most cells a grid may have for its routes to be remembered: a node fills sixteen bits. */
  private static final int MOST_CELLS = 1 << 16;

  /** Column step of each neighbour, in the order {@link RouteSearch} examines them. */
  private static final int[] STEP_COL = {0, 0, -1, 1, -1, -1, 1, 1};

  /** Row step of each neighbour, in the same order. */
  private static final int[] STEP_ROW = {-1, 1, 0, 0, -1, 1, 1, -1};

  /** Step factor of each neighbour: 10 for a cardinal step, 14 for a diagonal one. */
  private static final int[] STEP_FACTOR = {10, 10, 10, 10, 14, 14, 14, 14};

  /** A table entry for a cell not priced yet: never a cost, which is -1 or a positive weight. */
  private static final int UNPRICED = Integer.MIN_VALUE;

  /** In the low two bits of a cell's search entry: the cell is on the heap. */
  private static final int OPEN = 1;

  /** In the low two bits of a cell's search entry: the cell has been expanded. */
  private static final int CLOSED = 2;

  /** The search number at which the entries are cleared, so that no number is ever used twice. */
  private static final int LAST_SEARCH = (1 << 29) - 1;

  /** How many cost tables are kept, one for each kind of unit that searched last. */
  private static final int TABLES = 8;

  /** How many routes are remembered; a power of two. */
  private static final int MEMO_SLOTS = 64;

  /** The longest route that is remembered, in nodes. */
  private static final int MEMO_NODES = 48;

  /** How far a hash is shifted down to name one of the {@link #MEMO_SLOTS} routes. */
  private static final int MEMO_SHIFT = 32 - Integer.numberOfTrailingZeros(MEMO_SLOTS);

  /** Answers what the loop below is not written for. */
  private final RouteFinder faithful = new FaithfulRouteFinder();

  /** The grid everything kept here was worked out for. */
  private CellGrid grid;

  /** The cost weights everything kept here was worked out for. */
  private CellCosts costs;

  private int width;
  private int height;

  /** The node id step to each neighbour, in the neighbours' order. */
  private final int[] offsets = new int[8];

  // --- the cost tables -------------------------------------------------------------------------

  /** Each table's cell costs, row-major, {@link #UNPRICED} where no search has read the cell. */
  private final int[][] tables = new int[TABLES][];

  /** The unit state each table was priced for. */
  private final int[] tableState = new int[TABLES];

  /** The lane each table was priced for. */
  private final int[] tableLane = new int[TABLES];

  /** The two water permissions each table was priced for: bit 0 the first, bit 1 the alternate. */
  private final int[] tablePermissions = new int[TABLES];

  /** The overlay version each table's costs were priced under. */
  private final int[] tableVersion = new int[TABLES];

  /** A number naming each table's unit kind among the remembered routes; 0 for a table not used. */
  private final int[] tableId = new int[TABLES];

  /** When each table last served a search, by {@link #uses}. */
  private final int[] tableUsed = new int[TABLES];

  private int tableIds;
  private int uses;

  // --- the search's working arrays -------------------------------------------------------------

  /**
   * Each cell's entry for the search in progress: the search's number above its two low bits, which
   * say open or closed. An entry carrying another search's number means the cell is untouched.
   */
  private int[] visit;

  /** The node each visited cell was reached from; -1 ends the chain. */
  private int[] parents;

  /** The cost accumulated from the start to each visited cell. */
  private int[] carried;

  /** Where each open cell sits in the heap. */
  private int[] heapPosition;

  /** The heap's nodes, ordered as {@link RouteSearchHeap} orders them. */
  private int[] heapNodes = new int[64];

  /** The priority of the node in each heap position. */
  private int[] heapKeys = new int[64];

  private int heapSize;
  private int searchNumber;

  // --- the remembered routes -------------------------------------------------------------------

  /** What each remembered route answers: table id, start node and goal node; 0 for none. */
  private final long[] memoKey = new long[MEMO_SLOTS];

  /** The overlay version each remembered route was found under. */
  private final int[] memoVersion = new int[MEMO_SLOTS];

  /** Each remembered route's length in nodes. */
  private final int[] memoLength = new int[MEMO_SLOTS];

  /**
   * Each remembered route's nodes, goal first, {@link #MEMO_NODES} entries a route. A node fills
   * sixteen bits ({@link #MOST_CELLS}), which keeps what a copied battle carries small.
   */
  private final char[] memoNodes = new char[MEMO_SLOTS * MEMO_NODES];

  @Override
  public Route route(
      CellGrid grid,
      CellCosts costs,
      int state,
      int lane,
      boolean waterPermission,
      boolean alternateWaterPermission,
      int startCol,
      int startRow,
      int goalCol,
      int goalRow,
      int adjust) {
    int version = grid.overlayVersion();
    int cells = grid.getWidth() * grid.getHeight();
    if (!STANDARD_SEARCH
        || version == CellGrid.OVERLAY_UNKNOWN
        || cells > MOST_CELLS
        || startCol < 0
        || startRow < 0
        || startCol >= grid.getWidth()
        || startRow >= grid.getHeight()
        || goalCol < 0
        || goalRow < 0
        || goalCol >= grid.getWidth()
        || goalRow >= grid.getHeight()) {
      return faithful.route(
          grid,
          costs,
          state,
          lane,
          waterPermission,
          alternateWaterPermission,
          startCol,
          startRow,
          goalCol,
          goalRow,
          adjust);
    }
    if (grid != this.grid || (costs != this.costs && !costs.equals(this.costs))) {
      startOver(grid, costs);
    }
    int permissions = (waterPermission ? 1 : 0) | (alternateWaterPermission ? 2 : 0);
    int slot = table(state, lane, permissions, version);
    int start = startRow * width + startCol;
    int goal = goalRow * width + goalCol;

    long key = ((long) tableId[slot] << 32) | ((long) start << 16) | goal;
    int memo =
        ((start * 0x9E3779B1) ^ (goal * 0x85EBCA6B) ^ (tableId[slot] * 0xC2B2AE35)) >>> MEMO_SHIFT;
    if (memoKey[memo] == key && memoVersion[memo] == version) {
      int length = memoLength[memo];
      Route kept = new Route(length);
      for (int i = 0, from = memo * MEMO_NODES; i < length; i++) {
        kept.add(memoNodes[from + i]);
      }
      return kept;
    }

    int[] table = tables[slot];
    CellCostLookup lookup =
        CellCostField.costLookup(
            grid, costs, state, lane, waterPermission, alternateWaterPermission);
    int goalCost = table[goal];
    if (goalCost == UNPRICED) {
      goalCost = lookup.cost(goalCol, goalRow);
      table[goal] = goalCost;
    }
    if (goalCost == -1) {
      // The faithful query moves such a goal to the nearest cell the unit may enter.
      return faithful.route(
          grid,
          costs,
          state,
          lane,
          waterPermission,
          alternateWaterPermission,
          startCol,
          startRow,
          goalCol,
          goalRow,
          adjust);
    }

    Route found = search(table, lookup, start, goal);
    int length = found.size();
    if (length <= MEMO_NODES) {
      memoKey[memo] = key;
      memoVersion[memo] = version;
      memoLength[memo] = length;
      for (int i = 0, to = memo * MEMO_NODES; i < length; i++) {
        memoNodes[to + i] = (char) found.get(i);
      }
    }
    return found;
  }

  /** Forgets everything kept and makes the working arrays ready for another grid or weights. */
  private void startOver(CellGrid grid, CellCosts costs) {
    this.grid = grid;
    this.costs = costs;
    width = grid.getWidth();
    height = grid.getHeight();
    int cells = width * height;
    for (int k = 0; k < offsets.length; k++) {
      offsets[k] = STEP_ROW[k] * width + STEP_COL[k];
    }
    Arrays.fill(tableId, 0);
    Arrays.fill(tableUsed, 0);
    Arrays.fill(memoKey, 0L);
    if (visit == null || visit.length != cells) {
      visit = new int[cells];
      parents = new int[cells];
      carried = new int[cells];
      heapPosition = new int[cells];
    } else {
      Arrays.fill(visit, 0);
    }
    searchNumber = 0;
  }

  /**
   * The cost table of one kind of unit, its costs priced under the given overlay version: the one
   * kept for the kind when there is one, emptied first if it was priced under another version, and
   * otherwise the table that served a search longest ago, taken over.
   */
  private int table(int state, int lane, int permissions, int version) {
    int oldest = 0;
    for (int i = 0; i < TABLES; i++) {
      if (tableId[i] != 0
          && tableState[i] == state
          && tableLane[i] == lane
          && tablePermissions[i] == permissions) {
        if (tableVersion[i] != version) {
          Arrays.fill(tables[i], UNPRICED);
          tableVersion[i] = version;
        }
        tableUsed[i] = ++uses;
        return i;
      }
      if (tableUsed[i] < tableUsed[oldest]) {
        oldest = i;
      }
    }
    if (tables[oldest] == null || tables[oldest].length != width * height) {
      tables[oldest] = new int[width * height];
    }
    Arrays.fill(tables[oldest], UNPRICED);
    tableState[oldest] = state;
    tableLane[oldest] = lane;
    tablePermissions[oldest] = permissions;
    tableVersion[oldest] = version;
    // A new id, so that no route remembered for the kind this table held before answers for it.
    tableId[oldest] = ++tableIds;
    tableUsed[oldest] = ++uses;
    return oldest;
  }

  /**
   * The search of {@link RouteSearch} for the standard settings, over a cost table that is filled
   * in as cells are read.
   *
   * <p>As there: the start is expanded before it is closed, a node taken off the heap is expanded
   * before the test for a closed goal, and the route is walked back from the goal along the
   * parents, goal first and without the start.
   */
  private Route search(int[] table, CellCostLookup lookup, int start, int goal) {
    if (searchNumber == LAST_SEARCH) {
      Arrays.fill(visit, 0);
      searchNumber = 0;
    }
    searchNumber++;
    int closed = (searchNumber << 2) | CLOSED;
    int goalCol = goal % width;
    int goalRow = goal / width;
    parents[start] = -1;
    parents[goal] = -1;
    carried[start] = 0;
    heapSize = 0;

    expand(start, table, lookup, goalCol, goalRow);
    visit[start] = closed;
    if (heapSize == 0) {
      // Nothing around the start could be entered: the start is the whole route.
      return Route.of(start);
    }
    while (heapSize > 0) {
      int node = pop();
      visit[node] = closed;
      expand(node, table, lookup, goalCol, goalRow);
      if (visit[goal] == closed) {
        break;
      }
    }

    Route route = new Route();
    int node = goal;
    while (parents[node] != -1) {
      route.add(node);
      node = parents[node];
      if (route.size() > visit.length) {
        throw new IllegalStateException("Route search produced a cycle of parents");
      }
    }
    return route;
  }

  /** Offers every neighbour of a node a way in through that node. */
  private void expand(int node, int[] table, CellCostLookup lookup, int goalCol, int goalRow) {
    int col = node % width;
    int row = node / width;
    int open = (searchNumber << 2) | OPEN;
    int closed = (searchNumber << 2) | CLOSED;
    int base = carried[node];
    // A node off the map's edge has all eight neighbours, so none of them needs a bounds test.
    boolean inner = col > 0 && row > 0 && col < width - 1 && row < height - 1;
    for (int k = 0; k < 8; k++) {
      int nextCol = col + STEP_COL[k];
      int nextRow = row + STEP_ROW[k];
      if (!inner && (nextCol < 0 || nextCol >= width || nextRow < 0 || nextRow >= height)) {
        continue;
      }
      int target = node + offsets[k];
      int cost = table[target];
      if (cost == UNPRICED) {
        cost = lookup.cost(nextCol, nextRow);
        table[target] = cost;
      }
      if (cost == -1) {
        continue;
      }
      int entry = visit[target];
      if (entry == closed) {
        continue;
      }
      int accumulated = base + cost * STEP_FACTOR[k];
      int estimate =
          accumulated
              + PathfindingGlobals.PATHFINDING_DEFAULTHEURISTIC_COST
                  * RouteSearch.heuristic(
                      goalCol - nextCol,
                      goalRow - nextRow,
                      PathfindingGlobals.PATHFINDING_HEURISTIC_METHOD,
                      false);
      if (entry == open) {
        // An open node takes a cheaper way in and moves up the heap from where it sits.
        int position = heapPosition[target];
        if (estimate >= heapKeys[position]) {
          continue;
        }
        parents[target] = node;
        carried[target] = accumulated;
        heapKeys[position] = estimate;
        siftUp(position);
      } else {
        parents[target] = node;
        carried[target] = accumulated;
        visit[target] = open;
        add(target, estimate);
      }
    }
  }

  /** Appends a node to the heap and moves it up to its place. */
  private void add(int node, int key) {
    if (heapSize == heapNodes.length) {
      heapNodes = Arrays.copyOf(heapNodes, heapSize * 2);
      heapKeys = Arrays.copyOf(heapKeys, heapSize * 2);
    }
    heapNodes[heapSize] = node;
    heapKeys[heapSize] = key;
    heapPosition[node] = heapSize;
    siftUp(heapSize++);
  }

  /**
   * Moves the node at a heap position up while it is strictly cheaper than its parent, so that
   * equal priorities keep the order they arrived in.
   */
  private void siftUp(int index) {
    int i = index;
    while (i > 0) {
      int parent = (i - 1) / 2;
      if (heapKeys[i] >= heapKeys[parent]) {
        break;
      }
      swap(i, parent);
      i = parent;
    }
  }

  /**
   * Removes and returns the node with the lowest priority: the last node goes to the root and sinks
   * until neither child is strictly cheaper, the right child looked at before the left.
   */
  private int pop() {
    int top = heapNodes[0];
    heapSize--;
    if (heapSize > 0) {
      heapNodes[0] = heapNodes[heapSize];
      heapKeys[0] = heapKeys[heapSize];
      heapPosition[heapNodes[0]] = 0;
      int i = 0;
      while (true) {
        int best = i;
        int right = 2 * i + 2;
        int left = 2 * i + 1;
        if (right < heapSize && heapKeys[best] > heapKeys[right]) {
          best = right;
        }
        if (left < heapSize && heapKeys[best] > heapKeys[left]) {
          best = left;
        }
        if (best == i) {
          break;
        }
        swap(i, best);
        i = best;
      }
    }
    return top;
  }

  /** Exchanges the nodes of two heap positions, with their priorities and recorded positions. */
  private void swap(int a, int b) {
    int node = heapNodes[a];
    int key = heapKeys[a];
    heapNodes[a] = heapNodes[b];
    heapKeys[a] = heapKeys[b];
    heapNodes[b] = node;
    heapKeys[b] = key;
    heapPosition[heapNodes[a]] = a;
    heapPosition[node] = b;
  }
}
