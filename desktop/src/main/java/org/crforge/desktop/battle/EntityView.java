/*
 * crforge - https://github.com/voonhous/crforge
 * SPDX-License-Identifier: Apache-2.0
 * Porting this code? Please cite this file and the commit you read: see the README.
 */

package org.crforge.desktop.battle;

import java.util.List;
import org.crforge.core.pathfinding.GridUnitState;

/**
 * One battle core entity as the renderers draw it, read by {@link BattleAdapter} after a step. All
 * positions and distances are in game units (1000 per tile), as the battle holds them.
 *
 * @param id the entity's id in the battle
 * @param kind what the renderers draw it as
 * @param side the battle's side, 0 or 1; the screen's {@code ViewOrientation} decides which is
 *     drawn blue at the bottom
 * @param name the row name: the unit, building, tower, projectile or area effect row
 * @param level the level it stands at, counted from 1 across all rarities as the match counts a
 *     card's level: a character's own level, which a level change moves, a projectile's or an area
 *     effect's the level it was made at
 * @param x position along the arena's width
 * @param y position along the arena's length
 * @param radius the body's radius: a character's collision radius, an area effect's radius, a
 *     projectile's area radius (0 for a projectile without one)
 * @param hitPoints the hit points left, 0 for an entity without hit points
 * @param maxHitPoints the maximum hit points, 0 for an entity without hit points
 * @param shield the shield left, 0 for none
 * @param maxShield the shield's maximum, 0 for an entity that never had one
 * @param air whether it flies
 * @param king whether it is a king tower
 * @param state the entity state number of a character (see {@code GridEntityState}), -1 otherwise
 * @param deploying whether a character is still deploying or waiting its turn to
 * @param hidden whether a character is hidden or invisible, which most hits pass by
 * @param range a character's attack range, 0 otherwise
 * @param minimumRange a character's minimum range, 0 for none
 * @param sightRange a character's sight range, 0 otherwise
 * @param hasTarget whether a character holds a reference (its target)
 * @param targetX the reference's position along the width, when it holds one
 * @param targetY the reference's position along the length, when it holds one
 * @param headingX a character's direction of travel along the width, unscaled; 0 with headingY for
 *     none
 * @param headingY a character's direction of travel along the length, unscaled
 * @param lifeMs an area effect's life left in milliseconds, 0 otherwise
 * @param lifetimeMs an area effect's whole lifetime in milliseconds, 0 otherwise
 * @param aimX a projectile's aim along the width, 0 otherwise
 * @param aimY a projectile's aim along the length, 0 otherwise
 * @param radiusY the half height along the arena's length of a projectile's area when its row makes
 *     it a box (its RadiusY), the radius then its half width across the arena; 0 for a circle and
 *     for anything but a projectile
 * @param bodyRadius the half width across the arena of a projectile's flying body when its row
 *     makes the body a box (its ProjectileRadius); 0 otherwise
 * @param bodyRadiusY the half height along the arena's length of that box (its ProjectileRadiusY);
 *     0 for a body that is a circle, a projectile without a body and anything but a projectile
 * @param speed the distance a character's movement visit asked for in the last tick
 * @param grid a character's grid state, for the route overlay; null otherwise
 * @param meter the bar an action running on a character shows over it, such as the Royal Chef's
 *     cooking or the Dagger Duchess's charges; null for none
 * @param statuses active buff snapshots and persistent clone identity; empty for non-characters
 * @param role what a troop or building does in a fight, read from its row, for its role icon;
 *     {@link UnitRole#NONE} for towers and non-characters
 * @param bar what a character's bar shows: its health, a timer, or nothing (see {@link Bar})
 * @param attackTimeMs a character's elapsed attack time in milliseconds: a hit lands each time it
 *     crosses a multiple of the hit speed; 0 for anything but a character
 * @param hitSpeedMs the time between two of a character's hits in milliseconds, from its row; 0 for
 *     anything but a character
 * @param z the height above the ground: a character's live height, its own (a flier's flying
 *     height, a jump's) with what running actions add to it or take off, or a projectile's height;
 *     0 for an area effect
 * @param moveTimeMs how long a character has moved in milliseconds: each step it moves adds the
 *     step's time, as its buffs scale it, and a unit that walks in bursts starts over after each
 *     burst and its wait, as does a unit let go by a pull; 0 for a tower and for anything but a
 *     character
 * @param drawing further state a drawing animates an entity by (see {@link Drawing}); {@link
 *     Drawing#NONE} for an area effect
 */
