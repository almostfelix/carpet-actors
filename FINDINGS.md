# Staging spike: findings (preliminary)

Status: **one take recorded, with a steering bug that has since been fixed but not re-run.**
Game testing was paused at the user's request, so the numbers below come from that first take
(`./gradlew runStagedSceneGameTest`, files in `mod/build/staged/` and
`mod/build/fixtures/staged.mcpr`). The staged-scene e2e (`npm run test:e2e:staged`) has not run yet.

## What worked (first take)

- **Carpet in the dev runtime.** `maven.modrinth:carpet:26.1` (`fabric-carpet-26.1+v260402`)
  resolves from the Modrinth Maven, loads next to Replay Mod and Replay MCP, and is only on the
  runtime classpath (not compile, not in the jar).
- **Install + load in a fresh world.** Copy `stage.sc` into `<world>/scripts`, `/script load stage`,
  copy the datapack into `<world>/datapacks`, `/reload`. The datapack (min/max format 101 / 101.1)
  loaded: `scene:start` and the scheduled beats ran. The app reloaded with `/reload` and
  `/stage` was registered afterwards (`stage_command_after_reload: true`).
- **Actors spawn from a function** (`/player Steve spawn at ... in survival`), both within ~4 ticks
  of `scene:start` (profile fetch from Mojang).
- **Skins: real account skins, signed.** Server profiles had `textures`. The client loaded
  downloaded skins with `secure=true`: Steve uses the real "Steve" account's skin (wide model,
  **with a cape**), Alex the real "Alex" account's skin (slim). Neither is the default Steve/Alex
  skin. This worked in the offline dev client (username Player0).
- **Fake chat.** `say` lines (`<Steve> Nice base, Alex!`) showed in chat and so go into the recording.
- **Jump on cue.** `/player Alex jump` lifted Alex 1.25 blocks.
- Replay Mod recorded the take with the markers, and the gametest saved it.

## What failed (first take) and the fix

Neither actor reached its mark: Steve ended 6.5 blocks off after drifting up to 5.3 blocks
sideways; Alex hardly moved (0.6 blocks). The track (`track.csv`) shows why: right after each
`/player <name> look <yaw> <pitch>` call the actor's yaw was close to the *previous pitch*, and
after `face` it was exactly 0. In Carpet 26.1, `look <rotation>` seems to apply the angles swapped
(the `spawn ... facing` path reads the same argument type the other way round). So the
closed-loop steering never turned towards the target.

Fix (in `stage.sc`, **untested**): turn with `/player <name> look at <x y z>` towards a point
10 blocks along the wanted yaw/pitch. That uses vanilla `lookAt` and can't be misread.
Because nobody got there, the take also didn't test the 1-block step, arrival accuracy, `face`
or `turn_to`.

## Not measured yet

- Arrival accuracy (target: within 0.6 blocks; the predictive stop aims for ~0.25), time to
  arrive, smoothness of turns, jump-on-step reliability: need a new take. The gametest writes them
  to `mod/build/staged/metrics.json` (`arrival_error_blocks`, `walk_seconds`,
  `max_sideways_deviation`, `max_y_above_ground`).
- Whether head yaw follows body yaw on clients (the helper also sets `head_yaw`).
- Whether a function containing `/stage ...` fails to load, as Carpet's source suggests (the demo
  uses `/script in stage run ...` to avoid it).
- The replay side: `find_locations` listing both actors, the follow shot of Alex, the orbit, the
  render. The screenshots from the first take show the set and chat but no actors at the base,
  because they never arrived.

## Next steps

1. Re-run `./gradlew runStagedSceneGameTest`, read `metrics.json`, look at the screenshots, and
   tune the `global_*` constants in `stage.sc` if needed.
2. `./gradlew runE2eClient` + `npm run test:e2e:staged`, then look at the contact sheets.
3. Then fill in this file with the control numbers and the replay results.
