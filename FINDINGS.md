# Findings

**Carpet's fake players can be made to move much like people.** They walk, run, look around, open
doors and wait like players do, stop within half a block of their marks, and repeat a performance
exactly. No mod besides Carpet is needed.

Measured 2026-12-24 and 2026-12-25 on Minecraft 26.1.2 with Carpet `26.1` (`fabric-carpet-26.1+v260402`). The demo
scene is measured by a game test in [replay-mcp](https://github.com/almostfelix/replay-mcp)
(`./gradlew runStagedSceneGameTest`), the comparison with players by
[`human/detect.py`](human/detect.py). The larger runs used throwaway scripts
on a headless server, which are not in this repo.

## Do they move like players?

A classifier (random forest) watches three seconds of somebody travelling over open, flat ground and
says whether it was a player or an actor. A score of 0.5 means it cannot tell, 1.0 that it always can.
It sees what another player's client gets: every second tick, angles in steps of 1/256 turn,
positions in steps of 1/4096 block. In brackets: how far chance could have moved the score.

| Actors compared with | First version (smooth turns, straight lines) | Now |
|---|---|---|
| the people their movements come from, in other sessions | 1.00 | **0.75** (0.67–0.82) |
| people the motion library does not know | 1.00 | **0.82** (0.72–0.90) |

People are not all alike either: those two groups of players score 0.77 (0.65–0.87) against each other.
So actors are far harder to spot than they were, but not indistinguishable from people. They stand out
a little more in the middle of a run (0.81) than in the last 8 blocks before their mark (0.76).

| Three seconds of travelling, on average | The same people | Other people | Actors |
|---|---|---|---|
| Mouse strokes | 4.6 | 2.4 | 4.0 |
| Length of a stroke | 6.8 ticks | 10.1 ticks | 5.8 ticks |
| Rest between strokes | 9.1 ticks | 29.6 ticks | 14.4 ticks |

Each actor has a temperament: some hardly touch the mouse while they run, others keep steering. How far
someone turns in three seconds of running (the median per person) goes from 0° to 170° among the players.
The 40 actors measured lie between 0° and 72°; without temperaments they lay between 20° and 59°. In the same
test, the score against the people the library does not know went from 0.88 to 0.82, which is within what
chance can do, and stayed at 0.75 against the others. Nobody among the actors turns as
much as the most restless players.

Standing around was checked for twitches: turns of 25° or more within 3 ticks, and how many of them go
straight back.

| Fast turns per minute (of these, straight back) | Players | Actors before | Actors now |
|---|---|---|---|
| Next to somebody | 15.3 (1.5) | 14.2 (6.6) | 4.2 (0.3) |
| Alone | 15.3 (1.5) | 27.9 (3.7) | 13.1 (0.8) |

The recordings do not say whether the players had company, so both rows show the same number for them.

The comparison uses 123 windows from 33 recordings of the same people and 85 windows from 15 recordings
of others. It says nothing about gestures, doors or rough ground. Those are timed after
the recordings where they show such a thing, and otherwise judged by eye.

Points of interest do not bring the twitches back: with a house to look at, 4.9 fast turns a minute next to
somebody (0.4 straight back) and 12.3 alone (1.4). In a test with four takes, actors in company with the house
behind them looked at it 21–29% of the time, and one behind a wall never turned to it.

## Do they get there?

In the demo scene, recorded in the real game (from the server log):

| | Steve (walk, over a bump) | Alex (sprint) | Alex round the house |
|---|---|---|---|
| Distance off the mark | 0.10 blocks | 0.18 blocks | 0.33 blocks |
| Time until they stand still | 5.2 s | 3.8 s | 5.0 s |

- **Flat ground, 351 random errands:** the way is 3% longer than a straight line (15% in the worst
  tenth) and takes 15% longer than sprinting it would (45% in the worst tenth).
- **Short runs of 15 to 20 blocks:** people with something to show go straight there, so actors do, too: at
  most 0.5 blocks off the straight line (0.9 in the worst tenth). It was 1.4 and 3.7 when they wandered as on
  long ways. Told to look at something, they stand still and keep looking at it for ten seconds.
- **Following somebody** who runs zigzags in the open: 0.2 blocks off the leader's trail (0.8 in the worst
  tenth). It was 0.6 and 2.0 when followers still looked around and leaned like those who run by themselves.
  They go where the leader went and keep their eyes on the leader: 3° off on the tour of the demo scene while
  the leader is in sight. Where a wall is coming up they look past it, which takes the view up to 49° off the
  leader for about half a second at a corner of the house.
  Recorded mouse strokes do not work for this: the view stood still while the leader ran on, then whipped round
  by up to 58° in three ticks and bent the path with it. Followers now steer the view a little every tick, at
  most 11° on the tour. Running sideways with A or D kept the leader in view at corners, but put a kink in the
  path each time a key went down.
