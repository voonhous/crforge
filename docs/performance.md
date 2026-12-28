---
description: 'How fast crforge''s Clash Royale battle core runs headless: the JMH tick benchmark, how to profile it and the current baseline.'
---

# Performance

How fast the battle core runs, headless: the benchmark, how to profile it, and the baseline the next change is measured against.

**TL;DR:** read `replays` first. It steps real Ladder battles from start to end, so its steps a second are the closest figure to a real game, or to an agent playing one: the production workload.

`allCases` runs about 1.7 times as many steps a second only because most of its cases are short, sparse setups of one mechanic each (see [Why the replays step slower](#why-the-replays-step-slower)). It is a wide check that a change holds up across mechanics, not a speed to expect. On a workload of replays only, like the current baseline's, the two run the same battles in the same order.

## The benchmark

`./gradlew :conformance:tickBenchmark -Pcrforge.references=<references folder>` runs `TickBenchmark` (`conformance/src/jmh`) with [JMH](https://github.com/openjdk/jmh) (Java Microbenchmark Harness). It reads the cases of a references folder as the reference tests do (the tables are the ones the build makes for `-Pcrforge.dataVersion`, which must be the references' version) and translates each case's scenario once.

One operation is one whole pass over the workload's list: it builds the battle of every case once and steps it until it stops or reaches the case's horizon. Nothing is observed or compared, and nothing outside `core` and `conformance` is loaded: no window, no rendering. A case the battle core refuses is left out and counted.

Whole passes, because a part of a list is not a fair sample of it: battles differ in length and in what a step costs. An operation that has started always completes, so an iteration is whole passes however short its time is set, and every iteration, every fork and every commit runs the same battles. Until 2026-12-28 an operation was one battle, and a fork timed only some hundred battles of a long list, the same ones in every fork. Figures from before that change are not comparable with later ones ([why](performance-history.md#the-gap-to-the-baseline-of-2026-10-28)).

Three workloads:

- `replays`: the replays of real battles alone (the cases whose scenario is a replay), on one thread. A whole battle with its commands, the closest to a real game.
- `allCases`: every case, replays and generated cases, on one thread. The generated cases are mostly short, targeted battles. They run in the listing's order.
- `allCasesFourThreads`: every case on four threads: battles side by side. Each thread plays the whole list, starting a quarter of the list after the thread before it and going around its end, so the threads do not all run the same battle at once. Four threads leave a shared machine room for its other work. More threads give at most proportionally more, as each thread shares the memory bandwidth and the garbage collector with the others (each step allocates).

Each workload runs in 3 fresh JVMs (forks), with JMH's allocation profiler (`-prof gc`). A fork runs every case once while it loads, then 1 warm-up iteration (one pass, or as many as fit in 6 seconds) and 3 measured iterations (one pass each, or as many as fit in 2 seconds). How long a run takes depends on the list: about 20 minutes for the 674 battles of the current baseline, about 2 minutes for the example battles. The results are also written to `conformance/build/jmh/results.json`.

`--args` replaces the default options with JMH's own, for example `--args="TickBenchmark.replays -f 1 -prof gc"`. The four-thread workload needs `-si false` among them, which the default options have. Without it JMH lets a thread run further passes while it waits for the others and leaves them out of the measured time, but the steps counter would count them, so the benchmark refuses to run.

How to read the output:

| Result | Meaning |
|--------|---------|
| score (`ops/s`) | passes over the list a second |
| `:ticks` | steps a second: the figure to compare. Divided by the score it is the steps of a pass, which each fork also prints when it starts |
| `:gc.alloc.rate.norm` | bytes allocated per pass; divided by the steps of a pass, the bytes per step |
| `:gc.alloc.rate` | megabytes allocated a second |
| error | JMH's 99.9% confidence interval over the 9 measured iterations |

### Why the replays step slower

Steps a second measure the cost of one step, and a step costs more the more there is on the field. The two kinds of case have very different fields (the references of 16.402.19 on 2026-10-11, 599 cases; the figures of this section were measured then, when an iteration timed part of each list):

| | Replays (25) | Generated cases (574) |
|---|---|---|
| What it is | a real Ladder battle, both players playing cards from the start to the end | a short setup of one mechanic: a unit walking to a tower, an ability, two units meeting |
| Commands (the plays) | median 52, mean 65 | median 3, mean 7 |
| Length | a whole battle: about 4,500 steps a battle on average in the benchmark (3 minutes 45 seconds) | median horizon 1,200 steps (60 seconds); about 1,400 steps a battle on average across `allCases` |

The expensive parts of a step are done per unit and look at the units around it:

- choosing targets (about a third of the step time) runs a spatial query per unit over its neighbours
- preparing routes runs per moving unit
- the push and avoidance passes look at nearby pairs

A step's cost therefore grows with the units on the field, and faster than in proportion where they crowd together. A replay keeps several troops, their projectiles and spells on both sides most of the time, while a generated case is mostly the six towers and a unit or two, whose steps are cheap.

The bytes allocated show the same: about 17 KB a step for the replays against about 12 KB on all the cases, as every live unit allocates its own small lists and queries each step.

So `allCases` averages many cheap steps with the replays' costly ones, and its steps a second come out higher than any real battle runs. A change that speeds up the per-unit work moves `replays` the most.

What it does not measure: the commands of a reference case are all known before the battle starts, so an agent choosing commands as the battle runs (and reading the battle to choose them) costs more than this.

Run it on a quiet machine: other processes on the same cores (a build, recordings) move the numbers far beyond the error JMH reports, the four-thread workload most of all. Compare runs on the same machine only.

### A data version without references

The benchmark reads only what a references folder lists: a corpus listing under `corpora/` (its content version, and per case an id, a folder, the scenario's SHA-256 and a horizon) and each case's `scenario.json`. When a data version has no reference battles yet, or when its replay cases are not whole battles, any folder in that layout serves. The current baseline is one, and [the baseline of 2026-10-28](performance-history.md#baseline-after-the-sixth-optimisations-2026-10-28) was another: real Ladder battles from anonymized copies, each case's horizon its replay's own last tick. Such a workload checks no outcome. A change for speed must then show by other means that the battles are unchanged, for example by the observations of every battle (the reference tests' schema) hashing the same before and after.

## Measuring a change, and taking a baseline

A figure from this benchmark means something only beside another one taken the same way. What to hold to:

1. **Know the workload.** Every fork prints `data version <version>: N of M cases run (R refused), K of them replays; a pass is S steps, of the replays T` when it starts. Before quoting `replays` as the speed of a real battle, look at what those K cases are: a case written as a replay can still be a short setup of one mechanic, and it steps faster than a battle two players played. Only a workload of whole real battles gives the speed of a real battle.
2. **To judge a change, run both commits on the same battles**, back to back, on the same machine and with the same options. When the difference is near the error, run the pair again in the other order.
3. **When the battles must change**, as when a new data version replaces the one the baseline ran, keep their kind: the same number of battles and the same share of each game mode, drawn at random with a fixed seed and not picked. Say in the baseline that the battles differ, and do not read the difference between the two baselines as a change in the code. Where both commits cover one data version, a run of both on its battles separates the code from the battles.
4. **Measure on a quiet machine.** Wait until the load average is low and steady, note it during the run (`uptime` every 15 seconds does) and not only before and after, and drop a run that other work disturbed. The four-thread workload shows a disturbance first.
5. **Read the error for what it is.** Every iteration runs the same battles, so the error holds no mix of battles: it is what the machine and the JVMs did during one run. Two runs can still differ by more than either one's error. The mean of each fork (the raw data per fork in `results.json`) shows whether the forks agree.
6. **Write down what was run**: the commit, the data version, the workload (how many battles, of what kind, how they were chosen), the Java version, the machine, the JMH options and the range of the load average. Each baseline on these pages lists them.
7. **A change for speed changes no battle.** The reference battles keep their outcomes, and on a workload without recorded outcomes the observations of every battle hash the same before and after.

To try the benchmark without any reference battles, give it the repository's example battles, by their absolute path: `./gradlew :conformance:tickBenchmark -Pcrforge.references=$PWD/examples/<version>`. That is three battles, two of them replays: enough to see the benchmark run and to compare two commits roughly, and not comparable with the baseline below.

## Profiling

Profile before changing anything for speed, and benchmark after. A flame graph shows where the steps spend their time and what they allocate, and the benchmark shows whether a change moved the steps a second.

The benchmark runs with [async-profiler](https://github.com/async-profiler/async-profiler) through JMH (`brew install async-profiler` on macOS; on Linux the library is `libasyncProfiler.so`). One run records the CPU samples, one every millisecond, and the allocations of the replays into a JFR (Java Flight Recorder) file:

```bash
./gradlew :conformance:tickBenchmark -Pcrforge.references=<references folder> \
  --args="TickBenchmark.replays -f 1 -prof async:libPath=$(brew --prefix async-profiler)/lib/libasyncProfiler.dylib;output=jfr;event=cpu;interval=1000000;alloc;dir=$PWD/conformance/build/profile"
```

`jfrconv`, which comes with async-profiler, turns the recording into the two flame graphs, interactive HTML pages:

```bash
J=$(find conformance/build/profile -name '*.jfr')
jfrconv --cpu "$J" conformance/build/profile/cpu.html
jfrconv --alloc "$J" conformance/build/profile/alloc.html
```

The images on these pages are the same graphs rooted at `Battle.step`, as icicles: the collapsed stacks (`jfrconv --cpu -o collapsed`, `jfrconv --alloc --total -o collapsed`) cut to start at `Battle.step` and turned back into a page with `jfrconv --inverted --title "<title>" --minwidth 0.05`, then a screenshot of the page (1800 by 470).

## Baseline (2026-12-28)

The baseline to measure the next change against, the first with whole passes over the list:

- Source `main` 4a85f5b2 (#1031), with the benchmark changed to time whole passes. The battle core is that of [the baseline of 2026-12-27](performance-history.md#baseline-after-the-seventh-optimisations-2026-12-27) (#1034).
- Data version 17.456.261213. The workload is the one of 2026-12-27: 674 real Ladder battles of 17.456.261213, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](#a-data-version-without-references)). They are a random sample with the same count and the same share of each game mode as [the workload of 2026-10-28](performance-history.md#baseline-after-the-sixth-optimisations-2026-10-28). The battle core refuses none of them. All are replays, so `allCases` runs the same battles as `replays`, in the same order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as above, run twice, about 20 minutes a run. Score and error as JMH prints them.
- The machine was in use. The load average over one minute was 3.2 to 22.6 in the first run (6.2 on average) and 2.0 to 11.0 in the second (5.0 on average), the benchmark's own threads included.

A pass is 2,967,413 steps, and every measured iteration ran one pass on each thread. The bytes a step are the bytes of a pass divided by those steps:

| Workload | Threads | Run | ticks/s | passes/s | Allocated per pass | Allocated per tick |
|----------|---------|-----|---------|----------|--------------------|--------------------|
| `replays` | 1 | first | 113,946 +- 4,760 | 0.0384 +- 0.0016 | 21.2 GB | about 7.2 KB |
| `replays` | 1 | second | 115,990 +- 1,479 | 0.0391 +- 0.0005 | 21.0 GB | about 7.1 KB |
| `allCases` | 1 | first | 112,310 +- 4,742 | 0.0378 +- 0.0016 | 21.4 GB | about 7.2 KB |
| `allCases` | 1 | second | 118,094 +- 5,145 | 0.0398 +- 0.0017 | 21.2 GB | about 7.2 KB |
| `allCasesFourThreads` | 4 | first | 441,708 +- 6,139 | 0.1489 +- 0.0021 | 21.0 GB | about 7.1 KB |
| `allCasesFourThreads` | 4 | second | 447,757 +- 9,660 | 0.1509 +- 0.0033 | 20.9 GB | about 7.0 KB |

Read as:

- A real battle runs at about 115,000 steps a second on one thread (the mean of the four runs on one thread), about 5,750 times the game's own 20 steps a second: a battle of about 4,400 steps (the workload's average) in about 38 ms.
- Four threads give 3.9 times one thread.
- `replays` and `allCases` do the same work here, so the difference between them is noise: 112,310 to 118,094 steps a second over the four runs. That is why a change is measured next to its base and not against a number on this page.
- Figures before this baseline timed part of each list and are not comparable with these. For example d7aaec93, the commit of the baseline of 2026-10-28, gave 122,641 steps a second as `replays` and 117,040 as `allCases` on the same 674 battles, because the two timed different parts of the list ([the gap to the baseline of 2026-10-28](performance-history.md#the-gap-to-the-baseline-of-2026-10-28)).

The profile below belongs to [the baseline of 2026-12-27](performance-history.md#baseline-after-the-seventh-optimisations-2026-12-27), and none was taken for this one: the battle core's code is the same. It was taken with the benchmark as it was then, so it covers part of the list. What it shows of the replays (async-profiler, as above, 9,948 CPU samples inside the steps, load average 3.8 to 4.9 during the run), beside [the profile at 42266ec7](performance-history.md#baseline-at-42266ec7-2026-12-27):

| Share of step time | At 42266ec7 | Where |
|--------------------|-------------|-------|
| 39% | 35% | choosing targets (`TargetingVisit.reselect` 34%); the six towers alone 13% |
| 23% | 20% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 17%, before 15% |
| 21% | 20% | preparing routes (`RoutePreparation`): the route search 14%, the scan for the cell to walk to (`ReferenceEndpoint`) 6% |
| 10% | 9% | following routes |
| 11% | 10% | the world's pre-pass (`BattleWorld.prePass`): the spatial index rebuilt 6%; the building footprints drawn 2% |
| 4% | 5% | the holder's cleanup |
| 2% | 5% | the commands, most of it card plays |
| 1.5% | 4% | action rows built per target of an area hit (`ActionRows.build`); the buff's record is now read from its row once a battle (`BuffRecords.buff` 0.1%, before 2%) |
| 2% | 2% | the `WaitToActivate` action's expression, evaluated every step |

The large parts were not changed: their shares grew because the step as a whole takes less time. Of the bytes allocated, `SpatialIndex.query`'s result lists are 18%, and `ActionRows.build` went from 7% to 2%.

![CPU flame graph of Battle.step after the seventh optimisations](assets/performance-2026-12-27-cpu.png)

![Allocation flame graph of Battle.step after the seventh optimisations](assets/performance-2026-12-27-alloc.png)

Earlier baselines and each round of optimisations, with the numbers before and after, are in [Performance history](performance-history.md). What a coverage score costs, and how to profile it, is in the conformance module's [README](https://github.com/voonhous/crforge/blob/main/conformance/README.md#what-a-score-costs).

## The environment

The reinforcement learning environment (`env`) steps many battles in one call behind direct buffers. Its benchmark, `./gradlew :env:envBenchmark` (JMH), and the numbers it gave are in [The Environment](environment.md#performance). A Ladder decision costs what this page's tick benchmark says for its ticks plus the environment's encoding, masks and tries, which the synthetic engine puts at a few microseconds.

What a fork of a battle costs (`LadderEnv.fork`, the copy a search makes to look ahead), its benchmark and each round of work on it are in [Fork performance](performance/fork.md).
