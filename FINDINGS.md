# Staging spike: findings

**Verdict: Carpet works for staging.** Two Carpet bots with real skins walked, sprinted and
jumped to their marks precisely. Replay Mod recorded them, and replay-mcp found them in the replay
and rendered a follow shot. No custom actor mod is needed.

Verified 2026-12-22 on Minecraft 26.1.2 with Carpet `26.1` (`fabric-carpet-26.1+v260402`) and
Replay Mod 2.6.28:
- `./gradlew runStagedSceneGameTest` writes `mod/build/staged/metrics.json`, `track.csv`, the
  screenshots and `mod/build/fixtures/staged.mcpr`.
- `./gradlew runE2eClient` + `npm run test:e2e:staged` writes `server/e2e-output/staged-*.jpg`
  and a rendered mp4.

## Control quality (second take, after the steering fix)

| | Steve (walk, over a 1-block step) | Alex (sprint) |
|---|---|---|
| Distance to mark | 15.6 blocks | 15.8 blocks |
| Arrival error | **0.22 blocks** | **0.17 blocks** |
| Time to arrive | 3.85 s | 3.0 s |
| Path vs straight line | 15.39 / 15.60 blocks | 15.60 / 15.77 blocks |
| Max sideways drift | 0.003 blocks | 0.016 blocks |
| Highest point above ground | 1.25 blocks (jumped the step) | 1.25 blocks (scripted jump) |

- **Steering:** `walk_to` re-aims every tick, so routes are straight and stops are accurate to a
  fifth of a block.
- **Steps:** the automatic jump climbed the 1-block step on the way.
- **Heads:** head yaw matches body yaw at the end of each walk (`final_head_yaw == final_yaw`).
- **Spawning:** both actors spawn about 7 ticks after `scene:start` (profile lookup with Mojang).

## Skins

These are the real Mojang skins of the account with each name, signed (`secure=true`), and they
also load in the offline dev client:
- Steve: wide model with a cape
- Alex: slim model

They show live and in the replay. Custom skins from a PNG are not possible this way (see "Limits").

## In the replay (replay-mcp)

- `find_locations` lists both actors by name, so follow shots use names (`"Alex"`). `"me"` is
  ambiguous with several players, and the tools say so.
- The follow shot of Alex stays behind her the whole way. Steve is visible jumping onto the step,
  and his cape moves. The orbit of the base shows both actors talking at it.
- The 640×360 follow-shot render works.

## Bugs found and fixed during the spike

1. **Swapped angles:** in Carpet 26.1, `/player <name> look <yaw> <pitch>` applied the angles
   swapped, so the first take's actors never turned towards their target. `stage.sc` now aims with
   `look at <x y z>` at a point 10 blocks along the wanted direction.
2. **Pause menu in previews:** screenshots taken while the Minecraft window was in the background
   showed the pause menu over every frame. This was fixed in the replay-mcp mod (it matters for
   every user, not only staging).
3. **Self-test race:** `render.cancel` raced a fast render. Fixed.

## Limits

- **Skins** come only from real accounts (whatever skin that name has today). A custom skin
  needs signed textures (e.g. through MineSkin) and a small mod. That's a later add-on.
- **Movement** is straight lines and waypoints only, with no pathfinding around obstacles.
- **Takes** are nearly, not exactly, identical. Physics and profile lookup timing vary a little
  (a few ticks).
- **Chat** is faked with `/tellraw` (`<Name> text`): Carpet bots can't chat themselves.
- **Unverified:** whether a datapack function containing `/stage …` fails to load, as Carpet's
  source suggests. The demo uses `/script in stage run …`, which works.

## Next steps

1. Calmer default shots for staged scenes. The e2e orbit spins 360° in 6 s, which is fine for a
   test but too fast for a real video.
2. More helpers as scenes need them: `follow` and formation walking, elytra glides, item use.
3. Add a `run_command` tool to replay-mcp (opt-in only), so Claude can start a take itself instead
   of the user typing `/function scene:start`.
4. Custom skins (MineSkin) if real-account skins turn out to be limiting.
