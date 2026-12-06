/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.presentation;

/**
 * A hit pass of an area effect in the tick just run, told once: the update of the area effect on
 * which its hits fell. An area effect of the form every shipped row has, one that names a filter,
 * runs a pass on the update whose elapsed 50 ms steps equal its HitSpeedOffset's, and after it on
 * every update a whole number of HitSpeed steps later when HitSpeed is at least one step; it runs
 * one whether or not anything stood in its reach. A row of the other form, which no shipped row is,
 * runs one on each update in which at least one of its hits falls, however many fall in it.
 *
 * <p>The values are copied as the update ran: an area effect whose life ends with the pass may
 * already be gone from the frame's entities.
 *
 * @param id the {@link EntityFrame#id} of the area effect
 * @param name the area effect's row name, as its {@link EntityFrame#name}
 * @param x where it stood as the pass ran, along the width, as {@link EntityFrame#x}
 * @param y where it stood as the pass ran, along the length, as {@link EntityFrame#y}
 */
public record AreaHitPassFrame(int id, String name, int x, int y) {

  public AreaHitPassFrame {
    java.util.Objects.requireNonNull(name, "name");
  }
}
