/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.presentation;

import com.badlogic.gdx.graphics.OrthographicCamera;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.TreeMap;
import lombok.extern.slf4j.Slf4j;
import org.crforge.core.pathfinding.grid.TileMap;
import org.crforge.desktop.battle.BattleAdapter;
import org.crforge.desktop.battle.BattleFrame;
import org.crforge.desktop.battle.BattleSession;
import org.crforge.desktop.battle.EntityView;
import org.crforge.desktop.render.BattleRenderer;
import org.crforge.desktop.replay.ReplaySkins;
import org.crforge.presentation.ArenaProjection;
import org.crforge.presentation.BattleStart;
import org.crforge.presentation.CardCommand;
import org.crforge.presentation.PresentContext;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TowerSkinFrame;

/**
 * What stands between a screen and whatever draws its arena: the plugin {@link ServiceLoader} finds
 * on the classpath, else the built-in visualizer ({@link BuiltinPresentation}).
 *
 * <p>With the built-in visualizer, the host adds nothing to the screen's frame: no listener on the
 * battle and no frame beyond the one the screen builds. Only a found plugin is told the battle,
 * tick by tick. Any failure of a plugin is contained here: it is logged, the plugin is closed and
 * the built-in visualizer takes over, so that a plugin's bug never stops the battle.
 */
@Slf4j
public final class PresentationHost {

  private final BuiltinPresentation builtin;

  /** What draws the arena: {@link #builtin}, or the plugin found. */
  private PresentationPlugin active;

  /** The battle a plugin was last told of, or null. */
  private BattleSession followed;

  /** What that battle's ticks are collecting for a plugin, or null while none is told. */
  private TickEventLog events;

  /** What tells that battle's card plays to a plugin, or null while none is told. */
  private TickPlays plays;

  /** What tells that battle's deploy areas to a plugin, or null while none is told. */
  private DeployAreas areas;

  /**
   * Where the plugin drew the arena at the last refresh, in window pixels from the bottom left, or
   * null while the arena fills its whole rectangle.
   */
  private ArenaProjection drawnArena;

  /** The rectangle the plugin last drew in, or null while it has drawn none. */
  private PresentContext drawnIn;

  /**
   * The replay's raw tower skin data each battle start tells, or null for a battle of no replay.
   */
  private ReplaySkins replay;

  private PresentationHost(BuiltinPresentation builtin, PresentationPlugin active) {
    this.builtin = builtin;
    this.active = active;
  }

  /**
   * The host of a screen, on the plugin found on the thread's class loader, else on the renderer.
   *
   * @param renderer the screen's own renderer, the built-in visualizer
   */
  public static PresentationHost discover(BattleRenderer renderer) {
    return discover(renderer, Thread.currentThread().getContextClassLoader());
  }

  static PresentationHost discover(BattleRenderer renderer, ClassLoader loader) {
    BuiltinPresentation builtin = new BuiltinPresentation(renderer);
    TreeMap<String, PresentationPlugin> found = found(loader);
    if (found.isEmpty()) {
      return new PresentationHost(builtin, builtin);
    }
    if (found.size() > 1) {
      log.warn(
          "{} presentation plugins found, using {}: {}",
          found.size(),
          found.firstKey(),
          found.keySet());
    }
    log.info("Presentation plugin: {}", found.firstKey());
    return new PresentationHost(builtin, found.firstEntry().getValue());
  }

  /**
   * The plugins on a class loader, by id. One that cannot be loaded ends the search, with a log
   * line: the plugins found until then remain, and with none the built-in visualizer draws.
   */
  private static TreeMap<String, PresentationPlugin> found(ClassLoader loader) {
    TreeMap<String, PresentationPlugin> found = new TreeMap<>();
    try {
      for (PresentationPlugin plugin : ServiceLoader.load(PresentationPlugin.class, loader)) {
        found.put(plugin.id(), plugin);
      }
    } catch (ServiceConfigurationError | RuntimeException | LinkageError e) {
      log.error("A presentation plugin could not be loaded", e);
    }
    return found;
  }

  /**
   * Marks the screen's battles as a replay's, whose tower skin data and seed every battle start
   * tells from then on: the first, a restart and a step back alike. Read from the replay's file as
   * it stands; nothing of the battle is read for it.
   *
   * @param skins the replay's tower skin data
   */
  public void replay(ReplaySkins skins) {
    this.replay = skins;
  }

