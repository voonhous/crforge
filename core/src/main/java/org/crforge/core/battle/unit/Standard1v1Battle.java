/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.crforge.core.util.ValidationUtils.checkArgument;
import static org.crforge.core.util.ValidationUtils.checkState;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import lombok.Getter;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleCommand;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.BattleMode;
import org.crforge.core.battle.EntityHolder;
import org.crforge.core.battle.action.ActionHolder;
import org.crforge.core.battle.action.BattleAction;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.data.GameVersions;
import org.crforge.core.battle.deploy.CardPlacement;
import org.crforge.core.battle.deploy.DeployCard;
import org.crforge.core.battle.deploy.InitialDelay;
import org.crforge.core.battle.deploy.MaskEntity;
import org.crforge.core.battle.deploy.PlacementSearch;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.match.EvolutionItem;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchCard;
import org.crforge.core.battle.match.MatchSide;
import org.crforge.core.battle.match.MirrorItem;
import org.crforge.core.battle.match.SpellVariant;
import org.crforge.core.battle.match.VariantItem;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.crforge.core.fidelity.Fidelity;
import org.crforge.core.fidelity.FidelityStatus;
import org.crforge.core.pathfinding.ImplementationMode;
import org.crforge.core.pathfinding.combat.PackedLevel;
import org.crforge.core.pathfinding.grid.TileMap;

/**
 * A battle on the standard arena with the six crown towers in place, each built from its row of the
 * game's tables.
 *
 * <p>The towers are created side by side and, within a side, king first and then the two princess
 * towers from the low end of the arena's width to the high end. That order is their id order, and
 * it is load bearing: the building overlay folds ids into its per-side hash in that order, and a
 * character ranks its default targets in it.
 */
@Fidelity(
    status = FidelityStatus.PARTIAL,
    client = GameVersions.CLIENT_17_456_261206,
    note =
        "Settled: tower positions, each side's from the spawn group of its tower selection, its"
            + " king row at the king's level and its other rows at the selection's level, the top"
            + " side mirrored along the arena's length, the creation order, and the towers"
            + " standing at their hit points at the level they are created at and fighting from"
            + " the first tick; a card play run as a command at the head of its step, stamped"
            + " with the battle's tick counter and run 20 ticks later, its placement worked out"
            + " against every character, live or queued, and its units created in formation"
            + " order, each deploying at once or waiting its turn; played as a Ladder match, the"
            + " players' hands, elixir, the match clock, its end and its tiebreaker, held by"
            + " every reference battle's hands and elixir and by timeline_spells_through_rates,"
            + " card_Pekka_until_stop, timeline_tiebreak_tower_hp, timeline_tiebreak_equal_arrows"
            + " and timeline_overtime_crown; a Mirror's play, its item built as it runs, held by"
            + " golden-gaps-v1/mirror_after_troop and mirror_after_spell, and given while a play"
            + " of its side is pending or after one the match refused, its item repeating that"
            + " play while its client lists the play as promised, held by captured Ladder"
            + " battles, and given in the tick of another play of its side, before or after it,"
            + " its item not listing that play, held by mirror-same-tick-v1; a variant card's"
            + " play run as the option its command carries, held by"
            + " card_item_merge_maiden_mounted and card_item_merge_maiden_on_foot and by captured"
            + " Ladder battles, among them plays whose option is not the one the elixir after the"
            + " step 22 before the run picks; with no command item, as the debug screen plays it,"
            + " its option picked from the elixir after that step, the one every captured play"
            + " agrees with but a few picked from an older reading; a play of a"
            + " deck card with slots, its item built as it runs and its evolved or hero row"
            + " placed, held by knight_evolved_third_play and the hero reference battles"
            + " (hero_giant, deck_hero_and_champion); the draw each player's data takes of the"
            + " battle's random source before the decks are dealt, bounded by the number of its"
            + " choices, held by the recorded Knight battle's opening hands. Not established:"
            + " what the choices of a player's data are. Not modelled, and refused: a Mirror"
            + " outside a match, one given within two ticks of the drop of a refused play's"
            + " promise, and one"
            + " whose client would repeat a Mirror's play or a refused variant play; a variant"
            + " card outside a match; a variant play picked with no command item that is run"
            + " before tick 22, or given while another play of its side is pending, whose cost"
            + " the pick would set aside; a play of an evolution slot's card given while another"
            + " play of it is due, whose item the client builds from the count before that play,"
            + " and one after a play of it refused at its placement, which the client may or may"
            + " not have counted. Held by captured Ladder battles: a play of an evolution slot's"
            + " card the match's gates refuse at its run moves the count its client builds the"
            + " next item from, as a placed play does."
            + " Supplied: for a variant play with no command item, the step its option is picked"
            + " after, which the player's client reads at a moment its command does not time;"
            + " the level of the option's units, the level"
            + " the play is given, as for every card.")
public class Standard1v1Battle {

  /**
   * The towers' level when none is given, and the level the mechanic tests and the visualizer play
   * their units at.
   */
  public static final int DEFAULT_LEVEL = 11;

  /** The spawn group of the default tower selection: the king tower and two princess towers. */
  public static final String PRINCESS_TOWERS = "King_PrincessTowers";

  /** The table of the spawn groups a side's towers are placed from. */
  private static final String SPAWN_GROUPS = "spawn_groups";

  /** The column of a spawn group that lists its objects: each a row name and a routing cell. */
  private static final String SPAWN_GROUP_OBJECTS = "Objects";

  /**
   * The column of a spawn group that mirrors its objects for the top side, true when the row leaves
   * it out (the game's default). The top side's towers are placed mirrored along the arena's
   * length; a row that turns it off is refused, as no row does.
   */
  private static final String SPAWN_GROUP_MIRROR_Y = "MirrorY";

  /** The fields of a spawn group's object, each read: its row's name and its routing cell. */
  private static final List<String> SPAWN_OBJECT_FIELDS = List.of("Data", "x", "y");

  /**
   * One object of a spawn group, as the battle places it.
   *
   * @param data the row's name, a character or building
   * @param x the column of its routing cell
   * @param y the row of its routing cell, on the bottom side
   */
  private record SpawnObject(String data, int x, int y) {}

  /**
   * One side's towers: the spawn group they are placed from, with the level of its king row and the
   * level of its other rows, the princess slots.
   *
   * @param spawnGroup the spawn group's row name, whose objects are the towers in creation order,
   *     each a row of the characters or buildings and a routing cell on the bottom side
   * @param kingLevel the level the group's king row is created at, counted from 1, or 0 for one
   *     step below its rarity's first level, where a generated case's king stands
   * @param level the level the group's other rows are created at, counted from 1
   */
  public record Towers(String spawnGroup, int kingLevel, int level) {}

  @Getter private final BattleWorld world;
  @Getter private final Battle battle;

  /** Each side's towers as the battle was built with them, side 0 first. */
  @Getter private final List<Towers> towers;

  /**
   * A battle on the game's tables whose towers stand at {@link #DEFAULT_LEVEL}.
   *
   * @param tables the game tables the battle reads its rows from
   */
  public Standard1v1Battle(GameTables tables) {
    this(tables, DEFAULT_LEVEL);
  }

  /**
   * A battle on the game's tables whose towers stand at the given level and fight.
   *
   * @param tables the game tables the battle reads its rows from
   * @param towerLevel the level all six towers are created at, counted from 1
   */
  public Standard1v1Battle(GameTables tables, int towerLevel) {
    this(tables, towerLevel, true);
  }

  /**
   * A battle on the game's tables whose towers stand at the given level, fighting or passive.
   *
   * @param tables the game tables the battle reads its rows from: its variables and game tags are
   *     declared, and its records and action rows are kept for the entities
   * @param towerLevel the level all six towers are created at, counted from 1
   * @param towersAttack false to keep every tower passive for the whole battle: none selects a
   *     target or fires, as the mechanic tests that keep the towers out of a fight play it
   */
  public Standard1v1Battle(GameTables tables, int towerLevel, boolean towersAttack) {
    this(
        tables,
        List.of(
            new Towers(PRINCESS_TOWERS, towerLevel, towerLevel),
            new Towers(PRINCESS_TOWERS, towerLevel, towerLevel)),
        towersAttack);
  }

  /**
   * A battle on the game's tables with each side's towers placed from its own spawn group.
   *
   * <p>A side's towers are its spawn group's objects in their order, each the row it names at the
   * routing cell it gives: the king row (the one {@link UnitData#king()} answers for) at the side's
   * king level and every other row at the side's level.
   *
   * @param tables the game tables the battle reads its rows from: its variables and game tags are
   *     declared, its records and action rows are kept for the entities, and its spawn groups give
   *     the towers
   * @param sides the towers of side 0 and side 1
   * @param towersAttack false to keep every tower passive for the whole battle: none selects a
   *     target or fires, as the mechanic tests that keep the towers out of a fight play it
   */
  public Standard1v1Battle(GameTables tables, List<Towers> sides, boolean towersAttack) {
    this(tables, sides, towersAttack, false);
  }

  /**
   * A battle on the game's tables with each side's towers placed from its own spawn group, all of
   * them, or only the kings for a best-of Duel, whose princess towers are placed when its deck pick
   * ends ({@link #startBestOfMatch}).
   *
   * @param tables the game tables the battle reads its rows from
   * @param sides the towers of side 0 and side 1
   * @param towersAttack false to keep every tower passive for the whole battle
   * @param kingsOnly true to place only each side's king row now
   */
  public Standard1v1Battle(
      GameTables tables, List<Towers> sides, boolean towersAttack, boolean kingsOnly) {
    this(tables, sides, towersAttack, kingsOnly, ImplementationMode.OPTIMIZED);
  }

  /**
   * The same battle, with the implementation mode chosen: every other constructor builds the battle
   * in {@link ImplementationMode#OPTIMIZED}. The modes give the same battle, step for step.
   *
   * @param tables the game tables the battle reads its rows from
   * @param sides the towers of side 0 and side 1
   * @param towersAttack false to keep every tower passive for the whole battle
   * @param kingsOnly true to place only each side's king row now
   * @param mode which implementation runs for each part that has a faithful and an optimized one
   */
  public Standard1v1Battle(
      GameTables tables,
      List<Towers> sides,
      boolean towersAttack,
      boolean kingsOnly,
      ImplementationMode mode) {
    checkArgument(sides.size() == 2, () -> "two sides' towers, got " + sides.size());
    this.towers = List.copyOf(sides);
    this.tables = tables;
    this.towersAttack = towersAttack;
    TileMap tileMap = TileMap.standard1v1();
    this.world = new BattleWorld(tileMap, mode);
    world.load(tables);
    this.battle = new Battle(world.getHolder(), BattleMode.ENDLESS);
    TowerEntity[] kings = placeTowers(tables, kingsOnly ? KINGS : ALL_TOWERS);
    for (int side = 0; side < sides.size(); side++) {
      scheduleSupportAction(tables, sides.get(side).spawnGroup(), kings[side]);
    }
    // The setup places the towers straight into the live list, so they stand from the first tick.
    battle.getHolder().cleanup();
  }

  /** Every tower of a side's spawn group. */
  private static final Predicate<UnitData> ALL_TOWERS = data -> true;

  /** A side's king row only. */
  private static final Predicate<UnitData> KINGS = UnitData::king;

  /** Whether the towers fight, as the battle was built. */
  private final boolean towersAttack;

  /** The game tables the battle was built on, whose spawn groups place the towers. */
  private final GameTables tables;

  /**
   * Places the towers of each side's spawn group that a filter takes, side 0 first, each side's in
   * the group's order, each the row it names at the routing cell it gives: the king row at the
   * side's king level and every other row at the side's level.
   *
   * @return each side's king, where placed
   */
  private TowerEntity[] placeTowers(GameTables tables, Predicate<UnitData> placed) {
    TowerEntity[] kings = new TowerEntity[2];
    for (int side : new int[] {WorldEntity.SIDE_BOTTOM, WorldEntity.SIDE_TOP}) {
      kings[side] = placeTowers(tables, side, placed);
    }
    return kings;
  }

