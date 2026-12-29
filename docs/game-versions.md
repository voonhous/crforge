---
description: 'Which Clash Royale data versions each game client version has run.'
---

# Game Versions

The game carries two version numbers, and they move apart:

- the **client version**, the version of the installed game client;
- the **data version** (also called the content version), the version of the game data that client loads. A set of game data is identified by its **content sha**, the `content_sha` in the header of every game table file.

This page records the versions the game has shipped. Which of them the simulator follows, and which share its battle rules: [Compatibility](compatibility.md).

## Pairs seen

One table per client range: the client versions that share the battle rules, from a required update to the next ([Compatibility](compatibility.md#client-ranges-which-client-versions-share-the-battle-rules)). Kind: `shipped` is the data set a client version comes with; `update` is a data set that client version was given later, without a client update.

### Client range: 16.402.12 to 16.402.20 (closed 2026-10-27)

| Client version | Data version | Content sha | Asset CDN label | Kind | First seen | Balance notes |
| --- | --- | --- | --- | --- | --- | --- |
| 16.402.12 | 16.402.2 | `f26e4f9bf73e48ad6a92648279959030bfa2fd6a` | not served | shipped | 2026-09-25 | not known |
| 16.402.12 | 16.402.15 | `67d4a2de5d141b69d86536850082a9ba5b937459` | 16.426.18 | update | 2026-09-25 | not known |
| 16.402.17 | 16.402.18 | `8aa8015226b0062c7e16a793522de91e564ffdaf` | 16.426.20 | update | 2026-10-04 | not known |
| 16.402.17 | 16.402.19 | `7e76080b5dc3b2cfaf74795093e4ac5e39cb61ec` | 16.426.22 | update | 2026-10-06 | [Season 88 - RoyaleAPI](https://royaleapi.com/blog/season-88-balance-final-october-2026)<br>[Season 88 - riggedroyale](https://riggedroyale.com/blog/clash-royale-balance-changes-october-2026) |
| 16.402.14 | 16.402.21 | `c99947391d7d95cc51a894935c370e4f4d14014b` | 16.426.24 | update | 2026-10-09 | not known |
| 16.402.20 | 16.402.22 | `97869d43e0745841430d11d7b4286ac0f8057363` | 16.426.25 | update | 2026-10-19 | [Season 88 mid-season - RoyaleAPI](https://royaleapi.com/blog/season-88-balance-mid-season-october-2026)<br>[Season 88 mid-season - riggedroyale](https://riggedroyale.com/blog/clash-royale-mid-season-balance-changes-october-2026) |

### Client range: 16.635.1 to 16.635.9 (closed 2026-11-19)

| Client version | Data version | Content sha | Asset CDN label | Kind | First seen | Balance notes |
| --- | --- | --- | --- | --- | --- | --- |
| 16.635.1 | 16.635.1 | `5ad888efaa098c27c89d75c93290100cec8afa6c` | not known | shipped | 2026-10-27 | not known |
| 16.635.1 | 16.635.3 | `dae6c6cc7e9126338da0c606e47e48a9ef80462c` | not known | update | 2026-10-27 | not known |
| 16.635.7 | 16.635.3 | `dae6c6cc7e9126338da0c606e47e48a9ef80462c` | not known | shipped | 2026-10-31 | not known |
| 16.635.1 | 16.635.8 | `062a11e0500c03cc041f123413b1ef1846b539a4` | not known | update | 2026-11-03 | not known |

No longer accepted since 2026-11-19: the game stopped accepting clients 16.635.1 to 16.635.9 between 2026-11-18 09:07 UTC and 2026-11-19 06:03 UTC ([Compatibility](compatibility.md#client-range-166351-to-166359-closed-2026-11-19)).

### Client range: 16.635.10 to 16.635.13 (closed 2026-12-01)

The range began with a required update on 2026-11-19 that raised the lowest accepted client to 16.635.10, with no new data version ([Compatibility](compatibility.md#client-range-1663510-to-1663513-closed-2026-12-01)). Clients 16.635.10 and 16.635.13 were released while client 16.635.1 was still accepted; their pairs below date from then.

| Client version | Data version | Content sha | Asset CDN label | Kind | First seen | Balance notes |
| --- | --- | --- | --- | --- | --- | --- |
| 16.635.10 | 16.635.8 | `062a11e0500c03cc041f123413b1ef1846b539a4` | not known | not known | 2026-11-05 | not known |
| 16.635.13 | 16.635.8 | `062a11e0500c03cc041f123413b1ef1846b539a4` | not known | not known | 2026-11-13 | not known |

No longer accepted since 2026-12-01: the game server refused client 16.635.13 with the update-required status and asked for an update to client 17.456.261206 ([Compatibility](compatibility.md#client-range-1663510-to-1663513-closed-2026-12-01)).

### Client range: 17.456.261206 to current

The range began with the required update of 2026-12-01, which asked clients of the 16.635 range to update to client 17.456.261206. The range's minimum has not been checked against the game server.

| Client version | Data version | Content sha | Asset CDN label | Kind | First seen | Balance notes |
| --- | --- | --- | --- | --- | --- | --- |
| 17.456.261206 | 17.456.261204 | `ab747973ec7826568899b07e83549d30b480343f` | not known | shipped | 2026-12-01 | not known |
| 17.456.261206 | 17.456.261206 | `dacb419a3fe62e06421eb1b1c7567778d7f0e85c` | 17.456.261206 | update | 2026-12-01 | not known |
| 17.456.261206 | 17.456.261209 | `4637f685fa64fa95993208b291167b1e642fd946` | 17.456.261209 | update | 2026-12-03 | not known |
| 17.456.261206 | 17.456.261210 | `68fd183ca597b6745fe238f12111055900b92717` | 17.456.261210 | update | 2026-12-08 | not known |
| 17.456.261206 | 17.456.261212 | `306fc2ec971df79597e16049dfc0dba0abc26469` | 17.456.261212 | update | 2026-12-15 | not known |
| 17.456.261206 | 17.456.261213 | `666a01abe1ec55d734922c52b5b585480b37aa38` | 17.456.261213 | update | 2026-12-16 | not known |
| 17.456.261206 | 17.456.270104 | `fad12c99f05520f6d83226b7072fcc37ab921c85` | 17.456.270104 | update | 2026-12-29 | not known |

## One data set, two labels

The data version in these tables is the game client's label: the `version` of the client's own copy of the data set's fingerprint, the copy the game sends it. The asset CDN serves a copy of the same fingerprint, with the same files, under its own label (the "Asset CDN label" column), so one content sha has two version strings. The client's label is the one the client's own version checks use, and it is the one the game tables, `GameVersions` and the data repository's folders are named by. The content sha identifies the data under either label.

`7e76080b5dc3b2cfaf74795093e4ac5e39cb61ec` was first recorded here, and published in the data repository, as 16.426.22, the CDN's label. It was renamed 16.402.19 on 2026-10-07; its tables changed only in their `version` field.

## What a new data version on an unchanged client means

- The rules of the battle are the client's, so what the battle core models stays valid.
- The numbers and rows are the data's, so they may differ. A reference battle recorded on one data version is evidence for that data version only, and a replay made after the data moved plays on the new data. A replay's provenance names its content version and content hash; the replay tools refuse tables of another one.
- The simulator tracks one data version at a time (`version=` of `crforge-data.lock`). A newer row in the tables above records that the data exists; it does not move the version under work.

## Keeping the tables

- Add a row the first time a client version or a data version is seen, before any game tables or reference battles of it are made, to the table of its client's range.
- A required update closes the last table (its heading gets the last client version and the date) and starts a new one from the first client version of the new range.
- Write "not known" for a value that was not recorded, never a guess.
- Take the data version from the client's copy of the fingerprint, never from the asset CDN's; put the CDN's label in its own column.
- For a data version the table decoder is to build, add it with its client version and content sha to `tables/src/main/resources/org/crforge/tables/data-versions.json` (see [Building the game tables](game-tables.md#building-the-game-tables)).
