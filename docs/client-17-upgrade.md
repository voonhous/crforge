# Client 17.456 battle rules

Client 17.456.261206 is required from 2026-12-01 ([Compatibility](compatibility.md)). The battle core holds its rules beside client 16.635.13's and picks them by the data version of the tables: data version 16.635.8 plays with client 16.635.13's rules, data versions 17.456.261206, 17.456.261209, 17.456.261210, 17.456.261212, 17.456.261213 and 17.456.270104 with client 17.456's. The lock and the example battles are on 17.456.270104, and CI runs the reference battles on 17.456.261213 and 17.456.270104; 16.635.8 left CI's compatible data versions with the move to client 17.456, 17.456.261209 left them once 17.456.261210 replaced it, 17.456.261210 and then 17.456.261206 once 17.456.261212 and 17.456.261213 had, and 17.456.261212 once 17.456.270104 had ([Compatibility](compatibility.md)).

## What changes on client 17.456

- **Data versions.** `GameVersions` registers client 17.456.261206 and its data versions 17.456.261206, 17.456.261209, 17.456.261210, 17.456.261212, 17.456.261213 and 17.456.270104 beside 16.635.8; the battle accepts all seven.
- **Replays.** A card command may carry the boolean `drag`, and the replay version is the new one. The `input_summary` is read: empty, as generated battles carry it, or one entry per player as the game's replays do (the player's account and the boolean `had_any_drags`); neither it nor `drag` changes the battle (the game played 200 of its 17.456.261206 replays to the same trace with them changed). Any other shape of it is refused. The player data fields `rgptwhl` and `rgptwhr` are read at -1; any other value of them is refused.
- **Buff damage and healing.** A buff's `Damage` and `Heal` are inline types, applied per hit whatever its `HitFrequency`. A typed buff's protection applies once, and queued healing is applied before queued damage.
- **ActionHeal.** Its `BaseValue` and `HealData` are read, their sum scaled at the instigator's level when the row asks for it; a lower healing cap keeps hit points already above it.
- **Troop lists.** An explicit troop list is mirrored by lane, Three Musketeers included.
- **Filters.** The split buff filter list and the `CreatedByChecker` condition are read. `ScaleExpression` and `AttachToProjectileTarget` are read and change nothing in the battle.
- **Removed globals.** Two behaviours whose switches left the globals of 17.456 keep their 16.635 effect; on 16.635.8 the globals are still required.
- **The end of a tick.** Action timers count down before the closing cleanup, so an object made in the tick keeps its whole initial delay. The final damage and healing drain and phase 3 repeat while either queue holds work.
- **Mega Minion's return.** The return takes a lock on itself with a 100 ms timeout, refreshed while it flies, and waits while its movement is disabled. Both return switches default to true.
- **Ability statistics.** `CountsAsAbilityActivation` is a reported statistic and changes nothing in the battle.
- **Queued damage.** Inline action and area damage, `BuildingDamage` included, is settled when it is queued and kept if its source is gone before the drain. 16.635.8 keeps the earlier order.
- **Support cards.** The support card's `SummonerAction` is scheduled at the battle's start, so the Royal Chef cooks with the new ordinary King Tower row.
- **Electro Giant's reflect.** The once-per-attack key of the reflected damage is the source's attack count and id, taken before the swap to the parent a rider rides on, so each of a rider's own attacks deals the damage to its parent. 16.635.8 keys it by the parent, whose riders' shots share one key.
- **Location ids.** A location's replay id is its `LegacyGlobalId`, or else the hash of its class and name, not its position in the table; replays are read and written with it.