  /**
   * Places the towers of one side's spawn group that a filter takes, in the group's order, as
   * {@link #placeTowers(GameTables, Predicate)} places each side's.
   *
   * @return the side's king, where placed, else null
   */
  private TowerEntity placeTowers(GameTables tables, int side, Predicate<UnitData> placed) {
    TileMap tileMap = world.getTileMap();
    TowerEntity king = null;
    Towers towers = this.towers.get(side);
    List<SpawnObject> objects = spawnObjects(tables.table(SPAWN_GROUPS).row(towers.spawnGroup()));
    for (int i = 0; i < objects.size(); i++) {
      SpawnObject object = objects.get(i);
      // Each tower is the game's own row: the king tower and the princess slots' row.
      UnitData data = world.getRecords().unit(object.data());
      if (!placed.test(data)) {
        continue;
      }
      int x = object.x() * TileMap.CELL_UNITS;
      int row = object.y();
      // The top side is the bottom side mirrored along the arena's length.
      int y = (side == WorldEntity.SIDE_TOP ? tileMap.height() - row : row) * TileMap.CELL_UNITS;
      int level = data.king() ? towers.kingLevel() : towers.level();
      TowerEntity tower =
          new TowerEntity(world, data, data.name() + "_" + side + "_" + i, side, x, y, level);
      // No play makes a tower: it carries none, and so does every shot it fires.
      tower.setIdentity(PlayIdentity.NO_PLAY);
      if (!towersAttack) {
        tower.holdFire();
      }
      battle.getHolder().add(tower);
      if (data.king()) {
        king = tower;
      }
    }
    return king;
  }

  /**
   * Client 17 moved the Chef's cooking action onto its support card. Battle startup queues that
   * card's SummonerAction on its side's king after placing the group's towers. This 1v1 setup
   * identifies the support card by its unique SpawnGroup.
   */
  private void scheduleSupportAction(GameTables tables, String spawnGroup, TowerEntity king) {
    List<GameRow> cards =
        tables.table("support_cards").rows().stream()
            .filter(card -> card.string("SpawnGroup").equals(spawnGroup))
            .toList();
    if (cards.stream().noneMatch(card -> !card.string("SummonerAction").isEmpty())) {
      return;
    }
    checkArgument(cards.size() == 1, () -> "ambiguous support card for " + spawnGroup);
    checkArgument(king != null, () -> "support card has no king for " + spawnGroup);
    var action =
        world.getActions().build(cards.getFirst().string("SummonerAction"), world.binding(king));
    king.actionHolder().schedule(action, ActionHolder.OWN_DELAY, false, king.actionHolder());
  }

  /**
   * A spawn group's objects, in order. A group that turns MirrorY off is refused, and so is an
   * object that leaves out its row or a coordinate of its cell, or sets a field besides them: read
   * as an empty row or a cell at 0, it would place a tower the game does not.
   *
   * @param group the spawn group's row
   * @throws UnsupportedOperationException for a group or an object the battle does not read
   */
  private static List<SpawnObject> spawnObjects(GameRow group) {
    if (group.has(SPAWN_GROUP_MIRROR_Y) && !group.bool(SPAWN_GROUP_MIRROR_Y)) {
      throw new UnsupportedOperationException(
          "the spawn group "
              + group.name()
              + " turns "
              + SPAWN_GROUP_MIRROR_Y
              + " off, which is not modelled: the top side's objects are placed mirrored");
    }
    JsonNode objects = group.value(SPAWN_GROUP_OBJECTS);
    if (objects == null || !objects.isArray() || objects.isEmpty()) {
      throw new UnsupportedOperationException(
          "the spawn group " + group.name() + " lists no " + SPAWN_GROUP_OBJECTS);
    }
    List<SpawnObject> out = new ArrayList<>();
    for (JsonNode element : objects) {
      JsonNode object = group.tableElement(SPAWN_GROUP_OBJECTS, element);
      for (String field : SPAWN_OBJECT_FIELDS) {
        if (!object.hasNonNull(field)) {
          throw new UnsupportedOperationException(
              "the spawn group "
                  + group.name()
                  + " lists an object without "
                  + field
                  + ", which the battle reads");
        }
      }
      object
          .fieldNames()
          .forEachRemaining(
              field -> {
                if (!SPAWN_OBJECT_FIELDS.contains(field)) {
                  throw new UnsupportedOperationException(
                      "the spawn group "
                          + group.name()
                          + " lists an object that sets "
                          + field
                          + ", which is not modelled");
                }
              });
      out.add(
          new SpawnObject(
              group.textField(SPAWN_GROUP_OBJECTS, object, "Data"),
              group.intField(SPAWN_GROUP_OBJECTS, object, "x", 0),
              group.intField(SPAWN_GROUP_OBJECTS, object, "y", 0)));
    }
    return out;
  }

  /** Whether the symmetrical snap of a placement applies: on in the standard game. */
  public static final boolean SYMMETRICAL_DEPLOY_SNAP = true;

  /** Whether the formation's lane sequence applies: on in the standard game. */
  public static final boolean LANE_BASED_DEPLOY_SEQUENCE = true;

  /** Ticks between a player's play and the step it runs in. */
  public static final int PLAY_DELAY_TICKS = 20;

  /** Every card play run so far, in the order they ran. */
  @Getter private final List<Play> plays = new ArrayList<>();

  /**
   * One card play that has run.
   *
   * @param name the play's name, which its units are named after
   * @param side the placing side
   * @param x the requested point
   * @param y the requested point
   * @param tick the tick it ran on
   * @param result what the placement came to, or null for a play a match's gate refused
   * @param units the units it created, in creation order
   * @param matchCode the code a match's gate refused the play with, or 0
   * @param mirror the item a Mirror's play carried, or null for any other card
   * @param variant the item a variant card's play carried, or null for any other card
   * @param evolution the item a play of any other card carried in a match, or null
   */
  public record Play(
      String name,
      int side,
      int x,
      int y,
      int tick,
      CardPlacement.Result result,
      List<CharacterEntity> units,
      int matchCode,
      MirrorItem mirror,
      VariantItem variant,
      EvolutionItem evolution) {}

  /** What a player's command given to the battle does. */
  public enum CommandKind {
    /** A deck card's play. */
    CARD,
    /** A Mirror's play. */
    MIRROR,
    /** A variant card's play. */
    VARIANT,
    /** An ability command. */
    ABILITY
  }

  /**
   * A player's command queued on the battle, as it was given: what a replay of the battle writes
   * ({@code ScenarioWriter}). Units placed and actions scheduled straight onto the battle are no
   * player's commands and are not listed.
   *
   * @param name the command's name
   * @param kind what it does
   * @param given the tick it was given on
   * @param tick the tick it runs on
   * @param side the commanding side
   * @param card a play's card row name, the Mirror's or the variant card's own; null for an ability
   *     command
   * @param level a play's level, counted from 1; 0 for an ability command
   * @param x a play's requested point in game units; 0 for an ability command
   * @param y a play's requested point in game units; 0 for an ability command
   * @param option a variant play's option as given; -1 when the battle picks it, and for any other
   *     command
   * @param unit the name of the unit an ability command names, or null
   * @param objectId the game object id of the unit an ability command names, or -1
   */
  public record Command(
      String name,
      CommandKind kind,
      int given,
      int tick,
      int side,
      String card,
      int level,
      int x,
      int y,
      int option,
      String unit,
      int objectId) {}

  /** Every player's command queued so far, in the order queued. */
  private final List<Command> commands = new ArrayList<>();

  /** Every player's command queued so far, in the order queued: within a tick, the run order. */
  public List<Command> getCommands() {
    return Collections.unmodifiableList(commands);
  }

  /** Queues a play's command, as given. */
  private void given(
      String name,
      CommandKind kind,
      int given,
      int tick,
      int side,
      String card,
      int level,
      int x,
      int y,
      int option) {
    commands.add(new Command(name, kind, given, tick, side, card, level, x, y, option, null, -1));
  }

  /** What a queued play plays: a deck card, a Mirror or a variant card. */
  private enum PlayKind {
    CARD,
    MIRROR,
    VARIANT
  }

  /**
   * A card play queued: the tick it was given on, the tick it runs on, its side, its card, what it
   * plays and its name.
   */
  private record QueuedPlay(
      int given, int tick, int side, String card, PlayKind kind, String name) {}

  /**
   * An ability command queued: the tick it was given on, the tick it runs on, its side, and the
   * unit it names, by the name a card play gave it or, from a replay, by its game object id.
   *
   * @param given the tick the command was given on
   * @param tick the tick the command runs on
   * @param side the commanding side
   * @param unit the name of the unit it names, or null when it names one by id
   * @param objectId the game object id of the unit it names, or -1 when it names one by name
   * @param name the command's name
   */
  private record QueuedAbility(
      int given, int tick, int side, String unit, int objectId, String name) {}

  /**
   * Every card play queued so far, which a Mirror's and a variant card's item are built against.
   */
  private final List<QueuedPlay> queuedPlays = new ArrayList<>();

  /** Every ability command queued so far, which a variant card's pick is checked against. */
  private final List<QueuedAbility> queuedAbilities = new ArrayList<>();

  /** The battle commands each player's command queued, by the command's name. */
  private final Map<String, List<BattleCommand>> queuedByName = new HashMap<>();

  /** Queues a battle command of a player's command, kept by the command's name. */
  private void queue(String name, BattleCommand command) {
    queuedByName.computeIfAbsent(name, n -> new ArrayList<>()).add(command);
    battle.queue(command);
  }

  /**
   * Takes back a player's command that has not run yet, as though it was never given: its battle
   * commands leave the battle's queue, and it leaves the commands, plays and ability commands
   * queued. The side's hand and elixir are untouched, as a play takes them only at its run; the
   * promise the player's client keeps for a command it gave (elixir held back, the card not offered
   * again) is {@link PlayerCommands}', which {@link PlayerCommands#withdraw} takes back along with
   * this. A tool that looks ahead with a side's commands it has not seen taken out uses it; a
   * battle played as the game plays it never does.
   *
   * @param name the command's name
   * @throws IllegalArgumentException when no command of that name waits to run
   */
  public void withdraw(String name) {
    List<BattleCommand> queued = queuedByName.get(name);
    boolean waiting = false;
    if (queued != null) {
      for (BattleCommand command : queued) {
        waiting |= battle.unqueue(command);
      }
    }
    checkArgument(waiting, () -> name + " is not a command waiting to run");
    queuedByName.remove(name);
    commands.removeIf(command -> command.name().equals(name));
    queuedPlays.removeIf(play -> play.name().equals(name));
    queuedAbilities.removeIf(ability -> ability.name().equals(name));
  }

  /**
   * How many ticks before its own run a variant card's option is picked when no command item names
   * it: after the step this many ticks before, the one before the step the play's tick follows. The
   * player's client builds the item from the king's elixir at its last hand refresh before it gives
   * the play, mostly one step older than the step before its play's tick: all but a few captured
   * Merge Maiden plays agree with a pick after that step, and some picked on foot hold an elixir
   * that had reached the mounted trigger by the step after it; the few read an elixir up to five
   * steps older, at a moment of the client's frame the replay does not time, which is why a
   * replay's play runs as the option it carries. A play of its side that runs from the next tick on
   * is pending at the pick, and one that runs in that tick has run before it.
   */
  private static final int VARIANT_PICK_TICKS = PLAY_DELAY_TICKS + 2;

  /**
   * How many ticks after a command is given the player's client holds back the cost it promised,
   * unless the command's run releases it first: a play that passes its gates and is placed releases
   * it as it pays, one refused at its run keeps it until then; an ability command's run releases it
   * before its gates, whatever the command comes to.
   */
  public static final int PROMISE_TICKS = 60;

  /** The match the battle is played as, or null for a battle without players. */
  @Getter private LadderMatch match;

  /**
   * The next cast id a placement or a play outside a match takes (see {@link SpawnHost#castId()}).
   * The game makes every unit through a card play, whose cast id is its king's count of card plays;
   * a placement, which the game has no counterpart of, and a play outside a match, which counts no
   * plays, each stand for a cast of their own: they count down from -2, so none is shared with
   * another or with any play of a match, which counts up from 0, nor with -1, which no cast
   * carries.
   */
  private int nextOwnCastId = -2;

  /** What a player's data that lists no choice picks: nothing, with no draw. */
  public static final int NO_PICK = -1;

  /** What each player's data picked, in the order the data was handed over. */
  @Getter private final List<Integer> playerDataPicks = new ArrayList<>();

