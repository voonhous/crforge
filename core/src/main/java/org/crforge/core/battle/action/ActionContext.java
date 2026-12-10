/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.action;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;

/**
 * The context a chain of actions shares: two boards of integer values, each value under a key, the
 * main board and the scratch board. A group whose row sets ContextMode makes one, or hands on the
 * one it was scheduled with, and the actions it schedules carry it on: through their queue entry,
 * their start and their run, to the actions they schedule in turn. Actions write values into it and
 * an expression reads them back by key, {@code as_int(#key, default)}.
 *
 * <p>A key is the 32-bit FNV-1a hash of its name, the same for a row's key column and for an
 * expression's {@code #name}; a key of hash 0 stands for no key. A read looks in the main board
 * first and then in the scratch board.
 *
 * <p>A board also keeps lists of object ids, each under a key apart from the integers: a lock claim
 * appends the objects it claimed to one, and an action run on the objects in the context reads it
 * back (the Barbarian King's pull). As an object leaves the battle its id is taken out of every
 * list of the main board ({@link #objectLeft}), so a list holds only objects still in the battle.
 *
 * <p>The game keeps contexts in a pool, counts who holds each, and empties both boards as the last
 * holder lets one go; a context made afresh for each group that creates one, and kept for as long
 * as anything refers to it, is the same to every read.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled: the two boards, the key as the FNV-1a hash of its name, the read in the main"
            + " board then the scratch board, and a board's lists of object ids, emptied or kept"
            + " by their writer and appended to in order; a leaving object's id taken out of every"
            + " list of the main board, read from the build's leave notice and held by the"
            + " Barbarian King's pull reference battles where a claimed unit dies before the pull"
            + " starts (the ring then counts it out). A context emptied when its last holder"
            + " lets it go behaves as one made afresh, so the pool is left out. Not modelled:"
            + " values of any other type than an integer or a list of object ids, which no row of"
            + " the battle writes; the same leave notice empties the whole scratch board, which is"
            + " left as it is here (the scratch board's object lists are refused where a row would"
            + " read them).")
public final class ActionContext {

  /** The FNV-1a offset basis. */
  private static final int FNV_OFFSET = 0x811c9dc5;

  /** The FNV-1a prime. */
  private static final int FNV_PRIME = 0x01000193;

  private final Map<Integer, Integer> main = new HashMap<>();
  private final Map<Integer, Integer> scratch = new HashMap<>();
  private final Map<Integer, List<Integer>> mainObjects = new HashMap<>();
  private final Map<Integer, List<Integer>> scratchObjects = new HashMap<>();

  /**
   * The key of a name: its 32-bit FNV-1a hash over its bytes.
   *
   * @param name the key's name, without the {@code #} an expression writes before it
   */
  public static int key(String name) {
    int hash = FNV_OFFSET;
    for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
      hash = (hash ^ (b & 0xff)) * FNV_PRIME;
    }
    return hash;
  }

  /**
   * Writes a value under a key, replacing what the key held.
   *
   * @param toScratch true for the scratch board, false for the main board
   * @param key the key
   * @param value the value
   */
  public void write(boolean toScratch, int key, int value) {
    (toScratch ? scratch : main).put(key, value);
  }

  /**
   * The value under a key in one board alone, or null.
   *
   * @param fromScratch true for the scratch board, false for the main board
   * @param key the key
   */
  public Integer readBoard(boolean fromScratch, int key) {
    return (fromScratch ? scratch : main).get(key);
  }

  /**
   * The value under a key: the main board's, else the scratch board's, else null.
   *
   * @param key the key
   */
  public Integer read(int key) {
    Integer value = main.get(key);
    return value != null ? value : scratch.get(key);
  }

  /**
   * The list of object ids under a key in one board, made empty when the key has none: emptied
   * first when asked, else kept as it is.
   *
   * @param toScratch true for the scratch board, false for the main board
   * @param key the key
   * @param empty true to empty a list the key already holds
   */
  public List<Integer> objectList(boolean toScratch, int key, boolean empty) {
    List<Integer> list =
        (toScratch ? scratchObjects : mainObjects).computeIfAbsent(key, k -> new ArrayList<>());
    if (empty) {
      list.clear();
    }
    return list;
  }

  /**
   * An object left the battle: its id is taken out of every list of object ids of the main board,
   * every time it appears, the order of the rest kept.
   *
   * @param id the id of the object that left
   */
  public void objectLeft(int id) {
    for (List<Integer> list : mainObjects.values()) {
      list.removeIf(listed -> listed == id);
    }
  }

  /**
   * The list of object ids under a key in one board, or null when the key holds none. The caller
   * must not change it.
   *
   * @param fromScratch true for the scratch board, false for the main board
   * @param key the key
   */
  public List<Integer> readObjects(boolean fromScratch, int key) {
    return (fromScratch ? scratchObjects : mainObjects).get(key);
  }
}