- **Obstacle course:** a wall, a house, berry bushes, a terrace, a pit, a fence, a pond and a dead end
  are all solved without anyone getting hurt. For a sealed room they stop in front of it and log it.
- **Generated hills with trees and ponds:** 151 of 160 errands on four maps arrived in time. The other
  nine were to or from an island, or still on a long way round.
- **Doors and floors:** closed and open doors, fence gates, stairs up and down, narrow ridges and
  one-block ledges work. Iron doors stay closed.

## Takes and server load

- Eight takes of the demo scene: everyone arrives every time, at most 0.42 blocks off.
- The same take number repeats tick for tick: 12 of 12 runs were identical. The exception is an actor
  whose profile lookup is so slow that it misses its first cue, so leave 2 s before it.
- With ten to twelve actors a whole server tick took 4–9 ms on average. When all of them look for a way
  at the same time, single ticks take 40–60 ms.

## Skins

These are the real Mojang skins of the account with each name, signed (`secure=true`), and they
also load in the offline dev client:
- Steve: wide model with a cape
- Alex: slim model

They show live and in the replay. Custom skins from a PNG are not possible this way (see "Limits").

## Filmed with Replay Mod and replay-mcp

- `find_locations` lists both actors by name, so follow shots use names (`"Alex"`). `"me"` is
  ambiguous with several players, and the tools say so.
- Follow shots stay with an actor through hops, the bump and the run round the house. An orbit of the
  invisible "Base" marker shows both talking in front of it.
- `dirt_path` renders black in the replay, so the set uses `coarse_dirt`.

## Bugs and Carpet quirks worth knowing

1. **Swapped angles:** in Carpet 26.1, `/player <name> look <yaw> <pitch>` applies the angles
   swapped. `stage.sc` aims with `look at <x y z>` at a point 10 blocks along the wanted direction.
2. **Releasing keys:** `/player <name> move` lets go of all movement keys at once, so the app releases
   everything and presses the remaining ones again.
3. **Holding space:** `jump continuous` holds it, and only `jump interval` with a huge interval lets go
   in the air. `jump once` would open an elytra there.
4. **Opening doors:** `use once` opens a door without moving the arm; the app swings it as well.
5. **`/stage` in functions:** a datapack function that contains `/stage ...` does not load, even with
   the app running. `/script in stage run ...` does.
6. **Pause menu in previews:** screenshots taken while the Minecraft window was in the background
   showed the pause menu over every frame. This was fixed in the replay-mcp mod.

## Limits

- **Skins** come only from real accounts (whatever skin that name has today). A custom skin
  needs signed textures (e.g. through MineSkin) and a small mod. That's a later add-on.
- **Movement:** no ladders, boats, jumps over gaps or swimming across, and no iron doors. Overworld only,
  one action per actor at a time.
- **Animation** is what vanilla players can do. There are no custom poses or emotes.
- **Chat** is faked with a chat line (`<Name> text`): Carpet bots can't chat themselves.

## Next steps

1. More helpers as scenes need them: mining and building, elytra glides, item use.
2. Custom skins (MineSkin) if real-account skins turn out to be limiting.
