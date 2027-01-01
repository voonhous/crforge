/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.pathfinding;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.crforge.core.battle.unit.BattleWorld;
import org.crforge.core.fidelity.FidelityLedger;
import org.crforge.core.pathfinding.grid.CheckedEndpointSelector;
import org.crforge.core.pathfinding.grid.CheckedRouteFinder;
import org.crforge.core.pathfinding.grid.FaithfulEndpointSelector;
import org.crforge.core.pathfinding.grid.FaithfulRouteFinder;
import org.crforge.core.pathfinding.grid.OptimizedEndpointSelector;
import org.crforge.core.pathfinding.grid.OptimizedRouteFinder;
import org.crforge.core.pathfinding.grid.TileMap;
import org.junit.jupiter.api.Test;

/**
 * {@link ImplementationMode}: the classes each mode runs, and the rule that a part with an
 * optimized implementation has exactly a faithful, an optimized and a checked one, named by a fixed
 * prefix, which every mode can make.
 */
class ImplementationModeTest {

  private static final String FAITHFUL = "Faithful";
  private static final String OPTIMIZED = "Optimized";
  private static final String CHECKED = "Checked";

  @Test
  void eachModeMakesItsOwnClasses() {
    assertThat(ImplementationMode.FAITHFUL.routeFinder()).isInstanceOf(FaithfulRouteFinder.class);
    assertThat(ImplementationMode.OPTIMIZED.routeFinder()).isInstanceOf(OptimizedRouteFinder.class);
    assertThat(ImplementationMode.CHECKED.routeFinder()).isInstanceOf(CheckedRouteFinder.class);

    assertThat(ImplementationMode.FAITHFUL.endpointSelector())
        .isInstanceOf(FaithfulEndpointSelector.class);
    assertThat(ImplementationMode.OPTIMIZED.endpointSelector())
        .isInstanceOf(OptimizedEndpointSelector.class);
    assertThat(ImplementationMode.CHECKED.endpointSelector())
        .isInstanceOf(CheckedEndpointSelector.class);
  }

  @Test
  void everyBattleGetsPartsOfItsOwn() {
    // A part may keep what it worked out; two battles never share it.
    for (ImplementationMode mode : ImplementationMode.values()) {
      assertThat(mode.routeFinder()).isNotSameAs(mode.routeFinder());
      assertThat(mode.endpointSelector()).isNotSameAs(mode.endpointSelector());
    }
    BattleWorld one = new BattleWorld(TileMap.standard1v1());
    BattleWorld other = new BattleWorld(TileMap.standard1v1());
    assertThat(one.getRouteFinder()).isNotSameAs(other.getRouteFinder());
    assertThat(one.getEndpointSelector()).isNotSameAs(other.getEndpointSelector());
  }

  @Test
  void aWorldRunsTheOptimizedPartsUnlessToldOtherwise() {
    BattleWorld world = new BattleWorld(TileMap.standard1v1());
    assertThat(world.getRouteFinder()).isInstanceOf(OptimizedRouteFinder.class);
    assertThat(world.getEndpointSelector()).isInstanceOf(OptimizedEndpointSelector.class);

    BattleWorld faithful = new BattleWorld(TileMap.standard1v1(), ImplementationMode.FAITHFUL);
    assertThat(faithful.getRouteFinder()).isInstanceOf(FaithfulRouteFinder.class);
    assertThat(faithful.getEndpointSelector()).isInstanceOf(FaithfulEndpointSelector.class);

    BattleWorld checked = new BattleWorld(TileMap.standard1v1(), ImplementationMode.CHECKED);
    assertThat(checked.getRouteFinder()).isInstanceOf(CheckedRouteFinder.class);
    assertThat(checked.getEndpointSelector()).isInstanceOf(CheckedEndpointSelector.class);
  }

  /** Every top-level class of the core whose simple name starts with a prefix. */
  private static List<Class<?>> classesNamed(String prefix) throws ClassNotFoundException {
    List<Class<?>> classes = new ArrayList<>();
    for (FidelityLedger.Entry entry : FidelityLedger.scan()) {
      if (entry.simpleName().startsWith(prefix) && !entry.className().contains("$")) {
        classes.add(Class.forName(entry.className()));
      }
    }
    return classes;
  }

  /** The class of the same package and part with another prefix, which must exist. */
  private static Class<?> sibling(Class<?> type, String prefix, String other)
      throws ClassNotFoundException {
    String part = type.getSimpleName().substring(prefix.length());
    return Class.forName(type.getPackageName() + "." + other + part);
  }

  @Test
  void everyOptimizedClassStandsBesideAFaithfulAndACheckedOneOfItsInterface()
      throws ClassNotFoundException {
    List<Class<?>> optimized = classesNamed(OPTIMIZED);
    assertThat(optimized).contains(OptimizedRouteFinder.class, OptimizedEndpointSelector.class);

    for (Class<?> type : optimized) {
      // The part is the interface the name is left with: OptimizedRouteFinder is a RouteFinder.
      Class<?> part = sibling(type, OPTIMIZED, "");
      assertThat(part.isInterface()).as("%s is an interface", part).isTrue();
      for (Class<?> implementation :
          List.of(type, sibling(type, OPTIMIZED, FAITHFUL), sibling(type, OPTIMIZED, CHECKED))) {
        assertThat(part).as("%s", implementation).isAssignableFrom(implementation);
        assertThat(Modifier.isFinal(implementation.getModifiers()))
            .as("%s is final", implementation)
            .isTrue();
      }
      // Every mode can make the part.
      List<Method> makers =
          Arrays.stream(ImplementationMode.class.getDeclaredMethods())
              .filter(method -> method.getReturnType() == part)
              .toList();
      assertThat(makers).as("the method of ImplementationMode that makes a %s", part).hasSize(1);
    }
  }

  @Test
  void noFaithfulOrCheckedClassStandsAlone() throws ClassNotFoundException {
    // A faithful class is only there to stand beside an optimized one.
    for (Class<?> type : classesNamed(FAITHFUL)) {
      assertThat(sibling(type, FAITHFUL, OPTIMIZED)).isNotNull();
    }
    for (Class<?> type : classesNamed(CHECKED)) {
      assertThat(sibling(type, CHECKED, OPTIMIZED)).isNotNull();
    }
  }

  @Test
  void keepsNoStateOutsideABattle() throws ClassNotFoundException {
    // What a part keeps is the battle's own: a static field would be shared by every battle of
    // the process and would not be copied with one.
    for (String prefix : List.of(FAITHFUL, OPTIMIZED, CHECKED)) {
      for (Class<?> type : classesNamed(prefix)) {
        assertThat(
                Arrays.stream(type.getDeclaredFields())
                    .filter(field -> Modifier.isStatic(field.getModifiers()))
                    .filter(field -> !Modifier.isFinal(field.getModifiers())))
            .as("static fields of %s that can change", type)
            .isEmpty();
      }
    }
  }
}
