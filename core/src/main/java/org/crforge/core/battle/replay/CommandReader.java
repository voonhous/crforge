/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.replay;

import static org.crforge.core.battle.replay.ReadingContext.required;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.crforge.core.battle.data.BattleRecords;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.BestOfMatch;
import org.crforge.core.battle.unit.Standard1v1Battle;

/**
 * The reader of a replay's commands ({@code cmd[i]}), for a {@link ReplayScenario}: each command by
 * its type, a card play ({@link PlayReader}), an ability command ({@link AbilityReader}) or a
 * best-of Duel's deck pick ({@link PickReader}), any other type refused; the checks every command
 * shares, the tick it was given on ({@link #givenTick}) and the side its account names ({@link
 * #side}); and the order of the commands' ledger lines ({@link #writeLedger}). Every command is
 * read against both sides' decks as one record ({@link Decks}). It holds the tables (a command
 * type's refusal names their data version), the command types, the three readers it calls and the
 * reading's context, which its ledger lines go to. It holds nothing of one replay: what a command
 * reads of the replay comes in its arguments.
 *
 * <p>It is called at two points of {@link ReplayScenario#translate}: {@link #command} for each
 * command, after both sides' decks and avatars and the input summary; then, after the last command,
 * {@link #writeLedger}, so that the commands' ledger lines come after the bare pin a play's read
 * writes ({@code sid}), and a reading that stops at a command writes none of them, as they always
 * have.
 */
final class CommandReader {

  /** The game tables, whose data version a command type's refusal names. */
  private final GameTables tables;

  /** The command types of the tables' data version, or null when they are not established. */
  private final CommandTypes commandTypes;

  /** The context's ledger ({@link ReadingContext#mapping}): the very same live map. */
  private final Map<String, String> mapping;

  /** The reader of a card play: a plain card, the Mirror or a variant card. */
  private final PlayReader playReader;

  /** The reader of an ability command. */
  private final AbilityReader abilityReader;

  /** The reader of a best-of Duel's deck pick. */
  private final PickReader pickReader;

  /**
   * @param tables the game tables the replay is read against
   * @param records the battle's reading of the tables, which a variant card's options are read
   *     through
   * @param format the fields of the tables' data version's replays or generated cases, or null for
   *     none established
   * @param commandTypes the command types the commands are read by, or null for none established
   * @param replayRows the rows the scenario's data ids name
   * @param context the reading's context, which the commands' ledger lines and refusals go to
   */
  CommandReader(
      GameTables tables,
      BattleRecords records,
      ReplayFormat format,
      CommandTypes commandTypes,
      ReplayRows replayRows,
      ReadingContext context) {
    this.tables = tables;
    this.commandTypes = commandTypes;
    this.mapping = context.mapping();
    this.playReader = new PlayReader(tables, records, format, replayRows, context);
    this.abilityReader = new AbilityReader(context);
    this.pickReader = new PickReader(commandTypes, context);
  }

  /**
   * One command, read by its type: a play or an ability command, any other type refused.
   *
   * @param decks both sides' decks as the commands read them
   */
  void command(
      JsonNode command,
      int index,
      Decks decks,
      List<ScenarioPlan.Play> plays,
      List<ScenarioPlan.Ability> abilities,
      List<ScenarioPlan.Pick> picks) {
    boolean bestOf = decks.bestOf();
    String field = "cmd[" + index + "]";
    int type = required(command, "ct").asInt();
    if (commandTypes == null) {
      throw new UnsupportedScenarioException(
          "the command type "
              + type
              + " of data version "
              + tables.version()
              + ", whose command types are not established",
          field + ".ct");
    }
    if (bestOf) {
      bestOfCommand(field, type);
    }
    if (bestOf && type == commandTypes.deckPick()) {
      picks.add(pickReader.pick(command, index, decks));
    } else if (type == commandTypes.play()) {
      plays.add(playReader.play(command, index, decks));
    } else if (type == commandTypes.ability()) {
      abilities.add(abilityReader.ability(command, index, decks));
    } else {
      throw new UnsupportedScenarioException("the command type " + type, field + ".ct");
    }
  }

