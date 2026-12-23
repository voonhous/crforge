/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.battle;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.crforge.core.battle.Battle;
import org.crforge.core.battle.BattleEntity;
import org.crforge.core.battle.GameData;
import org.crforge.core.battle.WrittenRows;
import org.crforge.core.battle.action.ActionRow;
import org.crforge.core.battle.action.SetCharacterLevel;
import org.crforge.core.battle.data.GameRow;
import org.crforge.core.battle.data.GameTables;
import org.crforge.core.battle.projectile.ProjectileEntity;
import org.crforge.core.battle.unit.AreaEffectEntity;
import org.crforge.core.battle.unit.CharacterEntity;
import org.crforge.core.battle.unit.Standard1v1Battle;
import org.crforge.core.battle.unit.WorldEntity;
import org.crforge.core.battle.unit.WorldObserver;
import org.crforge.core.pathfinding.combat.DamageResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What has happened to an entity, read from the frames of a battle stepped: each value of {@link
 * EntityView.Events}, and the height before a projectile's last move and the sum of a character's
 * level changes, each held to what the frames show happening.
 */
class EntityViewEventsTest {

  /** The most steps a test waits for something to happen. */
  private static final int PATIENCE = 400;

  private static final int LEVEL = Standard1v1Battle.DEFAULT_LEVEL;

  /** The folder of the tables a test writes last. */
  private Path tables;

  /** The hand-written rows: a unit under test, the enemy it meets and the shot the unit fires. */
  private static final String UNIT = "TestEventUnit";

  private static final String ENEMY = "TestEventEnemy";

  private static final String SHOT = "TestEventShot";

  /** How far the hand-written shot shakes its shooter, in game units. */
  private static final int SHOOTER_SHAKE = 500;

  @TempDir Path folder;

  @Test
  @DisplayName("a spawner's firings are counted, each in the step its children come in")
  void aSpawnersFirings() {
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
    assertThat(events(spawner)).isEqualTo(EntityView.Events.NONE);
    int fired = 0;
    for (int i = 0; i < PATIENCE && fired < 2; i++) {
      int children = troops(session);
      EntityView next = stepped(session, spawner);
      if (troops(session) > children) {
        fired++;
        assertThat(events(next).spawnAgeMs()).isZero();
      } else if (fired > 0) {
        assertThat(events(next).spawnAgeMs())
            .isEqualTo(events(spawner).spawnAgeMs() + Battle.STEP_MS);
      }
      assertThat(events(next).spawns()).isEqualTo(fired);
      spawner = next;
    }
    assertThat(fired).isEqualTo(2);
    EntityView child = await(session, e -> e.kind() == EntityView.Kind.TROOP, "a child");
    assertThat(events(child).arrival()).isEqualTo(EntityView.Arrival.NONE);
  }

  @Test
  @DisplayName("an elixir collector's payout is counted in the step its timer starts over")
  void aCollectorsPayout() {
    GameRow row =
        building(
            r ->
                r.intValue("ManaCollectAmount") > 0
                    && r.intValue("ManaGenerateTimeMs") <= PATIENCE * Battle.STEP_MS / 2,
            "collects elixir");
    BattleSession session = only("Knight");
    // Side 0 spends its elixir first, so the payout has room under the elixir limit.
    assertThat(session.play(0, 0, 3500, 4000)).isTrue();
    deploy(session, row.name(), 0, 9500, 8500);

    EntityView collector = await(session, row.name());
    boolean paid = false;
    for (int i = 0; i < PATIENCE && !paid; i++) {
      if (BattleAdapter.frame(session).sides().get(0).wholeElixir() >= 7) {
        session.play(0, 0, 3500, 4000);
      }
      EntityView next = stepped(session, collector);
      paid = next.drawing().productionMs() < collector.drawing().productionMs();
      assertThat(events(next).collects()).isEqualTo(paid ? 1 : 0);
      assertThat(events(next).collectAgeMs()).isEqualTo(paid ? 0 : -1);
      collector = next;
    }
    assertThat(paid).as("%s paid", row.name()).isTrue();
    assertThat(events(stepped(session, collector)).collectAgeMs()).isEqualTo(Battle.STEP_MS);
  }

