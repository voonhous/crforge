/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.battle;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.match.LadderMatch;
import org.crforge.core.battle.match.MatchCard;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.pathfinding.GridEntityState;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The state a drawing animates an entity by, read from the frames of a battle stepped: the attack
 * and movement clocks, the height and the {@link EntityView.Drawing} values, each held to the
 * battle's own rows and to what the battle does with it.
 */
class EntityViewDrawingTest {

  /** The most steps a test waits for something to happen. */
  private static final int PATIENCE = 400;

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The hand-written character row a test adds. */
  private static final String UNIT = "TestDrawnUnit";

  /** A champion's card, and seven cheap cards which cycle it back for little elixir a play. */
  private static final String QUEEN = "ArcherQueen";

  private static final String SKELETONS = "Skeletons";

  private static final List<String> QUEEN_DECK =
      List.of(QUEEN, SKELETONS, SKELETONS, SKELETONS, SKELETONS, SKELETONS, SKELETONS, SKELETONS);

  @TempDir Path folder;

  @Test
  @DisplayName(
      "a walker's deploy countdown runs down first, then its movement clock runs up, both by a"
          + " step's time; a tower's movement clock stays at 0")
  void theDeployCountdownAndTheMovementClock() throws IOException {
    BattleSession session = written(row -> {});
    int deployTime = deployUnit(session, 0, 3500, 10000).getData().deployTimeMs();

    EntityView unit = await(session, UNIT);
    assertThat(unit.drawing().deployCountdownMs()).isBetween(1, deployTime);
    while (unit.drawing().deployCountdownMs() > 0) {
      assertThat(unit.deploying()).isTrue();
      assertThat(unit.moveTimeMs()).isZero();
      EntityView next = stepped(session, unit);
      assertThat(next.drawing().deployCountdownMs())
          .isEqualTo(unit.drawing().deployCountdownMs() - Battle.STEP_MS);
      unit = next;
    }
    unit = awaitUnit(session, unit, e -> e.moveTimeMs() > 0);
    for (int i = 0; i < 10; i++) {
      EntityView next = stepped(session, unit);
      assertThat(next.y()).as("it walks").isGreaterThan(unit.y());
      assertThat(next.moveTimeMs()).isEqualTo(unit.moveTimeMs() + Battle.STEP_MS);
      unit = next;
    }
    assertThat(tower(session, 1, false).moveTimeMs()).isZero();
  }

  @Test
  @DisplayName("a hit lands in the step the attack time crosses a multiple of the hit speed")
  void theAttackTimeCrossesTheHitSpeed() throws IOException {
    BattleSession session = written(row -> {});
    EntityView tower = tower(session, 1, false);
    CharacterEntity core = deployUnit(session, 0, tower.x(), tower.y() - 3000);

    EntityView unit = await(session, UNIT);
    assertThat(unit.hitSpeedMs()).isEqualTo(core.getData().hitSpeedMs()).isPositive();
    assertThat(unit.attackTimeMs()).isZero();
    int hits = 0;
    for (int i = 0; i < PATIENCE && hits < 2; i++) {
      EntityView next = stepped(session, unit);
      EntityView struck = find(session, tower.id());
      boolean crossed =
          next.attackTimeMs() / next.hitSpeedMs() > unit.attackTimeMs() / unit.hitSpeedMs();
      assertThat(struck.hitPoints() < tower.hitPoints())
          .as("step %d: attack time %d, then %d", i, unit.attackTimeMs(), next.attackTimeMs())
          .isEqualTo(crossed);
      hits += crossed ? 1 : 0;
      tower = struck;
      unit = next;
    }
    assertThat(hits).isEqualTo(2);
  }

  @Test
  @DisplayName("a flier stands at its row's flying height, a walker on the ground")
  void aCharactersHeight() throws IOException {
    BattleSession flying = written(row -> row.put("FlyingHeight", 3500));
    CharacterEntity flier = deployUnit(flying, 0, 3500, 10000);
    assertThat(await(flying, UNIT).z()).isEqualTo(flier.getData().flyingHeight()).isPositive();

    BattleSession walking = session(GameData.tables(), false);
    deploy(walking, "Knight", 0, 3500, 10000);
    assertThat(await(walking, "Knight").z()).isZero();
  }

