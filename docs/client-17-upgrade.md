# Client 17 battle compatibility: work in progress

This change adds the simulator side of the client 17.456.261206 upgrade. It depends on the table loader in [PR 923](https://github.com/voonhous/crforge/pull/923). It contains no account credentials, network bot, native runner, or game binaries.

## Implemented changes

- Register client/content 17.456.261206 alongside 16.635.8. Select battle rules by content version, retaining old replay behavior.
- Read the optional card command `drag` boolean and the new replay version.
- Read inline buff Damage and Heal types. Damage and healing are per hit, independent of HitFrequency. Apply typed buff protection once and drain queued healing before damage.
- Read ActionHeal's BaseValue and HealData, scale their sum at the instigator's level when requested, and retain existing overheal when a lower healing cap is applied.
- Apply the new lane-based mirroring of explicit troop lists, including Three Musketeers.
- Read the split buff-filter list and CreatedByChecker condition. Recognize the view-only ScaleExpression and AttachToProjectileTarget columns.
- Keep the two behavior fixes whose feature globals were removed from the new tables, and retain strict global checks on version 16.
- Count down action timers before the closing cleanup. New objects retain their full initial delay.
- Repeat the final damage/healing drain and phase 3 while either queue has work.
- Apply the Mega Minion return self-lock, its 100ms refreshable timeout, and the movement-disabled gate. Both return switches default to true in client 17.
- Recognize CountsAsAbilityActivation as reported statistics, with no change to the ability's battle effects.

- Settle inline action and area damage at queue time, including BuildingDamage, and retain the result if its source disappears before the drain. Keep the legacy version 16 pipeline.
- Schedule the support card SummonerAction at battle startup, restoring Royal Chef cooking with the new ordinary King Tower row.

## Evidence

The native comparison uses build `220657cacd53` (raw library SHA-256 `ca7de24a4ccddd46565d6c6faa5e2273d4a133e083d96227e5266db9511db5c9`) and content SHA `dacb419a3fe62e06421eb1b1c7567778d7f0e85c`. The implementation was checked against the native damage/healing queues, action scheduler, filters, support-card startup and ability movement behavior. Public comments and tests describe the observed behavior; binary locations remain in private research notes.

Focused native witnesses include a unit at 20 HP receiving 33 queued damage and 39 queued healing: it finishes alive at 26 HP. A normal-cap heal preserves HP already 10 above maximum. A 33-point buff hit at Common packed level 10 deals 84, including with a 550 ms interval. Java regression tests retain these observations.

The initial comparison reused 276 public scenario command lists with the new native build and new tables. These are offline generated battles, not server recordings from client 17. The native run completed 275; a fresh Java rerun matched all 275 exactly, including every tick, RNG state, entity position, character HP/state, hand and elixir. Six additional Royal Chef cases also matched exactly, for 281 completed comparisons. The native and emulated native backends produced identical traces and final memory for the 1,800-tick Knight/ability case.

The clean public branch passes the full core suite under both table versions: 2,350 tests, zero failures; two skipped under version 16 and three under version 17. The extra skip covers an old hidden Earthquake area mechanic removed from the version 17 tables. Separate tests cover version 17 queued damage after its source disappears. Fixtures select the shipped schema and action graph for each version rather than assuming version 16 row shapes or balance values.

## Remaining validation

This PR remains a draft pending the normal reference-data workflow and integration checks:

- Two old recorded seasonal inputs (`evo_skeletons_refused_then_plain-r1` and `chef_king_deflected_pancake-r1`) fail in the new native build itself and have no completed native trace to compare. They are excluded from the 281 comparisons above.
- Publish version 17 reference traces and expectations through the usual conformance data workflow.
- Complete the remaining module and live integration checks before claiming full client 17 compatibility.

No live-game verification is claimed by these offline results.