  @Test
  @DisplayName(
      "a launch is told in the step the projectile comes in; a card's spell is no launch of the"
          + " king tower it is thrown from")
  void aLaunch() throws IOException {
    BattleSession session = shooters(unit -> {}, shot -> {});
    EntityView shooter = still(session, UNIT, 0, 9500, 10000);
    still(session, ENEMY, 1, 10500, 13000);
    assertThat(events(shooter).launchAgeMs()).isEqualTo(-1);
    await(session, SHOT);
    shooter = find(session, shooter.id());
    assertThat(events(shooter).launchAgeMs()).isZero();
    assertThat(events(stepped(session, shooter)).launchAgeMs()).isEqualTo(Battle.STEP_MS);

    BattleSession spell = only("Fireball");
    assertThat(spell.play(0, 0, 9500, 20500)).isTrue();
    await(spell, e -> e.kind() == EntityView.Kind.PROJECTILE, "the Fireball");
    assertThat(events(tower(spell, 0, true)).launchAgeMs()).isEqualTo(-1);
  }

  @Test
  @DisplayName(
      "a shot whose row shakes both kicks the troop that fires it away from its aim and shakes the"
          + " troop it hits")
  void aShotThatShakes() throws IOException {
    BattleSession session = shooters(unit -> {}, shot -> {});
    EntityView shooter = still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 10500, 13000);

    shooter = awaitUnit(session, shooter, e -> events(e).launchAgeMs() == 0);
    assertThat(find(session, target.id()).drawing().events().targetShakeAgeMs()).isEqualTo(-1);
    EntityView.Events fired = events(shooter);
    assertThat(fired.kickAgeMs()).isZero();
    assertThat(fired.shakeDirX()).isNegative();
    assertThat(fired.shakeDirY()).isNegative();
    assertThat(Math.hypot(fired.shakeDirX(), fired.shakeDirY()))
        .isBetween(SHOOTER_SHAKE - 2.0, SHOOTER_SHAKE + 2.0);