  /** How many choices each player's data listed, in the order the data was handed over. */
  @Getter private final List<Integer> playerDataChoices = new ArrayList<>();

  /** Each side's word, added to its shuffle's draw, as the match was started with them. */
  private int[] playerWords;

  /**
   * Hands the battle one player's data, as its setup does for each player in turn before the decks
   * are dealt. Data that lists choices has one of them picked by a draw of the battle's random
   * source, bounded by their number: the draw is taken of a single choice too, where it answers 0
   * and still moves the source, so the shuffles that follow are seeded by later draws. Data that
   * lists none keeps its default and draws nothing.
   *
   * <p>What the choices are is not established: only their number is read here, and the pick is
   * kept for whoever comes to read it.
   *
   * @param choices how many choices the player's data lists
   * @return the index picked, or {@link #NO_PICK} when nothing was drawn
   */
  public int addPlayerData(int choices) {
    checkState(match == null, "a player's data is handed over before the decks are dealt");
    int picked = choices >= 1 ? world.getRandom().next(choices) : NO_PICK;
    playerDataChoices.add(choices);
    playerDataPicks.add(picked);
    return picked;
  }

  /**
   * Plays the battle as a Ladder match between two players, set up before the first step: each
   * king's starting elixir and its deck shuffled into its battle order, side 0 first, with the
   * battle's random source. From then on each card play passes the match's gates and pays for
   * itself, and the kings regenerate their elixir and refill their hands.
   *
   * @param deck0 side 0's deck, by card row name
   * @param deck1 side 1's deck, by card row name
   * @param playerWord0 side 0's word, added to its shuffle's draw
   * @param playerWord1 side 1's word, added to its shuffle's draw
   * @return the match
   */
  public LadderMatch startLadderMatch(
      List<String> deck0, List<String> deck1, int playerWord0, int playerWord1) {
    return startLadderMatch(
        deck0, deck1, playerWord0, playerWord1, new int[deck0.size()], new int[deck1.size()]);
  }

  /**
   * Plays the battle as a Ladder match whose decks mark their evolution and hero slots: a play of a
   * card is evolved, or in its hero form, as its side's count and its slot flags make its item, and
   * a hero slot's champion is the one its king's slot follows.
   *
   * @param deck0 side 0's deck, by card row name
   * @param deck1 side 1's deck, by card row name
   * @param playerWord0 side 0's word, added to its shuffle's draw
   * @param playerWord1 side 1's word, added to its shuffle's draw
   * @param slots0 side 0's slot flags, by deck index
   * @param slots1 side 1's slot flags, by deck index
   * @return the match
   * @see #startLadderMatch(List, List, int, int)
   */
  public LadderMatch startLadderMatch(
      List<String> deck0,
      List<String> deck1,
      int playerWord0,
      int playerWord1,
      int[] slots0,
      int[] slots1) {
    return startLadderMatch(
        deck0, deck1, playerWord0, playerWord1, slots0, slots1, List.of(List.of(), List.of()));
  }

  /**
   * Plays the battle as a Ladder match whose decks mark their evolution and hero slots and whose
   * players' data list the evolutions excluded from the battle: an evolved Mirror repeats a card
   * whose evolved row its side lists as the card itself ({@link LadderMatch#excludedEvolutions}).
   *
   * @param deck0 side 0's deck, by card row name
   * @param deck1 side 1's deck, by card row name
   * @param playerWord0 side 0's word, added to its shuffle's draw
   * @param playerWord1 side 1's word, added to its shuffle's draw
   * @param slots0 side 0's slot flags, by deck index
   * @param slots1 side 1's slot flags, by deck index
   * @param excludedEvolutions each side's evolutions excluded from the battle, by row name
   * @return the match
   * @see #startLadderMatch(List, List, int, int, int[], int[])
   */
  public LadderMatch startLadderMatch(
      List<String> deck0,
      List<String> deck1,
      int playerWord0,
      int playerWord1,
      int[] slots0,
      int[] slots1,
      List<List<String>> excludedEvolutions) {
    LadderMatch ladder =
        new LadderMatch(
            world,
            world.getRecords(),
            List.of(deck0, deck1),
            new int[] {playerWord0, playerWord1},
            List.of(slots0, slots1),
            excludedEvolutions);
    return begin(ladder, ladder, playerWord0, playerWord1);
  }

  /**
   * Plays the battle as a best-of Duel up to its first round's decision ({@link BestOfMatch}): the
   * battle must have been built with the kings only. Each player brings four decks of eight cards;
   * the hands are dealt at once from each side's first deck, as a Ladder match deals, and dealt
   * again from it when the deck pick ends by its timeout, when each side's princess towers are
   * placed and the round's play starts.
   *
   * @param decks0 side 0's four decks, by card row name, deck after deck
   * @param decks1 side 1's four decks, by card row name, deck after deck
   * @param playerWord0 side 0's word, added to its shuffles' draws
   * @param playerWord1 side 1's word, added to its shuffles' draws
   * @return the round, the match the battle plays from the pick's end
   */
  public LadderMatch startBestOfMatch(
      List<String> decks0, List<String> decks1, int playerWord0, int playerWord1) {
    return startBestOfMatch(
        decks0, decks1, playerWord0, playerWord1, new int[decks0.size()], new int[decks1.size()]);
  }

  /**
   * Plays the battle as a best-of Duel whose decks mark their evolution and hero slots ({@link
   * #startBestOfMatch(List, List, int, int)}): each deck a round deals comes with its own slot
   * flags, which its plays' items and its king's champion slots read as a Ladder match's do.
   *
   * @param decks0 side 0's four decks, by card row name, deck after deck
   * @param decks1 side 1's four decks, by card row name, deck after deck
   * @param playerWord0 side 0's word, added to its shuffles' draws
   * @param playerWord1 side 1's word, added to its shuffles' draws
   * @param flags0 side 0's slot flags over its four decks, by the card's index among them
   * @param flags1 side 1's slot flags over its four decks, by the card's index among them
   * @return the round, the match the battle plays from the pick's end
   */
  public LadderMatch startBestOfMatch(
      List<String> decks0,
      List<String> decks1,
      int playerWord0,
      int playerWord1,
      int[] flags0,
      int[] flags1) {
    return startBestOfMatch(
        decks0,
        decks1,
        playerWord0,
        playerWord1,
        flags0,
        flags1,
        BestOfMatch.LADDER_GAME_MODE_TYPE,
        List.of(BestOfMatch.ALL_DECKS, BestOfMatch.ALL_DECKS));
  }

  /**
   * Plays the battle as a best-of Duel whose decks mark their evolution and hero slots ({@link
   * #startBestOfMatch(List, List, int, int, int[], int[])}), on a header's game mode type and with
   * the decks each player's data lists as the ones it may pick, as a clan war Duel's do.
   *
   * @param decks0 side 0's four decks, by card row name, deck after deck
   * @param decks1 side 1's four decks, by card row name, deck after deck
   * @param playerWord0 side 0's word, added to its shuffles' draws
   * @param playerWord1 side 1's word, added to its shuffles' draws
   * @param flags0 side 0's slot flags over its four decks, by the card's index among them
   * @param flags1 side 1's slot flags over its four decks, by the card's index among them
   * @param gameModeType the game mode type of the battle's header ({@link
   *     BestOfMatch#CLAN_WAR_GAME_MODE_TYPE})
   * @param pickableDecks each side's decks it may pick, by index ({@link BestOfMatch#ALL_DECKS} for
   *     all)
   * @return the round, the match the battle plays from the pick's end
   */
  public LadderMatch startBestOfMatch(
      List<String> decks0,
      List<String> decks1,
      int playerWord0,
      int playerWord1,
      int[] flags0,
      int[] flags1,
      int gameModeType,
      List<List<Integer>> pickableDecks) {
    checkState(match == null, "the battle is already played as a match");
    checkState(
        world.getHolder().entities().stream()
            .noneMatch(e -> e instanceof TowerEntity tower && !tower.getData().king()),
        "a best-of Duel's battle is built with its kings only");
    int cards = BestOfMatch.DECKS * BestOfMatch.DECK_SIZE;
    checkArgument(
        decks0.size() == cards && decks1.size() == cards,
        () -> "a best-of Duel's player brings " + cards + " cards, four decks of eight");
    int[] words = {playerWord0, playerWord1};
    LadderMatch round =
        bestOfRound(
            List.of(
                decks0.subList(0, BestOfMatch.DECK_SIZE), decks1.subList(0, BestOfMatch.DECK_SIZE)),
            List.of(
                Arrays.copyOf(flags0, BestOfMatch.DECK_SIZE),
                Arrays.copyOf(flags1, BestOfMatch.DECK_SIZE)),
            words);
    BestOfMatch.Arena arena =
        new BestOfMatch.Arena() {
          // A side's princess towers, placed as its pick ends: straight into the live list, after
          // what stands.
          @Override
          public void placePrincessTowers(int side) {
            placeTowers(tables, side, data -> !data.king());
            battle.getHolder().cleanup();
          }

          // The king's champion slots given again from the deck the side's pick dealt.
          @Override
          public void championDeckPass(int side) {
            world.kingTower(side).championDeckPass(deckChampions(side, match.side(side).deck()));
          }

          @Override
          public LadderMatch rebuild(List<List<String>> decks, List<int[]> flags) {
            return rebuildBestOfArena(decks, flags, words);
          }
        };
    return begin(
        round,
        new BestOfMatch(
            world.getRecords(),
            round,
            List.of(decks0, decks1),
            List.of(flags0, flags1),
            gameModeType,
            pickableDecks,
            arena),
        playerWord0,
        playerWord1);
  }

  /**
   * A best-of round set up on each side's deck with its slot flags, its hands dealt, side 0 first,
   * one draw each.
   */
  private LadderMatch bestOfRound(List<List<String>> decks, List<int[]> flags, int[] words) {
    return new LadderMatch(
        world, world.getRecords(), decks, words, flags, List.of(List.of(), List.of()));
  }

  /**
   * The arena built again for a best-of Duel's next round ({@link BestOfMatch}): every object in
   * the holder leaves at once, every kind's id count starts again from its first id, each side's
   * king is placed at full hit points as the battle placed it, and the next round is set up on each
   * side's deck, its hands dealt, side 0 first, one draw each; the battle plays it from now on.
   *
   * @param decks each side's deck, by card row name
   * @param flags each deck's slot flags, by deck index
   * @param words each side's word, added to its shuffles' draws
   * @return the next round
   */
  private LadderMatch rebuildBestOfArena(List<List<String>> decks, List<int[]> flags, int[] words) {
    EntityHolder holder = world.getHolder();
    checkState(holder.queued().isEmpty(), "the arena is built again with nothing waiting");
    for (BattleEntity entity : List.copyOf(holder.entities())) {
      world.clearingRemoval(entity);
    }
    holder.restartIdCounts();
    world.forgetKingTowers();
    TowerEntity[] kings = placeTowers(tables, KINGS);
    for (int side = 0; side < towers.size(); side++) {
      scheduleSupportAction(tables, towers.get(side).spawnGroup(), kings[side]);
    }
    holder.cleanup();
    LadderMatch round = bestOfRound(decks, flags, words);
    world.setRoundOver(false);
    // A round decided by its tiebreaker held every ordinary hit from the tiebreaker's first step;
    // the next round's do land. Only crown towers stand from the tiebreaker's end to this build.
    world.setHitsHeld(false);
    world.setKingVisit(round::kingVisit);
    this.match = round;
    for (int side = 0; side < 2; side++) {
      world.kingTower(side).makeChampionSlots();
    }
    for (int side = 0; side < 2; side++) {
      world.kingTower(side).championDeckPass(deckChampions(side, round.side(side).deck()));
    }
    return round;
  }

  /**
   * Hands the battle to a match: the mode the battle runs, the kings' visit, and each king's
   * champion slots with each deck's pass over them.
   *
   * @param ladder the match whose sides the battle's plays read
   * @param mode the mode the battle runs: the match itself, or a best-of match around it
   */
  private LadderMatch begin(LadderMatch ladder, BattleMode mode, int playerWord0, int playerWord1) {
    battle.setMode(mode);
    world.setKingVisit(ladder::kingVisit);
    this.match = ladder;
    this.playerWords = new int[] {playerWord0, playerWord1};
    // Each king's two champion slots, then each deck's pass over them, side 0 first: the avatar
    // setup ends its deck's setup with the pass, after the hand is dealt.
    for (int side = 0; side < 2; side++) {
      world.kingTower(side).makeChampionSlots();
    }
    for (int side = 0; side < 2; side++) {
      world.kingTower(side).championDeckPass(deckChampions(side, ladder.side(side).deck()));
    }
    return ladder;
  }

