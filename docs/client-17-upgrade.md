# Client 17 battle compatibility: work in progress

This change adds the simulator side of the client 17.456.261206 upgrade. It depends on the table loader in [PR 923](https://github.com/voonhous/crforge/pull/923). It contains no account credentials, network bot, native runner, or game binaries.

## Implemented changes

- Register client/content 17.456.261206 alongside 16.635.8. Select battle rules by content version, retaining old replay behavior.
- Read the optional card command `drag` boolean and the new replay version.
- Read inline buff Damage and Heal types. Damage and healing are per hit, independent of HitFrequency. Apply typed buff protection once and drain queued healing before damage.
- Read ActionHeal's BaseValue and HealData, and retain existing overheal when a lower healing cap is applied.
- Apply the new lane-based mirroring of explicit troop lists, including Three Musketeers.
- Read the split buff-filter list and CreatedByChecker condition. Recognize the view-only ScaleExpression and AttachToProjectileTarget columns.
- Keep the two behavior fixes whose feature globals were removed from the new tables, and retain strict global checks on version 16.

## Evidence

The native comparison uses build `220657cacd53` (raw library SHA-256 `ca7de24a4ccddd46565d6c6faa5e2273d4a133e083d96227e5266db9511db5c9`) and content SHA `dacb419a3fe62e06421eb1b1c7567778d7f0e85c`. Addresses below are library-relative.

| Behavior | Native evidence |
| --- | --- |
| Per-hit typed buff damage and healing | buff visit `0x12ac924`, damage calculator `0x10e73fc`, heal calculator `0x11277d8` |
| Healing before damage | drain `0x1303558` visits the heal queue first |
| Typed damage avoids a second protection stage | hit entry `0x12fd0dc`, non-null damage type at hit +0x38 |
| Heal cap preserves existing overheal | heal application `0x12fdfd0` |
| ActionHeal queues its heal | action perform `0x11a745c` -> `0x13033e8` -> `0x1303298` |
| Mirrored list uses lane independently of side | construction `0x100d4a4`, list offset getter `0x1168434` |
| CreatedByChecker | filter `0x1116afc`, conditions `0x11171bc`, case 0 |
| ScaleExpression only affects the view | evaluator `0x12ad374`; callers `0x9383c8` and `0x939048` |
| Healing buff holds pending-damage targeting | `0x12f431c` checks the presence of the heal type |

Focused native witnesses include a unit at 20 HP receiving 33 queued damage and 39 queued healing: it finishes alive at 26 HP. A normal-cap heal preserves HP already 10 above maximum. A 33-point buff hit at Common packed level 10 deals 84, including with a 550 ms interval. Java regression tests retain these observations.

The initial comparison reused 276 public scenario command lists with the new native build and new tables. These are offline generated battles, not server recordings from client 17. The native run completed 275; Java completed all 276. At the recorded comparison checkpoint, 267 of 275 traces matched exactly, including every tick, RNG state, entity position, character HP/state, hand and elixir. The native and emulated native backends also produced identical traces and final memory for the 1,800-tick Knight/ability case.

## Remaining validation

This PR remains a draft. The following must be resolved before claiming full client 17 compatibility:

- Eight scenario differences at the comparison checkpoint: Suspicious Bush, Little Prince ability, evolved Skeleton Army, Dark Prince hero, Mini Pekka hero ability, healing into a push, evolved Angry Barbarians, and Mega Minion hero ability. The healing targeting fix is being rechecked.
- One old scenario (`evo_skeletons_refused_then_plain-r1`) fails in the new native build itself; it has no completed native trace to compare.
- General typed action/area damage needs the new calculation-at-queue behavior, beyond the buff path already implemented.
- Level-scaled action healing, CountsAsAbilityActivation, and additional hero action columns still need implementation or qualification.
- The full version 17 unit-test run currently has 39 failures, mixing old-schema fixtures/balance expectations with the remaining implementation gaps. The clean public branch's version 16 core suite passes (2346 tests, 2 skipped).
- Publish version 17 reference traces and expectations through the usual conformance data workflow.

No live-game verification is claimed by these offline results.
