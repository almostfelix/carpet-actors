# Carpet Actors

**Minecraft fake players that move like real people.**

You say where an actor goes and what they look at. They do it the way people do: turn their heads in
short strokes, set off a moment late, strafe, hop, and look around and fidget while they wait. The head
movements and strafe presses are [recorded from real players](human/README.md); the rest is programmed
and timed to match them.

![Steve and Alex crouch to say hi, then run round the house](docs/demo.webp)

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)
![Minecraft 26.1](https://img.shields.io/badge/Minecraft-26.1.x-62B47A)
![Needs Carpet](https://img.shields.io/badge/needs-Carpet_26.1-orange)

- **They find their own way:** around obstacles, up steps and stairs, through doors and gates.
- **They hang out:** glance at each other, step about, scroll through the hotbar, type before they talk.
- **Takes:** the same take number repeats a performance exactly, another number gives a new one.
- **Measured, not guessed:** a [detector](human/README.md#check-the-actors) scores them against real players.
  They are much harder to spot than smooth-turning bots, but [not perfect doubles](FINDINGS.md).

It is a script for [Carpet](https://github.com/gnembon/fabric-carpet), not a mod of its own. The actors are
Carpet's fake players, so they are real players to the server and look like it to everyone who joins. Use
them for videos and cinematics, to test a server or a map, or to fill a world with some life.

## Quick start

1. Install [Carpet](https://modrinth.com/mod/carpet) for your Minecraft version (26.1 works with Minecraft
   26.1–26.1.2), in singleplayer or on the server. You need cheats or operator rights.
2. Copy everything in `scarpet/` (`stage.sc` **and** the folder `stage.data`) to `<world>/scripts/` and run
   `/script load stage`. (Apps in `scripts/` load automatically the next time the world opens.)
3. Spawn two actors and give them something to do:

   ```
   /player Alex spawn
   /player Steve spawn
   /stage walk_to Alex ~20 ~ ~5 sprint
   /stage follow Steve Alex 2.5
   ```

### The demo scene

The scene in the clip needs a **superflat** world (ground at y=-60) and builds its set around 0 0.

1. Copy `datapack/` to `<world>/datapacks/stage_demo/` and run `/reload`.
2. `/function scene:start`. It runs for 21 s.

## Film them

Any way of recording Minecraft works, since the actors are ordinary players in the world. Many people film
from spectator mode (`/gamemode spectator`) so they aren't in the shot.

With [Replay Mod](https://www.replaymod.com/) you can choose the camera afterwards: record while the actors
play, then leave the world to save the replay. [Replay MCP](https://github.com/almostfelix/replay-mcp) lets
Claude do the camera work: "open the newest replay, follow Alex from 0:03 to 0:08".

## What is in here

```
scarpet/stage.sc     the app: walk_to, turn_to, face, follow, idle, gesture, type, say, poi, stop, take
scarpet/stage.data/  the recorded movements it plays from
datapack/            the demo scene as a datapack: scene:start schedules the beats
human/               where the movements come from, and how to check the actors against real players
FINDINGS.md          how well it works, in numbers
```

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

The app's own commands (`stage.sc`). Each actor runs one action at a time; a new one replaces the
current one, and when one ends the actor idles. Two exceptions make cues easier to time: `turn_to`,
`face`, `idle` and `type` wait until a `walk_to` has arrived, and any action waits for an actor that
is still spawning (up to 10 s).

| In chat / command blocks | In datapack functions | What it does |
|---|---|---|
| `/stage walk_to <actor> <x y z> [walk\|sprint\|sneak]` | `script in stage run walk_to('Steve', [x, y, z], 'walk')` | Go to a point, usually to within 0.4 blocks. Finds the way around obstacles, up steps and stairs, and through doors and gates. Logs the arrival (`[stage] ... arrived`). |
| `/stage turn_to <actor> <x y z> <ticks>` | `script in stage run turn_to('Steve', [x, y, z], 20)` | Look at a point within that time, then keep looking there. |
| `/stage face <actor> <other> <ticks>` | `script in stage run face('Steve', 'Alex', 15)` | Look at another player or a point of interest within that time, then hang out there. |
| `/stage follow <actor> <other> <distance>` | `script in stage run follow('Alex', 'Steve', 2.5)` | Go the way they went, about `distance` blocks behind, looking at them; sprint to catch up. Runs until the next action. |
| `/stage idle <actor>` | `script in stage run idle('Steve')` | Hang out: look around, step about, fidget, scroll through the hotbar. |
| `/stage gesture <actor> <crouch\|jump\|nod\|shake\|punch>` | `script in stage run gesture('Steve', 'nod')` | One gesture, on top of whatever they are doing. |
| `/stage type <actor> <text>` | `script in stage run type_line('Steve', 'hi!')` | Stand still for as long as typing takes (about 7 characters a second), then say it. |
| `/stage say <actor> <text>` | `script in stage run say('Steve', 'hi!')` | Chat line `<Steve> hi!` to every real player at once (so it shows up in recordings). |
| `/stage stop <actor>` | `script in stage run stop('Steve')` | Cancel everything, release all keys and stand frozen. |
| `/stage take <number>` | `script in stage run take(1)` | Which performance to give: the same number repeats it, another number gives a new one. |
| `/stage poi <name> <x y z> [size]` | `script in stage run add_poi('house', [x, y, z], 3)` | Something worth looking at: its middle, and how many blocks it reaches from there (default 1). Actors who see it look at it by themselves while they hang out and glance at it in passing. |
| `/stage forget <name>` | `script in stage run forget('house')` | No longer worth looking at. |
| `/stage status` | `script in stage run status()` | List running actions and points of interest. |

**Why datapacks use `/script in stage run`:** function files are compiled when the datapack
loads, before the app has added `/stage`, so a function that contains `/stage ...` fails to load.
`/script` is a built-in Carpet command and takes the rest of the line as text, so it always
compiles. In chat, `/stage` works normally.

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
- One `walk_to` is enough to get somewhere; actors find the way. Give waypoints only where the
  camera needs a certain path. Walking covers 4.3 blocks/s, sprinting 5.6 blocks/s. Like people,
  actors take a bit longer than that: plan about 15% more, and up to half more with bad luck.
- The height of a target counts, so upstairs and downstairs are different places.
- Start with `take(1)`. If you don't like how someone moved, try `take(2)`: same beats, new
  performance, and calmer or more restless actors. The one you like repeats exactly as long as the
  world and the beats stay the same.
  (`place feature` trees grow differently every time: keep them out of the actors' way.)
- On ways shorter than 24 blocks, and when they follow somebody, actors keep their mind on it; on longer
  ones they look around and drift a little. After a `face` or `turn_to` they stay with what they look at;
  after `face` they get restless again about ten seconds later.
- Between beats, let them idle instead of calling `stop`, which freezes them. Leave a second or two
  after an arrival before the next cue; people don't react at once.
- Tell them what is worth looking at with `add_poi`: a build, a view, a chest. They notice things up to
  8 blocks away, plus 8 for every block of size, and not through walls. For a cue, use
  `face('Alex', 'house', 20)`. Points of interest stay until you `forget` them or reload the app.
- Give them things: armor, an off-hand item, two or three stacks in the hotbar (see
  `gear.mcfunction`). Bare actors look like bots, and idling ones scroll through what they carry.
- Write chat like players do ("ty! took me all week") and have them `type` it.
- Filming with Replay Mod? Press its marker key at the beats, so you find them again in the replay.
- After editing functions run `/reload`, then `/function scene:start` again. Remove old actors
  first with `/player <name> kill`.

## Limits

- **Skins come from real accounts only.** A fake player called `Steve` shows the real account
  "Steve"'s skin (and cape), not the default Steve skin. Names that are not Mojang accounts spawn
  as offline players with a default skin. Custom skins need a real account wearing that skin.
- **Routes.** Actors climb steps of one block, drop down up to three, open wooden and copper doors
  and gates, and swim ashore when they fall in. They don't climb ladders, cross water, jump over
  gaps or use iron doors. Where no way leads, they go as near as they get and the log says so.
- **Marks are not exact.** They stop like people do: usually within 0.4 blocks. An idling actor
  steps about and can end up a block from where they arrived.
- **Not perfect doubles.** A classifier can still often tell them from people after watching them
  run for three seconds; see [FINDINGS.md](FINDINGS.md#do-they-move-like-players).
- One action per actor at a time; overworld only; Carpet must be installed on the server or in
  singleplayer.

The numbers that shape all this (how fast they let go of the keys, how often they glance at
someone, how far they lean) are at the top of [`stage.sc`](scarpet/stage.sc) with a comment each.

## License

[GPL-3.0-or-later](LICENSE). The motion library `human.json` is made from recordings that OpenAI released
with [Video PreTraining](https://github.com/openai/Video-Pre-Training); its MIT
[license text](scarpet/stage.data/human.LICENSE.txt) sits next to it. Not affiliated with Carpet, OpenAI or
Mojang.
