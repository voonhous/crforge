/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.core.battle.unit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.Shipped;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.spawn.PlayIdentity;
import org.crforge.core.battle.spawn.SpawnHost;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A buff whose row sets SwitchTeam, landed by the hit of a projectile that flies to a point after
 * its damage: the carrier moves to the side the projectile was launched for until the buff is
 * removed, or until it dies. The scenes use the archer card whose arrow lands such a buff; the
 * buff's time is written into the arrow's row, so nothing the scenes check is the game's value.
 */
class BattleSwitchTeamTest {

  /** The card whose arrow lands the buff. */
  private static final String ARCHER = "SuperEliteArcher";

  /** The archer's arrow. */
  private static final String ARROW = "SuperEliteArcherArrow";

  /** The buff the arrow lands. */
  private static final String CHARM = "SuperEliteArcherCharm";

  /** The charm's time, written into the arrow's row. */
  private static final int CHARM_MS = 2000;

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  @TempDir Path folder;

  /** The configured tables with the charm's time written into the arrow's row. */
  private GameTables charmTables() throws IOException {
    return charmTables(CHARM_MS);
  }

  /** The configured tables with a charm's time written into the arrow's row. */
  private GameTables charmTables(int charmMs) throws IOException {
    return GameData.altered(
        folder,
        "projectiles",
        rows -> {
          ObjectNode columns = GameData.columns(rows, ARROW);
          columns.put("BuffTime", charmMs);
          columns.remove("BuffTimeIncreasePerLevel");
        });
  }

  /** A side and identity of an entity seen at the end of a tick. */
  private record Seen(int tick, int side, PlayIdentity identity) {}

  /** The ticks at which a watched entity's side changed, with what it changed to. */
  private static List<Seen> watch(Standard1v1Battle battle, WorldEntity entity, int lastTick) {
    List<Seen> changes = new ArrayList<>();
    int side = entity.side();
    while (battle.getBattle().getTick() <= lastTick
        && battle.getWorld().liveObject(entity.getId()) == entity) {
      battle.getBattle().step();
      if (entity.side() != side) {
        side = entity.side();
        changes.add(new Seen(battle.getBattle().getTick() - 1, side, entity.identity()));
      }
    }
    return changes;
  }

  /** The first live character of a row on a side. */
  private static CharacterEntity character(Standard1v1Battle battle, String row, int side) {
    for (BattleEntity entity : battle.getWorld().getHolder().entities()) {
      if (entity instanceof CharacterEntity unit
          && unit.getData().name().equals(row)
          && unit.side() == side) {
        return unit;
      }
    }
    return null;
  }

  private static void run(Standard1v1Battle battle, int lastTick) {
    while (battle.getBattle().getTick() <= lastTick) {
      battle.getBattle().step();
    }
  }

  /** The first play tick of a match. */
  private static int firstPlay() {
    return Shipped.startCooldownTicks() + 20;
  }

  @Test
  @DisplayName(
      "the arrow moves an enemy Knight to the archer's side with no deck slot, its cast id kept,"
          + " and the charm's time later moves it back, still with no deck slot")
  void theArrowMovesItsTargetAndItsEndMovesItBack() throws IOException {
    Standard1v1Battle battle = new Standard1v1Battle(charmTables());
    battle.startLadderMatch(Collections.nCopies(8, ARCHER), Collections.nCopies(8, "Knight"), 0, 0);
    int tick = firstPlay();
    battle.play(tick, battle.getWorld().getRecords().card("Knight"), LEVEL, 1, 3500, 22000, "k");
    battle.play(tick, battle.getWorld().getRecords().card(ARCHER), LEVEL, 0, 3500, 12000, "a");
    run(battle, tick);
    CharacterEntity knight = character(battle, "Knight", 1);
    assertThat(knight).isNotNull();
    PlayIdentity played = knight.identity();
    assertThat(played.deckSlot()).isNotNegative();

    List<Seen> changes = watch(battle, knight, tick + 400);

    assertThat(changes).hasSizeGreaterThanOrEqualTo(2);
    Seen moved = changes.get(0);
    Seen back = changes.get(1);
    assertThat(moved.side()).isZero();
    assertThat(moved.identity().deckSlot()).isEqualTo(-1);
    assertThat(moved.identity().castId()).isEqualTo(played.castId());
    assertThat(moved.identity().cardId()).isEqualTo(played.cardId());
    assertThat(back.side()).isEqualTo(1);
    assertThat(back.tick() - moved.tick()).isEqualTo(CHARM_MS / 50);
    assertThat(back.identity().deckSlot()).isEqualTo(-1);
    assertThat(back.identity().castId()).isEqualTo(played.castId());
  }

  @Test
  @DisplayName(
      "the arrow moves a princess tower, which stays listed with its own side's towers, and leaves"
          + " a king that takes the charm where it is")
  void aPrincessTowerMovesAndAKingStays() throws IOException {
    Standard1v1Battle battle = new Standard1v1Battle(charmTables());
    LadderMatch match =
        battle.startLadderMatch(
            Collections.nCopies(8, ARCHER), Collections.nCopies(8, "Knight"), 0, 0);
    int tick = firstPlay();
    battle.play(tick, battle.getWorld().getRecords().card(ARCHER), LEVEL, 0, 3500, 12000, "a");
    TowerEntity king = battle.getWorld().kingTower(1);
    List<TowerEntity> princesses = List.copyOf(battle.getWorld().princessTowers(1));
    boolean princessMoved = false;
    boolean kingCharmed = false;
    while (battle.getBattle().getTick() <= tick + 600) {
      battle.getBattle().step();
      for (TowerEntity tower : princesses) {
        if (tower.side() == 0) {
          princessMoved = true;
          assertThat(match.crowns(0)).isZero();
          assertThat(battle.getWorld().princessTowers(1)).contains(tower);
        }
      }
      if (king.getBuffs().items().stream().anyMatch(i -> i.getBuff().name().equals(CHARM))) {
        kingCharmed = true;
        assertThat(king.side()).isEqualTo(1);
      }
    }
    assertThat(princessMoved).isTrue();
    assertThat(kingCharmed).isTrue();
  }