  /**
   * Keeps a plugin on the battle on screen, before the frame's steps run. A battle it has not heard
   * of (the first, a restart, a step back, another version or replay) starts for it at its current
   * tick, and each step of it from then on is told.
   *
   * @param session the battle on screen
   */
  public void follow(BattleSession session) {
    if (active == builtin || session == followed) {
      return;
    }
    stopFollowing();
    followed = session;
    events = new TickEventLog();
    plays = new TickPlays(session.getBattle());
    areas = new DeployAreas(session.getBattle());
    contained(
        () -> {
          TileMap map = session.getBattle().getWorld().getTileMap();
          active.battleStarted(start(map.widthUnits(), map.heightUnits(), session.tick()));
          tellTick(session);
        });
    if (active != builtin) {
      // Attached after the battle's first tell, which carries no events whatever its tick, since
      // no log heard the ticks run to reach it: the log hears from the next step on. It only
      // listens, and the session's own area log already keeps the battle's observer list from
      // being empty.
      session.getBattle().getWorld().addObserver(events);
      session.setStepListener(() -> contained(() -> tellTick(session)));
    }
  }

  /** A battle start, with the replay's tower skin data when the battle is a replay's. */
  private BattleStart start(int width, int height, int tick) {
    if (replay == null) {
      return new BattleStart(width, height, tick, List.of(), 0, false);
    }
    List<TowerSkinFrame> skins = new ArrayList<>(replay.players().size());
    for (ReplaySkins.PlayerSkins player : replay.players()) {
      skins.add(
          new TowerSkinFrame(
              player.player(), player.os(), player.ss(), player.ats(), player.rnd()));
    }
    return new BattleStart(width, height, tick, skins, replay.rndSeed(), true);
  }

  private void tellTick(BattleSession session) {
    BattleFrame frame = BattleAdapter.frame(session);
    Set<Integer> present = new HashSet<>();
    for (EntityView view : frame.entities()) {
      present.add(view.id());
    }
    active.tick(
        TickFrames.of(
            frame,
            events.drainDeaths(),
            events.drainStrikes(),
            plays.drain(),
            session.match() == null ? List.of() : areas.sides(),
            events.drainDashes(),
            events.forcedAnimations(frame.tick(), present),
            events.animationParameters(present),
            events.drainAreaHitPasses(),
            events.makers(frame.tick(), present)));
  }

  /** Lets go of the battle followed: no more ticks, and its log stops collecting. */
  private void stopFollowing() {
    if (followed != null) {
      followed.setStepListener(null);
    }
    if (events != null) {
      // An observer cannot be detached; a stopped log just ignores what it is told.
      events.stop();
      events = null;
    }
    plays = null;
    areas = null;
  }

  /**
   * Draws the arena, the viewport set up for it.
   *
   * @param frame the screen's frame, for the built-in visualizer
   * @param camera the arena's camera, for the built-in visualizer
   * @param inputs the rest of what the built-in visualizer draws from
   * @param context where the arena is, for a plugin
   */
  public void present(
      BattleFrame frame,
      OrthographicCamera camera,
      BattleRenderer.Inputs inputs,
      PresentContext context) {
    builtin.prepare(frame, camera, inputs);
    drawnArena = null;
    drawnIn = null;
    if (active != builtin) {
      contained(
          () -> {
            active.present(context);
            drawnIn = context;
            drawnArena = inWindow(active.arenaProjection(), context);
          });
    }
    // Not contained: a failure of the built-in visualizer is the screen's, as it always was. It
    // also draws the frame a plugin failed on.
    if (active == builtin) {
      builtin.present(context);
    }
  }

  /**
   * Where the arena was drawn at the last refresh: the projection the plugin reported, moved from
   * its rectangle into the window, with pixel rows counted from the window's bottom.
   *
   * @return the projection, or null when the arena fills its whole rectangle: drawn by the built-in
   *     visualizer, or by a plugin that reported none
   */
  public ArenaProjection drawnArena() {
    return drawnArena;
  }

