---
description: 'The modules and packages of crforge, a deterministic Clash Royale battle simulator in Java, its 50 ms battle step, and the reference of its debug visualizer and replay viewer.'
---

# crforge -- Architecture Overview

crforge is a deterministic Clash Royale battle simulator. Its engine, the battle core (`org.crforge.core.battle`), plays a battle in steps of 50 ms of game time, 20 steps a second, on the game's own tables of one data version, and the `conformance` module holds it tick by tick to battles recorded in the game. The same inputs on the same tables give the same battle, step for step.

This page is the index of the docs, the module and package layout, and the debug visualizer's reference.

---

## Documentation Map

| Document | Description |
|----------|-------------|
| [The Battle Core](battle-core.md) | The engine: its package layout, one step and the entity tick, when a player's command runs, the tests and the game data, what is covered and the roadmap |
| [Battle Core Tests](battle-core-tests.md) | The tests and reference battles that hold the battle core, test class by test class |
| [Battle Core Assumptions](battle-core-assumptions.md) | The supplied answers the battle core carries, so they are not mistaken for settled behaviour |
| [Troop Pathfinding](pathfinding.md) | The movement, targeting and state rules the battle core runs: the routing grid, cell costs, the route search, endpoints and lanes, assumptions and what is still unvalidated |
| [Game Tables and Reference Battles](game-tables.md) | The game tables the battle core reads, how they are named, the recorded reference battles and the records built from the rows |
| [Conformance](https://github.com/voonhous/crforge/blob/main/conformance/README.md) | How a reference battle is checked, the four outcomes and the expectations file, the coverage score and what it costs, moving to a new data version |
| [Compatibility](compatibility.md) | The client the simulator follows, the client versions that share its battle rules, and the data it runs |
| [Game Versions](game-versions.md) | Which data versions each game client version has run |
| [Performance](performance.md) | The headless tick benchmark (`:conformance:tickBenchmark`, JMH), what it measures, how to profile and the current baseline |
| [Performance History](performance-history.md) | The earlier benchmark baselines and each round of optimisations, with their numbers and profiles |
| [Fork Performance](performance/fork.md) | What a fork of a battle costs (`:env:envBenchmark`, `ForkBenchmark`), what it copies, and each round of work on it |
| [The Environment](environment.md) | The reinforcement learning environment on the battle core: the observation schema, the action space and mask, the faults, the vector environment and its benchmark, and the Python package on it |
| [Debug Visualizer](#debug-visualizer) | Below: the debug screen, the game tables it opens, its controls, the replay viewer and the overlays |

---

## Module Structure

![The modules of crforge: the core module and its packages, the desktop, env, conformance, tables and presentation-api modules, the Python package and the examples, the Gradle dependencies between them, and the game tables and reference battles they read](assets/modules.svg)

`conformance` and `env` depend on `core` only. `desktop` depends on `core` and on `env`, whose environment builds a model opponent's observation and takes its actions as in training, and on ONNX Runtime, which runs the model (see [Playing against a model](#playing-against-a-model)), and on `presentation-api`, what a plugin that draws a battle is given (see [Presentation plugins](#presentation-plugins)). Nothing depends on `desktop` or `conformance`. `tables` and `presentation-api` depend on nothing in the project. The game tables and the reference battles are not in this repository. The build makes the tables on your machine from the game's files (`crforge.assetSource`), and the reference battles live in the game data repository, at the commit `crforge-data.lock` names, one folder per data version (see [Game Tables and Reference Battles](game-tables.md)).

`python/` and `examples/` are not Gradle modules: `python/` is the crforge-env package, which runs the env module's jars in the JVM ([README](https://github.com/voonhous/crforge/blob/main/python/README.md)), and `examples/` holds a few battles of the lock's data version with the game's own trace of each, which the replay viewer opens and the battle core can be held to ([README](https://github.com/voonhous/crforge/blob/main/examples/README.md)).

How `conformance` checks a reference battle is drawn in [How a case is checked](https://github.com/voonhous/crforge/blob/main/conformance/README.md#how-a-case-is-checked).

### Core Package Layout

![The packages of org.crforge.core: battle and its subpackages, pathfinding and its subpackages, fidelity and util, with the main classes of each and the packages each may import](assets/core-packages.svg)

`battle` and `pathfinding` may import each other, `fidelity` and `util`, and nothing else from this code base. See [the dependency rule](battle-core.md#the-dependency-rule) in The Battle Core.

The step and the entity tick are described in [One step](battle-core.md#one-step), with a diagram of the battle core's inside. A player's command runs 20 steps after it is given; see [When a player's command runs](battle-core.md#when-a-players-command-runs).

---

## Debug Visualizer

`./gradlew :desktop:run` opens the debug screen on the battle core (`org.crforge.core.battle`): a Ladder 1v1 battle on the standard arena, towers and cards at level 11, that can be paused, run at 0.25x to 8x speed, and played by hand from either side's hand.

### Layout and modes

The battle workspace is resizable, with the arena fitted to its original proportions and using the full content height. A compact column beside it holds the top side's hand, recent events, and the bottom side's hand.

- Each hand uses a two-by-two card grid so names and shortcuts remain readable without taking height from the arena.
- Hands show segmented elixir meters, separate cost/shortcut labels, and shorter cards below 900 pixels of window height.
- Events can be scrolled and copied.
- The toolbar offers pause, one-tick stepping, restart and speed controls. Playback speed and the elixir multiplier are labeled separately.
- The right sidebar contains a unit inspector, overlay controls and session diagnostics.
- Cards have separate selected, unaffordable and queued states. Queued plays reserve elixir when determining affordability.

The live toolbar explicitly selects **Deploy** or **Inspect**, and `I` toggles between them. In Inspect mode, click a unit to pin its identity, original side, health, shield, position, movement state, ranges and target position. Selecting a card returns to deployment mode. Replays always use inspection mode and show the progress strip. Live battles have no replay strip.

**Clean**, **Combat** and **Pathing** presets configure the overlays, and individual controls remain available.

- The tile grid, all unit names, and target lines can also be toggled separately.
- The default view shows unit names and current/maximum HP values, with a role icon on each troop and building (see Role icons below).
- Names and HP values can be toggled independently. Clean hides both, while the inspected unit and the unit under the mouse keep their names.
- Pathing enables the tile grid.

Terrain, bridge details, tower silhouettes, and team accents are presentation only and share the existing tile-map projection.

### Role icons

Each troop and building carries an icon of what it does in a fight, read from its own row (never its name), so spawned units and new cards get one too. The icons are the project's own simple shapes; no game art is used.

- A sword: it hits directly, from less than two tiles away.
- An arrow: it fires projectiles, or hits directly from two tiles or farther.
- A bomb: its hit destroys it (Kamikaze).
- Three small figures: it does not attack and makes units while it lives (a spawner such as the Tombstone or the Goblin Hut).
- An elixir drop: it does not attack and pays its side elixir (the Elixir Collector).
- No icon: it does none of these.
- A burst badge on the lower right: its hits, or its projectiles' impacts, damage an area.
- A house badge on the lower left: it attacks buildings only.

Towers keep their silhouettes, and bodies too small to hold an icon get none. The two-tile line between melee and ranged is a drawing choice; the battle never reads it.

### Crowds

Troops of one side, one row and one level that stand close together (at most half a tile between their bodies, through a chain of neighbours) are drawn as a crowd: one shared label such as `Skeleton x15 Lv11` above the highest member, and a thin health bar without numbers on each member.

Labels are drawn in order of importance (the inspected and hovered unit, towers, units on their own, crowds, area effects), and a label that would overlap one already drawn is left out; a crowd's label first moves up a line or two to make room. So a Knight inside a Skeleton swarm keeps its name and numbers.

The unit under the mouse, and the inspected unit, leave their crowd and show their full label and HP numbers, drawn on top of everything else with the label on a dark plate. Crowds are presentation only; the battle never reads them.

A unit whose row hides the default health bar (`HideHealthbar`) and starts no client action of its own (`OnStartingClientActions`), such as the decorations standing on the Tombstone hero, is drawn without a bar, HP numbers or a label of its own; hovering or inspecting it shows its name. A row that hides the default bar but starts client actions, as heroes, champions and many evolutions do with their own bar, keeps its bar.

A unit that cannot be targeted (its live `UNTARGETABLE` tag) and has a limited `LifeTime`, such as the unit holding the Tombstone hero's ability, is drawn as a timer: a thin purple bar under its body that empties as its lifetime runs out, with no HP numbers and no label of its own; hovering or inspecting it shows its name and the seconds left. Timers and bar-less decorations are drawn faint, so the unit they stand on shows through.

### Status effects

Status effects are on by default and have their own **Status effects** toggle.

- Stuns draw yellow sparks and a lightning badge.
- Freezes draw an angular ice outline and a snowflake badge.
- Clones retain their team color with a translucent body, dashed outline, and overlapping-diamond badge. A frozen or stunned clone keeps its clone outline.

Each unit shows at most two effect badges, followed by `+N` for additional effect types. Repeated effects share a badge, whose ring follows the longest remaining instance.

The inspector lists every instance, remaining duration, buff row, source when still available, and the side the buff was applied for. Effects without an expiry timer show as ongoing.

Animation uses battle ticks, and durations come from immutable snapshots, so pause, stepping, playback speed and view flipping stay consistent.

Freeze and stun appearances use explicit buff-row mappings: `ZapFreeze` is a stun, while snares and unknown rows use a generic effect badge and retain their row names in the inspector. Clone identity comes from the character's persistent clone flag, independently of its temporary setup buff. These visuals do not change battle rules.

### Game tables

The battle core reads the game's tables of one data version. There is one way the visualizer gets them: `./gradlew :desktop:run` builds the tables first (`:tables:gameTables`, which needs the Gradle property `crforge.assetSource`, see [Building the game tables](game-tables.md#building-the-game-tables)) and passes the program these system properties:

| System property | What it names |
|---|---|
| `crforge.tablesRoot` | The folder the tables are built in, `~/.crforge/tables` by default, one folder per data version |
| `crforge.dataVersion` | The data version to open: `-Pcrforge.dataVersion=<v>`, by default the `version=` of `crforge-data.lock` |
| `crforge.lockVersion` | The lock's version, the development target |

The tables opened are `<tables root>/<data version>`. The versions built beside them are the ones `V` cycles through. An IDE run of `DesktopLauncher` needs the same three system properties.

At startup the launcher prints the tables folder, the data version, the content sha and the versions built:

```
game tables: /home/me/.crforge/tables/16.635.8
data version: 16.635.8
content sha: 062a11e0500c03cc041f123413b1ef1846b539a4
data versions: 16.402.18, 16.402.19, 16.402.21, 16.402.22, 16.635.3, 16.635.8 (V switches)
```

It stops:

- without the properties, with a message saying to run `./gradlew :desktop:run` with `crforge.assetSource` set
- with a version that was not built, naming the folder and the versions built
- when the battle core refuses a battle on the tables (it refuses tables it does not model as a battle on them is built), with the reason

The header always shows the **actually loaded** data version, including in replays and with the sidebar hidden. **Data details** shows its selection source and content hash alongside the development target from `crforge-data.lock`. **Show folder** reveals the local tables directory explicitly. **Copy** always omits that directory. `-Pcrforge.dataVersion` can open a different version from the lock's development target.

The sidebar's version selector lets you choose an available version, then **Load + restart** starts a new Ladder battle on it. `V` still cycles through the versions built, in order. Tables are loaded once and cached.

If loading or battle construction fails, the existing battle, active version and provenance remain unchanged, and the refusal appears in Recent events. `R` resets on the version still loaded. `V` tries the version after the failed selection.

### The battle

The two decks are in `org.crforge.desktop.battle.BattleDecks`, by the tables' card row names, each with its slot flags by deck index:

- Blue (side 0, bottom): LavaHound, MegaMinion (hero slot, played as MegaMinion_hero), SkeletonArmy (evolution slot, played as SkeletonArmy_EV1 once its count is reached), Lightning, Minions, Tombstone (hero slot, played as Tombstone_hero), Arrows, Miner
- Red (side 1, top): MegaKnight, ElectroGiant, Assassin (Bandit), SkeletonWarriors (Guards), Tombstone, DarkWitch (Night Witch), SkeletonArmy, RamRider

Red marks no slot, so its cards are played in their basic form.

Each king's two champion slots are buttons beside its hand: a click on one, or its key (`Q` and `W` for blue's first and second slot, `9` and `0` for red's), uses the ability of the champion or hero the slot follows, as its player taps the button (`BattleSession.useAbility`). The command is given through the same player's commands as a play. It is refused on the spot with a message when the client's try of its gates refuses it, or while a command given for the slot still waits to run; a command the battle refuses when it runs is reported the same way.

Hands, elixir, the next card, the clock and its elixir rate, the crowns and the result are the match's own. A click gives the selected card's play as a player's client gives it (`PlayerCommands`, in the battle core), so it runs 20 ticks later as a player's play does. A play is sent on the tile the placement search finds from the clicked point now, as the player's screen sends it.

A play is refused on the spot with a message when:

- the client would drop it (decided, king dead, not enough elixir once the costs the side's waiting plays promised are set aside)
- the card is already played and waiting
- its search finds no tile (a Mirror whose king has no last card)

A play the battle refuses as it runs, a point where the placement finds no tile among them, is reported the same way.

The hovered tile shows where the battle would place the selected card now from the tile it would be sent on (`Standard1v1Battle.searchPlacement`, then `previewPlacement`): each unit's ghost and the attack range, a spell's circle, or a red tile where no tile is found.

When the battle core refuses a behaviour it does not model it throws inside a step. The screen then stops stepping, shows the message and waits for `R`.

Every entity kind is drawn in its side's colour: troops (a ring for air units), buildings (squares), towers (king and princess shades), projectiles (a dot and the landing circle of one with an area) and area effects (a disc with its name and life left), each character with its health bar, shield bar, name and a line to its target.

### Playing against a model

`./gradlew :desktop:run --args="--model <file.onnx>"` plays one side of the Ladder screen's battles with a trained model, and the screen plays the other with the usual controls. The model file is an Open Neural Network Exchange (ONNX) file exported from a training checkpoint; it holds the model's weights, is given at run time only and is never part of this repository.

How it plays (`org.crforge.desktop.model`):

- **The battle is the environment's.** The battle is a Ladder environment's (`org.crforge.env.LiveBattle`), set up as in training, with the model's decision interval and mask rule, the decks' slot flags, and cards and towers at level 16 unless asked otherwise (the debug screen's own battles play at level 11). The environment writes the model's observation and legality mask with the code it trains on, so the model reads exactly what it read in training.
- **A decision every 5 ticks.** As each decision opens (every decision interval of the model, 5 ticks for the models so far, four a second), ONNX Runtime runs the model on its side's observation and mask, and the model's most likely action is taken (`--model-sample` draws it from the model's probabilities instead, `--model-temperature` at a temperature).
- **The same path as a player's play.** The action goes through the environment as in training: a play goes through the battle's player's commands, runs 20 ticks later and is refused at its run as a player's is. A play from the screen goes through the same commands between any two ticks.
- **A model that does not fit is refused.** The file's metadata carries the observation schema and the vocabulary the model was trained on. A model of another schema, or whose vocabulary numbers the cards otherwise than the tables open (another data version), is refused at start with what differs.

| Argument | What |
|---|---|
| `--model <file>` | the model, an exported ONNX file |
| `--model-side 0` or `1` | the side the model plays, 1 (red, top) by default |
| `--deck-file <file>` | a deck file to name the decks below from: a JSON object whose `decks` list holds `name`, `cards` (8 card row names) and `slots` (8 slot flags, evolution 1, hero 2), read at run time only |
| `--model-deck <deck>` | the model's deck: a deck of the deck file by name, with its slot flags, or 8 card row names separated by commas (with `--model-slots <8 flags>`); by default the deck the model file names, if its export named one. Play the deck the model was trained on |
| `--my-deck <deck>` | your deck, the same way (with `--my-slots`); by default the model's deck (a mirror match) when a deck file is given, else the visualizer's deck of your side, with its slot flags |
| `--level <n>`, `--tower-level <n>` | the card and tower levels of both sides, 16 by default (the tower level follows the card level), the levels the models are trained and evaluated at |
| `--model-sample` | draw each choice from the model's probabilities rather than take the most likely |
| `--model-temperature <t>` | draw each choice at temperature `t` instead: 1 the model's own probabilities (as `--model-sample`), below 1 sharper (the likely choices more likely), 0 the most likely; a closed action stays closed |
| `--model-temperature-mode all` or `inner` | where the temperature applies: `all` (the default) to the first choice (the wait, a card or an ability) and the tile; `inner` to the tile and to which card or ability given that the model acts, the wait's probability kept as the model gives it. A model's most likely first choice is nearly always the wait, so a low temperature on it makes the model play less; `inner` keeps its rate of play |
| `--seed <n>` | the first battle's seed, 0 by default; each new battle (`R`) takes the next |

The model's plays and refusals appear in Recent events. `K` shades each tile by the model's probability of playing there, for the card it played at its last decision or, when it waited, its most likely card, and outlines the tile it played on. `J` lists, among the status lines, its last decision's probabilities of the wait, each hand card and each champion ability, and its win estimate (the probability its win head gives; a model trained with a privileged critic reads the other side's hand for it, said in the line) and value. Both are off by default. `R` starts a new battle against the model, and `V` switches data version as usual, refused when the model does not fit the new tables. `./gradlew :desktop:test -Pcrforge.modelFile=<file.onnx>` plays a whole battle against a model headless (`ModelOpponentTest`).

### Controls

| Key           | Action                                                                        |
|---------------|-------------------------------------------------------------------------------|
| `SPACE`       | Pause / resume                                                                |
| `.`           | Pause and advance exactly one tick                                            |
| `I`           | Toggle unit inspection; click a unit to pin its details                        |
| `R`           | Reset to a new Ladder battle                                                  |
| `P`           | Toggle heading lines (each troop's direction of travel)                       |
| `O`           | Toggle attack, minimum and sight range circles                                |
| `D`           | Toggle floating damage numbers                                                |
| `A`           | Toggle area damage indicators                                                 |
| `H`           | Toggle HP numbers                                                             |
| `G`           | Toggle the routing cell cost overlay                                          |
| `N`           | Toggle the route, reference and state overlay                                 |
| `M`           | Toggle the deploy overlay: where the selected card lands unmoved (on by default) |
| `K`           | Toggle the model opponent's tile heatmap (with `--model`)                  |
| `J`           | Toggle the model opponent's choice odds and win estimate (with `--model`) |
| `V`           | Switch to the next data version built (a new Ladder battle on it)             |
| `F`           | Not offered here (logs a note): the view flips in the replay viewer only      |
| `T`           | Hide / show the diagnostics sidebar                                           |
| `+` / `-`     | Speed up / slow down (0.25x to 8x)                                            |
| `1`-`4`       | Select a card from the blue player's hand                                     |
| `5`-`8`       | Select a card from the red player's hand                                      |
| `Q` / `W`     | Use the ability of the blue king's first / second champion slot               |
| `9` / `0`     | Use the ability of the red king's first / second champion slot                |
| Left click    | Select/deploy a card, use a champion slot's ability, or inspect a unit in Inspect mode |
| Right click   | Deselect the current card                                                     |

The number keys only *select* a card; playing always goes through a left click on the arena.

The Ladder screen draws the arena as the game shows it to side 0: side 0 at the bottom in blue and the arena's width mirrored, so a play at the battle's x 14500 (a right lane play as side 1 sees it) stands on the left (see [The two game views](#the-two-game-views)). A click plays at the battle's own tile under the mouse, mirrored back.

`F` does not flip the Ladder screen: its hand panels, number keys and clicks play for a side by the arena and panels as drawn, so the screen keeps side 0 at the bottom in blue.

`T` collapses the diagnostics sidebar on either screen. Playback controls, the loaded data version, tick, clock, hands, events and stop reason remain visible. Overlay settings are independent of sidebar visibility. Paused, finished, halted and refused sessions have distinct status labels. A refused replay shows scrollable reasons and can be replaced by dropping another replay file onto the window, or by picking another replay from a crawl's list.

### Replays

The replay workspace shares the playback toolbar, inspector, data header and overlay controls. Its progress bar shows the current tick against the recorded end tick, when provided; it is a progress indicator, not a seek control. Both hand panels retain their original side numbers when the view is flipped.

`./gradlew :desktop:run --args="--replay <file>"` opens the replay viewer on a replay file instead of a Ladder battle, on the tables of the data the replay names (below). A replay file dropped on the debug visualizer's or the viewer's window opens the same way.

#### Crawl files

A crawl's output opens the same way, given to `--replay` or dropped: a JSON Lines file with one record a line. The file is `.jsonl`, or compressed:

- zstd `.jsonl.zst`, as the crawl writes it
- gzip `.jsonl.gz`, as it did before

A compressed file is found by its first bytes, its format's magic number, and several frames or members one after another read as one. There is one strategy per format, `ArchiveCompression`, so another format is one more class.

A record holds the replay as the server sent it, as a string, with the session and battle it was fetched in (`org.crforge.desktop.replay.ReplayArchive`):

```json
{"format": 1, "channel_id": 162000038, "session": {"client_version": "16.635.1", "content_sha": "dae6...", "fetched_at": "2026-10-28T14:03:38Z"}, "battle": {"content_version": "16.635.3", "content_sha": "dae6...", "source": "tv_entry"}, "entry": {...}, "replay": "{\"battle\":{...},\"cmd\":[...],...}"}
```

The viewer lists every record above the arena (its line, the battle's time in UTC, game mode, arena, length in ticks and data version) and opens the first one that can be read. A click on a row, or `[` and `]` for the previous and next, opens that replay in place of the one open. `L` hides or shows the list.

Each replay is opened with a capture block built from its record (the session's `client_version`, the battle's `content_version` and `content_sha`, and `fetched_at` as `captured_at`). The block is added in memory only, so the replay is read on its own data as described below. The file is never changed.

A record that cannot be read is listed with why and leaves the others readable. Such a record is:

- not JSON
- of another `format`
- a replay that is not a JSON object or already holds a capture block
- a battle whose data version is unsure

A battle's data version is unsure when its record names `candidates` instead of a `content_version`: each version it may have run on, with its content sha or null, and `candidates_complete`, false when a version not listed may be it.

Such a replay is listed like any other, with its candidates as its data (for example `16.402.19/16.402.21`, and `/?` after them when a version not listed may be it). But it is not played, even on a candidate's tables, since it would be read on data it may not have run on. A click on its row leaves the replay open and says why: `its data version is unsure: 16.402.19 or 16.402.21, or a version not listed`.

#### The capture block

A replay file may carry a **capture block**, an optional top-level object written by the tool that saved the replay, never by the game:

```json
"capture": {"client_version": "16.635.1", "content_version": "16.635.3", "content_sha": "dae6c6cc7e9126338da0c606e47e48a9ef80462c", "captured_at": "2026-10-28T03:47:38Z"}
```

It names the game client version and the data the replay was recorded on:

- `client_version` and `content_sha`, always
- `content_version`, when the tool knew the data version of that sha
- `captured_at` (UTC), when the replay was saved

The game data can change without a client update, so the client version alone does not name the data. The block is no battle input.

The replay mapping (`org.crforge.core.battle.replay.ReplayScenario`, which the conformance runs use too) accepts it for every data version with exactly these four keys, each a string. It refuses any other key or shape in it like any field it has no mapping for.

When the block's `content_sha` is not the content sha of the tables the replay is read against, or its `content_version` is not their data version, the replay is refused with one reason naming both, for a replay of data version 16.402.22 read against the tables of 16.635.3: `a replay recorded on client 16.402.17, data version 16.402.22 (content sha 97869d43e0745841430d11d7b4286ac0f8057363), read against the game tables of data version 16.635.3 (content sha dae6c6cc7e9126338da0c606e47e48a9ef80462c)`.

The viewer picks the tables from the block, on `--replay` and on a dropped file:

- When the block's content sha is the sha of the tables on screen, the replay opens on them.
- Otherwise the viewer looks among the versions built for the one whose tables have that sha, reading each version's sha from the header of one of its table files (tables already loaded are kept and reused), loads it and opens the replay on it. It prints `the replay names content sha <sha>: switched from data version <a> to <b> (<folder>)`, and the data details name the source "named by the replay's capture block".
- When no version built has that sha, the replay is not played on other data: it is refused, the first reason saying that no version has the sha, and the mapping's reason naming the client version, data version and sha it was recorded on.
- A replay without a block is read on the version on screen, as before, and its data version is marked **assumed**, not named by the replay, in the startup print and the data details.

The command type numbers and replay fields (`CommandTypes`, `ReplayFormat`) are still keyed by the data version, although they are the client's: each client's numbers and fields are listed for every data version of its range (`GameVersions.CLIENT_16_402_17_DATA`, `GameVersions.CLIENT_16_635_13_DATA`), and a replay of any other data version has every command refused.

#### The replay mapping

The replay is read against the chosen game tables through the battle core's replay mapping (`org.crforge.core.battle.replay.ReplayScenario`), the same mapping the conformance runs use. Its battle is built the way they build it (`ReplayBattle.build`): the towers, the seed, the players' data, the Ladder match between the two decks and every command queued at its tick.

The command type numbers are the tables' data version's (`org.crforge.core.battle.replay.CommandTypes`):

| Data version | Card play | Ability command |
|---|---|---|
| 14.593.1 | 124 | 178 |
| 16.402.18 | 153 | 189 |
| 16.635.8 | 153 | 189 |

The numbers are the client's: 16.402.18's hold for every data version of client 16.402.17, and clients 16.635.1 and 16.635.13 build a play for 153 and an ability command for 189 as 16.402.17 does, 16.635.3's numbers, which hold for every data version of client 16.635.13. In both, 124 and 178 are refused. A version whose command types are not established has every command refused rather than read by another version's numbers.

The fields a version's replays write beyond 14.593.1's are the version's too (`org.crforge.core.battle.replay.ReplayFormat`). 16.402.18's replays:

- give each side's king level in its player data (`hbd[i].kt`)
- pin the request lists (`srq`, `srs`) and three header switches (`cardlvlmin`, `rrb`, `seb`)
- carry the players' profiles, the cards' cosmetics (`pr`, `sc`, `hsc` and the item's cosmetic bits), the tower card's count and flags, the deck header and the replay's events (`evt`, types 1, 3 and 5) with no battle input

A side's tower selection (`battle.deckN.sc[0]`) stands its princess slots at its level index plus the support rarity's `RelativeLevel` plus 1. The index may be negative: the game adds it as it is, so a Legendary tower card (`RelativeLevel` 8) at index -1 stands its princess slots at level 8, one below the rarity's first. The mapping reads an index from minus the `RelativeLevel` (level 1) to the rarity's `LevelCount` less 1, and refuses the rest:

- an index below minus the `RelativeLevel`, where the game stands the princess slots at the side's own level instead
- an index at or above the `LevelCount`, past the rarity's levels
- a negative index under a card level minimum other than 0, as no recording holds how the game raises it

Client 16.635.1's replays (data 16.635.3) write 16.402.18's fields and one more: each player data entry lists the evolutions excluded from the battle (`hbd[i].es`), each by its data id. The replays of 16.635.3 list the Giant's and the Mirror's evolved rows, those of 16.635.8 the Mirror's. In a Ladder match client 16.635.1 reads the list in one place only: an evolved Mirror repeats the last card in its evolved form unless that evolved row is listed for the Mirror's side, and then repeats the card itself. A card's own plays, the Mirror's own included, are built evolved as the evolution slot's count gives them whatever the list says. So the list is read like this:

- each side's list is carried into the match (`ScenarioPlan.excludedEvolutions`, `LadderMatch.excludedEvolutions`): an evolved Mirror repeats a card whose evolved row its own side lists as the card itself, at MIRROR_LEVEL_OFFSET, as a Mirror that is not evolved does; the other side's list does not change it. The written replay lists each side's rows after its emotes, and none where a side lists none
- otherwise the list sets nothing: a card in an evolution slot whose own evolved row is listed is played as any evolution slot card, and the client reads the list in a draft or pick mode's card deal too, which a Ladder match does not run
- an id of no row the tables hold, or a list that is not one, is refused

Client 16.635.1's replays also hold Ladder battles played under an event (the seasonal trophy road): the header gives game mode type 16, the event's trail and id (`te`) and the event itself (`event`), and each player data entry the player's trail progress (`hbd[i].trl`). With the Ladder row's card level adjustment and a level cap of 0, every rule the game reads the game mode type by gives type 16 what it gives type 1, and the game reads an event only to deal a draft's cards, which a mode whose decks are the players' own (deck selection `Collection`) does not run. So such a battle is read as the Ladder battle:

- the event is carried, its id must be `te`, and the game mode must be the Ladder row with deck selection `Collection`
- game mode type 16 is pinned for it, the level cap stays pinned to 0, and the trail and the trail progress are carried

In these replays the card level minimum (`cardlvlmin`) is read, no longer pinned. As the battle is set up the game raises each deck card's level to it, and each side's tower selection (`sc`) too, never lowering one:

- the princess towers stand at the minimum when their level (the selection's level index plus the support rarity's `RelativeLevel` plus 1) is below it; the king's level (`kt`) is not raised under the Ladder row
- a play runs at the level its item carries (the packed level field plus 1): the reader takes a deck card's level as given or, below the minimum, the minimum; a play of the Mirror or a variant card the minimum raises is refused, as no recording holds its item
- the plan keeps the levels as given with the minimum (`ScenarioPlan.raisedDeckLevels`, `raisedTowers`), so a written replay reads back the same
- a minimum that is not a level, or above the top level of a rarity (its `LevelCount` plus its `RelativeLevel`), is refused

A challenge (game mode Challenge_AllCards_EventDeck_NoSet) is read the same way under its event, with `tps` 2 pinned: its row differs from the Ladder row in the card level adjustment (`Friendly`) and in columns the battle reads nothing of (deck selection `EventDeck`, which every battle rule answers as `Collection`, and presentation and matchmaking columns). Under `Friendly` the game sets the levels itself and reads none of the replay's:

- each side's king and towers stand at the `SummonerLevel` of the exp level the global `TOURNAMENT_MAX_EXP_LEVEL` names (the exp levels table)
- each deck card stands at its rarity's `TournamentLevelIndex`
- the card level minimum is pinned to 0

A battle of the game mode Showdown_Friendly, the classic 1v1 battle of an event, is read the same way under its event, with `tps` 0 pinned. Its row differs from the Ladder row in the card level adjustment (`Friendly`) and in presentation and matchmaking columns only; its deck selection is the Ladder row's. A `tps` of 0 is the one value the game tells apart: the players' scores then stay as they are when the battle ends, and no rule of the battle reads a score.

The header switch `seb`, true in a challenge's replays, is carried in client 16.635.1's replays: the game never reads it in a battle. See [the battle core's known assumptions](battle-core-assumptions.md).

A case generated for a data version of client 16.635.1 is read as one of client 16.402.17 is: by 14.593.1's fields, with the version's command types. The fields 16.402.18's replays add change nothing such a case plays: its recorded battles on 16.635.3 play the same with the request lists empty, the switches `cardlvlmin` 0, `rrb` and `seb` false and a king level of 1 for each side added.

Such a case leaves each player's king level out, and the game reads the missing king level as 0: each king stands one step below its rarity's first level, not at level 1. Its hit points and its shots are the first level's all the same, so a king of level 1 only plays differently once its level changes: the Royal Chef's level-up brings a generated case's king to its first level with its hit points unchanged, where it raises a king of level 1 to the second level's hit points.

A replay of a version whose fields are not decided is read by 14.593.1's, so a field only a later version writes is refused.

16.402.18's replays also carry the Path of Legends fields (`rkd`, `hbd[i].sa`, the avatar's `rnk_sc`). A Path of Legends replay (game mode Ranked1v1_NewArena, or Ranked1v1_NewArena2 on the new arena) is played as a Ladder match with its own header values pinned (game mode type 13, level cap 16, trail -1); see [the battle core's known assumptions](battle-core-assumptions.md).

Every version's replays carry the arena (the battle header's and each avatar's `arena`) whatever its value. It names the players' trophy arena, which sets no battle input, so a replay from any trophy arena's TV channel is read; an event battle's arena is a row of the second arena table (`arenas_alt`), read the same way. The map is the location's, which must be the standard one.

The battle core also writes a battle as a replay (`org.crforge.core.battle.replay.ScenarioWriter`), the mapping's inverse. It takes a battle played as a Ladder match: its seed, towers, players' data, decks and every player's command queued on it (`Standard1v1Battle.getCommands`), each play with the item its client built, and each player's arena, which its caller names by row of the `arenas` table (the battle holds none; a replay's avatar names its player's arena, so a fresh battle without one named is refused). A replay read by the mapping keeps its own avatars' arenas in its plan and is written back with them. These are written in the fields of the tables' data version's replays, with a capture block naming the tables.

Read back, it builds the same battle, step for step. The environment's fault bundles are such replays ([environment](environment.md#fault-bundles)), and the viewer opens them as any replay.

#### Startup and refusals

At startup the launcher prints:

- the replay's file
- what it was recorded on: its capture block, or `not named by the replay (no capture block)`
- the data version it is read on: `named by the replay`, `assumed: the replay does not name the data it was recorded on`, or `not the replay's`
- its battle header: the game mode and location, both decks by card name, the end tick, the command count by type
- either what the mapping read or every reason the replay is refused

For the example replay (`examples/17.456.261209/battles/scripted_ladder/scenario.json`, whose capture block names no capture time) on the tables of 17.456.261209:

```
replay: /home/me/crforge/examples/17.456.261209/battles/scripted_ladder/scenario.json
  recorded on: client 17.456.261206, data version 17.456.261209 (content sha 4637f685fa64fa95993208b291167b1e642fd946)
  data version: 17.456.261209 (content sha 4637f685fa64fa95993208b291167b1e642fd946), named by the replay
  game mode: Ladder, location FirstMatch
  side 0 deck (red, top): LavaHound, MegaMinion, SkeletonArmy, Lightning, Minions, Tombstone, Arrows, Miner
  side 1 deck (blue, bottom): MegaKnight, ElectroGiant, Assassin, SkeletonWarriors, Tombstone, DarkWitch, SkeletonArmy, RamRider
  end tick: 3051
  commands: 35 (type 153 x32, a card play; type 189 x3, an ability command)
  recorded result: none in the replay
  mapping: every field read; 32 plays, 3 ability commands
```

A capture block with a `captured_at` adds `, captured <time>` to the `recorded on` line.

A replay is refused, never played in part, when:

- the mapping refuses any of it (a field it has no mapping for, a pinned value other than the one it was established on, a command type the data version does not map, a play it cannot read)
- the battle core refuses the tables
- it refuses to set up the replay's battle

Each reason is listed once with its count (`the command type 124: cmd[0].ct and 36 more (37 in all)`), and the window shows the same list instead of a battle. Tables the battle core refuses do not stop the launcher here, as they do for a Ladder battle: the refusal is one of the replay's reasons.

#### Playing a replay

A replay that is played shows both sides' hands, elixir, crowns and the clock as the battle holds them. The status column names the client version and capture time of its capture block, when it has one.

Each play and ability command that runs is noted in the message column (`red plays ArcherQueen on tick 220 (cmd0)` for side 0 in the flipped view). Each play's item is checked against the item the battle built for it, as a conformance run checks it: a play that ran with another item halts the replay with the reason.

The replay stops at its end tick (`endTick`), or when the battle ends by its own rule. One with no end tick plays until the battle ends. Measured on the replays of 16.402.18, a replay's end tick lies past the battle's own end (3681 for a battle that ends on tick 3678, 4871 for one that ends on tick 4845), so such a replay ends where the battle does.

The status column then shows why it stopped, the battle's result and the replay's own recorded result. Neither the replay files nor the scenario cases record a result, so that line reads "none in the replay".

| Key           | Action                                                   |
|---------------|----------------------------------------------------------|
| `SPACE`       | Pause / resume                                           |
| `.`           | Pause and advance exactly one tick                       |
| `,`           | Pause and go back exactly one tick                       |
| `R`           | Restart the replay from tick 0                           |
| `+` / `-`     | Speed up / slow down (0.25x to 8x)                       |
| `P`, `O`, `D`, `A`, `H`, `G`, `N` | The overlays, as on the debug screen |
| `F`           | Flip the view: the game's view of side 1 (the default) or of side 0 |
| `T`           | Hide / show the diagnostics sidebar                     |
| `L`           | Hide / show a crawl file's record list                  |
| `[` / `]`     | Open the previous / next record of a crawl file         |
| Left click    | Inspect a unit                                          |

Cards are not selected or played from the viewer: the plays are the replay's own.

A step back (`,`, or the toolbar's Back) shows the tick before as stepping forward left it: the units, both hands, elixir, the clock, the notes and that step's area hits.

The battle core keeps no copy of a past tick, so the viewer builds the replay's battle anew and plays it again, headless, to the tick before. The battle is deterministic, so it is the tick played before. A step back late in a long replay therefore takes a moment (a full replay of a few thousand ticks runs in well under a second).

A step back from a halt or a finished replay goes back before the stop, and stepping forward again reaches it again.

A replay opens in **the game's view of side 1**, as the game shows a replay that neither player is watching (a TV replay): the arena is mirrored along its length only (a play on the right stays on the right), so the battle's side 1 (`deck1`) stands at the bottom in blue and side 0 (`deck0`) at the top in red. `F` flips it to the game's view of side 0, the same view turned half a turn, and back. The status column says which (`view: side 1 at bottom (F flips)`).

#### The two game views

The game draws the arena in one of two ways, and the visualizer draws only these two (`org.crforge.desktop.render.ViewOrientation`, `SIDE_1` and `SIDE_0`). The battle's coordinates have y grow from side 0 towards side 1; the window draws y growing up.

- **The view of side 1** draws the battle's positions as they are on the game's screen, whose y grows down: side 1 at the bottom, x kept, so against the battle's coordinates only the length is mirrored. The replay viewer opens with it.
- **The view of side 0** is the view of side 1 turned half a turn about the arena's centre: side 0 at the bottom, as the battle's coordinates have it, and x mirrored across the width, so a play at x 14500 stands on the left. The game shows it when the player watching is side 0. The Ladder screen draws it, and `F` in the replay viewer turns to it.

The game never draws the battle's coordinates as they are with y up (side 0 at the bottom and x kept), nor mirrors the length alone against them.

The view is a view only, made in one place: the battle's sides, positions and inputs are the battle's or the replay's either way.

Every position and direction goes through it, so the arena's cells, river, bridges and halves, the bodies, bars, labels, target and heading lines, projectiles, area effects, the placement preview and every overlay (`P`, `O`, `D`, `A`, `H`, `G`, `N`) turn together. The mouse's tile and cell (for a play, the inspector and the hover) map back to the battle's own.

The side at the bottom is always the one drawn blue and named blue: its hand and elixir take the bottom panel, its crowns are listed first, and the result line and the play notes name the sides by these colours.

### Overlays

`G` paints one square per 500-unit routing cell of the battle's own grid, coloured by what the route search would charge to enter it. Roads, plain ground, water, blocked cells and cells under a building footprint each get their own colour.

The cost depends on the unit asking, so the overlay prices every cell for one fixed unit: a plain ground unit of the blue side, in the moving state, on lane 1, with no water permission. The class of the cell under the mouse is printed with its cost in the status column.

`N` draws, for every troop, the polyline through the cells still left on its route, a ring on the position it is holding as its reference, and a label with its state, how many route cells are left and how far its movement visit asked to move in the last tick.

`M` toggles the deploy overlay of the Ladder screen, on by default. With a card selected (keys `1`-`8` or a click on a hand), it shades the tiles that card lands on without being moved, for the side whose hand it is, and outlines their edge. The status column counts them.

These are the tiles the environment's landing mask (mask rule 2, see [the mask](environment.md#the-mask)) opens for that hand slot, from the battle core's own placement search (`PlacementSearch.landingTiles`, on the deploy mask of the card's row and of the buildings and towers the side sees):

- a troop's own half
- the enemy's pocket once a princess tower in front of it falls
- the whole arena for a card whose row lets it deploy on the enemy side

Footprints and blocked tiles are closed. An enemy building the side does not see (hidden, invisible or underground) closes no tile, as in the mask. The tiles are kept per side and card until the field changes (a building placed or destroyed, a tower fallen, a hidden building come up) and are built anew then (`org.crforge.desktop.battle.LandingTiles`).

Hovering a tile the drop is moved off outlines in yellow the tile the battle's placement search sends the play to now, with a line from the hovered tile to the point. The status column names both tiles (`landing: tile (column, row) closed, moved to tile (column, row)`, in the battle's columns and rows). A drop that finds no legal tile crosses the hovered tile out in red. A shaded tile whose drop the search still moves is one a building the side does not see moves it off, and the status line says so.

No tiles are shown for a card the client's try refuses now (not enough elixir, a play still waiting to run).

`A` draws a fading circle for every area hit: a unit's splash and a death's area, each hit of an area effect, and the arrival of a projectile with an area. `D` floats the hit points and shield each character lost since the last frame.

### Presentation plugins

The arena is drawn by a plugin. With none on the classpath, the built-in visualizer draws it: `org.crforge.desktop.presentation.BuiltinPresentation`, which wraps `BattleRenderer`, is what `:desktop:run` always used and is selected with nothing configured. A plugin implements `org.crforge.presentation.PresentationPlugin` from the `presentation-api` module, names itself in `META-INF/services/org.crforge.presentation.PresentationPlugin` and is found by `java.util.ServiceLoader`. `./gradlew :desktop:run -Pcrforge.presentationPlugin=<jar>` puts its jar on the run's classpath. If several are found, the lowest id is used and the log says so.

A plugin jar is given at launch: `--plugin <jar>` (in Gradle, `--args="--plugin <jar>"`). The launcher checks it before loading anything of it (`org.crforge.desktop.presentation.PluginJar`): the jar's manifest declares the API version it was built against, `Crforge-Presentation-Api: <major>.<minor>`, and `org.crforge.presentation.PresentationApi` holds it to this crforge's version: the same major version, and this minor version or an older one. The minor version rises with each addition to the API, the major version with a change that breaks a plugin. A jar built for another major version or a newer minor, one that declares no version, a file that is missing or not a jar, and a jar with no `META-INF/services/org.crforge.presentation.PresentationPlugin` are refused: the launch stops, printing the jar's path and the reason, and exits with code 4. A jar taken is opened as a class loader whose parent is the launcher's, set as the main thread's context class loader, where the screens' `ServiceLoader` finds it as it finds a plugin on the classpath; the parent comes first, so the plugin and the host share one copy of the API. A launch flag, rather than a plugins folder, keeps the choice of plugin with the user: one jar, named where it is, and nothing read from a folder crforge would have to own. Without `--plugin` nothing changes: no jar is checked and the class loader is the launcher's own. The classpath route, `-Pcrforge.presentationPlugin`, is a developer's and is not checked. A plugin jar is code the user runs, with the launcher's rights: the version check guards compatibility, not trust.

It works with the debug screen and the replay viewer alike, and is combined with the other arguments in the one `--args`:

```bash
./gradlew :desktop:run -Pcrforge.assetSource=<source> --args="--plugin <file.jar>"
./gradlew :desktop:run -Pcrforge.assetSource=<source> --args="--plugin <file.jar> --replay <file>"
```

A refused jar's message names the jar, says why it was refused and what to update.

A minimal plugin is one class, one service line and one manifest attribute. This one prints each death and draws nothing, so the arena stays empty while it runs:

```java
package example;

import org.crforge.presentation.BattleStart;
import org.crforge.presentation.PresentContext;
import org.crforge.presentation.PresentationPlugin;
import org.crforge.presentation.TickFrame;

public final class DeathLog implements PresentationPlugin {
  @Override public String id() { return "death-log"; }
  @Override public void battleStarted(BattleStart battle) { System.out.println("battle from tick " + battle.tick()); }
  @Override public void tick(TickFrame frame) {
    frame.deaths().forEach(death -> System.out.println(frame.tick() + ": " + death.name() + " died"));
  }
  @Override public void present(PresentContext context) {}
}
```

It is built against the `presentation-api` jar, named in its service file, and given the API version it was built against (`PresentationApi.VERSION`) in its manifest:

```bash
./gradlew :presentation-api:jar
javac -cp presentation-api/build/libs/presentation-api-1.0-SNAPSHOT.jar -d plugin DeathLog.java
mkdir -p plugin/META-INF/services
echo example.DeathLog > plugin/META-INF/services/org.crforge.presentation.PresentationPlugin
echo "Crforge-Presentation-Api: 1.11" > manifest.txt
jar --create --file death-log.jar --manifest manifest.txt -C plugin .
./gradlew :desktop:run -Pcrforge.assetSource=<source> --args="--plugin $PWD/death-log.jar"
```

The API is a thin first slice, with no engine in it, so a renderer in any engine can read the same frames:

- **Read-only by construction.** A plugin receives records of primitives, strings, enums and unmodifiable lists, detached from the battle (`TickFrame`, `EntityFrame`, `StatusFrame`, `DeathFrame`, `StrikeFrame`, `CardPlayFrame`, `DashFrame`, `ForcedAnimationFrame`, `SideFrame`, `CardFrame`, `AbilityFrame`, `TowerSkinFrame`, `DeployArea`, `PlacementPreview`). The module depends on nothing, so no type of the battle core or a graphics engine can reach its surface. A plugin is not given `EntityView.grid`, `BattleWorld` or `WorldObserver`, the live channels the built-in visualizer's overlays and area hits read.
- **Tick-driven.** `tick` is called for each tick the battle runs, however many run in one display refresh, and `present` carries no time: what is shown follows the ticks. Pausing stops `tick` while `present` goes on.
- **Lifecycle.** `battleStarted` comes before a battle's first frame: the first battle, a restart, a step back, a data version switch or another replay. A step back plays the battle again to the tick before, and a plugin hears only the tick reached. A battle's first frame carries no `deaths` or `strikes`, whatever its tick: the ticks run to reach it are not told, so a death in the tick just before it is not reported. `close` comes last.
- **A replay's tower skins, raw.** For a replay, each `BattleStart` (the first, a restart, a step back) carries `replay` true, the replay's `rndSeed` and `towerSkins`: one `TowerSkinFrame` for each battle player whose `battle.hbd[i].sk` the replay gives, its `os` and `ss` lists, `ats` and `rnd` as they stand (`player` is `i`, which is side `i`). They are read from the replay file (`org.crforge.desktop.replay.ReplaySkins`), never from the battle, which carries `sk` without consuming it, and passed on unchanged, with no rule applied to them. An `sk` whose fields are not lists of ints, an int and a boolean is passed over. A battle of no replay starts with `replay` false, seed 0 and no skins.
- **Failures stay the plugin's.** An exception from a plugin is logged, the plugin is closed and the built-in visualizer draws on, with the battle unaffected.
- **Where the arena was drawn.** A plugin whose camera does not fill its rectangle with the arena reports where it drew it: after each `present` the host asks `arenaProjection()`, an `ArenaProjection` with a scale and an offset per axis from battle positions in game units to the rectangle's pixels, negative to draw an axis reversed. The workspace maps hovers and clicks back through it, so the hovered tile and cell and the inspected unit are the ones drawn under the mouse. The mouse is mapped through the last refresh's projection, so it follows a change of camera one refresh late: right after the view turns (`F`), the first refresh's hover is still mapped as drawn before the turn. By default a plugin reports none, and the arena's whole rectangle is taken as the arena, as the built-in visualizer draws it.
- **What was drawn under the mouse.** The host's own pick takes the nearest character whose collision radius holds the battle position under the mouse, so art drawn above that position, a flyer's lifted body or the upper part of a tall sprite, can miss it. A plugin can answer the pick itself: for a hover and an inspect click the host first asks `entityAt(pixelX, pixelY)`, a pixel of the rectangle the last `present` was given counted from its left and bottom edges, and takes the entity id the plugin names. When it answers `PresentationPlugin.NO_ENTITY` (-1), as it does by default, the host picks on its own, as for the built-in visualizer. A failure of the pick is contained like any other.
- **Playing from a drawn hand.** A plugin that draws the hand can let the viewer play from it. On the debug screen, for a press and for a release of the left button on the arena's rectangle, the host first asks `cardCommandAt(pixelX, pixelY, released)`, the pixel counted as for `entityAt`. The plugin answers with a `CardCommand`: `Select(side, slot)`, `Play(x, y)` at a battle position in game units, or `Deselect()`. The host carries it out as it carries out its own hand buttons and arena clicks: a selection goes through the same availability check, a play through the same play path at the centre of the tile holding the position, and a play given deselects the card. A side or slot that does not exist, a play with no card selected and a position off the arena are refused with a log line, and a play asked while inspecting is left to the inspect click. A command answered takes the press or release; null, the default, leaves it to the host, so a click plays as it always did. The selection is told back in each `PresentContext` (`selectedSide`, `selectedSlot`, `PresentContext.NO_SELECTION` for none). The plugin never reaches the battle: it only asks. A failure of the call is contained like any other.
- **A drag and the deploy area.** A plugin that draws a drag from its hand follows the pointer: on the debug screen the host calls `pointerMoved(pixelX, pixelY, held)` for each move of the mouse, the pixel counted as for `entityAt` and possibly outside the rectangle. `held` is true while the left button is held from a press on the arena's rectangle, and false for the release that ends it (told after the release's `cardCommandAt`, wherever it lands) and for any other move. Each `SideFrame` carries the side's `deployArea`, a `DeployArea` of one flag per 1000-unit tile in the battle's own columns and rows: every tile but those the other side's standing towers keep free, from the battle core's deploy mask, so it is the side's own half until a princess tower falls and opens its pocket. While a card is selected, each `PresentContext` carries its `selectedArea`, the tiles it lands on unmoved for its side (the deploy overlay's landing tiles), and its `placement`, a `PlacementPreview` of a play sent from the tile under the pointer: whether the battle places it now, the placed point and each unit's creation point, as the built-in visualizer's preview works it out. Both are `NONE` with no card selected, while inspecting, and the placement also with the pointer off the arena. They came with API 1.1.
- **Dashes, charges and forced animations.** A tick frame carries `dashes`: each `DashFrame` (the character's id and a `DashMoment`) of the tick just run, in the order the battle ran them, none on a battle's first frame. `WINDUP_STARTED` is told as the targeting visit, with its reference in dash range, loads the dash wind-up timer from a timer at or under 0; a wind-up that runs from the timer a dash's start reloaded (a row with no dash landing time) tells none, so a timer that rises from 0 could not tell the moment. `STARTED` is told as a dash begins, and `LANDED` as the route follower ends it and its landing hit is dealt, which for a row with a `DashLandingTime` comes before its landing hold, still `DASHING`. A dash cut short tells `LANDED` only where the battle core lands it. An entity frame carries a character's `chargeProgress` (`EntityFrame.NO_CHARGE`, -1, with no charge in progress, else 0 rising toward `CHARGE_COMPLETE`, 10000, as it walks) and `charging`, the battle's CHARGING tag bit, which is folded in from a step's pending tags and so trails the progress by a tick. It also carries `forcedAnimation`: the last forced animation (`ActionRunForcedAnimationOnce`) the battle ran on the entity, as a `ForcedAnimationFrame` of the row's name, its `CustomStateNumber`, `PlaybackDuration` and `ForcedDuration` as the row gives them (0 for an empty column) and the tick of the first frame that told it, held until a forced animation's stop (`ActionStopForcedAnimation`) runs on the entity, a later run replaces it or the entity leaves; `ForcedAnimationFrame.NONE` otherwise. The battle core does not time a forced animation: what a plugin makes of its durations is the plugin's. Not told, because the battle core does not model them: the instigator a row with `PointToInstigator` points to, and any status bit beyond CHARGING and WARP (see "A warp's tag" below). A forced animation that ran before the plugin followed the battle is not known. They came with API 1.2.
- **A rider's carrier.** An entity frame carries `carrierId`: for a character a spawner attached to itself as its row's `SpawnAttach` makes its spawns ride on it (and the riders a clone of such a carrier is given), the id of the character it rides on, from the spawn's attach until that character leaves and lets it go, in which cleanup the rider leaves too; `EntityFrame.NO_CARRIER` (-1) for anything else. The battle core refuses a rider that carries riders of its own, so a carrier is never itself a rider. It came with API 1.3.
- **Animation parameters.** An entity frame carries `animationParameters`: the int animation parameters the battle set on the entity, an `AnimationParameterFrame` (name, value) for each in the order first set, as each `ActionSetAnimationModifier` row (`Parameter`, `Value`) that ran on it set them. The battle core builds the row as an `AnimationModifier`, which changes nothing the simulation reads and only tells its owner, which tells the observers (`animationModifierSet`); the host holds the last value of each parameter until the entity leaves. A parameter never set is absent (the battle holds no default), and a value set before the plugin followed the battle is not known. A row the battle runs only on a callback with a threshold (`ActionRunActionOnCallbackWithThreshold`) is not run, so is not told. It came with API 1.4.
- **Area hit passes.** A tick frame carries `areaHitPasses`: an `AreaHitPassFrame` (the area effect's id, row name and where it stood) for each update of an area effect on which its hits fell in the tick just run, in the order the battle ran them, none on a battle's first frame. An area effect of the filter form, as every shipped row is, runs a pass on the update whose elapsed 50 ms steps equal its `HitSpeedOffset`'s and after it every `HitSpeed` over 50 steps when that is at least 1 (`AreaEffectEntity.filterHitDue`), whether or not anything stood in its reach; a row of the other form, which no shipped row is, runs one on each update in which a hit falls, however many fall. The host reads the hits the battle tells its observers for each update (`WorldObserver.areaEffectUpdated`), so a plugin need not count steps from the tick an area is first told: its first update falls on that tick or on the next one, by how it was made. An area whose life ends with the pass may already be gone from the frame's entities; the pass carries its name and point. It came with API 1.5.
- **What made a character.** An entity frame carries `maker`: for a character the battle made outside a card play, a `MakerFrame` of the id and row name of what made it, how (`MakerKind`), and the character's `index` (from 0, in the order made: its place on a spawner's ring or in an impact's formation) and `count` in the batch made with it, held for the character's life. The kinds are `SPAWN` (a character's or building's spawner, each firing a batch; an area effect's spawner, one at a time over its life, indexed by its number among the spawns the life holds), `BUFF_SPAWN` (a buff's spawner; the maker is its carrier), `RIDER` (riders a `SpawnAttach` carrier makes; the maker is the carrier), `DEATH_SPAWN` (each death spawn row a batch of its own), `BUFF_DEATH_SPAWN`, `ACTION` (a spawn row an object runs, a guard's spawn, a Goblin Hut's life state, a summon on an area effect; the maker is the object the action ran on, which for a row the battle runs from an object of its own no frame shows), `ABILITY` (the character an ability leaves as it fires), `IMPACT` (a projectile's impact spawn; the maker is the projectile), `CLONE` (the maker is the Clone's area effect) and `MORPH` (the maker is the unit that surfaced). A single character's making is a batch of one. `MakerFrame.NONE` (kind `NONE`, id -1) for a card play's unit, which `CardPlayFrame.unitIds` tells, a placement, a tower, anything not a character, and a character made before the plugin followed the battle. The maker may have left the battle (a dying object, a projectile that landed); its row name stays. The battle core tells each making to its observers (`WorldObserver.characterMade`), which changes nothing it computes. It came with API 1.6.
- **A warp's tag.** An entity frame carries `warping`: whether the battle's `WARP` tag bit is set on a character after the tick. The battle's run of an `ActionWarp` row (`WarpRun`: the hero Mega Minion's flight to its mark and back) raises it, with `NO_ATTACK`, `DISABLE_PHYSICAL_INTERACTIONS_WITH_OBJECTS`, `NO_DAMAGE` and `UNTARGETABLE`, in the pending tags of each step that moves the character, and the next step's start folds them in, so it trails the flight by a tick: it shows from the tick after the first move through the tick the character lands, and is gone the tick after. While it flies, the character's `state` stays `MOVING`. False for anything else. The host reads the bit as it reads `CHARGING`, from the tag word after the step, which changes nothing the battle computes. It came with API 1.7.
- **The row a making ran.** A `MakerFrame` carries `row`: the game-table row the making ran beyond the maker's own. For `ACTION`, the action row the maker ran, a spawn row (`ActionSpawn`, `ActionSpawnToLocation`) or a guard spawn row, by its name in the actions table. For `BUFF_SPAWN` and `BUFF_DEATH_SPAWN`, the buff's row name, the maker being the buff's carrier. Empty for every other kind, and for an `ACTION` making whose run the battle core does not hand its row to the spawn (a Goblin Hut's life state, a summon on an area effect). The battle core tells the row with each making (`WorldObserver.characterMade` with a row, whose default calls the one without, so an observer of that one hears every making as before), which changes nothing it computes. It came with API 1.8.
- **A character's height and dash timers.** An entity frame carries `characterHeight`: a character's height above the ground after the tick, in game units, as the battle holds it, its own height and its height offset together, the height the contact passes compare. A flyer stands at its row's `FlyingHeight`. A dash with a `DashConstantTime` raises it over the dash by the route follower's profile, up to the row's `JumpHeight` and back, 0 on the landing's frame; a jump over the river (`JUMPING`) raises it by the jump's samples, folded in at the next step's start, as a knock's lift and a run that lifts a ground unit or brings a flyer down are. A projectile's height stays `height`; `characterHeight` is 0 for anything but a character. It also carries `dashTimers`, a `DashTimerFrame` of the battle's own counters: `windupMs`, the targeting component's dash wind-up timer, loaded with `DashCooldown` as a wind-up starts and run down by the step, which a buff scales, cleared to 0 when the battle drops the wind-up, left at 0 as a dash of a row with a `DashLandingTime` starts and reloaded to `DashCooldown` as one of a row without starts, which shows on the start's frame only, since each targeting visit while the character is `DASHING` clears it to 0; `flightTimeLeftMs`, the movement component's dash time for a row with a `DashConstantTime`, loaded with it as the dash starts and 50 less after each of the dash's movement visits, -50 on the landing's frame and kept after it until the next dash; and `landingHoldMs`, loaded with 50 as a dash of a row with a `DashLandingTime` lands and 50 more each state visit, so 100 on the landing's frame, back to 0 as it reaches the landing time and releases the character from `DASHING`. `DashTimerFrame.NONE` for anything but a character. The host reads them after each step (`BattleAdapter`), which changes nothing the battle computes; `TickLeapTest` holds every character's frame equal to the core's values over dashes of a row with and without a `DashLandingTime` and a jump over the river. They came with API 1.9.
- **A hand card's hero form.** A `CardFrame` carries `hero`: whether the card's next play is its hero form (`CardForm.HERO`), told as `evolved` tells the evolved form, from the card item its side builds for its deck index (`MatchSide.item`), whose field is the hero form's for a card in its deck's hero slot whenever its next play is not evolved. A card in both an evolution slot and the hero slot is `evolved` once its count is reached and `hero` otherwise, never both; a hand card's and the next card's are told alike, and `CardFrame.NONE`'s is false. The host reads the field after each step (`BattleAdapter`), which changes nothing the battle computes; `TickHeroCardTest` holds it against the hero slot's card through a battle and the host. It came with API 1.10.
- **The need of a card in both slots.** A `CardFrame`'s `evolutionNeed` is its evolved row's `DarkElixirCost` whenever its deck slot's flags hold the evolution slot, also with the hero slot; before API 1.11 it was 0 for a card in both slots. It stays 0 outside an evolution slot and for a card with no evolved row. crforge plays a card in both slots as its hero form while its count is short, and that play resets the count (see [Battle Core Assumptions](battle-core-assumptions.md)), so such a card's `evolutionCount` stays 0 below its need and its `hero` is told. A hand card's and the next card's are told alike; `TickHeroCardTest` holds them through a battle. The host reads it after each step (`BattleAdapter`), which changes nothing the battle computes. It came with API 1.11.

The Javadoc of `org.crforge.presentation` lists what is deferred until a plugin needs it: further per-tick fields such as burst progress, further value events such as an attack starting, a hand card's spell variant and a play's actual cost. There is no audio output: a plugin plays sound from the tick events itself. For a match's HUD a frame carries the clock (section, time left in it, overtime, end timer, tiebreak time), the elixir rate, the next-card cooldown, and each side's elixir, crowns, hand and next card with their evolution counts, next-card cooldown left and champion slots. The match's end freezes the timeline: the section and the time left in it stop, while `timeMs` keeps following the ticks. Apart from the HUD, an entity frame carries a projectile's height, the buffs on a character or crown tower (row name, time left, whole time, the side they were applied for), whether a character is a clone, the level the battle holds an entity at (counted from 1 across all rarities; a projectile's or area effect's the level it was made at), and a character's or crown tower's attack timing (`AttackFrame`: the battle's own attack timer, load and start delay timers, the hit speed and load time they count against, and the index of the active attack sequence step), and a tick frame carries the tick's events: the `deaths` of characters and crown towers (id, row name, side, position, cause), `strikes` (attacker, victim, whether the hit is special) and `plays`: each card play that ran and put its card down, whoever gave it (the viewer, a plugin's `CardCommand.Play`, a model or a replay), as a `CardPlayFrame` (side, the hand card's row name, the form it was put down in, `BASIC`, `EVOLVED` or `HERO`, the placed point, and the ids of the units it made in creation order, which is their formation index; none for a spell). A play the battle refused put nothing down and is not told. A morph, a plain removal and a spawner leaving at its limit are no deaths. A strike is an attack's own direct hit, a dash landing's hit or one victim's share of either's area, as it lands at the damage drain; a projectile's hit, an action's and a death's area are none. The workspace (hand panels, toolbar, log) is not drawn by a plugin, and its overlay toggles act on the built-in visualizer only.

With no plugin the host adds nothing to the frame: it attaches no listener to the battle and builds no frame beyond the one the screen builds. Building per-tick frames for a plugin only reads the battle: `TickFramesTest` plays the example replay with and without them, holds the two battles equal at every tick and each frame's levels and attack timing equal to the core's, and `TickEventLogTest` does the same with the observer that collects a tick's events attached. The plays are read from the battle's own list of the plays it ran (`TickPlays`), which attaches nothing to it; `TickPlaysTest` holds every placed play of the example replay told once, through the host. The battle core's hooks for those events (`WorldObserver.entityDied`, `attackHitLanded`, `dashWindupStarted`, `dashStarted`, `dashLanded`, `forcedAnimationRun`, `forcedAnimationStopped`, `areaEffectUpdated`, `characterMade`) change nothing it computes: a forced animation's row (`ForcedAnimation`) is as inert as it was and only tells its owner as it starts. `TickMotionTest` holds the dash moments, charges and forced animations against battles on the tables and through the host, `TickAreaHitPassTest` the area hit passes, `TickMakerTest` what made each character, `TickWarpTest` the warp's tag and `TickLeapTest` a character's height and dash timers.

### Golden draw traces

`VisualizerGoldenTest` holds what the visualizer draws to the traces committed in `desktop/src/test/resources/golden`, one per screen and data version. It runs the real application with no display (`HeadlessGdx`): an OpenGL that digests every call with its buffers, including vertices, uniforms and texture pixels, a fixed delta time, and scripted keys, buttons and mouse moves through the window's input (`VisualizerTrace`). Each line holds a frame's tick, call counts and digest, so the first line that differs says which frame and input changed. On another data version's tables the test is skipped.

Two things are left out, as neither is stable from run to run: the 100 milliseconds of wall clock scene2d keeps a clicked button drawn pressed, and the order of a frame's `glDelete*` calls, which follows hash maps keyed by identity. Frames showing the tables folder, after `V`, are recorded as run with no digest, since the folder is that of the machine that runs the test. The digests are of OpenGL calls, not pixels: they say the same is asked of the driver.

A change that means to alter what is drawn, or a data version bump, writes the traces anew with `./gradlew :desktop:visualizerGolden`.

### Workspace interaction checks

Run `./gradlew :desktop:uiSmoke` (it builds the lock's version's tables first, like `run`) with a working display/OpenGL context to exercise live deployment, keyboard/button availability, resizing, inspection, and replay completion/refusal. It uses a hidden LWJGL window and writes screenshots to `desktop/build/ui-smoke`. This opt-in task is separate from headless `check`. Its synthetic replay fixture requires the lock's data version.

Workspace buttons and keyboard bindings dispatch `WorkspaceAction` commands to the screen. `BattleSession.cardUnavailableReason` owns selection/submission availability, from the client's checks in `PlayerCommands.tryCard`. `BattleAdapter` exposes it to the hand view. `WorkspaceTheme`, `HandPanel`, and `UnitInspector` own presentation, while `BattleWorkspace` coordinates layout and arena projection.

---

## Known Gaps

- **One mode.** The battle core plays a Ladder 1v1 match on the standard arena (`LadderMatch`, the one `BattleMode`); a Path of Legends replay (Ranked1v1_NewArena or Ranked1v1_NewArena2), a Ladder battle under an event, a challenge (Challenge_AllCards_EventDeck_NoSet, under its event) and a classic 1v1 battle of an event (Showdown_Friendly, under its event) are played as one, each header pinned to the values its replays write. 2v2, the other game modes and event maps are not modelled.
- **What is not modelled yet is refused, never guessed.** A row, column, action class or replay field the battle core does not model refuses the battle, with the reason. What is covered and what is still partial are listed in [The Battle Core](battle-core.md), and the assumptions carried in [Battle Core Assumptions](battle-core-assumptions.md); `./gradlew :core:fidelityReport` reports each class's fidelity status and note.
