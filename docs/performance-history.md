---
description: 'The earlier benchmark baselines of crforge''s Clash Royale battle core and each round of optimisations, with their numbers and profiles.'
---

# Performance history

The battle core's earlier baselines and each round of optimisations, newest first, kept with their numbers and profiles. The benchmark, its workloads and the profiler commands are described in [Performance](performance.md), which also holds the current baseline.

Since [the baseline of 2026-12-28](#baseline-with-whole-passes-2026-12-28) the benchmark times whole passes over the list. The benchmark's figures in the sections below that one were taken before, when one operation was one battle and a fork timed only some hundred battles of a long list, the same ones in every fork. They are not comparable with the figures taken since ([why](#the-gap-to-the-baseline-of-2026-10-28)).

## The tenth optimisations (2027-01-01)

Two parts of route preparation, a quarter of the step time at [the baseline of 2026-12-31](performance.md#baseline-2026-12-31) (the route search 17%, the scan for the cell to walk to 8%), redo work whose inputs seldom change from one question to the next. Each now has a second implementation that keeps what it worked out, beside the one written against the game ([Faithful and optimized implementations](pathfinding.md#faithful-and-optimized-implementations)). The approach is the one of [crcore](https://github.com/Saulildo/crcore), a C++ port of crforge, whose author measured what keeping routes and endpoint cells is worth.

**The route finder** (`OptimizedRouteFinder`):

- The search priced every cell it read from the unit's cost lookup, anew for every search. A cell's cost depends only on the unit's state, lane and two water permissions, on the arena and on the building overlay, so the costs priced for one such unit are kept and read again by the next search for a unit like it.
- The search itself is the same loop written out for the settings the game runs: its working arrays are not cleared between searches, and the heap keeps each node's position, so a refreshed node is found without a scan. The neighbours' order, the step factors, the heuristic and the heap's moves are the faithful search's, so ties fall the same way.
- The last 64 routes found are remembered and handed out again, as copies, to a unit asking the same.

**The endpoint selector** (`OptimizedEndpointSelector`):

- The scan visited every cell of a square around the target for every unit, every time. Which cells qualify and how they rank depends on the target, the range, whether the unit flies and the overlay, not on where the unit stands. For a target asked about twice, the cells that can win are kept as runs of neighbouring columns, and a unit only looks for the nearest cell of each run.

Both key what they keep by `CellGrid.overlayVersion()`, a number that stays the same for as long as each step's build stamps the same boxes into the overlay.

Counted on all 674 battles of 17.456.261213 (2,967,413 steps):

| | |
|---|---|
| Route questions | 576,928 (0.19 a step) |
| Answered from a remembered route | 18% |
| Cells priced a search, with the costs kept | about 24 |
| Endpoint questions | 8,162,379 (2.75 a step) |
| Answered from a target's kept cells | 90% |
| Runs kept for a target, on average | 10.5 |

How it is held:

- The observations of all 674 battles hash byte-identical to main's in each of the three modes (`FAITHFUL`, `OPTIMIZED`, `CHECKED`).
- Every reference battle of 17.456.261212, 17.456.261213 and 17.456.270104 matches as before. They now run `CHECKED`: both implementations answer every question, and a difference ends the run.
- The unit tests ask both implementations the same questions at random, on the arena and on small fields of every kind of cell. 33 deliberate mistakes, planted one at a time in the optimized classes (a tie rule dropped, a neighbour order changed, a key that leaves out one of its parts), each make them fail. One of them, a dropped tie rule of the endpoint selector, was also played on the 674 battles: it changes the trace of 4 of them, and `CHECKED` stops 5.

Against main 1f5ddb17, played as in [the ninth optimisations](#the-ninth-optimisations-2026-12-31): all 674 battles in a fresh JVM per build, one warm-up pass and two measured passes, four rounds with the builds interleaved. `FAITHFUL` is the change with the faithful implementations running, which shows what the interfaces alone cost, and `CHECKED` runs both:

| Round | main 1f5ddb17 (ticks/s) | `FAITHFUL` | `OPTIMIZED` | `CHECKED` | `OPTIMIZED` against main |
|-------|-------------------------|------------|-------------|-----------|--------------------------|
| 1 | 125,612 | 136,611 | 147,957 | 110,240 | +17.8% |
| 2 | 133,827 | 130,586 | 139,084 | 103,544 | +3.9% |
| 3 | 134,734 | 89,469 | 144,044 | 111,720 | +6.9% |
| 4 | 129,294 | 133,978 | 149,662 | 118,996 | +15.8% |
| Mean | 130,867 | 122,661 | 145,187 | 111,125 | +11.1% (3.4) |

The machine was in heavy use through these rounds: other work took between one and nine of its cores during every run, which is the spread between the rounds, and `FAITHFUL`'s run of round 3 fell while the load average passed 200. Three rounds taken earlier the same day on a quieter machine, of the build before its last two changes (how the endpoint selector picks a slot, and narrower arrays for what is kept), agree:

| Round | main 1f5ddb17 (ticks/s) | `FAITHFUL` | `OPTIMIZED` | `OPTIMIZED` against main |
|-------|-------------------------|------------|-------------|--------------------------|
| 1 | 136,530 | 136,518 | 152,402 | +11.6% |
| 2 | 139,004 | 135,466 | 155,412 | +11.8% |
| 3 | 132,805 | 136,746 | 146,605 | +10.4% |
| Mean | 136,113 | 136,244 | 151,473 | +11.3% (0.4) |

- `OPTIMIZED` is about 11% faster than main in both sets: +11.1% (standard error 3.4) on the final build, +11.3% (0.4) in the quieter rounds.
- `FAITHFUL` runs at main's speed: +0.1% (standard error 1.6) in the quieter rounds. The interfaces cost nothing that shows. In the busy rounds its mean says nothing, because of round 3.
- `CHECKED` answers every question twice and runs about 15% under main (standard error 3.2).
- In a profile of one run of each build (async-profiler, 71,011 and 70,926 CPU samples inside the steps, taken beside other work, so the shares are what to read), preparing routes is 16.0% of the step time (before 24.6%): the route search 12.5% (before 16.6%) and the choice of the cell to walk to 2.7% (before 7.4%), 1.1% of it the faithful scan that a target's first question goes to. These are shares of a step that is itself about a tenth shorter.
- What is left of the route search is the search itself, which still runs for four questions of five: its loop over a node's neighbours is 8.0% of the step time and taking the next node off the heap 3.8%.
- The bytes allocated a step: about 7.06 KB at main, 6.95 KB in `OPTIMIZED`, 7.15 KB in `FAITHFUL` and 7.23 KB in `CHECKED`.
- A fork carries what is kept: 25 to 45 KB more, about 7%, with its time unchanged within the runs' spread ([Fork performance](performance/fork.md)).
- The full benchmark has not been run on this change, so [the baseline of 2026-12-31](performance.md#baseline-2026-12-31) stands until it is.

Not taken from crcore: reusing the drawn building footprints from one step to the next (drawing them is about 2% of the step time here), and its shorter paths through the push and avoidance passes, which leave out the record of their markers. A battle here already runs the chain without that record (`MovementChain.withoutMarkers`): the two passes are about 7% of the step time together, and the calls left of the record (`record` and `mark`) about 0.5%.

## The ninth optimisations (2026-12-31)

One change, to what [the eighth optimisations](#the-eighth-optimisations-2026-12-31) left behind: the spatial index's buckets were still filled at the start of every step and emptied at its end, 5% of the step time (`SpatialIndex.rebuild` 4.1%, `clear` 1.2%), though the circle and box query no longer reads them.

Only the centre, box, segment and list queries walk the buckets, and few steps ask one. Counted on all 674 battles of 17.456.261213:

| | |
|---|---|
| Steps | 2,967,413 |
| Steps with a query that walks the buckets | 29,482 (0.99%) |
| Battles with such a step | 130 of 674 |
| Entities in the index on such a step, on average | 12.5 |

The buckets are now filled late:

- Putting an entity in the index notes its slot and its bucket columns and rows, as before, and no longer writes the slot into each bucket.
- The first query of a step that walks the buckets fills them from those notes: each slot in turn, into the buckets of its columns and rows. That is the order in which the entities were put in, so a bucket holds what it held before, in the same order.
- An entity put in a second time fills the buckets first and then goes into the buckets of where it stands now, as before. From a fill on, an entity put in goes into its buckets at once.
- A step whose buckets were never filled has none to empty.

It was held to the observations of all 674 battles hashing byte-identical to main's, to every reference battle of 17.456.261212, 17.456.261213 and 17.456.270104, and to the unit tests. Three new tests hold the buckets filled late to buckets that took each entity as it was put in, for each query that walks them.

Against main ed6ed9a1, played as in the eighth optimisations: all 674 battles in a fresh JVM per build, one warm-up pass and two measured passes, six rounds with the builds interleaved:

| Round | main ed6ed9a1 (ticks/s) | The change | Gain |
|-------|-------------------------|------------|------|
| 1 | 134,326 | 139,166 | +3.6% |
| 2 | 134,070 | 139,039 | +3.7% |
| 3 | 131,938 | 127,448 | -3.4% |
| 4 | 130,174 | 137,677 | +5.8% |
| 5 | 128,982 | 134,748 | +4.5% |
| 6 | 125,298 | 133,704 | +6.7% |
| Mean | 130,798 | 135,297 | +3.5% (1.5) |

- The gain is a little over twice its standard error, the rule a change is kept by. The machine was in use, and round 3 fell while other work ran.
- In a profile of the change, `SpatialIndex.rebuild` is 0.8% of the step time (before 4.1%) and `clear` 0.1% (before 1.2%); filling the buckets when a query walks them is 0.1%.
- The bytes allocated a step did not change (about 7.1 KB).
- The full benchmark, run after the merge with a run of the commit before it in between (the change, before, the change): `replays` 133,302 to 138,082 and 142,894 steps a second (+5.4% to their mean), `allCases` 132,055 to 138,898 and 142,074 (+6.4%), `allCasesFourThreads` 522,715 to 552,340 and 546,308 (+5.1%). The run in between had more other work beside it (load average 6.7 on average, against 4.5 and 4.8), so the rounds above are the measure of the gain. It gave [the current baseline](performance.md#baseline-2026-12-31).

Left out, measured in the same rounds: writing the crown towers last within the scan, where the answer's crown towers are today taken out of the finished list and added again (`moveKingsLast`, 1.4% of the step time). It gave +0.4% (standard error 1.0), and in the profile the work only moved into the scan (`SpatialIndex.query` 11.9% to 11.5%).

## Baseline after the eighth optimisations (2026-12-31)

The baseline between the eighth and [the ninth optimisations](#the-ninth-optimisations-2026-12-31):

- Source `main` 74816ca1 (#1044), after [the eighth optimisations](#the-eighth-optimisations-2026-12-31).
- Data version 17.456.261213. The workload is the one of [the baseline of 2026-12-28](#baseline-with-whole-passes-2026-12-28): 674 real Ladder battles of 17.456.261213, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)). The battle core refuses none of them. All are replays, so `allCases` runs the same battles as `replays`, in the same order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults, run twice, about 18 minutes a run, between two runs of `main` before the change (133d13b0). Score and error as JMH prints them.
- The machine was in use. The load average over one minute was 3.5 to 15.4 in the first run (6.4 on average) and 2.1 to 6.4 in the second (4.3 on average), the benchmark's own threads included.

A pass is 2,967,413 steps, and every measured iteration ran one pass on each thread. The bytes a step are the bytes of a pass divided by those steps:

| Workload | Threads | Run | ticks/s | passes/s | Allocated per pass | Allocated per tick |
|----------|---------|-----|---------|----------|--------------------|--------------------|
| `replays` | 1 | first | 132,897 +- 6,835 | 0.0448 +- 0.0023 | 21.0 GB | about 7.1 KB |
| `replays` | 1 | second | 133,358 +- 3,116 | 0.0449 +- 0.0011 | 20.9 GB | about 7.0 KB |
| `allCases` | 1 | first | 133,250 +- 4,834 | 0.0449 +- 0.0016 | 21.2 GB | about 7.1 KB |
| `allCases` | 1 | second | 137,927 +- 1,220 | 0.0465 +- 0.0004 | 21.0 GB | about 7.1 KB |
| `allCasesFourThreads` | 4 | first | 507,296 +- 14,165 | 0.1710 +- 0.0048 | 21.5 GB | about 7.2 KB |
| `allCasesFourThreads` | 4 | second | 530,345 +- 7,524 | 0.1787 +- 0.0025 | 21.0 GB | about 7.1 KB |

Read as:

- A real battle runs at about 134,000 steps a second on one thread (the mean of the four runs on one thread), about 6,700 times the game's own 20 steps a second: a battle of about 4,400 steps (the workload's average) in about 33 ms.
- Four threads give 3.9 times one thread.
- Against `main` before the change in the runs next to these (one before the two runs, one after): `replays` 115,570 to 133,127 steps a second (+15.2%, the means of two runs each), `allCases` 114,934 to 135,589 (+18.0%), `allCasesFourThreads` 449,234 to 518,821 (+15.5%). The bytes allocated a step did not change.
- `replays` and `allCases` do the same work here, so the difference between them is noise: 132,897 to 137,927 steps a second over the four runs. That is why a change is measured next to its base and not against a number on this page.
- Figures from before 2026-12-28 timed part of each list and are not comparable with these ([the gap to the baseline of 2026-10-28](#the-gap-to-the-baseline-of-2026-10-28)).

What the profile of the replays shows at this baseline (async-profiler, 67,137 CPU samples inside the steps, load average 2.7 to 7.3 during the run), beside a profile of `main` before the change taken the same day (133d13b0, 77,218 samples for the same passes, load average 4.6 to 8.1):

| Share of step time | At 133d13b0 | Where |
|--------------------|-------------|-------|
| 32% | 39% | choosing targets (`TargetingVisit.reselect` 27%, before 34%); the six towers alone 9%, before 12% |
| 12% | 23% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own work 7%, now a scan of the entities, before 17%, the walk over the buckets |
| 25% | 22% | preparing routes (`RoutePreparation`): the route search 17%, the scan for the cell to walk to (`ReferenceEndpoint`) 7% |
| 10% | 10% | following routes |
| 9% | 8% | the world's pre-pass (`BattleWorld.prePass`): the spatial index rebuilt 4%; the building footprints drawn 2% |
| 3% | 3% | the holder's cleanup |
| 2% | 2% | the commands, most of it card plays |
| 1.6% | 1.5% | action rows built per target of an area hit (`ActionRows.build`) |
| 1.5% | 1.4% | the `WaitToActivate` action's expression, evaluated every step |

Only the query was changed. The other parts take the same time as before and show a larger share because the step as a whole takes less: 67,137 samples against 77,218 for the same passes. Of the bytes allocated, `SpatialIndex.query`'s result lists are 17%, as before.

The flame graphs of `Battle.step`, as pages to hover and search (GitHub shows a page's source: download it and open it in a browser):

- [CPU at this baseline](assets/performance-2026-12-31-cpu.html)
- [Allocation at this baseline](assets/performance-2026-12-31-alloc.html)
- [CPU at 133d13b0, before the change](assets/performance-133d13b0-cpu.html)

## The eighth optimisations (2026-12-31)

One change, to the largest single cost in the profile: `SpatialIndex.query`, 23% of the step time at `main` 133d13b0, 17% of it the walk over the buckets itself (#1044).

The index covers the arena with 576 buckets (18 by 32) and lists an entity in every bucket its square touches: a princess tower in about 9, a walking troop in about 4. A targeting query's circle is 8 to 11 tiles wide, which is most of the arena. Counted on every seventh battle of the 674 (97 battles, 453,776 steps):

| A query, on average | |
|---------------------|---|
| Queries a step | 14.1 |
| Entities in the index | 13.3 |
| Filled buckets walked | 19.3 |
| Entries met | 25.4 |
| Entries that were an entity already seen | 20.8 |
| Entities accepted | 3.3 |

- 41% of the queries have a radius of 8,000 units or more (choosing targets), and 53% one of 500 to 999 (the neighbours of a moving unit).
- So a query looked at 25 entries to test fewer than 5 entities, since it met most entities in several buckets.

The query now goes through the entities once, by slot, and not through the buckets:

- When an entity is put in the index it notes the bucket columns and the bucket rows it went into, as bits: what the buckets already say, per entity instead of per bucket. The same `insert` writes both, and both last one step, until the next rebuild.
- A query tests each entity once: whether it shares a bucket with the query's circle, then the same type, team and distance tests as before, on the entity's live position.
- The order of the answer decides ties in target choice, so it stays the walk's order. The buckets an entity shares with a query form a rectangle, and the walk goes by ascending column, then ascending row, so it first meets the entity in that rectangle's lowest column and row. The accepted entities sorted by that bucket, then by slot, are in the walk's order.
- The walk stays for the centre, box, segment and list queries, and for an index with an entity put in twice, where a bucket's entries are no longer in slot order. A rebuild puts each entity in once, so a battle never takes that way.
- Scanning only for a query over at least 9 or at least 20 buckets, and walking for a smaller one, was no faster than scanning for every query (two rounds each), so every query scans.

It was held to the observations of all 674 battles hashing byte-identical to main's, to every reference battle of 17.456.261212, 17.456.261213 and 17.456.270104, and to the unit tests. A new test asks an index that scans and one that walks the same 24,000 random queries.

Against main 133d13b0: both builds played all 674 battles in a fresh JVM, one warm-up pass and two measured passes, in six rounds with the order of the two builds swapped every round. The gain is the mean of the six rounds' gains, with its standard error:

| Round | main 133d13b0 (ticks/s) | The change | Gain |
|-------|-------------------------|------------|------|
| 1 | 114,745 | 129,665 | +13.0% |
| 2 | 111,687 | 132,227 | +18.4% |
| 3 | 113,593 | 134,800 | +18.7% |
| 4 | 112,614 | 134,275 | +19.2% |
| 5 | 113,254 | 131,140 | +15.8% |
| 6 | 117,203 | 135,518 | +15.6% |
| Mean | 113,850 | 132,937 | +16.8% (1.0) |

The bytes allocated a step did not change (about 7.1 KB): the answer is the same list, made the same way.

The full benchmark next to main 133d13b0 (main, the change, the change, main): `replays` 118,610 and 112,530 to 132,897 and 133,358 steps a second (+15.2% between the means), `allCases` 116,836 and 113,033 to 133,250 and 137,927 (+18.0%), `allCasesFourThreads` 451,412 and 447,057 to 507,296 and 530,345 (+15.5%). It gave [the baseline after the eighth optimisations](#baseline-after-the-eighth-optimisations-2026-12-31), which also holds the profile before and after with its flame graphs.

## Baseline with whole passes (2026-12-28)

The first baseline with whole passes over the list, and the baseline until [the eighth optimisations](#the-eighth-optimisations-2026-12-31):

- Source `main` 4a85f5b2 (#1031), with the benchmark changed to time whole passes. The battle core is that of [the baseline of 2026-12-27](#baseline-after-the-seventh-optimisations-2026-12-27) (#1034).
- Data version 17.456.261213. The workload is the one of 2026-12-27: 674 real Ladder battles of 17.456.261213, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)). They are a random sample with the same count and the same share of each game mode as [the workload of 2026-10-28](#baseline-after-the-sixth-optimisations-2026-10-28). The battle core refuses none of them. All are replays, so `allCases` runs the same battles as `replays`, in the same order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults, run twice, about 20 minutes a run. Score and error as JMH prints them.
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
- Figures before this baseline timed part of each list and are not comparable with these. For example d7aaec93, the commit of the baseline of 2026-10-28, gave 122,641 steps a second as `replays` and 117,040 as `allCases` on the same 674 battles, because the two timed different parts of the list ([the gap to the baseline of 2026-10-28](#the-gap-to-the-baseline-of-2026-10-28)).

The profile below belongs to [the baseline of 2026-12-27](#baseline-after-the-seventh-optimisations-2026-12-27), and none was taken for this one: the battle core's code is the same. It was taken with the benchmark as it was then, so it covers part of the list. What it shows of the replays (async-profiler, 9,948 CPU samples inside the steps, load average 3.8 to 4.9 during the run), beside [the profile at 42266ec7](#baseline-at-42266ec7-2026-12-27):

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

## The gap to the baseline of 2026-10-28

The baseline at 42266ec7 read 9.8% fewer steps a second for `replays` than the one of 2026-10-28 (126,720 to 114,331), on other battles. On 2026-12-28 the difference was measured in parts. No loss in the code was found. The later battles cost more a step, and the benchmark timed only part of each list.

**Whole lists.** Every battle of a list played in a fresh JVM per build, 20 rounds with the builds interleaved. The difference is the mean of the 20 rounds' differences, with its standard error:

| Commit | Battles | ticks/s | Difference (standard error) |
|--------|---------|---------|-----------------------------|
| d7aaec93 (#769) | 674 of 16.635.3 | 114,311 | |
| 42266ec7 (#1033) | 674 of 17.456.261213 | 109,876 | -3.84% (0.57) |

**The same battles, old code against new.** No commit plays both of those lists, so the code was compared in three stretches that overlap, each on battles both of its ends play. Played in the same way, 20 rounds each:

| From | To | Battles | Difference (standard error) |
|------|----|---------|-----------------------------|
| d7aaec93 (#769) | a8faf6fe (#878) | 674 of 16.635.3 | -0.06% (0.44) |
| 1175bef2 (#845) | 42266ec7 (#1033) | 674 of 16.635.8 | -0.43% (1.30) |
| 16d02ac1 (#924) | 42266ec7 (#1033) | 674 of 17.456.261206 | -0.70% (0.99) |

None of the three exceeds twice its standard error, so no loss in the code was found. A loss of up to about 3% in total cannot be ruled out. The only cost a profile pointed at was a lookup of a card's champion family (#965), about 0.3% of a step, which [the seventh optimisations](#the-seventh-optimisations-2026-12-27) already read once a battle.

**The same code, other battles.** 42266ec7 on three lists, 20 rounds each:

| Battles | Against | Difference (standard error) |
|---------|---------|-----------------------------|
| 674 of 17.456.261213 | 674 of 16.635.8 | -4.13% (0.92) |
| 674 of 17.456.261213 | 674 of 17.456.261206 | -3.76% (0.71) |

**The benchmark's part of the list.** One operation was one battle, so in its few seconds a fork played only some hundred battles of the list, the same ones in every fork. `allCases` ran the list in a shuffled order and `replays` in the listing's order, so the two timed different battles of the same list. The benchmark as it was then, six runs of each commit on 2026-12-28:

| Workload | d7aaec93, 16.635.3 | 42266ec7, 17.456.261213 | Difference (standard error) |
|----------|--------------------|-------------------------|-----------------------------|
| `replays` | 122,641 | 112,826 | -8.0% (0.47) |
| `allCases` | 117,040 | 110,694 | -5.4% (0.52) |
| `allCasesFourThreads` | 467,357 | 445,442 | -4.7% (0.78) |

- d7aaec93 gave 122,641 steps a second as `replays` and 117,040 as `allCases`, on the same 674 battles. Only the order differed. The battles `replays` timed averaged about 3,650 steps, the whole list 4,019.
- So the battles at the front of the list of 16.635.3 made `replays` read high on the older commit: it shows -8.0% where the whole lists give -3.84%.
- d7aaec93 also no longer reaches the 126,720 of its baseline: its six runs gave 121,155 to 123,641. Why was not measured.
- The four-thread steps a second of the old benchmark were also too high for another reason: they counted battles the threads ran outside the measured time, while waiting for each other. By how much was not measured.

Since then one operation is one whole pass over the list ([The benchmark](performance.md#the-benchmark)).

What is not attributed:

- why the battles of 17.456.261213 cost more a step than the other lists
- what the rules of client 17.456 cost on its own battles: no commit before those rules plays them
- the four-thread difference: it was measured between the two ends only, not in the three stretches

## Baseline after the seventh optimisations (2026-12-27)

The baseline until the benchmark was changed to time whole passes over the list ([the gap to the baseline of 2026-10-28](#the-gap-to-the-baseline-of-2026-10-28)):

- Source `main` 42266ec7 (#1033) with [the seventh optimisations](#the-seventh-optimisations-2026-12-27) (#1034).
- Data version 17.456.261213. The workload is 674 real Ladder battles of 17.456.261213, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)): a random sample with the same count and the same share of each game mode as [the workload of 2026-10-28](#baseline-after-the-sixth-optimisations-2026-10-28). The battle core refuses none of them, and all are replays, so `allCases` runs the same battles as `replays` in another order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults, run twice, each run next to a run of `main` 42266ec7. Score and error as JMH prints them.
- The machine was in use: other programs took 0.6 to 1.2 cores on average during a run, and the load average was 2.4 to 18.7, the benchmark's own threads included.

| Workload | Threads | Run | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|-----|---------|-----------|----------------------|--------------------|
| `replays` | 1 | first | 116,420 +- 6,769 | 26.43 +- 1.44 | 31.0 MB | about 7.0 KB |
| `replays` | 1 | second | 116,868 +- 8,104 | 26.51 +- 1.73 | 31.1 MB | about 7.0 KB |
| `allCases` | 1 | first | 114,493 +- 10,443 | 26.01 +- 2.57 | 31.3 MB | about 7.1 KB |
| `allCases` | 1 | second | 113,682 +- 3,038 | 25.85 +- 1.28 | 31.3 MB | about 7.1 KB |
| `allCasesFourThreads` | 4 | first | 438,084 +- 45,311 | 95.73 +- 10.06 | 31.6 MB | about 6.9 KB |
| `allCasesFourThreads` | 4 | second | 434,270 +- 44,399 | 94.87 +- 10.59 | 32.0 MB | about 7.0 KB |

Read as:

- A real battle runs at about 117,000 steps a second on one thread, about 5,800 times the game's own 20 steps a second: a battle of about 4,400 steps (the workload's average) in about 38 ms.
- Four threads give 3.9 times one thread. `allCasesFourThreads` was run four more times, with `main` in between: 455,590, 445,337, 449,149 and 446,806 steps a second, so 444,873 on average over the six runs.
- Against `main` 42266ec7 in the runs next to these: `replays` 108,832 to 116,644 steps a second (+7.2%, the means of two runs each), `allCases` 104,953 to 114,088 (+8.7%), `allCasesFourThreads` 429,518 to 444,873 (+3.6%, six runs each), and about 7.6 KB to about 7.0 KB allocated a step.
- The same `main` 42266ec7 ran `replays` at 114,331 steps a second that morning, with the machine quieter ([the baseline at 42266ec7](#baseline-at-42266ec7-2026-12-27)). A run moves by a few percent with what else the machine does, which is why a change is measured next to its base and not against a number on this page.

The profile taken at this baseline, with its flame graphs, is in [the baseline of 2026-12-28](#baseline-with-whole-passes-2026-12-28).

## The seventh optimisations (2026-12-27)

A pass over the small costs in [the profile at 42266ec7](#baseline-at-42266ec7-2026-12-27), on the same 674 battles of 17.456.261213. Each change stops the step from doing again what the tables already settled, and each was held to the observations of all 674 battles hashing byte-identical to main's, alone and together, to every reference battle of 17.456.261213 and 17.456.261212, and to the unit tests.

Each change against main 42266ec7, all in one comparison: every build played all 674 battles in a fresh JVM, one warm-up pass and two measured passes, in six rounds with the order of the builds rotated. The gain is the mean of the six rounds' gains over main in the same round, with its standard error. The profile shares are of one profile of each build (about 9,900 CPU samples inside the steps):

| Change | ticks/s | Gain (standard error) | Allocated a step | Its code's share of step time, main to change |
|--------|---------|-----------------------|------------------|-----------------------------------------------|
| main 42266ec7 | 110,028 | | 7.81 KB | |
| each buff and each game object filter read from its row once a battle | 112,905 | +2.7% (1.4) | 7.41 KB | `BuffRecords.buff` 1.5% to 0.1%, `FilterRecords.filter` 0.6% to 0.1% |
| an action row's columns and NextAction chain checked once a battle | 110,255 | +0.3% (1.1) | 7.45 KB | `ActionRows.build` 3.3% to 2.5% |
| each card and its family's champions read once a battle | 109,230 | -0.7% (1.0) | 7.73 KB | a card play (`Standard1v1Battle.runPlay`) 3.0% to 2.0% |
| the command queue left alone until a command is due | 111,796 | +1.7% (1.8) | 7.77 KB | `Battle.executeDueCommands` 4.0% to 3.0% |
| the princess towers counted from a list of the towers | 110,394 | +0.4% (2.0) | 7.76 KB | `BattleWorld.princessTowerCount` 1.2% to 0.1% |
| the route heap: a node looked for from the back, and nodes moved without a swap at every level | 111,782 | +1.6% (1.1) | 7.76 KB | `RouteSearchHeap.indexOf` 1.3% to 0.4% |
| all six | 117,327 | +6.7% (2.0) | 7.07 KB | |

- No single change is told apart from main by its timing: each takes 1 to 2% of the step time away, and main's own rounds differ by more. The profile shows each one's code costing less, and the six together are measured.
- The buffs and filters: a hit of an area effect asked for its buff and its filter again, and a buff spawn row asked for its buff again each time it was built for a target. A record is built from the tables alone and is immutable, so the first build is kept by name, per battle. A refused row is not kept and is refused at every ask.
- The action rows: a row is still built for every owner, as its expressions are compiled for that owner, but its columns and its NextAction chain are checked once. The set of spawn columns was made anew for every column compared; it is a constant now.
- The cards: each play built the card's placement record again and searched the card tables for its family's champions. Whether an inline action row exists was asked of a copy of every action name; it is a lookup now.
- The command queue: a replay queues all of its commands before it starts, and every step walked them all. The battle keeps the earliest tick a queued command is due on.
- The princess towers: the expression of the king towers' waiting actions counts them on every step, and each count walked the map of every entity the battle knows.
- The route heap: counted over the 674 battles (18.5 million lookups, in a heap of 93 nodes on average), the node is found after 28 steps from the back against 66 from the front. Moving a node without a swap at every level gave nothing in the profile (`siftDown` 3.0% before and after) and was left out. With the lookup alone, `indexOf` profiled at 1.1% of step time, not the 0.4% of the build that had both, so how much time the lookup saves by itself is not settled; it is kept as a one-line change that does fewer steps.

The round as a whole, the six changes with the route heap's lookup only, full benchmark next to main 42266ec7 (main, the changes, the changes, main): `replays` 106,546 and 111,118 to 116,420 and 116,868 steps a second (+7.2% between the means), `allCases` 104,581 and 105,324 to 114,493 and 113,682 (+8.7%), about 7.6 to 7.0 KB a step. `allCasesFourThreads` was run six times each: 441,226, 430,055, 425,234, 428,250, 441,703 and 410,642 to 438,084, 434,270, 455,590, 445,337, 449,149 and 446,806 (+3.6% between the means). It gave [the baseline of 2026-12-27](#baseline-after-the-seventh-optimisations-2026-12-27).

## Baseline at 42266ec7 (2026-12-27)

The first baseline on data version 17.456.261213, and the baseline until [the seventh optimisations](#the-seventh-optimisations-2026-12-27):

- Source `main` 42266ec7 (#1033).
- Data version 17.456.261213. The workload is 674 real Ladder battles of 17.456.261213, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)): a random sample with the same count and the same share of each game mode as [the workload of the baseline before](#baseline-after-the-sixth-optimisations-2026-10-28). The battle core refuses none of them, and all are replays, so `allCases` runs the same battles as `replays` in another order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults. Score and error as JMH prints them.
- Load average 2.1 to 5.8 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 114,331 +- 6,703 | 26.20 +- 1.43 | 32.8 MB | about 7.5 KB |
| `allCases` | 1 | 112,656 +- 6,522 | 25.65 +- 2.11 | 34.2 MB | about 7.8 KB |
| `allCasesFourThreads` | 4 | 430,720 +- 14,283 | 94.43 +- 2.63 | 34.7 MB | about 7.6 KB |

Read as:

- A real battle runs at about 114,000 steps a second on one thread, about 5,700 times the game's own 20 steps a second: a battle of about 4,400 steps (the workload's average) in about 38 ms.
- Four threads give 3.8 times one thread.
- Against the baseline before (d7aaec93 on 674 battles of 16.635.3): `replays` 126,720 to 114,331 steps a second (-9.8%), `allCases` 122,274 to 112,656 (-7.9%), `allCasesFourThreads` 503,698 to 430,720 (-14.5%), and about 7.0 KB to about 7.5 KB allocated a step. The two ran different battles: the battle core no longer covers data version 16.635.3 and refuses all 674 of the earlier ones, and the battles of 17.456.261213 are about 9% longer. How much of the difference is the battles, the code and the benchmark is in [the gap to the baseline of 2026-10-28](#the-gap-to-the-baseline-of-2026-10-28).

Why not the reference battles of 17.456.261213: most of their replay cases are short setups of one mechanic written as replays, not whole battles, so `replays` on them runs faster than a real battle does (163,183 steps a second on the 350 replay cases of the same day).

What the profile of the replays shows at this baseline (async-profiler, 9,761 CPU samples inside the steps, load average about 5 during the run), beside [the profile of 2026-10-28](#baseline-after-the-sixth-optimisations-2026-10-28):

| Share of step time | 2026-10-28 | Where |
|--------------------|------------|-------|
| 35% | 36% | choosing targets (`TargetingVisit.reselect` 31%); the six towers alone 11% |
| 20% | 18% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 15%, before 11% |
| 20% | 25% | preparing routes (`RoutePreparation`): the route search 13%, the scan for the cell to walk to (`ReferenceEndpoint`) 6% |
| 9% | 10% | following routes |
| 10% | 8% | the world's pre-pass (`BattleWorld.prePass`): the spatial index rebuilt 6%, before 3%; the building footprints drawn 2% |
| 5% | 3% | the holder's cleanup |
| 5% | 2% | the commands, most of it card plays |
| 4% | 2% | action rows built per target of an area hit (`ActionRows.build`); within it the buff's record is read from its row again at every use (`BuffRecords.buff`, 2% of the step time over all its callers) |
| 2% | 2% | the `WaitToActivate` action's expression, evaluated every step |

The shares are of different battles, so a larger share is a place to look and not a measured slowdown. `SpatialIndex`'s code has not changed since 2026-10-28 but for an annotation, so its larger share comes from what the battles ask of it and not from a change to it. Of the bytes allocated, `SpatialIndex.query`'s result lists are 17%, as they were.

![CPU flame graph of Battle.step at 42266ec7](assets/performance-42266ec7-cpu.png)

![Allocation flame graph of Battle.step at 42266ec7](assets/performance-42266ec7-alloc.png)

## Baseline after the sixth optimisations (2026-10-28)

The baseline until [the one at 42266ec7](#baseline-at-42266ec7-2026-12-27):

- Source `main` d7aaec93, after the sixth optimisations (see [below](#the-sixth-optimisations-2026-10-28)).
- Data version 16.635.3. It had no reference battles when the baseline was taken, so the workload is 674 real Ladder battles of 16.635.3, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)). The battle core refuses none of them, and all are replays, so `allCases` runs the same battles as `replays` in another order.
- Java 21.0.9 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 4.0 to 9.0 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 126,720 +- 7,107 | 34.63 +- 2.24 | 25.7 MB | about 7.0 KB |
| `allCases` | 1 | 122,274 +- 5,391 | 30.38 +- 1.63 | 29.4 MB | about 7.3 KB |
| `allCasesFourThreads` | 4 | 503,698 +- 13,416 | 122.10 +- 5.48 | 29.5 MB | about 7.1 KB |

Read as:

- A real battle runs at about 127,000 steps a second on one thread, about 6,300 times the game's own 20 steps a second: a battle of about 4,000 steps (the workload's average) in about 32 ms.
- Four threads give 4.0 times one thread.
- Against the previous baseline (823b578b, on Java 17, [below](#baseline-after-the-fifth-optimisations-2026-10-28)): `replays` 118,097 to 126,720 steps a second (+7.3%), `allCases` 111,249 to 122,274 (+9.9%), `allCasesFourThreads` 449,622 to 503,698 (+12.0%). The move to Java 21 on its own changed none of them beyond the error; the sixth optimisations did.

What the profile of the replays shows at this baseline (async-profiler, as in [Profiling](performance.md#profiling), 9,943 CPU samples inside the steps):

| Share of step time | Where |
|--------------------|-------|
| 36% | choosing targets (`TargetingVisit.reselect` 31%); the six towers alone 11% |
| 18% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 11% |
| 25% | preparing routes (`RoutePreparation`): the route search 16%, the scan for the cell to walk to (`ReferenceEndpoint`) 8% |
| 10% | following routes |
| 8% | the world's pre-pass (`BattleWorld.prePass`): the spatial index rebuilt 3%, the building footprints drawn 2% |
| 3% | the holder's cleanup |
| 2% | the commands, nearly all card plays |
| 2% | action rows built per target of an area hit (`ActionRows.build`) |
| 2% | the `WaitToActivate` action's expression, evaluated every step |

Every entity's candidates registered (6% at the round's start, now 0.4%) and the lane of each new unit (4%, now 0.3%) have left the profile. The bytes allocated: `SpatialIndex.query`'s result lists 17%, `SelectionChain.views` 6%, `CharacterEntity.movementQueries` 5%, `ResumeHelper.resume` 5%, `GridMovementQueries` 4%, `IndexNeighbourQuery.near` 4%, `CharacterEntity.movementChain` 4%.

![CPU flame graph of Battle.step at d7aaec93](assets/performance-d7aaec93-cpu.png)

![Allocation flame graph of Battle.step at d7aaec93](assets/performance-d7aaec93-alloc.png)

## The sixth optimisations (2026-10-28)

The first round on Java 21 (#765), on the same 674 battles of 16.635.3 as [the fifth](#the-fifth-optimisations-2026-10-28), every change held to the observations of all 674 battles hashing byte-identical to its base, alone and together.

The start, a full benchmark of main eb8c7da3 on JDK 21.0.9: `replays` 117,122 +- 6,663 steps a second, `allCases` 108,279 +- 4,871, `allCasesFourThreads` 451,725 +- 13,743, about 7.3 KB a step: the same as [823b578b on JDK 17](#baseline-after-the-fifth-optimisations-2026-10-28) within the error. What its profile of the replays showed (9,978 CPU samples inside the steps):

| Share of step time | Where |
|--------------------|-------|
| 32% | choosing targets (`TargetingVisit.reselect` 28%); the six towers alone 10% |
| 21% | preparing routes: the route search 14%, the scan for the cell to walk to 6.5% |
| 17% | `SpatialIndex.query`: its own walk over the buckets 9.5% |
| 13% | the world's pre-pass: every entity's candidates registered 6%, each one an identity map lookup per entity listed, every step |
| 9% | following routes |
| 4% | the lane of each new unit and of each card's drop point: a scan of all 2,304 cells of the map |
| 1.2% | the crown towers moved to the end of a candidate list one at a time (`SpatialIndex.moveKingsLast`) |

Each change back to back against main, `replays` only, 3 forks x 5 iterations of 2 s:

| Change | ticks/s | Allocated a step |
|--------|---------|------------------|
| main eb8c7da3 | 120,569 +- 5,360 | 7.16 KB |
| only the arrivals registered as candidates at each pre-pass (#766), first version | 123,741 +- 4,145 | 7.62 KB |
| each entity tested once in a spatial query (#767) | 122,203 +- 3,045 | 7.22 KB |
| lanes searched over the map's road cells only (#768) | 123,834 +- 4,043 | 7.24 KB |
| only the cell states cleared between route searches (dropped) | 120,383 +- 4,562 | 7.20 KB |
| the arena lists copied only for the world's observers (#769) | 120,182 +- 4,157 | 6.92 KB |
| the crown towers moved last in one pass (dropped) | 121,845 +- 2,726 | 7.35 KB |
| all six | 130,770 +- 9,666 | 7.55 KB |
| main eb8c7da3 again | 119,328 +- 4,677 | 7.19 KB |

- The arrivals only: a registration is dropped only when its entity leaves the battle, so an entity that registered the whole list at the last pre-pass can miss only the entities listed since. The first version walked the lists with enhanced for loops in the new path and allocated 0.45 KB more a step (iterators JDK 21 kept); walked by index, 125,185 +- 5,974 steps a second and 7.30 KB against main's 122,046 and 121,477.
- Each entity tested once: the candidate query tested an entity it rejected again in every further bucket it reaches; the tests read the entity and the query only, so the second answered as the first. The query's shape tests went from 1.9% to 1.1% of step time.
- The road cells: 692 of the 2,304 cells; the lane went from 3.8% to 0.3% of step time.
- The observers' copies: no speed, 3.5% fewer bytes; kept as it costs nothing.
- Dropped: clearing only the states moved nothing beyond the error, and `moveKingsLast` took 1.4% of step time before and after the one-pass version, its cost being the walk over the list, not the moves.
- The spread of each run is mostly the battles each 2 s iteration happens to cover: the iterations of one run rise and fall alike in every fork, so runs are compared by their means.

The four kept together against main, alternating: 121,291 then 131,207, 118,045 then 126,127 steps a second; the means 119,668 and 128,667 (+7.5%), 7.2 and 7.0 KB a step.

The round as a whole, full benchmark of eb8c7da3 against d7aaec93 ([the baseline it gave](#baseline-after-the-sixth-optimisations-2026-10-28)), both on JDK 21.0.9: `replays` 117,122 to 126,720 steps a second (+8.2%), `allCases` 108,279 to 122,274 (+12.9%), `allCasesFourThreads` 451,725 to 503,698 (+11.5%), about 7.3 to 7.0 KB a step.

## The fifth optimisations (2026-10-28)

The first round on data 16.635.3, after the move to client 16.635.1. With no reference battles of 16.635.3 yet, the workload is 674 real Ladder battles of 16.635.3 from anonymized copies (see [A data version without references](performance.md#a-data-version-without-references)), and every change was held to the observations of all 674 battles hashing byte-identical to its base, alone and together. Measured back to back on JDK 17.0.14, `replays` only, 2 forks x 5 iterations of 10 s unless said; on this workload one iteration of 2 s covers only about 55 battles, and the error is about +-7% from the mix of battles alone, so a single change's speed is read only together with others.

First four changes, from the profile at 91bccf5f (below), each its own PR and claimed by its allocation:

| Change | Allocated a step (2 s iterations, base 14.25 KB) |
|--------|-------------------------------------------------|
| the champion views built only for an observer that reads them (#753) | 13.77 KB (-3.5%) |
| movement chains record no marker names, one state visit list per entity (#754) | 11.84 KB (-17%) |
| each unit's state visit answers reused across steps (#755) | 12.14 KB (-15%) |
| the buff speed percents and hit list check without streams and boxing (#756) | 12.37 KB (-13%) |

The four together against 91bccf5f, in alternating pairs: 100,647 +- 5,429 then 112,074 +- 6,394 steps a second (+11.4%, load about 3), 96,865 +- 8,240 then 109,802 +- 6,338 (+13.4%, load 6 to 8); 14.6 then 8.0 KB a step.

Moving the build to JDK 21 was measured next (#758): on the same source JDK 21 ran 2% to 6% fewer steps a second before the four changes and about the same after, but allocated about 12% more a step either way. With escape analysis off both JDKs allocate the same, so the extra bytes are short-lived objects JDK 17's compiler removes and JDK 21's keeps: iterators, the query lists, small records. Three more changes, against main 20f080dc:

| Source | JDK | ticks/s | Allocated a step |
|--------|-----|---------|------------------|
| main 20f080dc | 17 | 110,107 +- 7,955 | 8.07 KB |
| the standard records shared (#762) | 17 | 107,315 +- 6,731 | 8.26 KB |
| the hottest per-step lists walked by index (#763) | 17 | 109,155 +- 8,747 | 7.59 KB |
| the hottest spatial queries answered into reused lists (dropped) | 17 | 102,022 +- 6,845 | 6.42 KB |
| all three | 17 | 104,692 +- 7,086 | 5.85 KB |
| main 20f080dc again | 17 | 109,060 +- 8,048 | 7.91 KB |
| main 20f080dc | 21 | 107,036 +- 6,092 | 8.60 KB |
| all three | 21 | 107,393 +- 7,738 | 5.78 KB |

- The standard records shared: six factories built an immutable constant record on every call. JDK 17 already removed these objects, JDK 21 often did not inline the call and allocated them.
- The hottest lists walked by index: nine loops over `ArrayList`s that nothing changes while they are walked, so no iterator is made for the compiler to remove.
- The reused query lists were dropped: 20% fewer bytes, but 1.5% to 3.3% fewer steps a second in four alternating pairs against their base, in two versions (the bucket walk shared with `query`, and `query` untouched with a separate walk). The likely cost, not proven: a reused list soon lives in the old generation, so every reference written into it pays the collector's write barrier and every clear writes the whole array, while a fresh list stays young and dies for free. Garbage collection takes tens of milliseconds over a whole benchmark here, so bytes alone buy no speed.

The round as a whole, full benchmark of 91bccf5f against 823b578b ([its baseline](#baseline-after-the-fifth-optimisations-2026-10-28)): `replays` 103,994 to 118,097 steps a second (+13.6%), `allCases` 96,451 to 111,249 (+15.3%), `allCasesFourThreads` 405,086 to 449,622 (+11.0%), about 14.2 to 7.0 KB a step.

## Baseline after the fifth optimisations (2026-10-28)

The baseline of the fifth optimisations, on Java 17, that the sixth started from:

- Source `main` 823b578b, after the fifth optimisations (see [The fifth optimisations](#the-fifth-optimisations-2026-10-28)).
- Data version 16.635.3. It has no reference battles yet, so the workload is 674 real Ladder battles of 16.635.3, played from anonymized copies kept outside the repositories and laid out as a references folder (see [A data version without references](performance.md#a-data-version-without-references)). The battle core refuses none of them, and all are replays, so `allCases` runs the same battles as `replays` in another order.
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 3.5 to 7.3 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 118,097 +- 6,346 | 32.25 +- 2.16 | 26.3 MB | about 7.0 KB |
| `allCases` | 1 | 111,249 +- 6,545 | 27.62 +- 2.09 | 30.8 MB | about 7.4 KB |
| `allCasesFourThreads` | 4 | 449,622 +- 11,361 | 108.72 +- 3.49 | 31.0 MB | about 7.2 KB |

Read as:

- A real battle runs at about 118,000 steps a second on one thread, about 5,900 times the game's own 20 steps a second: a battle of about 4,000 steps (the workload's average) in about 34 ms.
- Four threads give 4.0 times one thread.
- These numbers are of other battles than the 2026-10-11 baseline (16.402.19, 25 replays), so the two are not comparable. On this workload the round took the replays from 103,994 to 118,097 steps a second (+13.6%) and the bytes from about 14.2 KB a step to 7.0 KB.

What the profile of the replays shows at this baseline (async-profiler, as in [Profiling](performance.md#profiling), about 10,000 CPU samples inside the steps, load average about 3.3):

| Share of step time | Where |
|--------------------|-------|
| 34% | choosing targets (`TargetingVisit.reselect` 29%, `SelectionChain`); the six towers alone 11% |
| 18% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 10% |
| 22% | preparing routes (`RoutePreparation`): the route search 14%, the scan for the cell to walk to (`ReferenceEndpoint`) 7% |
| 10% | following routes |
| 10% | the world's pre-pass (`BattleWorld.prePass`): every entity's candidates registered 4%, the spatial index rebuilt 3% |
| 4% | the commands, nearly all card plays |
| 2% | the holder's cleanup |
| 2% | action rows built per target of an area hit (`ActionRows.build`, mostly from `AreaEffectEntity`) |

The champion views (2.4% at the round's start) have left the profile. The bytes allocated: `SpatialIndex.query`'s result lists 17%, `SelectionChain.views` 5%, `CharacterEntity.movementQueries` 5%, `ResumeHelper.resume` 4%, `IndexNeighbourQuery.near` 4%, `BattleWorld.present` 4%, `GridMovementQueries` 4%. Reusing the query result lists was tried and dropped: fewer bytes, fewer steps a second (see [The fifth optimisations](#the-fifth-optimisations-2026-10-28)).

## Baseline at 91bccf5f (2026-10-28)

The start of the fifth optimisations, the first baseline of 16.635.3:

- Source `main` 91bccf5f, on client 16.635.1 and data 16.635.3.
- The 674 battles of [The fifth optimisations](#the-fifth-optimisations-2026-10-28), all replays, none refused.
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB; JMH defaults as in [The benchmark](performance.md#the-benchmark).
- Load average 3.3 to 5.1 during the run.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 103,994 +- 6,354 | 27.76 +- 2.72 | 54.8 MB | about 14.2 KB |
| `allCases` | 1 | 96,451 +- 2,952 | 24.17 +- 1.29 | 59.4 MB | about 14.5 KB |
| `allCasesFourThreads` | 4 | 405,086 +- 11,013 | 97.72 +- 5.30 | 59.8 MB | about 13.9 KB |

What the profile of the replays showed (async-profiler, as in [Profiling](performance.md#profiling), 10,087 CPU samples inside the steps):

| Share of step time | Where |
|--------------------|-------|
| 30% | choosing targets (`TargetingVisit.reselect` 26%); the six towers alone 9.5% |
| 15% | `SpatialIndex.query`: its own walk over the buckets 8% |
| 19% | preparing routes: the route search 12%, the scan for the cell to walk to 6% |
| 12% | following routes |
| 9% | the world's pre-pass |
| 3% | the champion slots' step, nearly all a list of champion views built every step from a walk over every entity |
| 2% | action rows built per target of an area hit (`ActionRows.build`) |
| 2% | the `WaitToActivate` action's expression, evaluated every step |

The bytes: `MovementChain.mark` 9.4%, `CharacterEntity.stateQueries` 9.3%, `SpatialIndex.query` 8.0%, `BuffComponent.speedPercents` 7.6% (streams), `ReferenceValidator.validate` 5.1% (boxed ids), `EntityStateVisit.stateVisit` 4.1%, `StateQueries.withMayHoldRoute` 4.0%. By class `Object[]` 30%, `ArrayList` 12%, `StateQueries` 7%, `Integer` 6%. Garbage collection took 52 ms over the whole benchmark.

The memory a battle holds, after full collections with 100 battles held side by side: about 0.11 MB at its first step, 0.35 MB half way and 0.68 MB at its end, the tables (12 MB) shared. It grows because `Standard1v1Battle.plays` keeps every play with the units it placed, so every played unit stays reachable after it dies; projectiles and area effects are released.

## Baseline after the fourth optimisations (2026-10-11)

The baseline of 16.402.19 the fifth optimisations started from, before data 16.635.3 (the next baseline, at 91bccf5f, is of other battles and not comparable):

- Source `battle_core` a606c90c, with the crowns counted without walking every entity and each unit row built once per battle (the fourth optimisations in [the history](#the-fourth-optimisations-2026-10-11)).
- Data version 16.402.19, with the references at the commit `crforge-data.lock` names (599 of 599 cases run, 25 of them replays).
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 3.4 to 5.8 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 104,290 +- 1,193 | 23.14 +- 0.36 | 67.2 MB | about 15 KB |
| `allCases` | 1 | 182,162 +- 5,507 | 128.66 +- 3.87 | 14.0 MB | about 10 KB |
| `allCasesFourThreads` | 4 | 704,085 +- 6,456 | 490.22 +- 5.08 | 14.5 MB | about 10 KB |

Read as:

- A real battle runs at about 104,000 steps a second on one thread, about 5,200 times the game's own 20 steps a second: a battle of about 4,500 steps in about 43 ms. The replays alone, run again after the full benchmark, gave 104,509 +- 953.
- Four threads give 3.9 times one thread.

What the profile of the replays shows at this baseline (async-profiler, as in [Profiling](performance.md#profiling), about 10,000 CPU samples inside the steps, load average about 4.5):

| Share of step time | Where |
|--------------------|-------|
| 28% | choosing targets (`TargetingVisit.reselect`, `SelectionChain`) |
| 16% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 9% |
| 20% | preparing routes (`RoutePreparation`): the route search 13%, the scan for the cell to walk to (`ReferenceEndpoint`) 6% |
| 11% | following routes |
| 11% | the world's pre-pass (`BattleWorld.prePass`): every entity's candidates registered 5%, the spatial index rebuilt 3%, the building footprints drawn 1.5% |
| 5% | the commands, nearly all card plays (each new unit's lane 1%) |
| 4% | the holder's cleanup: the removal rounds 1.6%, and the live list sorted again by id every step, about 1% |
| 2% | the champion controller's list of champion views, built every step from a walk over every entity |

The crowns (0.2%) and the unit rows (0.2%) have left the profile. The bytes allocated are spread as before, no site above 9%: `MovementChain.mark` 8%, `BuffComponent.visit` 8%, `CharacterEntity.stateQueries` 8%, `BuffComponent.speedPercents` 7% (streams), `SpatialIndex.query` 7%, boxed integers in `ReferenceValidator.validate` 4%.

## The fourth optimisations (2026-10-11)

Two more from the ranked list of the profile at a606c90c, measured back to back against `battle_core` a606c90c (599 cases of 16.402.19, 25 of them replays): the full benchmark of each source in turn, then the replays alone again in the same order. Load average 1.9 to 4.7 during the full runs, the four-thread workload's own threads included, and 2.4 to 9.2 during the replays alone (the machine was busier then).

| Source | `replays` ticks/s | `replays` again | `allCases` ticks/s | `allCasesFourThreads` ticks/s | Allocated per battle, `replays` | `allCases` |
|--------|-------------------|-----------------|--------------------|-------------------------------|---------------------------------|------------|
| before (a606c90c) | 97,498 +- 4,776 | 102,320 +- 1,156 | 175,925 +- 3,787 | 676,067 +- 5,943 | 71.7 MB | 15.4 MB |
| the crowns counted without walking every entity | 102,384 +- 1,343 (+5.0%) | 102,900 +- 1,302 (+0.6%) | 177,355 +- 4,957 (+0.8%) | 695,031 +- 7,976 (+2.8%) | 70.6 MB | 14.8 MB |
| and each unit row built once per battle | 104,290 +- 1,193 (+7.0%) | 104,509 +- 953 (+2.1%) | 182,162 +- 5,507 (+3.5%) | 704,085 +- 6,456 (+4.1%) | 67.2 MB | 14.0 MB |

- The crowns counted without walking every entity: the Ladder match remembers each side's princess towers from its first count and asks the holder whether each is still listed, a binary search by id, instead of walking the whole live list several times a step. The world remembers each side's king tower likewise. The base's first `replays` round has a wide error. Against its second the gain is within the error.
- Each unit row built once per battle: the battle's records built a unit from its row on every ask, for every card play (through the card and its champion) and every spawn. A unit is immutable, so the first build per name now stands for every later ask. Both together run above 100,000 steps a second on the replays in both rounds.

## Baseline at a606c90c (2026-10-11)

The baseline after the third optimisations, kept with its profile:

- Source `battle_core` 594d47d6, with the endpoint scan's tests skipped for a cell that cannot win and each side's king tower remembered (the third optimisations, below).
- Data version 16.402.19, with the references at the commit `crforge-data.lock` names (599 of 599 cases run, 25 of them replays).
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 3.2 to 4.6 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 98,469 +- 4,963 | 21.86 +- 1.06 | 71.5 MB | about 16 KB |
| `allCases` | 1 | 169,260 +- 4,739 | 119.33 +- 4.70 | 15.7 MB | about 11 KB |
| `allCasesFourThreads` | 4 | 677,451 +- 6,836 | 469.51 +- 4.17 | 15.3 MB | about 11 KB |

Read as:

- A real battle runs at about 98,000 steps a second on one thread, about 4,900 times the game's own 20 steps a second: a battle of about 4,500 steps in about 46 ms.
- Four threads give 4.0 times one thread.

What the profile of the replays shows at this baseline (async-profiler, as in [Profiling](performance.md#profiling), about 10,000 CPU samples inside the steps, load average about 3.5):

| Share of step time | Where |
|--------------------|-------|
| 26% | choosing targets (`TargetingVisit.reselect`, `SelectionChain`) |
| 16% | `SpatialIndex.query` (most of it inside the above, the rest in the push and avoidance passes): its own walk over the buckets 9% |
| 19% | preparing routes (`RoutePreparation`): the route search 12%, the scan for the cell to walk to (`ReferenceEndpoint`) 6% |
| 10% | following routes |
| 10% | the world's pre-pass (`BattleWorld.prePass`): every entity's candidates registered 4%, the spatial index rebuilt 2%, the building footprints drawn 1.5% |
| 7% | the commands, nearly all card plays: a play builds its card's unit rows again (1%) and finds each new unit's lane (1%) |
| 2% | `LadderMatch.crowns`, a walk over every entity for the princess towers, several times a step |
| 2% | the champion controller's list of champion views, built every step from a walk over every entity |

The bytes allocated are spread as before, no site above 9%: `MovementChain.mark` 8%, `BuffComponent.visit` 8%, `CharacterEntity.stateQueries` 7%, `SpatialIndex.query` 7%, `BuffComponent.speedPercents` 7% (streams), boxed integers in `ReferenceValidator.validate` 4%.

## The third optimisations (2026-10-11)

Two smaller changes from the ranked list of the profile at 8c51ccfb, measured back to back against `battle_core` 594d47d6 (the baseline's code, 599 cases of 16.402.19, 25 of them replays): the full benchmark of each source in turn, then the replays alone again in the same order. Load average 3.2 to 6.2 during the full runs, the four-thread workload's own threads included, and 1.5 to 2.8 during the replays alone.

| Source | `replays` ticks/s | `replays` again | `allCases` ticks/s | `allCasesFourThreads` ticks/s | Allocated per battle, `replays` | `allCases` |
|--------|-------------------|-----------------|--------------------|-------------------------------|---------------------------------|------------|
| before (594d47d6) | 92,102 +- 1,049 | 93,504 +- 1,150 | 156,449 +- 5,440 | 615,151 +- 12,756 | 76.5 MB | 16.5 MB |
| the endpoint scan's tests skipped for a cell that cannot win | 95,417 +- 1,799 (+3.6%) | 95,060 +- 1,189 (+1.7%) | 163,173 +- 9,357 (+4.3%) | 640,381 +- 7,874 (+4.1%) | 76.1 MB | 16.4 MB |
| and each side's king tower remembered | 98,469 +- 4,963 (+6.9%) | 97,793 +- 3,579 (+4.6%) | 169,260 +- 4,739 (+8.2%) | 677,451 +- 6,836 (+10.1%) | 71.5 MB | 15.7 MB |

- The endpoint scan's tests skipped for a cell that cannot win: once the best cell of the scan for the cell a unit walks to is of the preferred rank, a cell no nearer to the unit cannot beat it. So its distance to the target and its rank are not asked. The acceptance test is still asked of every cell.
- Each side's king tower remembered: the Ladder match looked its kings up in the holder's live list several times a step (the crowns, whether a king is alive, the tiebreaker). A king tower never leaves the holder, so the first lookup is kept. It also saves each lookup's iterator: the replays allocated 76.1 MB a battle before it and 71.5 MB after, in the first round (80.7 and 73.2 MB in the second). The spread from run to run is about 4%.

## Baseline at 287b0c7d (2026-10-11)

The baseline after the second optimisations, kept with its profile:

- Source `battle_core` 8c51ccfb, with the slot marks of the spatial index and the route search's cells priced as it reaches them (the second optimisations, below).
- Data version 16.402.19, with the references at the commit `crforge-data.lock` names (544 of 544 cases run, 24 of them replays).
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 4.1 to 6.3 during the run, the four-thread workload's own threads included.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 92,834 +- 1,086 | 20.40 +- 0.30 | 77.9 MB | about 17 KB |
| `allCases` | 1 | 158,199 +- 4,812 | 108.33 +- 4.15 | 17.0 MB | about 12 KB |
| `allCasesFourThreads` | 4 | 624,528 +- 11,867 | 422.89 +- 10.50 | 17.2 MB | about 12 KB |

Read as:

- A real battle runs at about 93,000 steps a second on one thread, about 4,600 times the game's own 20 steps a second: a battle of about 4,550 steps in about 49 ms.
- Four threads give 3.9 times one thread.

What the profile of the replays showed at 8c51ccfb, just before the second optimisations (async-profiler, as in [Profiling](performance.md#profiling), about 20,000 CPU samples inside the steps, on a busy machine: the shares hold, the speed does not):

| Share of step time | Where |
|--------------------|-------|
| 31% | choosing targets (`TargetingVisit.reselect`, `SelectionChain`) |
| 17% | `SpatialIndex.query` (inside the above, and the push and avoidance passes): 7% of it the look through its result for an entity already accepted, the walk over the buckets cheap since #482 |
| 22% | preparing routes (`RoutePreparation`): the route search 9%, the cost field priced for the whole arena before each search 5%, the scan for the cell to walk to (`ReferenceEndpoint`) 7% |
| 10% | following routes |

The bytes allocated are spread as at 2afbb93d: no site above 8%.

## The second optimisations (2026-10-11)

The changes the profile at 8c51ccfb pointed to, measured back to back against 8c51ccfb on the same references (544 cases): the full benchmark of each source in turn, then the replays alone again in the same order. Load average 2.4 to 8.0, the four-thread workload's own threads included.

| Source | `replays` ticks/s | `replays` again | `allCases` ticks/s | `allCasesFourThreads` ticks/s | Allocated per battle, `replays` | `allCases` |
|--------|-------------------|-----------------|--------------------|-------------------------------|---------------------------------|------------|
| before (8c51ccfb) | 81,692 +- 1,362 | 83,219 +- 1,069 | 145,533 +- 8,347 | 559,708 +- 15,915 | 78.3 MB | 17.0 MB |
| slot marks in the spatial index | 88,286 +- 1,451 (+8.1%) | 90,217 +- 923 (+8.4%) | 155,654 +- 4,408 (+7.0%) | 606,776 +- 9,557 (+8.4%) | 81.9 MB | 16.9 MB |
| and the cells priced as the search reaches them | 92,834 +- 1,086 (+13.6%) | 93,712 +- 1,060 (+12.6%) | 158,199 +- 4,812 (+8.7%) | 624,528 +- 11,867 (+11.6%) | 77.9 MB | 17.0 MB |

- Slot marks in the spatial index: each entity put in the index takes a slot and the buckets hold slots. A query marks the slots it has accepted in a word per 64 slots instead of looking through its result for every entry it meets.
- The cells priced as the search reaches them: the route search prices a cell from the cost lookup the first time it reads it, instead of all 2304 cells of the arena before every search. On top of the slot marks it adds about 4 to 5% on the replays. On all the cases, whose battles are mostly short, it adds less than its error.

The bytes allocated did not move beyond the spread from run to run (about 4%): the changes save time, not objects.

## Baseline at 2afbb93d (2026-10-10)

The baseline after the first optimisations, kept with its profile:

- Source `battle_core` 2afbb93d.
- Data version 16.402.19, with the references at the commit `crforge-data.lock` names (459 of 459 cases run, 24 of them replays).
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.
- Load average 2.3 to 4.1 during the run.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 74,079 +- 1,058 | 16.30 +- 0.34 | 80.4 MB | about 18 KB |
| `allCases` | 1 | 123,433 +- 7,653 | 81.46 +- 8.86 | 18.1 MB | about 12 KB |
| `allCasesFourThreads` | 4 | 494,770 +- 10,458 | 320.26 +- 6.24 | 17.8 MB | about 12 KB |

Read as:

- A real battle runs at about 74,000 steps a second on one thread, about 3,700 times the game's own 20 steps a second: a battle of about 4,550 steps in about 61 ms.
- Four threads give 4.0 times one thread: linear.
- The collector costs 48 ms over the 30 measured seconds of `replays` (0.16%).

What the profile of the replays shows (async-profiler, as in [Profiling](performance.md#profiling), about 10,000 CPU samples inside the steps):

| Share of step time | Where |
|--------------------|-------|
| 34% | choosing targets (`TargetingVisit.reselect`, `SelectionChain`), most of it in `SpatialIndex.query` |
| 26% | `SpatialIndex.query` (inside the above): mostly its own walk over the buckets (14%) and the look through its result for an entity already accepted (5%) |
| 21% | preparing routes (`RoutePreparation`), 8% of it the route search |
| 8% | following routes |

Of the bytes allocated, 98% are allocated in the steps, and no one site holds more than 8% of them: small lists, their iterators, boxed integers, lambdas and streams across the step (`MovementChain.mark` 7.5%, `CharacterEntity`'s lambdas 5.2%, `SpatialIndex.query`'s result lists 4.5%, boxed integers in `ReferenceValidator.validate` 4.3%, `BuffComponent.visit`'s lists 4.3%).

The flame graphs of that profile, cut to `Battle.step` (the benchmark's own frames left out, classes without their packages) and drawn root first: the width of a frame is its share of the step time or of the bytes allocated. The interactive pages come from the commands in [Profiling](performance.md#profiling).

CPU:

![CPU flame graph of Battle.step at 2afbb93d](assets/performance-2afbb93d-cpu.png)

Allocated bytes:

![Allocation flame graph of Battle.step at 2afbb93d](assets/performance-2afbb93d-alloc.png)

## The first optimisations (#478, #479, #480)

The three changes the first profile pointed to, each measured on its own and all three together, back to back against the source before them (81565a2e) on the same references (459 cases), single-thread workloads, load average 2.2 to 7.3:

| Source | `replays` ticks/s | `allCases` ticks/s | Allocated per battle, `replays` | `allCases` |
|--------|-------------------|--------------------|---------------------------------|------------|
| before (81565a2e) | 60,360 +- 1,956 | 95,087 +- 6,428 | 181.2 MB | 40.5 MB |
| #478: the routing overlay's two arrays rotated | 60,959 +- 2,095 | 93,659 +- 6,088 | 140.8 MB (-22%) | 26.3 MB (-35%) |
| #479: spatial queries without a set or iterators | 72,538 +- 1,004 (+20%) | 120,746 +- 8,139 (+27%) | 158.7 MB (-12%) | 36.5 MB (-10%) |
| #480: the route search's arrays kept | 59,814 +- 1,220 | 94,183 +- 6,045 | 144.1 MB (-20%) | 35.7 MB (-12%) |
| all three (2afbb93d) | 72,699 +- 1,133 (+20%) | 124,019 +- 6,959 (+30%) | 79.7 MB (-56%) | 17.8 MB (-56%) |

The speed came from the spatial queries. The other two cut the bytes allocated but not the time on one thread, where the collector was already cheap. Together they more than halved the bytes. On four threads the baseline above runs 494,770 steps a second against 370,143 in the first baseline below (+34%, on a slightly different set of references).

## First baseline (2026-10-10, 71b09ba6)

The baseline before the first optimisations, kept with its profile as the picture they started from.

- Source `battle_core` 71b09ba6 (the battle core as it was; the benchmark itself came after).
- Data version 16.402.19, on an earlier set of its references (450 of 451 cases run, 1 refused, 23 replays).
- Java 17.0.14 (Temurin), Apple M4 Pro (10 performance and 4 efficiency cores), 48 GB.
- JMH defaults as in [The benchmark](performance.md#the-benchmark). Score and error as JMH prints them.

The four-thread workload was run again on its own, as the machine was busy during its first run.

| Workload | Threads | ticks/s | battles/s | Allocated per battle | Allocated per tick |
|----------|---------|---------|-----------|----------------------|--------------------|
| `replays` | 1 | 58,622 +- 2,695 | 12.85 +- 0.60 | 185.8 MB | about 41 KB |
| `allCases` | 1 | 88,772 +- 3,770 | 59.90 +- 2.74 | 40.2 MB | about 27 KB |
| `allCasesFourThreads` | 4 | 370,143 +- 9,901 | 241.44 +- 8.49 | 40.8 MB | about 27 KB |

Read as:

- A real battle runs at about 58,600 steps a second on one thread, about 2,900 times the game's own 20 steps a second: a battle of about 4,560 steps in about 78 ms.
- Four threads give about 4.2 times one thread: linear within the error, so at four threads the threads do not yet hold each other back (9.2 GB allocated a second between them).
- Each step allocates tens of kilobytes, about 2.3 GB a second on one thread. The collector itself costs little (106 ms of collection over the 30 measured seconds of `replays`, under 0.5%): the cost is in making and filling the objects.

What the profile of the replays showed then (async-profiler, as in [Profiling](performance.md#profiling), about 9,600 CPU samples inside the steps):

| Share of step time | Where |
|--------------------|-------|
| 35% | choosing targets (`TargetingVisit.reselect`, `SelectionChain`), most of it in `SpatialIndex.query` |
| 28% | `SpatialIndex.query` (inside the above): a new result list and identity set per query, and the iteration over the buckets |
| 18% | preparing routes (`RoutePreparation`), 12% of it the route search |
| 8% | following routes |

Of the bytes allocated, 99% are allocated in the steps (building the battle is under 1%). The largest sites:

- the routing overlay's fresh, zeroed array at the end of every step (`CellGrid.swap`, from `BattleWorld.postPass`: about 23%)
- the route search's arrays, new for every search (`RouteSearch$Run`, `CellCostField.costField`: about 22%)
- `SpatialIndex.query`'s result lists and identity sets (about 15%)

Its flame graphs, cut to `Battle.step` (the benchmark's own frames left out, classes without their packages) and drawn root first: the width of a frame is its share of the step time or of the bytes allocated. The interactive pages come from the commands in [Profiling](performance.md#profiling).

CPU:

![CPU flame graph of Battle.step at the baseline](assets/performance-71b09ba6-cpu.png)

Allocated bytes:

![Allocation flame graph of Battle.step at the baseline](assets/performance-71b09ba6-alloc.png)