  @Test
  @DisplayName(
      "a projectile carries its height and where its flight started, which stays as it flies, and"
          + " no character state")
  void aProjectilesHeightAndStart() {
    BattleSession session = only("Fireball");
    EntityView king = tower(session, 0, true);
    EntityView target = tower(session, 1, false);
    assertThat(session.play(0, 0, target.x(), target.y())).isTrue();

    EntityView ball = await(session, e -> e.kind() == EntityView.Kind.PROJECTILE, "a Fireball");
    ProjectileEntity core = (ProjectileEntity) session.getBattle().getWorld().liveObject(ball.id());
    assertThat(ball.z()).isEqualTo(core.getZ()).isPositive();
    assertThat(ball.drawing().startX()).isEqualTo(core.getStartX());
    assertThat(ball.drawing().startY()).isEqualTo(core.getStartY());
    // It is thrown from its side's king tower.
    assertThat(Math.abs(ball.drawing().startX() - king.x())).isLessThanOrEqualTo(king.radius());
    assertThat(Math.abs(ball.drawing().startY() - king.y())).isLessThanOrEqualTo(king.radius());
    assertThat(ball.attackTimeMs()).isZero();
    assertThat(ball.hitSpeedMs()).isZero();
    assertThat(ball.moveTimeMs()).isZero();

    EntityView later = ball;
    for (int i = 0; i < 5; i++) later = stepped(session, later);
    assertThat(later.y()).isGreaterThan(ball.y());
    assertThat(later.z()).isEqualTo(core.getZ()).isNotEqualTo(ball.z());
    assertThat(later.drawing().startX()).isEqualTo(ball.drawing().startX());
    assertThat(later.drawing().startY()).isEqualTo(ball.drawing().startY());
  }

  @Test
  @DisplayName("a spell's later waves wait before they fly, their wait running down by a step")
  void laterWavesWait() {
    assertThat(GameData.tables().table("spells_other").row("Arrows").intValue("ProjectileWaves"))
        .isGreaterThan(1);
    BattleSession session = only("Arrows");
    assertThat(session.play(0, 0, 9000, 22000)).isTrue();

    EntityView arrow = await(session, e -> e.drawing().delayMs() > 0, "a wave that waits");
    assertThat(arrow.kind()).isEqualTo(EntityView.Kind.PROJECTILE);
    while (arrow.drawing().delayMs() > 0) {
      EntityView next = stepped(session, arrow);
      assertThat(next.drawing().delayMs())
          .isEqualTo(Math.max(arrow.drawing().delayMs() - Battle.STEP_MS, 0));
      if (next.drawing().delayMs() > 0) {
        assertThat(next.y()).as("it has not flown yet").isEqualTo(arrow.y());
      }
      arrow = next;
    }
  }

  @Test
  @DisplayName("an area effect has no height and none of the drawing state")
  void anAreaEffect() {
    BattleSession session = only("Poison");
    assertThat(session.play(0, 0, 9500, 20500)).isTrue();
    EntityView area = await(session, e -> e.kind() == EntityView.Kind.AREA_EFFECT, "the Poison");
    assertThat(area.z()).isZero();
    assertThat(area.drawing()).isEqualTo(EntityView.Drawing.NONE);
  }

  @Test
  @DisplayName(
      "a building that hides while it does not attack counts up to its hide time and is hidden"
          + " there")
  void theHideCounter() {
    GameRow row =
        building(r -> r.bool("HidesWhenNotAttacking") && r.intValue("HideTimeMs") > 0, "hides");
    BattleSession session = session(GameData.tables(), false);
    deploy(session, row.name(), 0, 9500, 8500);

    EntityView building = await(session, row.name());
    assertThat(building.drawing().hideCounterMs()).isZero();
    building = awaitUnit(session, building, e -> e.drawing().hideCounterMs() > 0);
    assertThat(building.drawing().hideCounterMs()).isLessThan(row.intValue("HideTimeMs"));
    assertThat(building.hidden()).isFalse();
    building = awaitUnit(session, building, EntityView::hidden);
    assertThat(building.drawing().hideCounterMs()).isEqualTo(row.intValue("HideTimeMs"));
    building = stepped(session, building);
    assertThat(building.drawing().hideCounterMs()).isEqualTo(row.intValue("HideTimeMs"));
  }

