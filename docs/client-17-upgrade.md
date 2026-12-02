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

- Resolve client 17 location IDs from LegacyGlobalId or the native class/name hash, rather than a row's current position. Reuse that mapping for replay reads and writes.

## Evidence

The native comparison uses build `220657cacd53` (raw library SHA-256 `ca7de24a4ccddd46565d6c6faa5e2273d4a133e083d96227e5266db9511db5c9`) and content SHA `dacb419a3fe62e06421eb1b1c7567778d7f0e85c`. The implementation was checked against the native damage/healing queues, action scheduler, filters, support-card startup and ability movement behavior. Public comments and tests describe the observed behavior; binary locations remain in private research notes.

Focused native witnesses include a unit at 20 HP receiving 33 queued damage and 39 queued healing: it finishes alive at 26 HP. A normal-cap heal preserves HP already 10 above maximum. A 33-point buff hit at Common packed level 10 deals 84, including with a 550 ms interval. Java regression tests retain these observations.

The initial comparison reused 276 public scenario command lists with the new native build and new tables. These are offline generated battles, not server recordings from client 17. The native run completed 275; a fresh Java rerun matched all 275 exactly, including every tick, RNG state, entity position, character HP/state, hand and elixir. Six additional Royal Chef cases also matched exactly. Correcting native location-ID lookup allowed the remaining two seasonal cases to complete; both match Java too, for 283 completed comparisons. The native and emulated native backends produced identical traces and final memory for the 1,800-tick Knight/ability case.

The clean public branch passes the full core suite under both table versions: 2,352 tests, zero failures; three skipped under each version. Version 16 skips the new hashed-location test; version 17 skips an old hidden Earthquake area mechanic removed from its tables. Separate tests cover version 17 queued damage after its source disappears. Fixtures select the shipped schema and action graph for each version rather than assuming version 16 row shapes or balance values.

The three version 17 examples have newly generated native traces and all match Java to the end. The historical Ladder command list is rerun on the new client; this is not a live version 17 match. Full public Gradle checks cover the core, tables, desktop, environment and conformance modules.

## Remaining validation

A December 2 client 17 startup recording exposed three additional replay fields. The importer now accepts an empty `input_summary` and the player-data fields `rgptwhl` and `rgptwhr` at -1. These fields are optional and version-specific; other values remain unsupported. Regression tests cover acceptance, rejection and version 16 compatibility. Offline replay of that captured match passes the model controller after this correction.

A subsequent single Classic Challenge live smoke test passed: 8/8 card commands server-confirmed, all 173 received native turn checksums matched, an authenticated server result, no send rejections and controller exit code 0. This checks the integrated live path; native/server checksum agreement is not a Java-versus-native tick comparison. It does not cover ability sends, the between-game session handoff, other modes or completeness of the final UDP tail.

This PR remains a draft pending publication of the wider version 17 reference suite through the usual data-repository workflow. The three example traces are included here; the wider 283-case comparison is local evidence. No live-game verification is claimed by these offline results.