  /**
   * The champion each card of a side's deck summons, by deck index, or null, as the deck pass over
   * the king's champion slots asks them.
   *
   * @param side the side, whose slot flags apply
   * @param deck the deck, by index
   * @throws UnsupportedOperationException for a deck of more than two champion cards
   */
  private List<UnitData> deckChampions(int side, List<MatchCard> deck) {
    MatchSide matchSide = match.side(side);
    List<UnitData> champions = new ArrayList<>();
    int championCards = 0;
    for (int index = 0; index < deck.size(); index++) {
      // The Mirror and a variant card summon nothing of their own. A hero slot's card is asked
      // in its hero form, whose linked champion comes first.
      MatchCard matchCard = deck.get(index);
      boolean hero = (matchSide.slotFlags(index) & MatchSide.HERO_SLOT) != 0;
      String form = matchCard.formRow(hero ? MatchCard.HERO_FORM : MatchCard.BASIC_FORM).name();
      UnitData champion =
          matchCard.mirror() || matchCard.variant() != null
              ? null
              : world.getRecords().cardChampion(form);
      champions.add(champion);
      if (champion != null) {
        championCards++;
      }
    }
    // A deck may hold two champion cards - a hero slot's card counts as one, so a hero next to a
    // champion card, or two hero slots, as Ladder decks of 16.402.18 do - and the deck pass gives
    // each a slot. The pass stops after the second, so a third would get none, which no
    // reference holds.
    if (championCards > 2) {
      throw new UnsupportedOperationException(
          "side "
              + side
              + "'s deck holds "
              + championCards
              + " champion cards, more than the king's two slots, which no reference holds");
    }
    return champions;
  }

  /**
   * Puts other cards in place of cards of a side's deck it has never played, as though its deck had
   * held them from the start: each in the deck index, and so the hand slot or queue place, of the
   * card it replaces, with that index's slot flags. Every count the match keeps by deck index stays
   * as it was, which for a card never played is as at the start. When the cards change the
   * champions the king's deck pass gives its two slots, the pass is made again over the new deck,
   * which only a king whose slots have followed no play yet allows. A tool that deals a side's
   * unseen cards again from the cards a player believes its deck holds uses it, on a battle no
   * command of that side waits in; a battle played as the game plays it never does.
   *
   * <p>Refused, with nothing changed: a deck index out of the deck or named twice, a card that is
   * not one of the tables' cards, a card in a slot the match's set up refuses ({@link
   * LadderMatch#slotHolds}), more than two champion cards, a replaced card that a play of the side
   * was queued for or whose count has moved, and a change of the champion slots once either has
   * followed a play.
   *
   * @param side the side, 0 or 1
   * @param indices the deck indices whose cards are replaced
   * @param cards the cards put there, by card row name, one for each index
   * @throws IllegalArgumentException for a deck index, a card or a slot refused
   * @throws IllegalStateException for a replaced card the side has played, or champion slots that
   *     have followed a play
   */
  public void replaceUnplayedCards(int side, int[] indices, List<String> cards) {
    checkState(match != null, () -> "only a match's deck is dealt again");
    MatchSide matchSide = match.side(side);
    Set<Integer> named = new HashSet<>();
    for (int index : indices) {
      checkArgument(
          index >= 0 && index < matchSide.deck().size() && named.add(index),
          () -> "deck indices in the deck, each once: " + Arrays.toString(indices));
      String card = matchSide.deck().get(index).name();
      boolean queued = false;
      for (QueuedPlay play : queuedPlays) {
        queued |= play.side() == side && play.card().equals(card);
      }
      checkState(
          !queued
              && matchSide.evolutionCount(index) == 0
              && !matchSide.evolutionCountUnknown(index),
          () -> "side " + side + " has played " + card + ", which is not dealt again");
    }
    List<MatchCard> deck;
    List<UnitData> champions;
    try {
      deck = match.deckWith(side, indices, cards);
      champions = deckChampions(side, deck);
    } catch (UnsupportedOperationException e) {
      throw new IllegalArgumentException(
          "the cards "
              + cards
              + " cannot be dealt into side "
              + side
              + "'s deck: "
              + e.getMessage(),
          e);
    }
    TowerEntity king = world.kingTower(side);
    boolean repass = false;
    int found = 0;
    for (int index = Math.min(champions.size(), 8) - 1; index >= 0 && found < 2; index--) {
      if (champions.get(index) != null) {
        found++;
        ChampionController slot = king.championSlot(found);
        repass |= slot.getChampion() != champions.get(index) || slot.getDeckIndex() != index;
      }
    }
    for (int n = found + 1; n <= 2; n++) {
      repass |= king.championSlot(n).getChampion() != null;
    }
    if (repass) {
      for (int n = 1; n <= 2; n++) {
        ChampionController slot = king.championSlot(n);
        checkState(
            slot.getDeployIndex() == -1
                && slot.getCooldownMs() == 0
                && (slot.getState() == ChampionController.UNKNOWN
                    || slot.getState() == ChampionController.ABSENT),
            () ->
                "side "
                    + side
                    + "'s champion slots have followed a play: the cards "
                    + cards
                    + " would change them");
      }
    }
    match.replaceDeck(side, deck);
    if (repass) {
      king.championDeckPass(champions);
    }
  }

  /**
   * Each side's word, added to its shuffle's draw, as the match was started with them.
   *
   * @return side 0's word then side 1's, or null before the match is started
   */
  public int[] getPlayerWords() {
    return playerWords == null ? null : playerWords.clone();
  }

  /**
   * One ability command that has run.
   *
   * @param name the command's name
   * @param side the commanding side
   * @param unit the name of the unit it names
   * @param tick the tick it ran on
   * @param outcome what it came to
   */
  public record AbilityUse(
      String name, int side, String unit, int tick, AbilityCommand.Outcome outcome) {}

  /** Every ability command run so far, in the order they ran. */
  @Getter private final List<AbilityUse> abilityUses = new ArrayList<>();