  @Test
  @DisplayName("a king tower is inactive until it is hit; a princess tower never is")
  void aSleepingKing() {
    BattleSession session = only("Fireball");
    EntityView king = tower(session, 1, true);
    assertThat(king.drawing().inactive()).isTrue();
    assertThat(tower(session, 1, false).drawing().inactive()).isFalse();

    assertThat(session.play(0, 0, king.x(), king.y())).isTrue();
    king = awaitUnit(session, king, e -> !e.drawing().inactive());
    assertThat(king.hitPoints()).isLessThan(king.maxHitPoints());
    assertThat(tower(session, 0, true).drawing().inactive()).isTrue();
  }

  @Test
  @DisplayName("a unit whose row sets the NO_DAMAGE tag says no hit damages it; another does not")
  void aUnitNoHitDamages() throws IOException {
    BattleSession session = written(row -> row.put("GameTagsToSet", "NO_DAMAGE"));
    deployUnit(session, 0, 3500, 10000);
    deploy(session, "Knight", 0, 14500, 10000);
    EntityView unit = await(session, UNIT);
    unit = awaitUnit(session, unit, e -> !e.deploying());
    assertThat(unit.drawing().noDamage()).isTrue();
    assertThat(await(session, "Knight").drawing().noDamage()).isFalse();
  }

  @Test
  @DisplayName("a spawner's countdown runs down to its firing and starts over from its pause")
  void aSpawnersCountdown() {
    // One child at a time and a pause between them, read from the data, not named.
    GameRow row =
        building(
            r ->
                !r.string("SpawnCharacter").isEmpty()
                    && r.intValue("SpawnPauseTime") >= 1
                    && r.intValue("SpawnInterval") == 0
                    && r.intValue("SpawnLimit") == 0
                    && r.intValue("SpawnStartTime") >= 1
                    && r.intValue("SpawnStartTime") <= 5000,
            "spawns in waves");
    BattleSession session = session(GameData.tables(), false);
    deploy(session, row.name(), 0, 9500, 8500);

    EntityView spawner = await(session, row.name());
    assertThat(spawner.drawing().spawnCountdownMs()).isEqualTo(row.intValue("SpawnStartTime"));
    spawner =
        awaitUnit(
            session, spawner, e -> e.drawing().spawnCountdownMs() < row.intValue("SpawnStartTime"));
    int children = troops(session);
    while (troops(session) == children) {
      EntityView next = stepped(session, spawner);
      if (troops(session) == children) {
        assertThat(next.drawing().spawnCountdownMs())
            .isEqualTo(spawner.drawing().spawnCountdownMs() - Battle.STEP_MS)
            .isPositive();
      } else {
        assertThat(next.drawing().spawnCountdownMs())
            .isEqualTo(
                spawner.drawing().spawnCountdownMs()
                    - Battle.STEP_MS
                    + row.intValue("SpawnPauseTime"));
      }
      spawner = next;
    }
  }

  @Test
  @DisplayName("an elixir collector counts up to its payout, which takes its generation time off")
  void aCollectorsTimer() {
    GameRow row =
        building(
            r ->
                r.intValue("ManaCollectAmount") > 0
                    && r.intValue("ManaGenerateTimeMs") <= PATIENCE * Battle.STEP_MS / 2,
            "collects elixir");
    int period = row.intValue("ManaGenerateTimeMs");
    BattleSession session = only("Knight");
    // Side 0 spends its elixir first, so the payout has room under the elixir limit.
    assertThat(session.play(0, 0, 3500, 4000)).isTrue();
    deploy(session, row.name(), 0, 9500, 8500);

    EntityView collector = await(session, row.name());
    assertThat(collector.drawing().productionMs()).isZero();
    collector = awaitUnit(session, collector, e -> e.drawing().productionMs() > 0);
    boolean paid = false;
    for (int i = 0; i < PATIENCE && !paid; i++) {
      if (BattleAdapter.frame(session).sides().get(0).wholeElixir() >= 7) {
        session.play(0, 0, 3500, 4000);
      }
      EntityView next = stepped(session, collector);
      int counted = collector.drawing().productionMs() + Battle.STEP_MS;
      paid = counted >= period;
      assertThat(next.drawing().productionMs()).isEqualTo(paid ? counted - period : counted);
      collector = next;
    }
    assertThat(paid).as("%s paid", row.name()).isTrue();
  }

