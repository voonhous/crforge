/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

/**
 * The presentation API: what a plugin that draws a battle is given, and when. It is engine-agnostic
 * and read-only by construction.
 *
 * <p>A plugin ({@link org.crforge.presentation.PresentationPlugin}) is found with {@link
 * java.util.ServiceLoader}. With none on the classpath, the visualizer draws as it always has.
 *
 * <h2>Read-only by construction</h2>
 *
 * <p>Everything a plugin receives is a record of primitives, strings, enums and unmodifiable lists
 * of the same, built for it and detached from the battle. No type of the battle core or of a
 * graphics engine appears here, and this module depends on neither. In particular, a plugin is not
 * given:
 *
 * <ul>
 *   <li>a unit's live grid state ({@code GridUnitState}): writable movement and targeting state
 *   <li>the battle's world ({@code BattleWorld}): writable routing grid, and the battle's one
 *       random source
 *   <li>the world's observer callbacks ({@code WorldObserver}): live entities, mid-tick, with an
 *       exception halting the battle
 * </ul>
 *
 * <p>What a plugin hands back is a value too: a {@link org.crforge.presentation.CardCommand} asks
 * the host to select or play a card, and the host checks and carries it out as it does its own hand
 * buttons and arena clicks. A plugin that draws a drag from its hand hears the pointer's moves
 * ({@link org.crforge.presentation.PresentationPlugin#pointerMoved}), and is told each side's
 * deploy area ({@link org.crforge.presentation.SideFrame#deployArea}), the selected card's tiles
 * and the host's placement preview under the pointer ({@link
 * org.crforge.presentation.PresentContext#placement}).
 *
 * <p>Beyond what the battle draws, a frame tells the moments of characters' dashes ({@link
 * org.crforge.presentation.TickFrame#dashes}), a character's charge ({@link
 * org.crforge.presentation.EntityFrame#chargeProgress}, {@link
 * org.crforge.presentation.EntityFrame#charging}) and the forced animation the battle last ran on
 * an entity ({@link org.crforge.presentation.EntityFrame#forcedAnimation}), and the character a
 * rider is attached to ({@link org.crforge.presentation.EntityFrame#carrierId}) and the animation
 * parameters the battle set on an entity ({@link
 * org.crforge.presentation.EntityFrame#animationParameters}), and the hit passes area effects ran
 * ({@link org.crforge.presentation.TickFrame#areaHitPasses}), and what made a character outside a
 * card play, its place in its batch and the action or buff row the making ran ({@link
 * org.crforge.presentation.EntityFrame#maker}), and whether a character's WARP tag is set as a warp
 * flies it ({@link org.crforge.presentation.EntityFrame#warping}), a character's height and dash
 * timers ({@link org.crforge.presentation.EntityFrame#characterHeight}, {@link
 * org.crforge.presentation.EntityFrame#dashTimers}), and whether a hand card's next play is its
 * hero form ({@link org.crforge.presentation.CardFrame#hero}), each as the battle holds it; how a
 * view shows them is the plugin's.
 *
 * <h2>Tick-driven</h2>
 *
 * <p>A plugin hears one {@link org.crforge.presentation.TickFrame} for each tick the battle runs,
 * however many run between two display refreshes, and carries no wall clock. {@link
 * org.crforge.presentation.PresentationPlugin#present} asks it to show what it has been told so
 * far. There is no audio output: a plugin plays sound from the tick events itself.
 *
 * <h2>Deferred</h2>
 *
 * <p>This is a thin first slice, enough for a plugin to draw a unit fight and a match's HUD. These
 * are exposable without changing the battle, and are added when a plugin needs them:
 *
 * <ul>
 *   <li>TODO per-tick character fields: burst and special load progress, attack count, deploy
 *       countdown, target id, whether a king tower is inactive
 *   <li>TODO per-tick projectile fields: start, aim height, facing, target id
 *   <li>TODO match fields: a hand card's spell variant, a play's actual cost
 *   <li>TODO action meters and roles, which the frames the visualizer draws already hold
 *   <li>TODO value events: attack started and fired, a special projectile launch, action started
 *       and finished
 * </ul>
 */
package org.crforge.presentation;