  /**
   * Queues a player's ability command to run on the given tick, in a match: the tap on a champion's
   * button, naming one unit a card play of the side made. It runs in the command pass of that tick,
   * in order with the card plays, before the tick's entity tick: it passes its gates, pays the
   * ability's cost and has the slot following the unit request its live copies' ability. The
   * command is taken as given: the player's client gives one only from a button it shows ready,
   * which a command refused here might never be.
   *
   * @param tick the tick the command runs on
   * @param side the commanding side
   * @param unit the name of the unit it names, made by a card play run before it
   * @param name the command's name
   */
  public void useAbility(int tick, int side, String unit, String name) {
    if (match == null) {
      throw new UnsupportedOperationException(
          name + ": an ability command outside a match, which has no champion slots");
    }
    queuedAbilities.add(new QueuedAbility(tick - PLAY_DELAY_TICKS, tick, side, unit, -1, name));
    commands.add(
        new Command(
            name,
            CommandKind.ABILITY,
            tick - PLAY_DELAY_TICKS,
            tick,
            side,
            null,
            0,
            0,
            0,
            -1,
            unit,
            -1));
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            CharacterEntity named = playedUnit(unit);
            checkArgument(
                named != null && named.side() == side,
                () -> name + " names " + unit + ", which no play of side " + side + " made");
            abilityUses.add(
                new AbilityUse(
                    name, side, unit, target.getTick(), AbilityCommand.run(world, side, named)));
          }
        });
  }

  /**
   * Queues a player's ability command that names its unit by game object id, as a replay's command
   * does: it carries no row and no play, so only the live entity holding that id answers it (see
   * {@link AbilityCommand#run(BattleWorld, int, int)}). It runs in the command pass of its tick, in
   * order with the card plays, like {@link #useAbility(int, int, String, String)}; the use is
   * recorded under the name of the unit a card play made with that id, or {@code #id} for none. The
   * command is taken as given {@link #PLAY_DELAY_TICKS} ticks before its run.
   *
   * @param tick the tick the command runs on
   * @param side the commanding side
   * @param objectId the game object id of the unit it names
   * @param name the command's name
   */
  public void useAbility(int tick, int side, int objectId, String name) {
    useAbility(tick - PLAY_DELAY_TICKS, tick, side, objectId, name);
  }

  /**
   * Queues a player's ability command that names its unit by game object id and states the tick it
   * was given on, as a replay's command does; otherwise as {@link #useAbility(int, int, int,
   * String)}. The command must run {@link #PLAY_DELAY_TICKS} ticks after its giving ({@link
   * #checkDelay}).
   *
   * @param given the tick the command was given on
   * @param tick the tick the command runs on
   * @param side the commanding side
   * @param objectId the game object id of the unit it names
   * @param name the command's name
   */
  public void useAbility(int given, int tick, int side, int objectId, String name) {
    checkDelay(given, tick, name);
    if (match == null) {
      throw new UnsupportedOperationException(
          name + ": an ability command outside a match, which has no champion slots");
    }
    queuedAbilities.add(new QueuedAbility(given, tick, side, null, objectId, name));
    commands.add(
        new Command(
            name, CommandKind.ABILITY, given, tick, side, null, 0, 0, 0, -1, null, objectId));
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            String unit = "#" + objectId;
            for (Play play : plays) {
              for (CharacterEntity made : play.units()) {
                if (made.getId() == objectId) {
                  unit = made.name();
                }
              }
            }
            abilityUses.add(
                new AbilityUse(
                    name, side, unit, target.getTick(), AbilityCommand.run(world, side, objectId)));
          }
        });
  }

  /**
   * Queues a player's deck pick in a best-of Duel, as a replay's command gives it: the index of one
   * of the side's four decks, run {@link #PLAY_DELAY_TICKS} ticks after its giving ({@link
   * #checkDelay}). At its run it selects the deck for the side's pick, which ends in that step's
   * update ({@link BestOfMatch#pickDeck}). It is not among {@link #getCommands()}, which holds the
   * plays and ability commands a replay of a Ladder match writes.
   *
   * @param given the tick the command was given on
   * @param tick the tick the command runs on
   * @param side the picking side
   * @param index the deck's index among the side's four, as given
   * @param name the command's name
   */
  public void pickDeck(int given, int tick, int side, int index, String name) {
    checkDelay(given, tick, name);
    if (!(battle.getMode() instanceof BestOfMatch)) {
      throw new UnsupportedOperationException(
          name + ": a deck picked by a player's command outside a best-of Duel");
    }
    queue(name, new BestOfMatch.DeckPick(tick, side, index));
  }

  /** The unit a card play run so far made under a name, or null. */
  private CharacterEntity playedUnit(String name) {
    for (Play play : plays) {
      for (CharacterEntity unit : play.units()) {
        if (unit.name().equals(name)) {
          return unit;
        }
      }
    }
    return null;
  }

  /**
   * Queues a card play as a player makes it, between two steps: the play is stamped with the
   * battle's tick counter, the number of the next step, or 1 while the counter is still 0, and runs
   * {@link #PLAY_DELAY_TICKS} ticks after that stamp. The play is taken as given, without the
   * checks a player's client makes as it gives it; {@link PlayerCommands} gives a command of any
   * kind with them.
   *
   * @see #play(int, DeployCard, int, int, int, int, String)
   */
  public void submit(DeployCard card, int level, int side, int x, int y, String name) {
    int given = Math.max(battle.getTick(), 1);
    play(given + PLAY_DELAY_TICKS, card, level, side, x, y, name);
  }

  /**
   * Queues a card play to run on the given tick: at the head of that step the play is worked out
   * against the battle as it stands, and its units are handed to the holder in creation order, so
   * the tick's entity tick admits and visits them. A spell's play casts instead, at the placed
   * point: its area effect, or its projectile from the side's king tower. A troop card with a
   * projectile casts it onto the placed point before its units are made; one with an area effect
   * makes it at the placed point after them. A refused play creates nothing. The play is taken as
   * given {@link #PLAY_DELAY_TICKS} ticks before its run.
   *
   * @param tick the tick the play runs on
   * @param card the card
   * @param level the level it is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void play(int tick, DeployCard card, int level, int side, int x, int y, String name) {
    play(tick - PLAY_DELAY_TICKS, tick, card, level, side, x, y, name);
  }

  /**
   * Queues a card play that states the tick it was given on, as a replay's play does; otherwise as
   * {@link #play(int, DeployCard, int, int, int, int, String)}. The play must run {@link
   * #PLAY_DELAY_TICKS} ticks after its giving ({@link #checkDelay}).
   *
   * @param given the tick the play was given on
   * @param tick the tick the play runs on
   * @param card the card
   * @param level the level it is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void play(
      int given, int tick, DeployCard card, int level, int side, int x, int y, String name) {
    checkDelay(given, tick, name);
    queuedPlays.add(new QueuedPlay(given, tick, side, card.name(), PlayKind.CARD, name));
    given(name, CommandKind.CARD, given, tick, side, card.name(), level, x, y, -1);
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            runPlay(target, given, card, level, side, x, y, name);
          }
        });
  }

  /**
   * Queues a Mirror's play to run on the given tick, in a match: it plays its side's last card
   * again, one level above the Mirror's, for the Mirror's cost plus the card's, and the Mirror goes
   * to the back of the queue. The repeated card is placed or cast as itself, its units named after
   * the play, and staggered as the Mirror's own row staggers them: the Mirror's rows set no
   * stagger, so every unit deploys on the tick the play runs.
   *
   * <p>The item the play carries is built from the side's last card as the play runs. The player's
   * client builds it as the play is given, from the last play of its side it has given and not yet
   * seen placed, else from the king's copy of the last card: a play given two ticks or more before
   * the Mirror is the last card by the Mirror's run once it is placed, so the two agree; a listed
   * play the match refused at its run is repeated instead ({@link #mirrorSource}). Where the
   * client's moment decides, the Mirror is refused, and so is a Mirror outside a match, which has
   * no last card. The play is taken as given {@link #PLAY_DELAY_TICKS} ticks before its run.
   *
   * <p>A Mirror of a champion's card, or of a hero play, which it repeats as the hero row, places a
   * copy one level up even while the first copy lives, and the champion slots hear the play as a
   * play of that row: the slot of its champion follows the copy, as it follows a second play of the
   * card, and the first copy stays as a plain unit. A Mirror of Goblinstein, a champion's card of
   * two groups, places a monster and a doctor of its own: the construction chains the units of each
   * play apart, so the copy's doctor ties to the copy's monster while the first pair lives on, and
   * the first monster's listener hears the play as a play of Goblinstein.
   *
   * @param tick the tick the play runs on
   * @param card the Mirror's card row name
   * @param level the level the Mirror is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void playMirror(int tick, String card, int level, int side, int x, int y, String name) {
    playMirror(tick - PLAY_DELAY_TICKS, tick, card, level, side, x, y, name);
  }

  /**
   * Queues a Mirror's play that states the tick it was given on, as a replay's play does; otherwise
   * as {@link #playMirror(int, String, int, int, int, int, String)}: its item is built as its
   * player's client builds it at that giving. The play must run {@link #PLAY_DELAY_TICKS} ticks
   * after its giving ({@link #checkDelay}).
   *
   * @param given the tick the play was given on
   * @param tick the tick the play runs on
   * @param card the Mirror's card row name
   * @param level the level the Mirror is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void playMirror(
      int given, int tick, String card, int level, int side, int x, int y, String name) {
    checkDelay(given, tick, name);
    if (match == null) {
      throw new UnsupportedOperationException(
          "the Mirror outside a match, which keeps no last card to play again");
    }
    QueuedPlay queued = new QueuedPlay(given, tick, side, card, PlayKind.MIRROR, name);
    queuedPlays.add(queued);
    given(name, CommandKind.MIRROR, given, tick, side, card, level, x, y, -1);
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            runMirror(target, queued, card, level, x, y, name);
          }
        });
  }

  private void runMirror(
      Battle target, QueuedPlay queued, String card, int level, int x, int y, String name) {
    int side = queued.side();
    Play refusedSource = mirrorSource(queued, name);
    checkInRoundDeck(side, card, name);
    int deckIndex = match.deckIndex(side, card);
    // A Mirror in the evolution slot counts its plays as any evolution slot card does, so its item
    // is refused where theirs is.
    if ((match.side(side).slotFlags(deckIndex) & MatchSide.EVOLUTION_SLOT) != 0) {
      checkNoneDue(queued.given(), target.getTick(), side, card, name);
      checkCountKnown(side, deckIndex, card, name);
    }
    MirrorItem item =
        refusedSource == null
            ? match.mirrorItem(side, deckIndex, level)
            : match.mirrorItemOf(side, deckIndex, level, refusedSource.evolution());
    // The gates read the Mirror's own hand slot and the item's cost; a refused play changes
    // nothing.
    int code = match.gate(side, deckIndex, item.cost(), target.getTick());
    if (code != 0) {
      match.mirrorRefused(side, item);
      plays.add(
          new Play(name, side, x, y, target.getTick(), null, List.of(), code, item, null, null));
      return;
    }
    // With nothing to repeat the search is handed the king's last card, finds none and answers no
    // position.
    if (item.repeats() == null) {
      match.mirrorRefused(side, item);
      CardPlacement.Result refused =
          new CardPlacement.Result(CardPlacement.NO_POSITION, 0, 0, null, 0, List.of());
      plays.add(
          new Play(name, side, x, y, target.getTick(), refused, List.of(), 0, item, null, null));
      return;
    }
    // The repeated card is placed as itself, its units staggered as the Mirror's own row staggers
    // them: the item names the Mirror.
    // A champion's card or hero row is repeated as any card: the copy is placed beside a live one
    // as a second play of the card would be, and the champion slots hear the play as a play of the
    // row the item repeats, so the slot of its champion follows the copy. A champion's card of two
    // groups, Goblinstein, is no exception: the construction links the units of this play into a
    // chain of their own, so the copy's doctor ties to the copy's monster.
    DeployCard repeated =
        world.getRecords().withStaggerOfCard(world.getRecords().card(item.repeats().name()), card);
    place(
        target,
        repeated,
        item.level(),
        side,
        x,
        y,
        name,
        () -> match.playMirror(side, item),
        item,
        null,
        null);
  }

  /**
   * The play of its side a Mirror's item repeats in place of the last card, as its player's client
   * builds the item when the player gives the Mirror: from the play of its side given last of those
   * it still lists as promised, else from the king's copy of the last card. A play is listed from
   * the step after it is given until its run places it, or, refused at its run, until {@value
   * #PROMISE_TICKS} ticks after its giving; an ability command's promise names no card and is
   * passed over.
   *
   * <p>A play given the tick before the Mirror is listed too. The client files a play's promise in
   * a staged list when it is given, and the step that follows, the one that moves the tick on to
   * the Mirror's giving, appends it to the list the item reads. The battle's own update runs its
   * steps and then the hand, which builds each card's item again, so the item the Mirror is given
   * with has seen that step.
   *
   * <p>A play of its side given in the Mirror's own tick, before or after the Mirror, is not
   * listed: its promise is still staged when the item is built, as no step runs between two givings
   * of one tick. It runs in the Mirror's run tick, before or after the Mirror, whether the match
   * places or refuses it, and the item is built from the king's copy of the last card, which the
   * king's visit makes after that tick's plays, so a play run before the Mirror in that tick is not
   * repeated.
   *
   * <p>A listed play the match placed at its run is the last card by the Mirror's run, one tick or
   * more later, so the item is built from the last card as the Mirror runs. A listed play the match
   * refused at its run is not, and the item repeats it: its card and the evolution field it
   * carried. Refused: a Mirror given within two ticks of the tick a refused play's promise is
   * dropped, which is not traced to the tick; one whose listed play is a Mirror's, or a variant
   * card's the match refused, which no reference holds. {@link PlayerCommands} refuses a Mirror and
   * another play of its side given in one tick at the giving of whichever of the two comes second
   * ({@link #checkGiving}).
   *
   * @return the listed play the match refused at its run, which the item repeats, or null for an
   *     item built from the last card
   */
  private Play mirrorSource(QueuedPlay queued, String name) {
    int side = queued.side();
    int given = queued.given();
    QueuedPlay last = null;
    Play lastRun = null;
    boolean lastUncertain = false;
    for (QueuedPlay other : queuedPlays) {
      if (other == queued || other.side() != side || other.tick() > queued.tick()) {
        continue;
      }
      int otherGiven = other.given();
      // Given in the Mirror's tick, before or after it: its promise is still staged when the item
      // is built, so the item does not list it. It runs in the Mirror's run tick, before or after
      // the Mirror, and the item reads the king's copy of the last card, which the king's visit
      // makes after that tick's plays have run.
      if (givenInMirrorsTick(queued, other)) {
        continue;
      }
      // Given the tick before the Mirror or earlier, so run one tick or more before the Mirror's
      // run.
      Play run = playNamed(other.name());
      boolean refused = run.matchCode() != 0 || run.result() == null || !run.result().placed();
      // Pending after the step before the giving, the last the client has seen; or refused and
      // its promise not yet dropped, which the first step whose tick reaches its due tick does,
      // within two ticks either way.
      int due = otherGiven + PROMISE_TICKS;
      boolean listed = other.tick() >= given || (refused && due >= given + 2);
      boolean uncertain = !listed && refused && due >= given - 2;
      // Of two plays given in one tick the one queued later is listed later.
      if ((listed || uncertain) && (last == null || otherGiven >= last.given())) {
        last = other;
        lastRun = run;
        lastUncertain = uncertain;
      }
    }
    if (last == null) {
      return null;
    }
    if (lastUncertain) {
      throw new UnsupportedOperationException(
          name
              + ": a Mirror given about the tick the promise of a play of its side refused at its"
              + " run is dropped, which the client may still repeat, is not modelled");
    }
    if (last.kind() == PlayKind.MIRROR) {
      throw new UnsupportedOperationException(
          name
              + ": a Mirror given while its client lists a Mirror's play of its side as promised,"
              + " whose item it would repeat, is not modelled");
    }
    boolean refused =
        lastRun.matchCode() != 0 || lastRun.result() == null || !lastRun.result().placed();
    if (!refused) {
      return null;
    }
    if (last.kind() != PlayKind.CARD) {
      throw new UnsupportedOperationException(
          name
              + ": a Mirror given while its client lists a variant play of its side the match"
              + " refused at its run, which it would repeat as the option played, is not"
              + " modelled");
    }
    return lastRun;
  }

  /**
   * Whether another play of a Mirror's side was given in the Mirror's tick, before or after it, and
   * runs no later than it: a play the player's client does not list yet as it builds the Mirror's
   * item, so the Mirror's run passes over it ({@link #mirrorSource}). A player's giving refuses
   * such a pair ({@link #checkGiving}).
   *
   * @param mirror the Mirror's play
   * @param other another play
   */
  private static boolean givenInMirrorsTick(QueuedPlay mirror, QueuedPlay other) {
    return other != mirror
        && other.side() == mirror.side()
        && other.tick() <= mirror.tick()
        && other.given() >= mirror.given();
  }

  /**
   * Refuses, as not modelled, a play of a side's hand card that its player's client gives now
   * stamped with a given tick, when the battle already knows that it would refuse the play's run,
   * or the run of a Mirror of its side, as not modelled: the same checks those runs make, made with
   * the play's own ticks, so a player's command that would halt a later step is refused before
   * anything is given. Each is settled at the giving, as nothing that can be given after it changes
   * it before the run:
   *
   * <ul>
   *   <li>a Mirror given in the tick of another play of its side, or another play given in the tick
   *       of a Mirror of its side ({@link #givenInMirrorsTick}): the Mirror's run passes over the
   *       other play, as the player's client lists it only from the next step, but the givings' own
   *       lists ({@link PlayerCommands}) count a play as promised from its own giving tick, so the
   *       Mirror's item or the later giving's elixir they work out would not be the client's;
   *   <li>a play of an evolution slot's card, the Mirror's included, while another play of it is
   *       due between the giving and the run ({@link #checkNoneDue}), or after a play of it was
   *       refused at its placement ({@link #checkCountKnown}): only a play of the card due before
   *       the run moves either, and none is given after this one to run before it.
   * </ul>
   *
   * <p>The runs keep their own checks. A play queued on the battle with its run tick, as a
   * replay's, is not checked here.
   *
   * <p>A Mirror given in the tick of another play of its side is refused here though its run is
   * modelled: it is the one check not of a run.
   *
   * @param given the tick the play would be stamped with
   * @param side the playing side
   * @param deckIndex the deck index of the hand's card played
   * @param name the play's name, for the message
   * @throws UnsupportedOperationException for a play whose run the battle would refuse as not
   *     modelled, or a Mirror and another play of its side given in one tick
   */
  void checkGiving(int given, int side, int deckIndex, String name) {
    checkState(match != null, () -> name + ": a player's play is given in a match");
    MatchCard card = match.side(side).deck().get(deckIndex);
    PlayKind kind =
        card.mirror() ? PlayKind.MIRROR : card.variant() != null ? PlayKind.VARIANT : PlayKind.CARD;
    int tick = given + PLAY_DELAY_TICKS;
    QueuedPlay giving = new QueuedPlay(given, tick, side, card.name(), kind, name);
    for (QueuedPlay other : queuedPlays) {
      if (kind == PlayKind.MIRROR && givenInMirrorsTick(giving, other)) {
        throw new UnsupportedOperationException(
            name
                + ": a Mirror given in the tick of another play of its side, which this giving"
                + " would list as promised where the player's client lists it only from the next"
                + " step, is not modelled");
      }
      if (other.kind() == PlayKind.MIRROR && givenInMirrorsTick(other, giving)) {
        throw new UnsupportedOperationException(
            name
                + ": a play given in the tick of the Mirror's play "
                + other.name()
                + " of its side, whose promise this giving would count where the player's client"
                + " counts it only from the next step, is not modelled");
      }
    }
    // The card's deck index as the runs look it up, by its name: an evolution slot's card has one
    // copy in the deck. A variant card is in no evolution slot: the match refuses one there.
    int runIndex = match.deckIndex(side, card.name());
    if (kind != PlayKind.VARIANT
        && (match.side(side).slotFlags(runIndex) & MatchSide.EVOLUTION_SLOT) != 0) {
      checkNoneDue(given, tick, side, card.name(), name);
      checkCountKnown(side, runIndex, card.name(), name);
    }
  }

  /** The play run under the given name. */
  private Play playNamed(String name) {
    for (Play play : plays) {
      if (play.name().equals(name)) {
        return play;
      }
    }
    throw new IllegalStateException(name + " has not run");
  }

  /** The play run under the given name, or null while it has not run. */
  private Play ranPlay(String name) {
    for (Play play : plays) {
      if (play.name().equals(name)) {
        return play;
      }
    }
    return null;
  }

  /**
   * Refuses a command that does not run {@link #PLAY_DELAY_TICKS} ticks after the tick it was given
   * on. The game runs every player's command that many ticks after its giving: a command heard late
   * is run in a history replayed from before its run tick, or, later still, given anew that many
   * ticks before the tick it runs on, so no battle of the game holds another delay. The battle
   * builds a play's item as the player's client built it at the giving, which with another delay
   * would be a client the game does not have.
   *
   * @param given the tick the command was given on
   * @param tick the tick the command runs on
   * @param name the command's name
   */
  private static void checkDelay(int given, int tick, String name) {
    if (tick - given != PLAY_DELAY_TICKS) {
      throw new UnsupportedOperationException(
          name
              + ": a command given on tick "
              + given
              + " to run on tick "
              + tick
              + ", not "
              + PLAY_DELAY_TICKS
              + " ticks later as the game runs every command, is not modelled");
    }
  }

  /**
   * Queues a variant card's play to run on the given tick, in a match, with no command item to name
   * its option, as the debug screen plays it: it is played as the option its player's client picks
   * from the king's elixir as it gives the play, for that option's cost, and the variant card goes
   * to the back of the queue. The option's card is placed and cast as any troop card, its units
   * named after the play. A replay's play carries its option, which {@link #playVariant(int,
   * String, int, int, int, int, int, String)} plays as given.
   *
   * <p>The option is picked after the step {@value #VARIANT_PICK_TICKS} ticks before the run, one
   * older than the step before the play's tick, as its client reads the king, from the king's
   * elixir less the costs its client has promised: each play of its side given and not yet run
   * holds back its item's cost from the step after it is given until its run pays it, so a play
   * that runs in the pick's own tick, before the pick, holds back nothing more once it has paid. An
   * ability command of its side holds back its ability's cost the same way until its run, which
   * releases it whatever the command comes to, so one that has run holds nothing back; a variant
   * play whose option a pending command's cost would change is refused, as no recording holds that
   * cost set aside. A variant play given in the tick of another play or ability command of its side
   * or within the two ticks after, where the client's moment decides whether that cost is held back
   * yet, is refused, and so is one given in the tick after an ability command of its side runs,
   * which runs before the pick, one with a Mirror's play of its side pending, one given within
   * {@value #PROMISE_TICKS} ticks after a play of its side the match refused at its run, which may
   * still hold its cost back, one outside a match, which has no king's elixir, and one run before
   * tick 22, picked before the first step.
   *
   * @param tick the tick the play runs on
   * @param card the variant card's row name
   * @param level the level it is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void playVariant(int tick, String card, int level, int side, int x, int y, String name) {
    if (match == null) {
      throw new UnsupportedOperationException(
          card + " outside a match, which picks its option from a king's elixir");
    }
    checkArgument(
        tick >= VARIANT_PICK_TICKS,
        () ->
            name
                + ": a variant play runs on tick 22 or later, its option picked after the step 22"
                + " ticks before");
    QueuedPlay queued =
        new QueuedPlay(tick - PLAY_DELAY_TICKS, tick, side, card, PlayKind.VARIANT, name);
    queuedPlays.add(queued);
    given(name, CommandKind.VARIANT, tick - PLAY_DELAY_TICKS, tick, side, card, level, x, y, -1);
    int[] option = {-1};
    // The head of the next step sees the battle as the step left it: the pick runs there, before
    // the commands that can change its side's elixir, which are refused.
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return pickTick(queued);
          }

          @Override
          public void execute(Battle target) {
            int promised = promised(queued, name);
            option[0] = match.pickOption(side, card, promised);
            int abilities = abilitiesPromised(queued, name);
            if (abilities > 0 && match.pickOption(side, card, promised + abilities) != option[0]) {
              throw new UnsupportedOperationException(
                  name
                      + ": a variant play given while an ability command of its side is pending,"
                      + " whose cost set aside would change the option picked, is not modelled");
            }
          }
        });
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            checkPromisesKnown(queued, name);
            runVariant(target, queued, card, level, x, y, name, option[0]);
          }
        });
  }

  /**
   * Queues a variant card's play to run on the given tick, in a match, as the option its command
   * carries, as the game's battle plays it: the option's card is placed and cast as any troop card,
   * for that option's cost, and the variant card goes to the back of the queue. The player's client
   * picks the option from the king's elixir at its last hand refresh before it gives the play, a
   * reading the command does not time: it may be a few steps older than the one {@link
   * #playVariant(int, String, int, int, int, int, String)} picks after, so the battle plays the
   * option given and does not pick one. The option drives all the item does: the row cast, its
   * cost, its production stop, and the option a Mirror after it repeats. The play is taken as given
   * {@link #PLAY_DELAY_TICKS} ticks before its run.
   *
   * @param tick the tick the play runs on
   * @param card the variant card's row name
   * @param option the index of the option the command carries, one of the card's options
   * @param level the level it is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void playVariant(
      int tick, String card, int option, int level, int side, int x, int y, String name) {
    playVariant(tick - PLAY_DELAY_TICKS, tick, card, option, level, side, x, y, name);
  }

  /**
   * Queues a variant card's play that states the tick it was given on and the option its command
   * carries, as a replay's play does; otherwise as {@link #playVariant(int, String, int, int, int,
   * int, int, String)}. The play must run {@link #PLAY_DELAY_TICKS} ticks after its giving ({@link
   * #checkDelay}).
   *
   * @param given the tick the play was given on
   * @param tick the tick the play runs on
   * @param card the variant card's row name
   * @param option the index of the option the command carries, one of the card's options
   * @param level the level it is played at, counted from 1
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @param name the play's name: unit {@code k} is named {@code name_k}
   */
  public void playVariant(
      int given,
      int tick,
      String card,
      int option,
      int level,
      int side,
      int x,
      int y,
      String name) {
    checkDelay(given, tick, name);
    if (match == null) {
      throw new UnsupportedOperationException(
          card + " outside a match, which has no hand to play it from");
    }
    SpellVariant variant = match.side(side).deck().get(match.deckIndex(side, card)).variant();
    checkArgument(variant != null, () -> card + " is not a variant card");
    checkArgument(
        option >= 0 && option < variant.options().size(),
        () -> name + ": " + card + " has no option " + option);
    QueuedPlay queued = new QueuedPlay(given, tick, side, card, PlayKind.VARIANT, name);
    queuedPlays.add(queued);
    given(name, CommandKind.VARIANT, given, tick, side, card, level, x, y, option);
    queue(
        name,
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            runVariant(target, queued, card, level, x, y, name, option);
          }
        });
  }

  private void runVariant(
      Battle target,
      QueuedPlay queued,
      String card,
      int level,
      int x,
      int y,
      String name,
      int option) {
    int side = queued.side();
    checkInRoundDeck(side, card, name);
    int deckIndex = match.deckIndex(side, card);
    VariantItem item = match.variantItem(side, deckIndex, option);
    // The gates read the variant card's own hand slot and the option's cost; a refused play
    // changes nothing.
    int code = match.gate(side, deckIndex, item.cost(), target.getTick());
    if (code != 0) {
      plays.add(
          new Play(name, side, x, y, target.getTick(), null, List.of(), code, null, item, null));
      return;
    }
    place(
        target,
        world.getRecords().card(item.spell()),
        level,
        side,
        x,
        y,
        name,
        () -> match.playVariant(side, item),
        null,
        item,
        null);
  }

  /** The tick a variant play's option is picked in, at the head of its step. */
  private static int pickTick(QueuedPlay queued) {
    return queued.tick() - VARIANT_PICK_TICKS + 1;
  }

  /** Whether a queued play has run and paid: placed or cast with no match code. */
  private boolean paid(QueuedPlay queued) {
    for (Play play : plays) {
      if (play.name().equals(queued.name())) {
        return play.matchCode() == 0 && play.result() != null && play.result().placed();
      }
    }
    return false;
  }

  /**
   * The whole elixir a variant play's pick sets aside, as its player's client counts it when it
   * builds the play's item after the step before the pick's tick: the item's cost of each play of
   * its side given at least two ticks before the pick's tick and not run before it. A play that
   * runs in the pick's own tick has run before the pick, as it was queued first: placed, it has
   * paid its cost, which the client, reading the king before that run, held back instead, so it is
   * not counted again; refused at its run, it paid nothing and is counted. Each such play is a deck
   * card's: its item, built here from the side's count, is the one it runs with, a Mirror's or a
   * variant card's being refused. The ability commands' promises are counted apart ({@link
   * #abilitiesPromised}).
   */
  private int promised(QueuedPlay queued, String name) {
    int side = queued.side();
    int pick = pickTick(queued);
    int total = 0;
    for (QueuedPlay other : queuedPlays) {
      int otherGiven = other.given();
      if (other == queued
          || other.side() != side
          || otherGiven > pick - 2
          || other.tick() < pick
          || (other.tick() == pick && paid(other))) {
        continue;
      }
      if (other.kind() != PlayKind.CARD) {
        throw new UnsupportedOperationException(
            name
                + ": a variant play given while a Mirror's play of its side is pending, whose"
                + " item's cost the pick would set aside, is not modelled");
      }
      total += match.item(side, match.deckIndex(side, other.card())).cost();
    }
    return total;
  }

  /**
   * The whole elixir the ability commands of a variant play's side hold back as its pick reads the
   * elixir: the ability's cost of each command of its side given at least two ticks before the
   * pick's tick and run after it. The player's client promises an ability's cost as it gives the
   * command, as it does a play's, and the command's run releases it before its gates, so a command
   * that has run holds nothing back, whatever it came to; one that runs in the pick's tick is
   * refused at the variant play's run.
   */
  private int abilitiesPromised(QueuedPlay queued, String name) {
    int side = queued.side();
    int pick = pickTick(queued);
    int total = 0;
    for (QueuedAbility ability : queuedAbilities) {
      int abilityGiven = ability.given();
      if (ability.side() == side && abilityGiven <= pick - 2 && ability.tick() > pick) {
        total += abilityCost(ability, name);
      }
    }
    return total;
  }

  /**
   * The cost a pending ability command holds back: the ability's cost, in whole elixir, of the unit
   * it names, which the client read as it gave the command. The unit is the one a card play made
   * under the name, or by the id, else the live character holding the id. A command naming no such
   * unit, or one with no ability, is one the client would not have given, and is refused.
   */
  private int abilityCost(QueuedAbility ability, String name) {
    CharacterEntity unit = null;
    if (ability.unit() != null) {
      unit = playedUnit(ability.unit());
    } else {
      for (Play play : plays) {
        for (CharacterEntity made : play.units()) {
          if (made.getId() == ability.objectId()) {
            unit = made;
          }
        }
      }
      for (BattleEntity entity : world.getHolder().entities()) {
        if (unit == null
            && entity.getId() == ability.objectId()
            && entity instanceof CharacterEntity live) {
          unit = live;
        }
      }
    }
    if (unit == null || unit.getData().ability() == null) {
      throw new UnsupportedOperationException(
          name
              + ": a variant play given while an ability command of its side is pending that names"
              + " no unit with an ability, whose cost is not known, is not modelled");
    }
    return unit.getData().ability().manaCost();
  }

  /**
   * Refuses a variant play whose pick may have counted a promise {@link #promised} does not: a play
   * or ability command of its side given from the tick before the pick's on, up to the variant
   * play's, which the client files apart and counts only from the next step, at a moment of the
   * client's not modelled; an ability command of its side that runs in the pick's tick, which the
   * battle runs before the pick; and a play of its side refused at its run within {@value
   * #PROMISE_TICKS} ticks of its giving, whose promise the client keeps until then. An ability
   * command's run releases its promise before its gates, so one refused at its run keeps none.
   */
  private void checkPromisesKnown(QueuedPlay queued, String name) {
    int side = queued.side();
    int given = queued.given();
    int pick = pickTick(queued);
    for (QueuedPlay other : queuedPlays) {
      if (other != queued
          && other.side() == side
          && other.given() >= pick - 1
          && other.tick() <= queued.tick()) {
        throw new UnsupportedOperationException(
            name
                + ": a variant play given within two ticks after another play of its side, whose"
                + " cost the player's client may not yet set aside, is not modelled");
      }
    }
    // A refused play's promise is dropped by the first step whose tick reaches PROMISE_TICKS after
    // its giving; which count of the tick that step reads is not traced, so the window is two
    // ticks wider than the pick's step.
    for (QueuedPlay other : queuedPlays) {
      Play play = ranPlay(other.name());
      if (play == null) {
        continue;
      }
      boolean refused = play.matchCode() != 0 || play.result() == null || !play.result().placed();
      if (play.side() == side
          && refused
          && other.given() + PROMISE_TICKS >= pick - 2
          && play.tick() <= pick) {
        throw new UnsupportedOperationException(
            name
                + ": a variant play given while a play of its side refused at its run may still"
                + " hold back its cost, is not modelled");
      }
    }
    for (QueuedAbility ability : queuedAbilities) {
      int abilityGiven = ability.given();
      if (ability.side() == side && abilityGiven >= pick - 1 && abilityGiven <= given) {
        throw new UnsupportedOperationException(
            name
                + ": a variant play given within two ticks after an ability command of its side,"
                + " whose cost the player's client may not yet set aside, is not modelled");
      }
      if (ability.side() == side && ability.tick() == pick) {
        throw new UnsupportedOperationException(
            name
                + ": a variant play given in the tick after an ability command of its side runs,"
                + " which runs before the pick reads the elixir, is not modelled");
      }
    }
  }

  private void runPlay(
      Battle target, int given, DeployCard card, int level, int side, int x, int y, String name) {
    // In a match the play carries its deck card's item, and first passes the match's gates on the
    // item's cost; a refused play changes nothing.
    Runnable pay = null;
    EvolutionItem item = null;
    DeployCard cast = card;
    if (match != null) {
      checkInRoundDeck(side, card.name(), name);
      int deckIndex = match.deckIndex(side, card.name());
      if ((match.side(side).slotFlags(deckIndex) & MatchSide.EVOLUTION_SLOT) != 0) {
        checkNoneDue(given, target.getTick(), side, card.name(), name);
        checkCountKnown(side, deckIndex, card.name(), name);
      }
      item = match.item(side, deckIndex);
      int code = match.gate(side, deckIndex, item.cost(), target.getTick());
      if (code != 0) {
        // The player's client counts the play it gave all the same: an evolution slot's count
        // moves as for a placed play.
        match.refused(side, item);
        plays.add(
            new Play(name, side, x, y, target.getTick(), null, List.of(), code, null, null, item));
        return;
      }
      EvolutionItem carried = item;
      pay = () -> match.play(side, carried);
      // An evolved or hero play is placed and cast as its row in that form, its units staggered
      // as the deck's card staggers them.
      if (item.field() != 0) {
        cast = world.getRecords().card(item.spell().name()).withStaggerOf(card);
      }
    }
    place(target, cast, level, side, x, y, name, pay, null, null, item);
  }

  /**
   * The identity a play stamps on what it makes (see {@link PlayIdentity}): in a match the deck
   * slot of the deck card it was made from (a Mirror's own), the cast id, the play's evolution
   * field (a Mirror's own; none for a variant card's play) and the card id of the row it is placed
   * as. A play outside a match has no deck slot and no evolution field.
   *
   * <p>The evolution field stands as the variant only when the deck card has a form of that kind: a
   * Mirror in a hero slot has no hero form, so its plays carry none.
   *
   * @param side the playing side
   * @param placed the row the play is placed as: an evolved or hero play's own row, the card a
   *     Mirror repeats, the option a variant card is played as, else the deck card
   */
  private PlayIdentity playIdentity(
      int side,
      DeployCard placed,
      int castId,
      MirrorItem mirror,
      VariantItem variant,
      EvolutionItem evolution) {
    int cardId = world.getRecords().cardId(placed.name());
    if (mirror != null) {
      return new PlayIdentity(
          mirror.index(), castId, variant(side, mirror.index(), mirror.field()), cardId);
    }
    if (variant != null) {
      return new PlayIdentity(variant.index(), castId, 0, cardId);
    }
    if (evolution != null) {
      return new PlayIdentity(
          evolution.index(), castId, variant(side, evolution.index(), evolution.field()), cardId);
    }
    return new PlayIdentity(-1, castId, 0, cardId);
  }

  /**
   * The variant a play of a deck card carries: its evolution field when it names an evolved or a
   * hero form the deck card has, else none.
   *
   * @param side the playing side
   * @param index the deck card's index
   * @param field the play's evolution field
   */
  private int variant(int side, int index, int field) {
    if (field != MatchCard.EVO_FORM && field != MatchCard.HERO_FORM) {
      return 0;
    }
    MatchCard card = match.side(side).deck().get(index);
    return card.formRow(field) != card ? field : 0;
  }

  /**
   * The card id of the deck card a play was made from: the Mirror for a Mirror's play, the variant
   * card for a variant card's, the base card for an evolved or hero play; outside a match the row
   * placed.
   */
  private int deckCardId(
      int side,
      DeployCard placed,
      MirrorItem mirror,
      VariantItem variant,
      EvolutionItem evolution) {
    int index =
        mirror != null
            ? mirror.index()
            : variant != null ? variant.index() : evolution != null ? evolution.index() : -1;
    String deckCard = index < 0 ? placed.name() : match.side(side).deck().get(index).name();
    return world.getRecords().cardId(deckCard);
  }

  /**
   * The identity of a placement, which the game has no counterpart of: a cast of its own (see
   * {@link #nextOwnCastId}), with no deck slot, no evolution field and no card.
   */
  private PlayIdentity ownCast() {
    return new PlayIdentity(-1, nextOwnCastId--, 0, -1);
  }

  /**
   * Refuses a play of a card its side's deck does not hold as the play runs: in a best-of Duel, a
   * card of another of the player's decks than the one the round plays, which no recorded battle
   * holds. A Ladder match's plays are all of its deck.
   */
  private void checkInRoundDeck(int side, String card, String name) {
    if (!match.holds(side, card)) {
      throw new UnsupportedOperationException(
          name
              + ": a play of "
              + card
              + ", which is not in the deck side "
              + side
              + " plays in this round, which no recorded battle holds");
    }
  }

  /**
   * Refuses a play of an evolution slot's card after a play of it that passed the gates was refused
   * at its placement, which no recorded battle holds: whether the player's client counted that play
   * in the count it builds this item from is not established. A player's play given through {@link
   * PlayerCommands} is refused so at its giving ({@link #checkGiving}).
   */
  private void checkCountKnown(int side, int deckIndex, String card, String name) {
    if (match.side(side).evolutionCountUnknown(deckIndex)) {
      throw new UnsupportedOperationException(
          name
              + ": a play of "
              + card
              + ", an evolution slot's card, after a play of it refused at its placement, whose"
              + " count the client may or may not have moved, is not modelled");
    }
  }

  /**
   * Refuses a play of an evolution slot's card while another play of the same card of its side is
   * due in the ticks between the play's giving and its run: the player's client builds the item
   * from the count before that play runs, the item here from the count after. A player's play given
   * through {@link PlayerCommands} is refused so at its giving ({@link #checkGiving}).
   *
   * @param given the tick the play was given on
   * @param tick the tick the play runs on
   */
  private void checkNoneDue(int given, int tick, int side, String card, String name) {
    for (QueuedPlay other : queuedPlays) {
      if (other.side() == side
          && other.card().equals(card)
          && other.tick() >= given
          && other.tick() < tick) {
        throw new UnsupportedOperationException(
            name
                + ": a play of "
                + card
                + ", an evolution slot's card, given while another play of it is due, which the"
                + " client builds from the count before that play, is not modelled");
      }
    }
  }

  /**
   * Places or casts a play that passed the match's gates, if any: the placement worked out, the
   * play paid for and its card cycled, the cast, and the units made.
   *
   * @param pay what pays for a placed play and cycles its card, or null outside a match
   * @param mirror the Mirror's item the play carried, or null
   * @param variant the variant card's item the play carried, or null
   * @param evolution the item a play of any other card carried in a match, or null
   */
  private void place(
      Battle target,
      DeployCard card,
      int level,
      int side,
      int x,
      int y,
      String name,
      Runnable pay,
      MirrorItem mirror,
      VariantItem variant,
      EvolutionItem evolution) {
    CardPlacement.Result result =
        CardPlacement.place(
            world.getTileMap(),
            card,
            x,
            y,
            side,
            maskEntities(target),
            SYMMETRICAL_DEPLOY_SNAP,
            LANE_BASED_DEPLOY_SEQUENCE,
            GameVersions.CLIENT_17_456_DATA.contains(world.getRecords().tables().version()));
    // In a match, the units carry the king's count of card plays before this one.
    int deployIndex = match != null ? match.side(side).getDeployCounter() : -1;
    // The cast id the play stamps on everything it makes: that same count in a match, else a cast
    // of the play's own.
    int castId = match != null ? deployIndex : nextOwnCastId--;
    // The play's identity, which it stamps on everything it makes, and the card id of the deck
    // card it was made from, which the projectiles its cast throws carry.
    PlayIdentity identity = playIdentity(side, card, castId, mirror, variant, evolution);
    int deckCardId = deckCardId(side, card, mirror, variant, evolution);
    // A play placed or cast pays for itself and cycles its card before anything is made.
    if (pay != null && result.placed()) {
      pay.run();
    }
    // A play of a deck card refused at its placement leaves an evolution slot's count unknown.
    if (evolution != null && !result.placed()) {
      match.placementRefused(side, evolution);
    }
    // The cast comes before the units are made: a troop card's projectile is queued ahead of them.
    if (card.casts() && result.placed()) {
      // The card item's level field; the hand is not modelled, so it is the level played, less 1.
      world.castSpell(
          card, level - 1, side, result.x(), result.y(), name, deployIndex, identity, deckCardId);
    }
    List<CharacterEntity> units = new ArrayList<>();
    // A card that is a group links each unit it makes after the one made before it.
    CharacterEntity previous = null;
    for (CardPlacement.Unit unit : result.units()) {
      // The construction applies a played unit's starting buff again after its level setter's,
      // with no source and the play's level, which no row played by a card asks for.
      if (unit.unit().startingBuff() != null) {
        throw new UnsupportedOperationException(
            unit.unit().name()
                + " is played with a StartingBuff, which the play applies again, not modelled");
      }
      if (unit.tunnels()) {
        if (card.group()) {
          throw new UnsupportedOperationException(
              card.name() + " is a group whose unit tunnels, which no card is, not modelled");
        }
        CharacterEntity tunnelled =
            tunnel(target, unit, level, side, result.x(), result.y(), name, deployIndex);
        tunnelled.setIdentity(identity);
        units.add(tunnelled);
        continue;
      }
      boolean waits = unit.start().state() == InitialDelay.WAITING;
      CharacterEntity character =
          new CharacterEntity(
              world,
              unit.unit(),
              name + "_" + unit.index(),
              side,
              unit.x(),
              unit.y(),
              level,
              unit.lane(),
              waits ? unit.start().waitMs() : -1);
      character.setDeployIndex(deployIndex);
      character.setIdentity(identity);
      // Linked as it is made, before the setter that sets it deploying.
      if (card.group()) {
        character.linkAfter(previous);
        previous = character;
      }
      // The construction sets the unit deploying before it queues it, and entering that state
      // makes the riders of a row that attaches its children: they are queued first. It makes a
      // row's push after them, which finds nobody: the command pass runs between the holder's
      // post-pass, which empties the spatial index, and the next pre-pass, which fills it. A unit
      // that waits its turn makes them both as its state visit sets it deploying, its riders then
      // queued after it.
      if (!waits) {
        character.enteredDeploying();
        // The change ends with the combat gate, as every change of state does: the unit deploys
        // with its targeting component switched off.
        character.deployGate();
      }
      target.getHolder().add(character);
      // The opening cleanup that admits it starts it, deploying or still waiting its turn: its
      // row's starting action is queued with its own delay, so one without runs in its phase-1
      // pending pass of the play tick, before its first component visit. Starting it here queues
      // the same entry for the same pass.
      world.getEvents().characterPlayed(character);
      world.getEvents().characterPlacedInFormation(character, unit);
      character.start();
      units.add(character);
    }
    // A troop card that makes an area effect as well makes it at the placed point after its units,
    // at the card's level, as the cast's construction comes before its area effect.
    if (!card.spell() && card.areaEffect() != null && result.placed()) {
      world.castSpell(
          card, level - 1, side, result.x(), result.y(), name, deployIndex, identity, deckCardId);
    }
    // The play is sent to every listener of a card play after its units are made: never to those
    // its own units start, which are listed only in their pending pass.
    if (result.placed()) {
      String played = card.name();
      if (mirror != null) {
        played = match.side(side).deck().get(mirror.index()).name();
      } else if (variant != null) {
        played = match.side(side).deck().get(variant.index()).name();
      } else if (evolution != null) {
        played = match.side(side).deck().get(evolution.index()).name();
      }
      world.cardPlayed(side, card.name(), played, variant != null);
    }
    // In a match the champion slots hear the play after its cast.
    if (match != null && result.placed()) {
      UnitData champion = world.getRecords().cardChampion(card.name());
      world.championCardPlayed(
          side,
          champion,
          champion == null ? List.of() : world.getRecords().familyChampions(card.name()),
          deployIndex,
          name);
    }
    plays.add(
        new Play(
            name,
            side,
            x,
            y,
            target.getTick(),
            result,
            List.copyOf(units),
            0,
            mirror,
            variant,
            evolution));
  }

  /**
   * The characters a placement's mask reads: every character of the battle, the live list and then
   * the ones still queued.
   */
  private static List<MaskEntity> maskEntities(Battle target) {
    return maskEntities(target, w -> true);
  }

  /** The characters of a battle as the deploy mask reads them, those a filter keeps. */
  private static List<MaskEntity> maskEntities(Battle target, Predicate<? super WorldEntity> kept) {
    List<MaskEntity> entities = new ArrayList<>();
    List<BattleEntity> all = new ArrayList<>(target.getHolder().entities());
    all.addAll(target.getHolder().queued());
    for (BattleEntity entity : all) {
      if (entity instanceof WorldEntity w && kept.test(w)) {
        entities.add(
            PlacementSearch.maskEntity(
                w.getData(),
                w.side(),
                w.getView().getX(),
                w.getView().getY(),
                w.getView().isAlive()));
      }
    }
    return entities;
  }

  /**
   * The battle's characters as the placement search reads them now, the live list then the queued
   * ones, those a filter keeps: what {@link #searchPlacement} builds its deploy mask from with
   * every character kept. A tool that draws where a card may land, as a player's screen shades it,
   * hands this to {@link PlacementSearch#mask} and {@link PlacementSearch#landingTiles}, keeping
   * only what its player sees. Changes nothing.
   *
   * @param kept which characters and towers to keep
   */
  public List<MaskEntity> placementEntities(Predicate<? super WorldEntity> kept) {
    return maskEntities(battle, kept);
  }

  /**
   * Works out where a play of a card would be placed against the battle as it stands now, as the
   * play's own placement does, and changes nothing: no play is queued, nothing is paid and no unit
   * is made. A play given now runs {@link #PLAY_DELAY_TICKS} ticks later against the battle as it
   * stands then, so the two can differ when the characters around the point move in between.
   *
   * @param card the card
   * @param side the placing side
   * @param x the requested point in game units
   * @param y the requested point in game units
   * @return what the placement comes to now: refused, or the placed point and each unit's position
   */
  public CardPlacement.Result previewPlacement(DeployCard card, int side, int x, int y) {
    return CardPlacement.place(
        world.getTileMap(),
        card,
        x,
        y,
        side,
        maskEntities(battle),
        SYMMETRICAL_DEPLOY_SNAP,
        LANE_BASED_DEPLOY_SEQUENCE,
        GameVersions.CLIENT_17_456_DATA.contains(world.getRecords().tables().version()));
  }

  /**
   * Runs a play's placement search alone against the battle as it stands now, as a player's screen
   * runs it on the point a card is dropped on: the tile the play is sent on, which its run, {@link
   * #PLAY_DELAY_TICKS} ticks later, searches from again against the battle as it stands then. No
   * map check comes before it, so a point the map check refuses, off the map or on a tower, is
   * moved as any other. Changes nothing.
   *
   * @param card the card the search places
   * @param side the placing side
   * @param x the dropped point in game units
   * @param y the dropped point in game units
   * @return the tile found, as a point in game units, or null when no legal tile is found
   */
  public int[] searchPlacement(DeployCard card, int side, int x, int y) {
    return CardPlacement.search(
        world.getTileMap(), card, x, y, side, maskEntities(battle), SYMMETRICAL_DEPLOY_SNAP);
  }

  /**
   * Plays a unit that tunnels: made and levelled as any troop, it is handed over onto its own king
   * tower and aimed at the placed point - not its formation point - in the spawn-pathfinding state,
   * then queued with its registration visit, in which it searches its route and takes its first
   * step. It is started as any played unit is.
   */
  private CharacterEntity tunnel(
      Battle target,
      CardPlacement.Unit unit,
      int level,
      int side,
      int pointX,
      int pointY,
      String name,
      int deployIndex) {
    CharacterEntity character =
        new CharacterEntity(
            world,
            unit.unit(),
            name + "_" + unit.index(),
            side,
            unit.x(),
            unit.y(),
            level,
            unit.lane(),
            -1);
    character.setDeployIndex(deployIndex);
    // The king that fills the side's tower slot, which the setup placed; it is never removed.
    TowerEntity king = null;
    for (BattleEntity entity : target.getHolder().entities()) {
      if (entity instanceof TowerEntity tower && tower.getData().king() && tower.side() == side) {
        king = tower;
      }
    }
    character.tunnelFrom(king.getView().getX(), king.getView().getY(), pointX, pointY);
    target.getHolder().addRegistered(character);
    world.getEvents().characterPlayed(character);
    character.start();
    return character;
  }

  /**
   * Queues the placement of one character on the given tick. The command runs at the head of that
   * tick's step, so the step's opening cleanup admits the character and its first deploy countdown
   * step is that same tick. The placement starts the character: its row's starting action, when it
   * has one, runs in its phase-1 pending pass of the step, before its first component visit.
   *
   * @param tick the tick the placement is due on
   * @param data the character's published columns
   * @param level the character's level, counted from 1
   * @param side the side that owns the character
   * @param x deploy position in game units
   * @param y deploy position in game units
   * @return the character, which has no id until the holder admits it
   */
  public CharacterEntity deploy(int tick, UnitData data, int level, int side, int x, int y) {
    return deploy(tick, data, level, side, x, y, data.name());
  }

  /**
   * Queues the placement of one character under a name of its own, for a battle with more than one
   * character of the same row. The character starts deploying without its setter's entry, so a row
   * that pushes the enemies around it as a card play sets it deploying pushes nobody; the cast its
   * card makes as it plays is a play's, which a placement makes none of.
   *
   * @param tick the tick the placement is due on
   * @param data the character's published columns
   * @param level the character's level, counted from 1
   * @param side the side that owns the character
   * @param x deploy position in game units
   * @param y deploy position in game units
   * @param name the character's unique name within the battle
   * @return the character, which has no id until the holder admits it
   */
  public CharacterEntity deploy(
      int tick, UnitData data, int level, int side, int x, int y, String name) {
    if (data.spawnAttach()) {
      throw new UnsupportedOperationException(
          data.name() + " makes its riders as a card play sets it deploying; play it by its card");
    }
    CharacterEntity character = new CharacterEntity(world, data, name, side, x, y, level);
    // A placement stands for a cast of its own.
    character.setIdentity(ownCast());
    battle.queue(
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            target.getHolder().add(character);
            // The placement starts it: its starting action waits for its first pending pass.
            character.start();
          }
        });
    return character;
  }

  /**
   * Places an area effect on the given tick, in the command pass at the head of that step, as a
   * spell's play would: the step's opening cleanup admits it, and it updates in that same step.
   *
   * @param tick the tick it is placed on
   * @param row its row
   * @param level its level, counted from 1
   * @param side its side
   * @param x its point along the width
   * @param y its point along the length
   * @param name its name
   */
  public void placeAreaEffect(
      int tick, String row, int level, int side, int x, int y, String name) {
    battle.queue(
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            AreaEffectData data = world.getRecords().areaEffect(row);
            AreaEffectEntity areaEffect =
                world.createAreaEffect(
                    row,
                    x,
                    y,
                    side,
                    PackedLevel.fromLevel(level, data.rarity()),
                    name,
                    "placed",
                    null);
            // A placement stands for a cast of its own.
            areaEffect.setIdentity(ownCast());
          }
        });
  }

  /**
   * Places an action owner: an object with a position, a side, a level and an action holder and
   * nothing else, standing in for the objects that run spawn rows in the data. It is handed to the
   * holder at once and admitted by the next cleanup, so it stands from the next step on.
   *
   * @param name its name, which the children it spawns are named after
   * @param side its side
   * @param x its position in game units
   * @param y its position in game units
   * @param packedLevel its level, packed
   */
  public ActionOwnerEntity addActionOwner(String name, int side, int x, int y, int packedLevel) {
    ActionOwnerEntity owner = new ActionOwnerEntity(world, name, side, x, y, packedLevel);
    battle.getHolder().add(owner);
    return owner;
  }

  /**
   * Schedules an action on an owner in the command pass of the given tick, as the owner's own
   * starting action would be scheduled: with the row's own delay, not asked to start at once, and
   * the owner as its cause. Outside every pending pass, an action with no delay waits for the first
   * pending pass of that tick.
   *
   * @param tick the tick the schedule is made on
   * @param owner the owner
   * @param action the action
   */
  public void scheduleAction(int tick, SpawnHost owner, BattleAction action) {
    battle.queue(
        new BattleCommand() {
          @Override
          public int tick() {
            return tick;
          }

          @Override
          public void execute(Battle target) {
            owner
                .actionHolder()
                .schedule(action, ActionHolder.OWN_DELAY, false, owner.actionHolder());
          }
        });
  }
}
