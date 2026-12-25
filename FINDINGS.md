# Staging: findings

**Verdict: Carpet works for staging, and its fake players can be made to move much like people.** They
walk, run, look around, open doors and wait like players do, stop within half a block of their marks,
and repeat a performance exactly. Replay Mod records them, and replay-mcp finds them in the replay and
films them. No custom actor mod is needed.

Measured 2026-12-24 on Minecraft 26.1.2 with Carpet `26.1` (`fabric-carpet-26.1+v260402`) and Replay
Mod 2.6.28. The demo scene is measured by `./gradlew runStagedSceneGameTest` (`mod/build/staged/`), the
comparison with players by [`human/detect.py`](human/detect.py). The larger runs used throwaway scripts
on a headless server, which are not in this repo.

## Do they move like players?

A classifier (random forest) watches three seconds of somebody travelling over open, flat ground and
says whether it was a player or an actor. A score of 0.5 means it cannot tell, 1.0 that it always can.
It sees what another player's client gets: every second tick, angles in steps of 1/256 turn,
positions in steps of 1/4096 block. In brackets: how far chance could have moved the score.

| Actors compared with | First version (smooth turns, straight lines) | Now |
|---|---|---|
| the people their movements come from, in other sessions | 1.00 | **0.78** (0.70–0.85) |
| people the motion library does not know | 1.00 | **0.88** (0.81–0.95) |

People are not all alike either: those two groups of players score 0.77 (0.65–0.87) against each other.
So actors are far harder to spot than they were, but not indistinguishable from people. They stand out
more in the middle of a run (0.84) than in the last 8 blocks before their mark (0.73).

| Three seconds of travelling, on average | The same people | Other people | Actors |
|---|---|---|---|
| Mouse strokes | 4.6 | 2.4 | 4.7 |
| Length of a stroke | 6.8 ticks | 10.1 ticks | 5.5 ticks |
| Rest between strokes | 9.1 ticks | 29.6 ticks | 9.3 ticks |

What still gives them away is that they are all the same type. How far someone turns in three seconds
of running (the median per person) goes from 0° to 170° among the players; the 28 actors measured all
lie between 19° and 46°.

The comparison uses 123 windows from 33 recordings of the same people and 85 windows from 15 recordings
of others. It says nothing about standing around, gestures, doors or rough ground. Those are timed after
the recordings where they show such a thing, and otherwise judged by eye.

## Do they get there?

In the demo scene, recorded in the real game (from the server log):

| | Steve (walk, over a bump) | Alex (sprint) | Alex round the house |
|---|---|---|---|
| Distance off the mark | 0.10 blocks | 0.18 blocks | 0.33 blocks |
| Time until they stand still | 5.2 s | 3.8 s | 5.0 s |

- **Flat ground, 247 random errands:** the way is 5% longer than a straight line (13% in the worst
  tenth) and takes 15% longer than sprinting it would (45% in the worst tenth).
- **Obstacle course:** a wall, a house, berry bushes, a terrace, a pit, a fence, a pond and a dead end
  are all solved without anyone getting hurt. For a sealed room they stop in front of it and log it.
- **Generated hills with trees and ponds:** 151 of 160 errands on four maps arrived in time. The other
  nine were to or from an island, or still on a long way round.
- **Doors and floors:** closed and open doors, fence gates, stairs up and down, narrow ridges and
  one-block ledges work. Iron doors stay closed.

## Takes and server load

- Twelve takes of the demo scene: everyone arrives every time, at most 0.36 blocks off.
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

## In the replay (replay-mcp)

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

1. A temperament for each actor: one hardly touches the mouse, another never holds it still.
2. More helpers as scenes need them: mining and building, elytra glides, item use.
3. Add a `run_command` tool to replay-mcp (opt-in only), so Claude can start a take itself instead
   of the user typing `/function scene:start`.
4. Custom skins (MineSkin) if real-account skins turn out to be limiting.