    int full = target.hitPoints();
    target = awaitUnit(session, target, e -> events(e).targetShakeAgeMs() >= 0);
    assertThat(events(target).targetShakeAgeMs()).isZero();
    assertThat(target.hitPoints()).isLessThan(full);
    assertThat(events(target).kickAgeMs()).isEqualTo(-1);
    assertThat(events(stepped(session, target)).targetShakeAgeMs()).isEqualTo(Battle.STEP_MS);
  }

  @Test
  @DisplayName("a body that flies through a troop shakes it from the body towards the troop")
  void aFlyingBodyShakesFromItself() throws IOException {
    BattleSession session = shooters(unit -> {}, EntityViewEventsTest::flyingBody);
    still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 9500, 13000);
    target = awaitUnit(session, target, e -> events(e).targetShakeAgeMs() == 0);
    EntityView struck = target;
    EntityView body =
        BattleAdapter.frame(session).entities().stream()
            .filter(e -> e.kind() == EntityView.Kind.PROJECTILE)
            .findFirst()
            .orElseThrow();
    assertThat(events(struck).shakeDirX()).isEqualTo(struck.x() - body.x());
    assertThat(events(struck).shakeDirY()).isEqualTo(struck.y() - body.y()).isNotZero();
  }

  @Test
  @DisplayName("no shot shakes a tower, as its shooter or as its target")
  void noTowerShakes() throws IOException {
    String towerShot =
        GameData.tables().table("buildings").row("PrincessTower").string("Projectile");
    writeShooters(unit -> {}, shot -> {});
    GameData.alterLoaded(
        tables,
        "projectiles",
        rows ->
            GameData.columns(rows, towerShot)
                .put("ShakesShooter", SHOOTER_SHAKE)
                .put("ShakesTargets", true));
    BattleSession session = session(GameTables.load(tables), true);
    EntityView tower = tower(session, 1, false);
    EntityView shooter = still(session, UNIT, 0, tower.x(), tower.y() - 4500);

    tower = awaitUnit(session, tower, e -> events(e).damageAgeMs() >= 0);
    tower = awaitUnit(session, tower, e -> events(e).launchAgeMs() >= 0);
    assertThat(events(tower).kickAgeMs()).isEqualTo(-1);
    assertThat(events(tower).targetShakeAgeMs()).isEqualTo(-1);
    shooter = awaitUnit(session, shooter, e -> events(e).targetShakeAgeMs() >= 0);
    assertThat(events(shooter).kickAgeMs()).isNotNegative();
  }

  @Test
  @DisplayName(
      "a hit that leaves its target alive is a damage in the step the hit points fall, and points"
          + " from the attacker to its target")
  void aDirectHit() throws IOException {
    BattleSession session = written(unit -> {}, enemy -> {});
    EntityView attacker = still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 9900, 11000);
    boolean hit = false;
    for (int i = 0; i < PATIENCE && !hit; i++) {
      EntityView next = stepped(session, target);
      hit = next.hitPoints() < target.hitPoints();
      assertThat(events(next).damageAgeMs()).isEqualTo(hit ? 0 : -1);
      assertThat(events(next).hitAgeMs()).isEqualTo(hit ? 0 : -1);
      target = next;
    }
    assertThat(hit).isTrue();
    EntityView from = find(session, attacker.id());
    assertThat(events(target).hitDirX()).isEqualTo(target.x() - from.x()).isPositive();
    assertThat(events(target).hitDirY()).isEqualTo(target.y() - from.y()).isPositive();
    assertThat(events(stepped(session, target)).damageAgeMs()).isEqualTo(Battle.STEP_MS);
  }

  @Test
  @DisplayName("a hit a shield takes whole is a damage, though the hit points stay")
  void aHitOnAShield() throws IOException {
    BattleSession session = written(unit -> {}, enemy -> enemy.put("ShieldHitpoints", 500));
    still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 9500, 11000);
    EntityView struck = awaitUnit(session, target, e -> events(e).damageAgeMs() == 0);
    assertThat(struck.shield()).isBetween(1, target.shield() - 1);
    assertThat(struck.hitPoints()).isEqualTo(target.hitPoints());
  }

  @Test
  @DisplayName("what a building loses over its lifetime is no damage")
  void aLifetimeIsNoDamage() {
    // The first building a card makes that only stands and shoots, read from the data, not named.
    GameRow row =
        GameData.tables().table("spells_buildings").rows().stream()
            .map(card -> card.string("SummonCharacter"))
            .filter(name -> GameData.tables().table("buildings").has(name))
            .map(name -> GameData.tables().table("buildings").row(name))
            .filter(
                r ->
                    r.intValue("LifeTime") > 0
                        && r.string("SpawnCharacter").isEmpty()
                        && r.intValue("ManaCollectAmount") == 0
                        && r.intValue("Range") > 0
                        && !r.bool("HidesWhenNotAttacking"))
            .findFirst()
            .orElseThrow(() -> new AssertionError("no card's building with a lifetime"));
    BattleSession session = session(GameData.tables(), false);
    deploy(session, row.name(), 0, 9500, 8500);
    EntityView building = await(session, row.name());
    EntityView later = awaitUnit(session, building, e -> e.hitPoints() < e.maxHitPoints() * 9 / 10);
    assertThat(events(later).damageAgeMs()).isEqualTo(-1);
    assertThat(events(later).hitAgeMs()).isEqualTo(-1);
  }

  @Test
  @DisplayName("a projectile's hit on its one target points from where it started to its aim")
  void aProjectilesHit() throws IOException {
    BattleSession session = shooters(unit -> {}, shot -> {});
    still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 10500, 13000);
    EntityView shot = await(session, SHOT);
    EntityView struck = awaitUnit(session, target, e -> events(e).hitAgeMs() == 0);
    assertThat(events(struck).damageAgeMs()).isZero();
    assertThat(events(struck).hitDirX()).isEqualTo(struck.x() - shot.drawing().startX());
    assertThat(events(struck).hitDirY()).isEqualTo(struck.y() - shot.drawing().startY());
    assertThat(events(struck).hitDirY()).isPositive();
  }

  @Test
  @DisplayName("the hit of a body that flies through a troop points from the body to the troop")
  void aFlyingBodysHit() throws IOException {
    BattleSession session = shooters(unit -> {}, EntityViewEventsTest::flyingBody);
    still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 9500, 13000);
    EntityView struck = awaitUnit(session, target, e -> events(e).hitAgeMs() == 0);
    assertThat(events(struck).damageAgeMs()).isZero();
    // The body is still short of the troop, or past it, by no more than the two radii.
    int along = events(struck).hitDirY();
    assertThat(along).isNotZero();
    assertThat(Math.abs(along)).isLessThanOrEqualTo(FLYING_RADIUS + struck.radius());
  }

  @Test
  @DisplayName(
      "an area's damage has no direction; with a push, each troop is pushed away from the point the"
          + " area is about")
  void anAreasHitAndItsPush() throws IOException {
    for (boolean pushes : new boolean[] {false, true}) {
      BattleSession session =
          shooters(
              unit -> {},
              shot -> {
                shot.put("Radius", 1500);
                shot.put("AoeToGround", true);
                if (pushes) {
                  shot.put("Pushback", 1000);
                }
              });
      still(session, UNIT, 0, 9500, 10000);
      EntityView target = still(session, ENEMY, 1, 9500, 13000);
      EntityView beside = still(session, ENEMY, 1, 10600, 13500);
      EntityView struck = awaitUnit(session, beside, e -> events(e).damageAgeMs() == 0);
      assertThat(events(struck).hitAgeMs()).isEqualTo(pushes ? 0 : -1);
      assertThat(events(struck).hitDirX()).isEqualTo(pushes ? beside.x() - target.x() : 0);
      assertThat(events(struck).hitDirY()).isEqualTo(pushes ? beside.y() - target.y() : 0);
    }
  }

  @Test
  @DisplayName("a troop's recoil from its own launch is a push, away from what it fired at")
  void aRecoil() throws IOException {
    BattleSession session = shooters(unit -> unit.put("AttackPushBack", 1000), shot -> {});
    EntityView shooter = still(session, UNIT, 0, 9500, 10000);
    EntityView target = still(session, ENEMY, 1, 10500, 13000);
    EntityView fired = awaitUnit(session, shooter, e -> events(e).launchAgeMs() == 0);
    assertThat(events(fired).hitAgeMs()).isZero();
    assertThat(events(fired).hitDirX()).isEqualTo(shooter.x() - target.x());
    assertThat(events(fired).hitDirY()).isEqualTo(shooter.y() - target.y());
    assertThat(events(fired).damageAgeMs()).isEqualTo(-1);
  }

  @Test
  @DisplayName(
      "the damage of a push a charging unit carries points from the unit to what it reached, not"
          + " the way the push throws it aside")
  void aCarriedPush() {
    BattleSession session = session(GameData.tables(), false);
    CharacterEntity ram = deploy(session, "BattleRam_EV1", 0, 14500, 9000);
    EntityView knight = still(session, "Knight", 1, 14900, 20000);
    EntityView struck = awaitUnit(session, knight, e -> events(e).hitAgeMs() == 0);
    assertThat(struck.hitPoints()).isLessThan(knight.hitPoints());
    EntityView from = find(session, ram.getId());
    // The ram runs up the arena with the Knight ahead of it: further along than across, while the
    // push to the side goes straight across.
    assertThat(from.y()).isLessThan(struck.y());
    assertThat(events(struck).hitDirY()).isGreaterThan(events(struck).hitDirX()).isPositive();
  }

  @Test
  @DisplayName("each hit of a tether is a hit with a direction on what stands on it")
  void aTethersHits() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    battle.play(20, GameData.card("Goblinstein"), LEVEL, 0, 3500, 12000, "g");
    BattleSession session = BattleSession.of(battle);
    while (session.tick() <= 50) {
      step(session);
    }
    CharacterEntity monster = battle.getPlays().getFirst().units().get(0);
    CharacterEntity doctor = battle.getPlays().getFirst().units().get(1);
    // Neither end moves or fights, so only the tether hits.
    for (CharacterEntity end : List.of(monster, doctor)) {
      end.setActive(CharacterEntity.MOVEMENT_SLOT, false);
      end.setActive(CharacterEntity.TARGETING_SLOT, false);
    }
    int x = (doctor.getView().getX() + monster.getView().getX()) / 2;
    int y = (doctor.getView().getY() + monster.getView().getY()) / 2;
    // What the battle tells of each tether hit of the step, to hold the frame to.
    List<int[]> told = new ArrayList<>();
    battle
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void tetherHit(
                  int tick,
                  AreaEffectEntity owner,
                  WorldEntity target,
                  int damage,
                  int directionX,
                  int directionY,
                  DamageResult result) {
                told.add(new int[] {target.getId(), directionX, directionY});
              }
            });
    EntityView golem = still(session, "Golem", 1, x + 300, y);
    assertThat(events(golem).hitAgeMs()).isEqualTo(-1);
    doctor.requestAbility();
    int hits = 0;
    for (int i = 0; i < PATIENCE && hits < 3; i++) {
      told.clear();
      golem = stepped(session, golem);
      if (!told.isEmpty()) {
        hits++;
        assertThat(events(golem).hitAgeMs()).isZero();
        assertThat(events(golem).damageAgeMs()).isZero();
        assertThat(new int[] {golem.id(), events(golem).hitDirX(), events(golem).hitDirY()})
            .isEqualTo(told.getLast())
            .isNotEqualTo(new int[] {golem.id(), 0, 0});
      }
    }
    assertThat(hits).isEqualTo(3);
  }

  @Test
  @DisplayName(
      "the units of a card play are played in the step they come in, each at its place in the"
          + " formation, those after the first waiting their turn")
  void aCardPlaysUnits() {
    GameRow card = GameData.tables().table("spells_characters").row("Barbarians");
    int count = card.intValue("SummonNumber");
    assertThat(count).isGreaterThan(1);
    assertThat(card.intValue("SummonDeployDelay")).isPositive();
    BattleSession session = only("Barbarians");
    assertThat(session.play(0, 0, 9500, 8500)).isTrue();

    await(session, e -> e.kind() == EntityView.Kind.TROOP, "the play");
    List<EntityView> units =
        BattleAdapter.frame(session).entities().stream()
            .filter(e -> e.kind() == EntityView.Kind.TROOP)
            .toList();
    assertThat(units).hasSize(count);
    Set<Integer> indices = new HashSet<>();
    Set<Integer> placedX = new HashSet<>();
    Set<Integer> placedY = new HashSet<>();
    Set<List<Integer>> offsets = new HashSet<>();
    for (EntityView unit : units) {
      EntityView.Arrival arrival = events(unit).arrival();
      EntityView.Play play = arrival.play();
      assertThat(arrival.origin()).isEqualTo(EntityView.Origin.PLAYED);
      assertThat(arrival.row()).isNull();
      assertThat(arrival.ageMs()).isZero();
      assertThat(play.tunnelled()).isFalse();
      assertThat(play.waited()).isEqualTo(play.index() > 0);
      assertThat(arrival.deploying()).isEqualTo(!play.waited());
      indices.add(play.index());
      // Each stands at the placed point plus its offset, this far from the arena's edges.
      placedX.add(unit.x() - play.dx());
      placedY.add(unit.y() - play.dy());
      offsets.add(List.of(play.dx(), play.dy()));
    }
    assertThat(indices).hasSize(count).allMatch(index -> index >= 0 && index < count);
    assertThat(placedX).hasSize(1);
    assertThat(placedY).hasSize(1);
    assertThat(offsets).hasSize(count);
    EntityView unit = stepped(session, units.getFirst());
    assertThat(events(unit).arrival().ageMs()).isEqualTo(Battle.STEP_MS);
  }

  @Test
  @DisplayName("a unit that tunnels to its placement is played, and says it tunnelled")
  void aTunnellingUnit() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, false);
    battle.play(0, GameData.card("Miner"), LEVEL, 0, 3500, 25500, "Miner");
    BattleSession session = BattleSession.of(battle);
    EntityView.Arrival arrival = events(await(session, "Miner")).arrival();
    assertThat(arrival.origin()).isEqualTo(EntityView.Origin.PLAYED);
    assertThat(arrival.ageMs()).isZero();
    assertThat(arrival.deploying()).isFalse();
    assertThat(arrival.play()).isEqualTo(new EntityView.Play(-1, false, true, 0, 0));
  }

  @Test
  @DisplayName(
      "a death spawn's children name the row that died, the step and whether they were deploying")
  void aDeathSpawn() throws IOException {
    for (int deployTime : new int[] {0, 1000}) {
      BattleSession session =
          written(
              unit -> {},
              enemy ->
                  enemy
                      .put("Hitpoints", 1)
                      .put("DeathSpawnCharacter", UNIT)
                      .put("DeathSpawnCount", 2)
                      .put("DeathSpawnRadius", 800)
                      .put("DeathSpawnDeployTime", deployTime));
      EntityView killer = still(session, UNIT, 0, 9500, 10000);
      EntityView dying = still(session, ENEMY, 1, 9500, 11000);
      assertThat(events(dying).arrival()).isEqualTo(EntityView.Arrival.NONE);

      EntityView child = await(session, e -> e.name().equals(UNIT) && e.side() == 1, "a child");
      assertThat(find(session, dying.id())).isNull();
      assertThat(events(child).arrival())
          .isEqualTo(
              new EntityView.Arrival(
                  EntityView.Origin.DEATH_SPAWN, ENEMY, 0, deployTime > 0, null));
      assertThat(events(find(session, killer.id())).arrival()).isEqualTo(EntityView.Arrival.NONE);
    }
  }

  @Test
  @DisplayName("the units a projectile makes name its row and the step it landed")
  void aProjectilesSpawn() {
    String barrel =
        GameData.tables().table("spells_other").row("GoblinBarrel").string("Projectile");
    BattleSession session = only("GoblinBarrel");
    assertThat(session.play(0, 0, 9500, 20500)).isTrue();
    EntityView goblin = await(session, e -> e.kind() == EntityView.Kind.TROOP, "a Goblin");
    assertThat(events(goblin).arrival())
        .isEqualTo(
            new EntityView.Arrival(
                EntityView.Origin.PROJECTILE_SPAWN, barrel, 0, goblin.deploying(), null));
    assertThat(goblin.deploying()).isTrue();
  }

  @Test
  @DisplayName("a projectile carries the height it had a step before")
  void aProjectilesHeightBefore() {
    BattleSession session = only("Fireball");
    assertThat(session.play(0, 0, 9500, 20500)).isTrue();
    EntityView ball = await(session, e -> e.kind() == EntityView.Kind.PROJECTILE, "a Fireball");
    for (int i = 0; i < 5; i++) {
      EntityView next = stepped(session, ball);
      assertThat(next.drawing().previousZ()).isEqualTo(ball.z()).isNotEqualTo(next.z());
      ball = next;
    }
    assertThat(ball.drawing().levelChange()).isZero();
    assertThat(ball.drawing().events()).isEqualTo(EntityView.Events.NONE);
    assertThat(tower(session, 0, true).drawing().previousZ()).isZero();
  }

  @Test
  @DisplayName(
      "a shot that has not flown yet carries its launch height as the height before, its row's"
          + " constant height when it has one")
  void aShotsLaunchHeight() throws IOException {
    for (int constant : new int[] {0, 2000}) {
      BattleSession session =
          shooters(
              unit -> unit.put("ProjectileStartZ", 700),
              shot -> {
                if (constant > 0) {
                  shot.put("ConstantHeight", constant);
                }
              });
      still(session, UNIT, 0, 9500, 10000);
      still(session, ENEMY, 1, 10500, 13000);
      EntityView shot = await(session, SHOT);
      assertThat(shot.z()).isEqualTo(constant > 0 ? constant : 700);
      assertThat(shot.drawing().previousZ()).isEqualTo(shot.z());
    }
  }

  @Test
  @DisplayName("a character's level changes are summed, a fall taking away what a rise added")
  void theLevelChanges() throws IOException {
    BattleSession session = written(unit -> {}, enemy -> {});
    CharacterEntity core = deploy(session, UNIT, 0, 3500, 10000);
    EntityView unit = await(session, UNIT);
    assertThat(unit.drawing().levelChange()).isZero();
    changeLevel(core, 2);
    unit = stepped(session, unit);
    assertThat(unit.level()).isEqualTo(LEVEL + 2);
    assertThat(unit.drawing().levelChange()).isEqualTo(2);
    changeLevel(core, -3);
    assertThat(stepped(session, unit).drawing().levelChange()).isEqualTo(-1);
  }

  @Test
  @DisplayName("an event of a step the battle stopped part way through is of age 0, never below")
  void anEventOfAStepThatStopped() throws IOException {
    BattleSession session = shooters(unit -> {}, shot -> {});
    EntityView shooter = still(session, UNIT, 0, 9500, 10000);
    still(session, ENEMY, 1, 10500, 13000);
    // Told after the log, it stops the step the shot is launched in, as a refusal would.
    session
        .getBattle()
        .getWorld()
        .addObserver(
            new WorldObserver() {
              @Override
              public void projectileLaunched(int tick, ProjectileEntity projectile) {
                throw new UnsupportedOperationException("stopped for the test");
              }
            });
    int steps = 0;
    while (session.step()) {
      assertThat(++steps).as("steps waited for the launch").isLessThan(PATIENCE);
    }
    assertThat(session.getHalted()).contains("stopped for the test");
    assertThat(events(find(session, shooter.id())).launchAgeMs()).isZero();
  }

  @Test
  @DisplayName(
      "events are kept by the entity, not by its id, which a Duel's next round gives out again")
  void anotherEntityOfTheSameId() {
    BattleSession first = only("Fireball");
    EntityView king = tower(first, 1, true);
    assertThat(first.play(0, 0, king.x(), king.y())).isTrue();
    awaitUnit(first, king, e -> events(e).damageAgeMs() >= 0);
    WorldEntity struck = (WorldEntity) first.getBattle().getWorld().liveObject(king.id());
    WorldEntity other = (WorldEntity) only("Fireball").getBattle().getWorld().liveObject(king.id());
    assertThat(first.getViewEvents().events(struck).damageAgeMs()).isNotNegative();
    assertThat(first.getViewEvents().events(other)).isEqualTo(EntityView.Events.NONE);
  }

  @Test
  @DisplayName("a battle steps the same with the events listened to as with nothing listening")
  void listeningChangesNothing() {
    Standard1v1Battle alone = scriptedBattle();
    Standard1v1Battle heard = scriptedBattle();
    BattleSession session = BattleSession.of(heard);
    Set<String> told = new HashSet<>();
    for (int i = 0; i < 2000; i++) {
      alone.getBattle().step();
      step(session);
      assertThat(state(heard)).as("step %d", i).isEqualTo(state(alone));
      for (EntityView entity : BattleAdapter.frame(session).entities()) {
        EntityView.Events events = events(entity);
        if (events.launchAgeMs() == 0) told.add("launch");
        if (events.damageAgeMs() == 0) told.add("damage");
        if (events.hitAgeMs() == 0) told.add("hit");
        if (events.spawnAgeMs() == 0) told.add("spawn");
        if (events.kickAgeMs() == 0) told.add("kick");
        if (events.targetShakeAgeMs() == 0) told.add("shake");
        told.add(events.arrival().origin().name());
      }
    }
    assertThat(told)
        .contains("launch", "damage", "hit", "spawn", "kick", "shake")
        .contains("PLAYED", "DEATH_SPAWN", "PROJECTILE_SPAWN");
  }

  /** Two sides' plays over a hundred seconds, with towers that attack. */
  private static Standard1v1Battle scriptedBattle() {
    Standard1v1Battle battle = new Standard1v1Battle(GameData.tables(), LEVEL, true);
    List<String> cards =
        List.of(
            "Golem",
            "Hunter",
            "Barbarians",
            "Fireball",
            "EliteArcher",
            "GoblinBarrel",
            "Tombstone",
            "Firecracker",
            "Miner",
            "Arrows");
    for (int i = 0; i < 30; i++) {
      String card = cards.get(i % cards.size());
      int side = i % 2;
      boolean across = List.of("Fireball", "GoblinBarrel", "Miner", "Arrows").contains(card);
      int y = across ? 23500 : 12000;
      int x = i % 4 < 2 ? 3500 : 14500;
      battle.play(
          21 + 60 * i, GameData.card(card), LEVEL, side, x, side == 0 ? y : 32000 - y, card + i);
    }
    return battle;
  }

  /**
   * Everything the frames say of a battle's entities, with no log to read, and its random state.
   */
  private static List<Object> state(Standard1v1Battle battle) {
    List<Object> state = new ArrayList<>();
    state.add(battle.getWorld().getRandom().getState());
    for (BattleEntity entity : battle.getBattle().getHolder().entities()) {
      EntityView view = BattleAdapter.entity(entity);
      if (view != null) {
        // The grid state is the live object of each battle, which compares by identity.
        state.add(view.toString().replaceAll("grid=.*?, meter=", ""));
      }
    }
    return state;
  }

  private static final int FLYING_RADIUS = 400;

  /** Makes the hand-written shot a body that flies through what it meets. */
  private static void flyingBody(ObjectNode shot) {
    shot.remove("Homing");
    shot.put("ProjectileRange", 8000)
        .put("ProjectileRadius", FLYING_RADIUS)
        .put("Radius", FLYING_RADIUS)
        .put("AoeToGround", true);
  }

  /** A battle with passive towers on tables with two hand-written walkers. */
  private BattleSession written(Consumer<ObjectNode> unit, Consumer<ObjectNode> enemy)
      throws IOException {
    tables = Files.createTempDirectory(folder, "tables");
    return session(
        GameData.altered(
            tables,
            "characters",
            rows -> {
              unit.accept(WrittenRows.walker(rows, UNIT));
              enemy.accept(WrittenRows.walker(rows, ENEMY));
            }),
        false);
  }

  /** As {@link #written}, the unit firing the hand-written shot, which shakes both. */
  private BattleSession shooters(Consumer<ObjectNode> unit, Consumer<ObjectNode> shot)
      throws IOException {
    writeShooters(unit, shot);
    return session(GameTables.load(tables), false);
  }

  private void writeShooters(Consumer<ObjectNode> unit, Consumer<ObjectNode> shot)
      throws IOException {
    tables = Files.createTempDirectory(folder, "tables");
    GameData.altered(
        tables,
        "characters",
        rows -> {
          ObjectNode columns = WrittenRows.walker(rows, UNIT);
          unit.accept(columns.put("Range", 5000).put("Projectile", SHOT));
          WrittenRows.walker(rows, ENEMY);
        });
    GameData.alterLoaded(
        tables,
        "projectiles",
        rows ->
            shot.accept(
                WrittenRows.row(rows, SHOT, "Projectile")
                    .put("Name", SHOT)
                    .put("Rarity", "Common")
                    .put("Damage", 10)
                    .put("Speed", 500)
                    .put("Homing", true)
                    .put("OnlyEnemies", true)
                    .put("ShakesShooter", SHOOTER_SHAKE)
                    .put("ShakesTargets", true)));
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

  private static void changeLevel(CharacterEntity unit, int steps) {
    unit.actionHolder()
        .start(new SetCharacterLevel(ActionRow.named("level"), steps, 1), unit.actionHolder());
  }

  private static EntityView.Events events(EntityView entity) {
    return entity.drawing().events();
  }

  private static CharacterEntity deploy(BattleSession session, String row, int side, int x, int y) {
    Standard1v1Battle battle = session.getBattle();
    return battle.deploy(
        session.tick() + 1, battle.getWorld().getRecords().unit(row), LEVEL, side, x, y);
  }

  /** Deploys a unit that never walks, and answers its first view. */
  private static EntityView still(BattleSession session, String row, int side, int x, int y) {
    CharacterEntity unit = deploy(session, row, side, x, y);
    unit.setActive(CharacterEntity.MOVEMENT_SLOT, false);
    return await(session, e -> e.id() == unit.getId(), row);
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
}