  @Test
  @DisplayName(
      "a charm of the other side's archer on a charmed Knight moves it back at once and lists no"
          + " charm of its own")
  void anOpposedCharmUndoesTheFirst() throws IOException {
    Standard1v1Battle battle = new Standard1v1Battle(charmTables());
    List<String> deck1 = new ArrayList<>();
    for (int i = 0; i < 4; i++) {
      deck1.add("Knight");
      deck1.add(ARCHER);
    }
    battle.startLadderMatch(Collections.nCopies(8, ARCHER), deck1, 0, 0);
    int tick = firstPlay();
    battle.play(tick, battle.getWorld().getRecords().card("Knight"), LEVEL, 1, 3500, 22000, "k");
    battle.play(tick, battle.getWorld().getRecords().card(ARCHER), LEVEL, 0, 3500, 12000, "a");
    battle.play(tick + 50, battle.getWorld().getRecords().card(ARCHER), LEVEL, 1, 3500, 27000, "b");
    run(battle, tick);
    CharacterEntity knight = character(battle, "Knight", 1);
    List<Integer> undone = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void buffRemoved(int at, WorldEntity target, BuffInstance buff) {
                if (target == knight
                    && buff.getBuff().name().equals(CHARM)
                    && buff.getSide() == 0) {
                  // Removed by side 1's charm, not by its time: the Knight lists no charm after.
                  if (buff.getRemaining() > 0) {
                    undone.add(at);
                    assertThat(knight.side()).isEqualTo(1);
                  }
                }
              }
            });
    run(battle, tick + 600);
    assertThat(undone).isNotEmpty();
  }

  @Test
  @DisplayName(
      "a charmed Skeleton Barrel dies moved back to its own side, so its death spawn is made for"
          + " that side")
  void aCharmedCarrierDiesOnItsOwnSide() throws IOException {
    Standard1v1Battle battle = new Standard1v1Battle(charmTables());
    battle.startLadderMatch(
        Collections.nCopies(8, ARCHER), Collections.nCopies(8, "SkeletonBalloon"), 0, 0);
    int tick = firstPlay();
    battle.play(
        tick, battle.getWorld().getRecords().card("SkeletonBalloon"), LEVEL, 1, 3500, 22000, "s");
    battle.play(tick, battle.getWorld().getRecords().card(ARCHER), LEVEL, 0, 3500, 12000, "a");
    run(battle, tick);
    CharacterEntity balloon = character(battle, "SkeletonBalloon", 1);
    List<Integer> spawnSides = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void characterSpawned(
                  int at, SpawnHost source, CharacterEntity child, int x, int y) {
                if (source == balloon) {
                  spawnSides.add(child.side());
                }
              }
            });
    boolean charmed = false;
    while (battle.getBattle().getTick() <= tick + 600
        && battle.getWorld().liveObject(balloon.getId()) == balloon) {
      battle.getBattle().step();
      charmed |= balloon.side() == 0;
    }
    assertThat(charmed).isTrue();
    assertThat(spawnSides).isNotEmpty().containsOnly(1);
  }

  @Test
  @DisplayName(
      "the charm applied by anything but a projectile's hit, here a Zap's area written to carry it,"
          + " is refused")
  void aCharmFromAnAreaEffectIsRefused() throws IOException {
    GameTables tables = charmTables();
    GameData.alterLoaded(
        folder,
        "area_effect_objects",
        rows -> GameData.columns(rows, "Zap").put("Buff", CHARM).put("BuffTime", CHARM_MS));
    tables = GameTables.load(folder);
    Standard1v1Battle battle = new Standard1v1Battle(tables);
    battle.startLadderMatch(Collections.nCopies(8, "Zap"), Collections.nCopies(8, "Knight"), 0, 0);
    int tick = firstPlay();
    battle.play(tick, battle.getWorld().getRecords().card("Knight"), LEVEL, 1, 3500, 22000, "k");
    battle.play(tick + 30, battle.getWorld().getRecords().card("Zap"), LEVEL, 0, 3500, 22000, "z");

    assertThatThrownBy(() -> run(battle, tick + 60))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining("a buff that switches teams")
        .hasMessageContaining("not by a projectile's hit");
  }

  @Test
  @DisplayName(
      "an area effect made by a Knight the charm holds on the other side, here the area its hits"
          + " are written to make, is refused")
  void anAreaEffectOfACharmedMakerIsRefused() throws IOException {
    charmTables(20000);
    GameData.alterLoaded(
        folder,
        "characters",
        rows -> GameData.columns(rows, "Knight").put("AreaEffectOnHit", "Zap"));
    GameTables tables = GameTables.load(folder);
    Standard1v1Battle battle = new Standard1v1Battle(tables);
    battle.startLadderMatch(Collections.nCopies(8, ARCHER), Collections.nCopies(8, "Knight"), 0, 0);
    int tick = firstPlay();
    battle.play(tick, battle.getWorld().getRecords().card("Knight"), LEVEL, 1, 3500, 22000, "k");
    battle.play(tick, battle.getWorld().getRecords().card(ARCHER), LEVEL, 0, 3500, 12000, "a");

    assertThatThrownBy(() -> run(battle, tick + 600))
        .isInstanceOf(UnsupportedOperationException.class)
        .hasMessageContaining(
            "makes the area effect Zap while a buff that switches teams holds it");
  }
}