  /**
   * A command type of a best-of Duel: a play, an ability command or a deck pick, the last only
   * where the version's replays have established it. Whether a play runs while a deck pick runs is
   * the battle's to refuse ({@link BestOfMatch}), as the pick's end depends on the picks.
   */
  private void bestOfCommand(String field, int type) {
    if (type != commandTypes.play()
        && type != commandTypes.ability()
        && (commandTypes.deckPick() == CommandTypes.NONE || type != commandTypes.deckPick())) {
      throw new UnsupportedScenarioException(
          "the command type "
              + type
              + " in a best-of Duel of data version "
              + tables.version()
              + ", which is neither a play, an ability command nor an established deck pick",
          field + ".ct");
    }
  }

  /**
   * Writes the commands' ledger lines, after the last command: the command type, the deck pick's
   * ({@link PickReader#writeLedger}), the given tick, the run tick and the account every command
   * reads, the ability command's ({@link AbilityReader#writeLedger}) and the play's ({@link
   * PlayReader#writeLedger}), in that order.
   *
   * @param bestOf whether the scenario's game mode is a best-of Duel ({@link BattleHeader#bestOf})
   */
  void writeLedger(boolean bestOf) {
    int play = commandTypes == null ? -1 : commandTypes.play();
    int ability = commandTypes == null ? -1 : commandTypes.ability();
    int deckPick = commandTypes == null ? CommandTypes.NONE : commandTypes.deckPick();
    mapping.put(
        "cmd[i].ct",
        "consumed: "
            + play
            + ", a card play, or "
            + ability
            + ", an ability command"
            + (bestOf && deckPick != CommandTypes.NONE
                ? ", or in a best-of Duel " + deckPick + ", a deck pick"
                : "")
            + "; any other is unsupported. Every kind runs in the scenario's order within a tick");
    pickReader.writeLedger(bestOf);
    mapping.put(
        "cmd[i].c.t",
        "consumed: the tick the command was given on, Standard1v1Battle.play's or useAbility's"
            + " given tick, which the battle builds a play's item from as the player's client"
            + " built it; one before tick 1, which a client never stamps, is unsupported");
    mapping.put(
        "cmd[i].c.t2",
        "consumed: the tick the command runs on, Standard1v1Battle.play's or useAbility's tick;"
            + " one other than "
            + Standard1v1Battle.PLAY_DELAY_TICKS
            + " ticks after the given tick, the delay the game runs every command at, is"
            + " unsupported");
    mapping.put(
        "cmd[i].c.idHi/idLo",
        "consumed: the commanding side, the side whose avatar has this account id");
    abilityReader.writeLedger();
    playReader.writeLedger();
  }

  /**
   * The tick a command was given on ({@code t}), checked against the tick it runs on ({@code t2}).
   * A player's client stamps a command with the battle's tick counter, or 1 before the first step,
   * and the game runs every command {@link Standard1v1Battle#PLAY_DELAY_TICKS} ticks after that
   * stamp: one heard late runs in a history replayed from before its run tick, or, later still, is
   * stamped anew that many ticks before the tick it runs on. So no battle of the game holds a
   * command given before tick 1 or run at another delay, and the battle, which builds a play's item
   * as the player's client built it at the giving, refuses one.
   */
  static int givenTick(JsonNode body, int index) {
    String field = "cmd[" + index + "].c";
    int given = required(body, "t").asInt();
    int run = required(body, "t2").asInt();
    if (given < 1) {
      throw new UnsupportedScenarioException(
          "a command given before tick 1, which a player's client never stamps",
          field + ".t=" + given);
    }
    if (run - given != Standard1v1Battle.PLAY_DELAY_TICKS) {
      throw new UnsupportedScenarioException(
          "a command run "
              + (run - given)
              + " ticks after it was given, where the game runs every command "
              + Standard1v1Battle.PLAY_DELAY_TICKS
              + " ticks after, which no battle of the game holds",
          field + ".t=" + given + ", " + field + ".t2=" + run);
    }
    return given;
  }

  /** The side a command's account id names: the side whose avatar has it. */
  static int side(JsonNode body, String field, List<int[]> accounts) {
    int hi = required(body, "idHi").asInt();
    int lo = required(body, "idLo").asInt();
    int side = -1;
    for (int s = 0; s < 2; s++) {
      if (accounts.get(s)[0] == hi && accounts.get(s)[1] == lo) {
        side = s;
      }
    }
    if (side < 0) {
      throw new IllegalArgumentException(field + " names the account " + hi + "/" + lo);
    }
    return side;
  }
}