  @Test
  @DisplayName("a tunnelling unit is underground until it surfaces")
  void aTunnellingUnit() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    battle.play(0, GameData.card("Miner"), LEVEL, 0, 3500, 25500, "Miner");
    BattleSession session = BattleSession.of(battle);
    EntityView miner = await(session, "Miner");
    assertThat(miner.state()).isEqualTo(GridEntityState.SPAWN_PATHFIND);
    assertThat(miner.drawing().underground()).isTrue();
    miner = awaitUnit(session, miner, e -> e.state() != GridEntityState.SPAWN_PATHFIND);
    assertThat(miner.drawing().underground()).isFalse();
  }

  @Test
  @DisplayName(
      "a played champion is its side's active champion, no other unit is, and a second copy takes"
          + " over from the first")
  void theLatestChampionIsActive() {
    Standard1v1Battle battle = championBattle();
    BattleSession session = BattleSession.of(battle);
    CharacterEntity first = playWhenReady(battle, QUEEN, 3500, 4000, "q");
    // Kept where she stands, so she takes no tower and the match runs on through the cycle.
    first.setActive(CharacterEntity.MOVEMENT_SLOT, false);
    assertThat(find(session, first.getId()).drawing().activeChampion()).isTrue();
    for (int i = 0; !inHand(battle.getMatch(), QUEEN); i++) {
      assertThat(i).as("plays to cycle her back").isLessThan(QUEEN_DECK.size());
      CharacterEntity skeleton = playWhenReady(battle, SKELETONS, 14500, 4000, "s" + i);
      for (CharacterEntity unit : battle.getPlays().getLast().units()) {
        unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      }
      assertThat(find(session, skeleton.getId()).drawing().activeChampion()).isFalse();
    }
    CharacterEntity second = playWhenReady(battle, QUEEN, 3500, 5000, "q2");
    assertThat(find(session, second.getId()).drawing().activeChampion()).isTrue();
    assertThat(find(session, first.getId()).drawing().activeChampion()).isFalse();
  }

  @Test
  @DisplayName("a clone of the active champion is not active, and the champion stays so")
  void aClonedChampionIsNotActive() {
    Standard1v1Battle battle = championBattle();
    BattleSession session = BattleSession.of(battle);
    CharacterEntity queen = playWhenReady(battle, QUEEN, 3500, 4000, "q");
    queen.setActive(CharacterEntity.MOVEMENT_SLOT, false);
    battle.placeAreaEffect(battle.getBattle().getTick(), "Clone", LEVEL, 0, 3500, 4000, "C");
    EntityView clone = await(session, e -> e.hasStatus(UnitStatus.Kind.CLONE), "the clone");
    assertThat(clone.name()).isEqualTo(queen.getData().name());
    assertThat(clone.drawing().activeChampion()).isFalse();
    assertThat(find(session, queen.getId()).drawing().activeChampion()).isTrue();
  }

  /** A battle with passive towers on tables with a hand-written walker, its columns added to. */
  private BattleSession written(Consumer<ObjectNode> columns) throws IOException {
    return session(
        GameData.altered(
            folder, "characters", rows -> columns.accept(WrittenRows.walker(rows, UNIT))),
        false);
  }

  private static BattleSession session(GameTables tables, boolean towersAttack) {
    return BattleSession.of(new Standard1v1Battle(tables, LEVEL, towersAttack));
  }

  /** A Ladder battle of two decks of one card, stepped to the first tick a play may be given at. */
  private static BattleSession only(String card) {
    List<String> deck = Collections.nCopies(8, card);
    BattleSession session = BattleSession.ladder(GameData.tables(), deck, deck);
    while (session.tick() < session.match().getStartCooldownTicks()) step(session);
    return session;
  }

  /** The first building row that meets a condition, so no test names one. */
  private static GameRow building(Predicate<GameRow> wanted, String what) {
    return GameData.tables().table("buildings").rows().stream()
        .filter(wanted)
        .findFirst()
        .orElseThrow(() -> new AssertionError("no building row that " + what));
  }

  private static CharacterEntity deployUnit(BattleSession session, int side, int x, int y) {
    return deploy(session, UNIT, side, x, y);
  }

  private static CharacterEntity deploy(BattleSession session, String row, int side, int x, int y) {
    Standard1v1Battle battle = session.getBattle();
    return battle.deploy(
        session.tick() + 1, battle.getWorld().getRecords().unit(row), LEVEL, side, x, y);
  }

  private static void step(BattleSession session) {
    assertThat(session.step()).as("%s", session.messages()).isTrue();
  }

  /** Steps once and reads an entity again. */
  private static EntityView stepped(BattleSession session, EntityView entity) {
    step(session);
    EntityView next = find(session, entity.id());
    assertThat(next).as("%s still in the battle", entity.name()).isNotNull();
    return next;
  }

  /** Steps until an entity meets a condition. */
  private static EntityView awaitUnit(
      BattleSession session, EntityView entity, Predicate<EntityView> wanted) {
    return await(session, e -> e.id() == entity.id() && wanted.test(e), entity.name());
  }

  private static EntityView await(BattleSession session, String row) {
    return await(session, e -> e.name().equals(row), row);
  }

  private static EntityView await(
      BattleSession session, Predicate<EntityView> wanted, String what) {
    for (int i = 0; i < PATIENCE; i++) {
      step(session);
      for (EntityView entity : BattleAdapter.frame(session).entities()) {
        if (wanted.test(entity)) return entity;
      }
    }
    throw new AssertionError("waited " + PATIENCE + " steps for " + what);
  }

  /** An entity in the session's current frame, or null when it has gone. */
  private static EntityView find(BattleSession session, int id) {
    return BattleAdapter.frame(session).entities().stream()
        .filter(e -> e.id() == id)
        .findFirst()
        .orElse(null);
  }

  /** A side's king tower, or its first princess tower. */
  private static EntityView tower(BattleSession session, int side, boolean king) {
    return BattleAdapter.frame(session).entities().stream()
        .filter(e -> e.kind() == EntityView.Kind.TOWER && e.side() == side && e.king() == king)
        .findFirst()
        .orElseThrow();
  }

  private static int troops(BattleSession session) {
    return (int)
        BattleAdapter.frame(session).entities().stream()
            .filter(e -> e.kind() == EntityView.Kind.TROOP)
            .count();
  }

  /** A match with passive towers whose side 0 holds the champion in its opening hand. */
  private static Standard1v1Battle championBattle() {
    List<String> knights = Collections.nCopies(8, "Knight");
    for (int seed = 0; seed < 100; seed++) {
      Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, false);
      if (inHand(battle.startLadderMatch(QUEEN_DECK, knights, seed, 0), QUEEN)) return battle;
    }
    throw new AssertionError("no shuffle dealt " + QUEEN + " into the opening hand");
  }

  private static boolean inHand(LadderMatch match, String card) {
    List<MatchCard> deck = match.side(0).deck();
    return Arrays.stream(match.side(0).getHand().slots())
        .anyMatch(index -> index >= 0 && deck.get(index).name().equals(card));
  }

  /**
   * Steps until side 0 holds a card and the elixir for it, plays it and runs the play's tick;
   * returns the play's first unit.
   */
  private static CharacterEntity playWhenReady(
      Standard1v1Battle battle, String card, int x, int y, String name) {
    LadderMatch match = battle.getMatch();
    int cost = GameData.records().matchCard(card).cost();
    int limit = battle.getBattle().getTick() + 1000;
    while (battle.getBattle().getTick() < match.getStartCooldownTicks()
        || !inHand(match, card)
        || match.side(0).wholeElixir() < cost) {
      assertThat(battle.getBattle().getTick()).as("%s ready", card).isLessThan(limit);
      battle.getBattle().step();
    }
    battle.play(battle.getBattle().getTick(), GameData.card(card), LEVEL, 0, x, y, name);
    battle.getBattle().step();
    Standard1v1Battle.Play play = battle.getPlays().getLast();
    assertThat(play.name()).isEqualTo(name);
    assertThat(play.matchCode()).as("%s passes the match's gates", name).isZero();
    return play.units().get(0);
  }
}
