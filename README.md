# Stage: choreograph scenes for Replay Mod with Carpet fake players

Replay Mod records what happens in the world; it cannot change it afterwards. To get a scene
with several "players" doing things on cue, the actors must act **while** you record. `stage/`
does that with [Carpet](https://github.com/gnembon/fabric-carpet)'s fake players. They are real
server players, so Replay Mod records them like anyone else, and replay-mcp can then film the
replay (find the actors, follow them by name, orbit, render).

```
stage/
  scarpet/stage.sc   Scarpet app: walk_to, turn_to, face, follow, stop, say
  datapack/          a scene as a datapack: scene:start schedules the beats (demo: "meet at the base")
  FINDINGS.md        what the first spike showed
```

Carpet is a dev/runtime tool for staging only. The Replay MCP mod never depends on it.

## Stage a scene by hand

1. Install [Carpet](https://modrinth.com/mod/carpet) for your Minecraft version (26.1 works with
   Minecraft 26.1–26.1.2) next to Fabric API, Replay Mod and Replay MCP. In this repo's dev
   client (`cd mod && ./gradlew runClient`) it is already there.
2. Create a world with cheats on. The demo scene expects a **superflat** world (ground at y=-60)
   and builds its set around 0 0.
3. Copy `scarpet/stage.sc` to `<world>/scripts/stage.sc` and run `/script load stage`.
   (Apps in `scripts/` load automatically the next time the world opens.)
4. Copy `datapack/` to `<world>/datapacks/stage_demo/` and run `/reload`.
5. Get your camera ready: Replay Mod starts recording when the world opens (or use its record
   button). Many people film from spectator mode (`/gamemode spectator`) so they aren't in the shot.
6. `/function scene:start`. The demo runs for about 15 s.
7. Leave the world; Replay Mod saves the `.mcpr`. Open it with replay-mcp:
   "list my replays, open the newest, follow Alex from 0:03 to 0:08".

`./gradlew runStagedSceneGameTest` (in `mod/`) does all of this automatically and saves
`mod/build/fixtures/staged.mcpr`, screenshots and control measurements in `mod/build/staged/`.
`npm run test:e2e:staged` (in `server/`) then films it through the MCP server; see
`server/test/e2e/staged/staged.e2e.ts`.

## Command reference

Carpet's own `/player` command (verified against Carpet 26.1's `PlayerCommand.java`):

| Command | What it does |
|---|---|
| `/player <name> spawn at <x y z> facing <yaw> <pitch> in <dimension> in <gamemode>` | Spawn an actor. Spawning is asynchronous: the profile and skin are fetched from Mojang first (usually under a second). Integer x/z are block centres. |
| `/player <name> move forward\|backward\|left\|right`, `/player <name> move` | Hold or release movement keys (`move` alone also releases sprint and sneak). |
| `/player <name> sprint\|unsprint\|sneak\|unsneak` | Gait. |
| `/player <name> jump [once\|continuous\|interval <ticks>]` | Jump (`once` only works on the ground). |
| `/player <name> use\|attack [once\|continuous\|interval <ticks>]` | Right/left click. |
| `/player <name> look at <x y z>`, `/player <name> turn left\|right\|back`, `/player <name> hotbar <1-9>` | Instant look, turn, held item. |
| `/player <name> mount [anything]`, `dismount`, `stop`, `kill` | Ride, release everything, remove. |

The stage helpers (`stage.sc`). Each actor runs one action at a time; a new one replaces the
current one. An action on an actor that is still spawning waits for it (up to 10 s).

| In chat / command blocks | In datapack functions | What it does |
|---|---|---|
| `/stage walk_to <actor> <x y z> [walk\|sprint\|sneak]` | `script in stage run walk_to('Steve', [x, y, z], 'walk')` | Walk to a point. Steers every tick (smooth yaw), jumps 1-block steps, slows from sprint near the end, stops within ~0.6 blocks. Logs the arrival error to the server log (`[stage] ... arrived`). |
| `/stage turn_to <actor> <x y z> <ticks>` | `script in stage run turn_to('Steve', [x, y, z], 20)` | Smooth (ease in/out) turn to look at a point. |
| `/stage face <actor> <other> <ticks>` | `script in stage run face('Steve', 'Alex', 15)` | Smooth turn to look at another player's eyes (tracks them while turning). |
| `/stage follow <actor> <other> <distance>` | `script in stage run follow('Alex', 'Steve', 2.5)` | Keep about `distance` blocks behind; sprints to catch up. Runs until `stop`. |
| `/stage stop <actor>` | `script in stage run stop('Steve')` | Cancel the action and release all keys. |
| `/stage say <actor> <text>` | `script in stage run say('Steve', 'Hi!')` | Chat line `<Steve> Hi!` to every real player (it ends up in the recording). |
| `/stage status` | `script in stage run status()` | List running actions. |

**Why datapacks use `/script in stage run`:** function files are compiled when the datapack
loads, before the Scarpet app has registered `/stage`, so a function containing `/stage ...`
fails to load (that is what Carpet's source implies: `/reload` parses functions before it
re-adds app commands; not yet seen in a take). `/script` is a built-in Carpet command and takes the rest of the line as text, so
it always compiles. In chat, `/stage` works normally.

## Writing a scene (for people and for Claude Code)

A scene is a datapack. Claude Code can write these files directly:

```
<world>/datapacks/<scene>/
  pack.mcmeta                          {"pack": {"description": "...", "min_format": 101, "max_format": [101, 1]}}
  data/scene/function/start.mcfunction the timeline: build the set, spawn actors, schedule beats
  data/scene/function/<beat>.mcfunction one function per beat
```

- `pack.mcmeta`: Minecraft 26.1.2 has data pack format **101.1** (from the game jar's
  `version.json`), and since 1.21.9 packs give `min_format` / `max_format` instead of `pack_format`.
- Time beats from `start.mcfunction` with `schedule function scene:<beat> <ticks>t` (20 ticks =
  1 s). Keep every delay in that one file so a take is re-timed in one place.
- Spawn the actors first and give them about 2 s before their first action (skin and profile
  fetch, and it lets the replay show them standing).
- Actor names are real Minecraft accounts: the actor gets that account's skin. Pick names whose
  skins you want (see Limits).
- Use `walk_to` with waypoints for paths that turn: schedule several `walk_to` calls, or call the
  next one from a later beat. Walking covers ~4.3 blocks/s, sprinting ~5.6 blocks/s. Plan beat
  times with that and some slack.
- Add Replay Mod markers at beats (Replay Mod's marker key while recording) so replay-mcp's
  `find_locations` can find them, e.g. "arrive".
- After editing functions run `/reload`, then `/function scene:start` again. Remove old actors
  first with `/player <name> kill`.

## Limits

- **Skins come from real accounts only.** A fake player called `Steve` shows the real account
  "Steve"'s skin (and cape), not the default Steve skin. Names that are not Mojang accounts spawn
  as offline players with a default skin. Custom skins need a real account wearing that skin.
- **No pathfinding.** `walk_to` drives in a straight line to the point and only handles 1-block
  steps. Walls, holes, water and doors need waypoints (several `walk_to` calls).
- **Takes vary slightly.** Movement is real physics: positions and arrival times can differ by a
  few tenths of a block or a few ticks between takes. Re-record if a take is off.
- One action per actor at a time; overworld only; Carpet must be installed on the server or
  singleplayer world that records.