  /**
   * The entity the plugin drew at a window point at the last refresh, by its own pick ({@link
   * PresentationPlugin#entityAt}). A failure of the pick is contained like any other: the plugin is
   * closed and the answer is that none was named.
   *
   * @param windowX the window pixel column
   * @param windowY the window pixel row, counted from the window's bottom
   * @return the plugin's entity id, or {@link PresentationPlugin#NO_ENTITY} when the built-in
   *     visualizer draws, the plugin has drawn nothing yet or it names none: the caller then picks
   *     on its own
   */
  public int entityAt(float windowX, float windowY) {
    PresentContext rectangle = drawnIn;
    if (active == builtin || rectangle == null) {
      return PresentationPlugin.NO_ENTITY;
    }
    int[] picked = {PresentationPlugin.NO_ENTITY};
    contained(
        () ->
            picked[0] =
                active.entityAt(windowX - rectangle.viewportX(), windowY - rectangle.viewportY()));
    return picked[0];
  }

  /**
   * What the plugin asks of the hand for a press or a release at a window point, after the last
   * refresh ({@link PresentationPlugin#cardCommandAt}). Only asked; the caller checks and carries
   * out the command. A failure of the call is contained like any other: the plugin is closed and
   * the answer is that it asked nothing.
   *
   * @param windowX the window pixel column
   * @param windowY the window pixel row, counted from the window's bottom
   * @param released false for a press, true for a release
   * @return the plugin's command, or null when the built-in visualizer draws, the plugin has drawn
   *     nothing yet or it asks nothing: the caller then acts on its own
   */
  public CardCommand cardCommandAt(float windowX, float windowY, boolean released) {
    PresentContext rectangle = drawnIn;
    if (active == builtin || rectangle == null) {
      return null;
    }
    CardCommand[] asked = {null};
    contained(
        () ->
            asked[0] =
                active.cardCommandAt(
                    windowX - rectangle.viewportX(), windowY - rectangle.viewportY(), released));
    return asked[0];
  }

  /**
   * Tells the plugin the pointer moved to a window point, after the last refresh ({@link
   * PresentationPlugin#pointerMoved}). A failure of the call is contained like any other.
   *
   * @param windowX the window pixel column
   * @param windowY the window pixel row, counted from the window's bottom
   * @param held whether the main button is held from a press on the arena's rectangle
   */
  public void pointerMoved(float windowX, float windowY, boolean held) {
    PresentContext rectangle = drawnIn;
    if (active == builtin || rectangle == null) {
      return;
    }
    contained(
        () ->
            active.pointerMoved(
                windowX - rectangle.viewportX(), windowY - rectangle.viewportY(), held));
  }

  /**
   * Whether a plugin draws the arena: what only a plugin is told, such as the selected card's
   * tiles, need not be worked out for the built-in visualizer.
   */
  public boolean pluginDraws() {
    return active != builtin;
  }

  /** A projection of a rectangle moved into the window, or null for none. */
  private static ArenaProjection inWindow(ArenaProjection projection, PresentContext context) {
    if (projection == null) {
      return null;
    }
    return new ArenaProjection(
        projection.originX() + context.viewportX(),
        projection.originY() + context.viewportY(),
        projection.scaleX(),
        projection.scaleY());
  }

  /** The screen is going: the plugin is closed. */
  public void close() {
    drawnArena = null;
    drawnIn = null;
    if (active == builtin) {
      return;
    }
    stopFollowing();
    PresentationPlugin closing = active;
    active = builtin;
    closeQuietly(closing);
  }

  /** Runs a call into a plugin; a failure hands the arena back to the built-in visualizer. */
  private void contained(Runnable call) {
    if (active == builtin) {
      return;
    }
    try {
      call.run();
    } catch (RuntimeException | LinkageError e) {
      log.error("Presentation plugin {} failed, back to the built-in visualizer", name(active), e);
      close();
    }
  }

  private static void closeQuietly(PresentationPlugin plugin) {
    try {
      plugin.close();
    } catch (RuntimeException | LinkageError e) {
      log.error("Presentation plugin {} failed to close", name(plugin), e);
    }
  }

  /** A failed plugin's name for the log: its class, since its id is a call into it. */
  private static String name(PresentationPlugin plugin) {
    return plugin.getClass().getName();
  }
}