public record EntityView(
    int id,
    Kind kind,
    int side,
    String name,
    int level,
    int x,
    int y,
    int radius,
    int hitPoints,
    int maxHitPoints,
    int shield,
    int maxShield,
    boolean air,
    boolean king,
    int state,
    boolean deploying,
    boolean hidden,
    int range,
    int minimumRange,
    int sightRange,
    boolean hasTarget,
    int targetX,
    int targetY,
    int headingX,
    int headingY,
    int lifeMs,
    int lifetimeMs,
    int aimX,
    int aimY,
    int radiusY,
    int bodyRadius,
    int bodyRadiusY,
    int speed,
    GridUnitState grid,
    ActionMeter meter,
    List<UnitStatus> statuses,
    UnitRole role,
    Bar bar,
    int attackTimeMs,
    int hitSpeedMs,
    int z,
    int moveTimeMs,
    Drawing drawing) {

  public EntityView {
    statuses = List.copyOf(statuses);
  }

  /**
   * Further state of a character or a projectile a drawing animates it by, beyond what the overlays
   * show. Every value is the battle's own, read after a step.
   *
   * @param deployCountdownMs the time left of a character's deploy in milliseconds; 0 while it
   *     waits its turn to deploy, once it has deployed and for anything but a character
   * @param hideCounterMs the hide counter in milliseconds of a character that hides while it does
   *     not attack: 0 while it is up, climbing to its row's hide time as it goes down, held there
   *     while it is hidden, and on to the hide time plus the up time as it comes back up; below 0,
   *     counting towards 0, as it comes back up from part-way down; 0 for anything else
   * @param inactive whether a character takes no part in the fight, as a king tower not yet woken;
   *     false for anything but a character
   * @param productionMs what an elixir collector has counted toward its next payout in
   *     milliseconds; 0 for anything else
   * @param spawnCountdownMs what is left before a spawner's next firing in milliseconds; a unit
   *     that is no spawner keeps its row's spawn start time, 0 for nearly all; 0 for a tower and
   *     for anything but a character
   * @param noDamage whether a character takes no damage from any hit; false for anything but a
   *     character
   * @param startX where a projectile's flight is measured from along the arena's width: where it
   *     started, its launcher's place for one that homes for a limited time, and where it turned
   *     back for a hook; 0 for anything else
   * @param startY the same point along the arena's length; 0 for anything else
   * @param activeChampion whether a character is the champion or hero one of its side's two
   *     champion slots follows: the latest copy played, never a clone; false for anything else and
   *     outside a match
   * @param underground whether a character is underground: tunnelling to its placement, or on a
   *     route its ability sent it on that its row does not show; false for anything else
   * @param delayMs the time a projectile still waits before its flight moves in milliseconds, such
   *     as a later wave's of a spell; 0 for anything else
   * @param previousZ a projectile's height before its last move, its launch height before the
   *     first; 0 for anything else
   * @param levelChange the sum of the level changes a character has taken, in levels: above 0 after
   *     a net rise, below 0 after a net fall; 0 for anything but a character
   * @param events what has happened to a character (see {@link Events}); {@link Events#NONE} for
   *     anything but a character
   */
  public record Drawing(
      int deployCountdownMs,
      int hideCounterMs,
      boolean inactive,
      int productionMs,
      int spawnCountdownMs,
      boolean noDamage,
      int startX,
      int startY,
      boolean activeChampion,
      boolean underground,
      int delayMs,
      int previousZ,
      int levelChange,
      Events events) {

    /** The state of an entity none of it applies to. */
    public static final Drawing NONE =
        new Drawing(0, 0, false, 0, 0, false, 0, 0, false, false, 0, 0, 0, Events.NONE);
  }

  /**
   * What has happened to a character in the battle, the last of each kind of event, as the battle
   * told it ({@link ViewEventLog}). An age is the battle time since the event in milliseconds: 0
   * for one in the step the frame was read after, -1 for none yet.
   *
   * @param collects how many payouts an elixir collector has made
   * @param collectAgeMs the age of the last payout
   * @param spawns how many times a spawner has fired
   * @param spawnAgeMs the age of the last firing
   * @param launchAgeMs the age of the last projectile launched as its own, wherever that projectile
   *     started: each later hop of a chain attack is one, launched from where the chain stands and
   *     not from the attacker. The spell of a card, thrown from its side's king tower, is not one
   * @param targetShakeAgeMs the age of the last hit on a troop, landed or not, by a projectile
   *     whose row shakes its targets; -1 for a building or a tower
   * @param kickAgeMs the age of a troop's last launch of a projectile whose row shakes its shooter,
   *     counted as {@code launchAgeMs} counts a launch; -1 for a building or a tower
   * @param shakeDirX the direction along the width of the later of those two: for a hit, the troop
   *     less the projectile in game units, where both stand as the hit is dealt, which is 0 and 0
   *     for a projectile that has come to stand on the troop it homes on; for a launch, from the
   *     projectile's aim towards the troop, as long as the row says
   * @param shakeDirY the same along the length
   * @param damageAgeMs the age of the last hit that landed on it and left it alive, a hit its
   *     shield took included; a loss of hit points that is no hit, as a building's over its
   *     lifetime, is not one
   * @param hitAgeMs the age of the last hit or push with a direction dealt to it: an attack's hit
   *     on its one target, a projectile's on its one target or on what its body reached, a carried
   *     push's or a tether's damage, or any pushback that started, its own recoil included. An
   *     area's damage without a push has no direction and is not one, and a dash landing's hit is
   *     not told. Such a hit is counted as it is dealt, even when it then does not land
   * @param hitDirX the direction of that hit or push along the width, unscaled
   * @param hitDirY the same along the length
   * @param arrival how it came into the battle (see {@link Arrival})
   */
  public record Events(
      int collects,
      int collectAgeMs,
      int spawns,
      int spawnAgeMs,
      int launchAgeMs,
      int targetShakeAgeMs,
      int kickAgeMs,
      int shakeDirX,
      int shakeDirY,
      int damageAgeMs,
      int hitAgeMs,
      int hitDirX,
      int hitDirY,
      Arrival arrival) {

    /** No event yet. */
    public static final Events NONE =
        new Events(0, -1, 0, -1, -1, -1, -1, 0, 0, -1, -1, 0, 0, Arrival.NONE);
  }

  /** The ways a unit comes into the battle that are told apart. */
  public enum Origin {
    /** None of the others: a tower, a spawner's child, a clone and so on. */
    NONE,
    /** Made by a card play. */
    PLAYED,
    /** Made by the death spawn a dying object's row names. */
    DEATH_SPAWN,
    /** Made by a projectile, as the units a thrown barrel lands with are. */
    PROJECTILE_SPAWN
  }

  /**
   * How a unit came into the battle.
   *
   * @param origin what made it; with {@link Origin#NONE} nothing else here is told
   * @param row the row of what spawned it: the dying object's or the projectile's; null for a unit
   *     a card play made
   * @param ageMs the battle time since it was made in milliseconds, 0 for the step it was made in;
   *     -1 for none
   * @param deploying whether it was deploying as it was made, or being set up as a clone; false for
   *     one that waited its turn to deploy, tunnelled or could act at once
   * @param play its place in the card play that made it (see {@link Play}); null for any other unit
   */
  public record Arrival(Origin origin, String row, int ageMs, boolean deploying, Play play) {

    /** Not told. */
    public static final Arrival NONE = new Arrival(Origin.NONE, null, -1, false, null);
  }

  /**
   * A unit's place in the card play that made it.
   *
   * @param index its place in the play's formation, 0 for the first unit; -1 for a unit that
   *     tunnelled, whose place is not told
   * @param waited whether it had to wait its turn before it deployed
   * @param tunnelled whether it tunnelled to its placement
   * @param dx its offset from the placed point along the width in game units, before it is kept
   *     inside the arena; 0 for a unit that tunnelled
   * @param dy the same along the length
   */
  public record Play(int index, boolean waited, boolean tunnelled, int dx, int dy) {}

  public boolean hasStatus(UnitStatus.Kind kind) {
    return statuses.stream().anyMatch(status -> status.kind() == kind);
  }

  /** What an entity is drawn as. */
  /** What a character's bar shows. */
  public enum Bar {
    /** Its hit points: the usual health bar, with the numbers when they are shown. */
    HEALTH,
    /**
     * Its time left: a unit that cannot be targeted and has a limited lifetime, whose hit points
     * only run down over that lifetime, such as the unit that holds the Tombstone hero's ability.
     * {@link #lifeMs} and {@link #lifetimeMs} carry the time left and the whole lifetime.
     */
    TIMER,
    /**
     * Nothing: its row hides the default bar and starts no client action that draws its own, such
     * as a decoration standing on another unit.
     */
    NONE
  }

  /** Whether the character's bar is not its health: a timer or nothing. */
  public boolean healthBarHidden() {
    return bar != Bar.HEALTH;
  }

  public enum Kind {
    /** A troop: a character that is not a building. */
    TROOP,
    /** A building a card placed or a spawn made: a character of a building row. */
    BUILDING,
    /** One of the six crown towers. */
    TOWER,
    /** A projectile in flight. */
    PROJECTILE,
    /** An area effect: a spell's zone, a death's area, an ability's field. */
    AREA_EFFECT
  }

  /** Whether the entity has hit points at all. */
  public boolean hasHitPoints() {
    return maxHitPoints > 0;
  }

  /** The share of its hit points left, 0 to 1; 0 for an entity without hit points. */
  public float healthShare() {
    return maxHitPoints > 0 ? (float) hitPoints / maxHitPoints : 0f;
  }

  /** Whether it is a character: a troop, a building or a tower. */
  public boolean isCharacter() {
    return kind == Kind.TROOP || kind == Kind.BUILDING || kind == Kind.TOWER;
  }
}
