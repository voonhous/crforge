---
description: 'How to get damage, tower damage and kills out of a crforge battle, per unit, per card play and per card, and how to read the attacker and the card play of a single hit.'
---

# Combat Stats

How to get damage, tower damage and kills out of a battle, and how to read who dealt a single hit and which card play it belongs to.

**TL;DR:** attach `CombatStats` to a battle before it runs, step the battle, then ask for the sums by a grouping: per object, per side and name, per card play or per card.

## Which tool to use

| You want | Use | Module |
|----------|-----|--------|
| Damage, tower damage and kills, summed | `CombatStats` with a grouping | `stats` |
| Every hit with its attacker, every death with its killer | `CombatObserver` | `core` |
| The card play an object belongs to (its cast id) | `identity()` on the object | `core` |
| Every event of the arena, one event per mechanism | `WorldObserver` | `core` |

The `stats` module depends on `core` only, and nothing in the battle reads any of these: they watch from outside the tick.

## Quick start

This plays one of the [example battles](https://github.com/voonhous/crforge/blob/main/examples/README.md) and prints one line per card.

```java
GameTables tables = GameTables.loadConfigured(); // or GameTables.load(folder)
Path folder = Path.of("examples/17.456.261213/battles/scripted_ladder");
ObjectMapper mapper = new ObjectMapper();
JsonNode scenario = mapper.readTree(folder.resolve("scenario.json").toFile());
int ticks =
    mapper.readTree(folder.resolve("reference.json").toFile()).path("executed_ticks").asInt();

// Build the battle from the replay.
ScenarioPlan plan = new ReplayScenario(tables).translate(scenario);
Standard1v1Battle battle = ReplayBattle.build(tables, plan);

// Attach the stats before the battle runs, then run it.
CombatStats stats = CombatStats.attach(battle.getWorld());
for (int tick = 0; tick < ticks; tick++) {
  battle.getBattle().step();
}

// Sum per card.
Tally<DeckCard> perCard = stats.by(Groupings.perCard());
perCard.byKey().forEach((card, totals) ->
    System.out.println("side " + card.side() + " "
        + card.name(battle).orElse(card.origin().toString()) + ": "
        + totals.damage() + " damage, " + totals.towerDamage() + " on towers, "
        + totals.kills() + " kills"));
```

Each line names a side and a card, then its three numbers. The towers of each side come out as one `NO_PLAY` line, because no card made them.

The game tables are found as in the tests: run the code through Gradle with `crforge.assetSource` set ([Building the game tables](game-tables.md#building-the-game-tables)), or load a tables folder yourself with `GameTables.load`.

## What is summed

Every entry is a `Totals` with four numbers.

| Number | What it counts |
|--------|----------------|
| `damage()` | The hit points the hits took. Overkill is left out: a hit of 500 on a unit with 80 hit points left counts 80 |
| `shieldDamage()` | The shield hit points the hits took. It is not part of `damage()` |
| `towerDamage()` | The part of `damage()` dealt to a crown tower: the king tower or a princess tower |
| `kills()` | The deaths a hit caused. A unit whose lifetime runs out is not a kill |

## The groupings

A grouping decides what one entry stands for. `Groupings` has four.

| Grouping | Key | One entry is | Example |
|----------|-----|--------------|---------|
| `perObject()` | the object | One object | One Knight |
| `perSideAndName()` | `SideAndName` | All objects of one name on a side | All of side 0's Skeletons |
| `perCardPlay()` | `CardPlay` | One play of a card | The third card side 0 played |
| `perCard()` | `DeckCard` | All plays of a deck card by a side | Side 0's Golem, however often it was played |

```java
Tally<SideAndName> perName = stats.by(Groupings.perSideAndName());
long skeletonDamage = perName.of(new SideAndName(0, "Skeleton")).damage();

Tally<CardPlay> perPlay = stats.by(Groupings.perCardPlay());
perPlay.byKey().forEach((play, totals) ->
    System.out.println("side " + play.side() + " play " + play.castId() + " of "
        + play.card().name(battle).orElse(play.origin().toString()) + ": " + totals.damage()));
```

The name in a `SideAndName` is the name of the game's row the object was made from. It is a unit's, a building's or a tower's name, an area effect's for an area spell, or a projectile's when it has no shooter.

A card play includes everything it made, and everything those made in turn: the Golemites and the death blast count for the Golem's play.

The side, the name and the card play of an entry are those of the moment of the hit. An object can change afterwards: a hero Barbarian turned over stands on the other side and carries no play, and a deflected projectile carries its deflector's play. What it did before the change stays with the side and the play it had then.

## Who a hit counts for

| The hit | Per object and per name | Per card play and per card |
|---------|-------------------------|----------------------------|
| A unit's own attack | The unit | The unit's play |
| A projectile | Its shooter, also after the shooter has died | The shooter's play |
| A thrown spell, such as a Fireball | The king tower of the side that cast it | The spell's play |
| An area spell, such as a Poison | The area effect itself | The spell's play |
| A spawned unit, such as a Lava Pup | The Lava Pup | The Lava Hound's play |
| A clone | The clone | The Clone spell's play |
| A mirrored card | The unit | The Mirror's play |
| A tower's shot | The tower | The `NO_PLAY` entry of that side |
| Damage a unit does to itself | Kept apart, see below | Kept apart, see below |
| A hit with no source, such as the tiebreaker | Kept apart, see below | Kept apart, see below |

A kill counts by the same rule as the hit that made it.

## The entries kept apart

Two kinds of hits count for no key. A `Tally` holds them beside its keys.

| Entry | What is in it |
|-------|---------------|
| `noSource()` | Hits and kills with no source: the tiebreaker, a fallen king's circle |
| `toItself()` | Damage an object deals to itself, and its death by its own hand: a unit that destroys itself on impact, an object that removes itself |

`credited()` sums every key, and `total()` adds the two entries to it.

Use `credited()` for the damage dealt in a battle. `toItself()` can be very large, because some cards use helper objects with a huge number of hit points that remove themselves, so `total()` is not a measure of the damage dealt.

## One hit at a time

`CombatObserver` is told of every hit that lands and of every death a hit causes. Attach it with `BattleWorld.addCombatObserver`.

```java
battle.getWorld().addCombatObserver(new CombatObserver() {
  @Override
  public void hit(Hit hit) {
    String attacker = hit.dealer() == null ? "no one" : SideAndName.of(hit.dealer()).toString();
    System.out.println("tick " + hit.tick() + ": " + attacker + " hit "
        + SideAndName.of(hit.target()) + " for " + hit.hitPointsLost());
  }

  @Override
  public void died(Death death) {
    System.out.println("tick " + death.tick() + ": " + SideAndName.of(death.dying())
        + " died, a kill for side " + death.killingSide());
  }
});
```

What a `Hit` holds:

| Field | Meaning |
|-------|---------|
| `tick()` | The tick the hit landed on |
| `target()` | The entity that was hit |
| `dealer()` | The attacker: the unit, building or tower the hit counts for. It is null when there is none, as for an area spell or a projectile whose shooter has left the battle |
| `cause()` | What the hit came from: the unit itself, a projectile or an area effect. It is null when there is none |
| `asked()` | The damage the hit came with, before the target's own reduction and its shield |
| `reached()` | The damage as it reached the target's shield and hit points: `asked()` after the target's damage reduction, the attacker's damage percent and, on a crown tower, its crown tower percent changed it. It equals `asked()` when nothing changed the hit. On a target already at 0 hit points it is the whole amount, though nothing is lost |
| `hitPointsLost()` | The hit points the target lost. Overkill is left out |
| `shieldLost()` | The shield hit points the target lost |

A hit that the target turns away is not told: one on an immune, hidden or untouchable target, for example.

A `Death` holds the tick, the entity that died (`dying()`), what killed it (`killer()`) and the side the kill counts for (`killingSide()`). A killing hit is told first, then its death.

The javadoc of `CombatObserver` lists the dealer and the cause of every kind of hit.

## The card play of an object

Every unit, projectile and area effect carries the card play it traces back to. Read it with `identity()`.

```java
PlayIdentity play = hit.cause().identity();
if (play.modelled()) {
  System.out.println("cast id " + play.castId() + ", deck slot " + play.deckSlot());
}
```

| Value | Meaning |
|-------|---------|
| `castId()` | The playing side's count of card plays before this one. Each side counts from 0 |
| `deckSlot()` | The index of the card in its side's deck |
| `variant()` | 1 for an evolved play, 2 for a hero play, else 0 |
| `cardId()` | The game's id of the card row |

Three things to know:

- **A side and a cast id name one play.** The two sides count their plays apart, so a cast id alone is not enough.
- **Towers carry no play.** A tower, its shots and what a tower makes carry the identity `PlayIdentity.NO_PLAY`, whose cast id is -1.
- **A Mirror is a play of its own.** A mirrored card carries the Mirror's deck slot, not the slot of the card it repeats.

The full rules, such as what a deflected projectile carries, are in [The card play identity](battle-core.md#the-card-play-identity).

## Which observer to use

The battle core has two observers. `CombatObserver` is the one for analysis.

| | `WorldObserver` | `CombatObserver` |
|---|-----------------|------------------|
| What it is told | Every event of the arena, one event per mechanism | Every hit that lands and every death a hit causes |
| The attacker of a hit | Not given | Given, as `dealer()` and `cause()` |
| Made for | The traces the battle core is checked with, and its tests | Analysis |

`WorldObserver.directHitDealt` (called `damageDealt` before) is one of those events, and it is not every hit. It is told of an attack's direct hit, of a kill action's kill and, by default, of a typed hit. The damage of a projectile, an area, a buff, a tether or a reflection has an event of its own, and none of them names the attacker. To add up a unit's damage, use `CombatObserver` or `CombatStats`.

## Your own grouping

A grouping is any function of a `Credit`: one hit or one kill, with the object it counts for (`by()`), what it came from (`cause()`), its target and its tick. It also keeps the two keys read at the hit, `sideAndName()` and `cardPlay()`.

```java
// Damage per minute of the battle: 1200 ticks are 60 seconds.
Tally<Integer> perMinute = stats.by(credit -> credit.tick() / 1200);

// Damage taken, per side and name of the target.
Tally<SideAndName> taken = stats.by(credit -> SideAndName.of(credit.target()));
```

`stats.credits()` gives the credits themselves, in the order they happened.

The objects of a credit are the battle's own, so `credit.by().side()` or `SideAndName.of(credit.target())` read them as they stand when you sum, not as they stood at the hit. For the side, the name and the card play a hit counts for, use `credit.sideAndName()` and `credit.cardPlay()`.

## Against the game's own numbers

The game keeps its own statistics per card play: among them the damage dealt, the units and buildings killed, and the King and princess tower damage. Some reference battles carry them ([The game's per-play statistics](https://github.com/voonhous/crforge/blob/main/conformance/README.md#the-games-per-play-statistics)), and `./gradlew :stats:referenceTest -Pcrforge.dataVersion=<version> -Pcrforge.references=<dir>` plays each of those battles with `CombatStats` attached and compares, per card play, the damage dealt, the kills and the crown tower damage. Every number must be equal, and CI runs it on every data version the lock tests.

The stats here count what a hit actually took. The game's numbers differ from that in four ways, and the check models each one as a rule of its own:

- **An instant self-destruct counts for the play in the game.** A unit that destroys itself on impact (the spirits, the Wall Breakers, the Battle Ram) deals its own hit points to itself and dies by its own hand. The game counts both as damage dealt and a kill of the play; here they are kept apart under `toItself()`.
- **A timed self-destruct counts nothing in the game.** A unit that drains its own hit points over a time, on these data versions only the Skeleton Barrel, counts neither the drain nor the death it causes. Here they are under `toItself()` as well.
- **A hit on a target already at 0 hit points counts its amount in the game.** Several hits can land on one target in the same step after an earlier one has killed it. They take nothing here; the game counts each hit's amount as damage dealt, and as tower damage on a destroyed crown tower. The amount it counts is the one that reached the target (`reached()`): after the target's damage reduction, the attacker's damage percent and, on a crown tower, the attacker's crown tower percent. For example, a Bat's hit of 81 on an evolved Knight that has just died while fortified counts 32, and a Berserker hero form's hit of 102 under its ability's buff counts 167 on a dead Knight and 41 on a destroyed Princess tower.
- **A hit on a unit that cannot be killed counts 1 more point in the game.** On these data versions only one buff makes a unit unkillable, the Berserker hero form's. A hit leaves it at 1 hit point at least, and takes 1 point less than it would have; the game counts it as if the hit had taken the last point too.

On the 45 battles with the game's numbers, 1086 card plays and 3258 numbers per data version, the four rules change 204 of the numbers: the instant self-destruct 150, the timed one 3, the hits on targets at 0 hit points 55 and the unkillable unit 3 (a number can be changed by two rules). With them every number is equal; the stats themselves keep their meaning. Four of the battles have hits on targets at 0 hit points that a reduction or a percent changes on the way, and with the amount asked for instead of the amount that reached the target 5 of their numbers would differ.

## Limits

- **No case without a card play is known.** The one launch whose identity the battle did not model, a projectile an area effect without a filter launches by its air and ground hit switches, is refused instead: a row that would reach it is refused as it is read, and no row of data versions 17.456.261212 and 17.456.261213 does. The stats have no entry for an object whose identity is not modelled: reading its card play (`CardPlay.of`, `DeckCard.of`) is refused with an `UnsupportedOperationException`, and so is its hit while `CombatStats` is attached. No path of a battle makes such an object ([The card play identity](battle-core.md#the-card-play-identity)).
- **An object a buff that switches teams moves.** Its identity loses its deck slot at the move, for good, and keeps its cast id. What it did before the move stays with its play and its card. What it does from the move on counts for the side it stands on at the hit: per card play under its cast id with deck slot -1, and per card under deck slot -1 of that side, which names no card. While it is moved that side is not the side that played it, so the cast id is the other side's count. After it is moved back it is on its own side again, still with deck slot -1. The card that does this is not in the collection, and no Ladder deck reaches it ([Buffs that switch teams](battle-core.md#buffs-that-switch-teams)).
- **A deflected projectile.** Per card play and per card it counts for the deflector's play. Per object and per name it still counts for its first shooter.
- **Healing is not summed.** Only damage and kills are.
- **One battle.** A `CombatStats` belongs to the battle it is attached to. Attach a new one to each battle.
- **Java only.** There is no file format, command line tool or Python access for the stats yet.
