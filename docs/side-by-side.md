---
description: 'Recordings of Clash Royale beside crforge playing the same cards: odd looking pathing and targeting from real battles, reproduced in the simulator, with the commit and data version of each.'
---

# Side by Side with the Game

Recordings of the game beside crforge playing the same cards. Each case is a moment that looked odd to the player who recorded it, and each one plays out the same way in the simulator.

In every video the game's recording is on the left and crforge is on the right. The green line on the crforge side is the route each unit is following.

## What these clips show, and what they do not

These clips are for the eye. They are not how crforge's accuracy is measured.

- **How accuracy is measured.** Every recorded reference battle is compared with the game's own trace of that battle on every tick, with no tolerance, and CI fails when an outcome moves ([Reference battles](game-tables.md#reference-battles), [Conformance](https://github.com/voonhous/crforge/blob/main/conformance/README.md)).
- **How a clip is made.** A clip comes with no replay. The plays are read off the recording by hand (which card, on which tile, and when) and played in crforge. So a clip shows that the behaviour reproduces. It is not a tick by tick comparison, and small differences are expected: a play can be a tick or a tile off, and only the cards seen in the clip are played, not what came before it.
- **Which version.** Each case names the crforge commit and the data version it was played on. A recording made on an older version of the game can differ in its numbers while the movement still matches.

## The Executioner turns back at the bridge

| Recording | [issue #992](https://github.com/voonhous/crforge/issues/992), clip A |
|---|---|
| crforge commit | [30aa3d55](https://github.com/voonhous/crforge/commit/30aa3d558bb6448ee00484218a42ed0860178905) |
| Data version | 17.456.261213 |
| What it shows | A unit keeps its target after the target is pulled away |

<video src="https://github.com/user-attachments/assets/3f9f5853-1326-4d5d-8ae4-706fa9a6021d" controls width="100%"></video>

If the video does not play here, [open it directly](https://github.com/user-attachments/assets/3f9f5853-1326-4d5d-8ae4-706fa9a6021d).

The Executioner briefly turns back near the right bridge, then carries on across it.

He is still locked on the Valkyrie after the Tornado drags her away. At first the shorter way to her is over the right bridge, so he heads there. Once she is crossing the left bridge, the shorter way is back along his own side, so he turns around. About a second later he loses her as a target and goes for the right tower instead.

It depends a lot on timing. With the plays a few ticks off, he walks straight over the bridge.

## The Valkyrie walks back up after two Tornado pulls

| Recording | [issue #992](https://github.com/voonhous/crforge/issues/992), clip B |
|---|---|
| crforge commit | [30aa3d55](https://github.com/voonhous/crforge/commit/30aa3d558bb6448ee00484218a42ed0860178905) |
| Data version | 17.456.261213 |
| What it shows | A unit keeps the route it planned after it is pulled off it |

<video src="https://github.com/user-attachments/assets/a8f96276-289d-4e2c-84eb-1a92ffff5b8e" controls width="100%"></video>

If the video does not play here, [open it directly](https://github.com/user-attachments/assets/a8f96276-289d-4e2c-84eb-1a92ffff5b8e).

After each of two Tornado pulls the Valkyrie walks back up towards her own tower before she takes the left bridge.

She plans her route once, when she starts walking. The two pulls (the second one is a Mirror) do not make her plan a new one. So after each pull she goes back to the next point of the old route, which is up near her own tower, and carries on from there.

Differences between the two sides of these two videos:

- The recordings look like they are from an older version of the game: a Tornado hit takes 25 off the tower there, and 23 on this data version. The movement still matches.
- The tower health differs, because only the cards seen in the clips were played.
- The second video starts at 0:20 of the recording. The Fire Spirit and Ice Spirit at its start are left out, since that part plays out differently on this data version.

## Have a clip?

Open [an issue](https://github.com/voonhous/crforge/issues) with the recording and say what looked odd. It helps to know the version of the game, and the cards played if they are hard to see.

A replay of the battle is better than a recording: crforge plays a replay as it is, every card on the tile and the tick it was played, so nothing has to be read off a recording ([Watching a replay](https://github.com/voonhous/crforge#watching-a-replay)).
