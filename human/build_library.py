"""Builds the motion library that the actors in stage.sc play from.

    python build_library.py clips/library ../scarpet/stage.data/human.json

Real players move the mouse in short strokes and hold still in between. The library is a collection
of such strokes, each with the rest that followed it:

    travel  while walking or running forward:
            [degrees off the goal, pitch, turn per tick, tilt per tick, ticks of rest,
             presses of A, presses of D (start tick, length), blocks drifted sideways]
    idle    while standing around: [pitch, turn per tick, tilt per tick, ticks of rest]
    flicks  the course of quick, straight strokes, used to look at something on purpose:
            [degrees, progress along the line per tick, detour across it per tick], in 1/1000 of the size

Turns and tilts are whole mouse steps of `unit` degrees.
"""
import json
import sys
from pathlib import Path

import numpy as np

import recordings
from recordings import BACK, FORWARD, JUMP, LEFT, RIGHT, runs, wrap

UNIT = 0.15  # degrees the view moves per mouse step at the default sensitivity
SHORTEST_REST = 3  # ticks without movement that end a stroke
LONGEST_STROKE, LONGEST_REST = 45, 60
FLICK_SIZES = (1.5, 4, 9, 18, 35, 60, 100, 190)  # degrees
FLICKS_PER_SIZE = 45  # the same number for each size, so that big turns are not outnumbered
# How much one recording may add, so that no player dominates.
LEVEL_PER_CLIP, HILLY_PER_CLIP, IDLE_PER_CLIP = 40, 4, 14


def strokes(clip, start, end):
    """The strokes within a stretch of a recording, as (first tick, first tick of rest, ticks of rest)."""
    moving = (clip.turn[start:end] != 0) | (clip.tilt[start:end] != 0)
    rests = runs(~moving, SHORTEST_REST)
    for (_, begin), (rest, rest_end) in zip(rests[:-1], rests[1:]):
        turn, tilt = clip.turn[start + begin:start + rest], clip.tilt[start + begin:start + rest]
        if len(turn) <= LONGEST_STROKE and rest_end - rest <= LONGEST_REST and np.hypot(turn, tilt).sum() >= .1:
            yield start + begin, start + rest, rest_end - rest


def flick(turn, tilt):
    """The course of a quick, straight stroke as (size, along, across), or None for any other stroke."""
    right, down = turn.sum(), tilt.sum()
    size = np.hypot(right, down)
    if size < FLICK_SIZES[0] or size / np.hypot(turn, tilt).sum() <= .8 or len(turn) > 16:
        return None
    right, down = right / size, down / size
    return size, (turn * right + tilt * down) / size, (-turn * down + tilt * right) / size


def travel(clip, start, end, first, rest, ticks):
    """A stroke made on the way somewhere, and whether the ground around it was level; None if unusable."""
    before, after = first - 1, rest + ticks
    height = clip.y[before:after]
    if abs(height[-1] - height[0]) > .6 or np.ptp(height) > 1.4:
        return None
    around = clip.y[max(start, before - 29):min(end, after + 30)]
    # Nobody wrote down where the players were heading. Where they were two seconds later comes close.
    later = min(before + 41, end - 1)
    goal_x, goal_z = clip.x[later] - clip.x[before], clip.z[later] - clip.z[before]
    if np.hypot(goal_x, goal_z) < 2.5:
        return None
    off = float(wrap(clip.yaw[before] - np.degrees(np.arctan2(-goal_x, goal_z))))
    if max(abs(off), abs(off + clip.turn[first:rest].sum())) > 70:
        return None
    moved_x, moved_z = clip.x[after - 1] - clip.x[before], clip.z[after - 1] - clip.z[before]
    drift = (moved_x * goal_z - moved_z * goal_x) / np.hypot(goal_x, goal_z)
    keys = clip.keys[first:after]
    return [round(off, 1), round(float(clip.pitch[before]), 1), steps(clip.turn[first:rest]), steps(clip.tilt[first:rest]),
            ticks, presses(keys, LEFT), presses(keys, RIGHT), round(abs(float(drift)), 1)], bool(np.ptp(around) < .3)


def steps(degrees):
    """Changes per tick in whole mouse steps, rounded so that the total stays right."""
    return np.diff(np.round(np.cumsum(degrees) / UNIT), prepend=0).astype(int).tolist()


def thousandths(shares):
    return np.diff(np.round(np.cumsum(shares) * 1000), prepend=0).astype(int).tolist()


def presses(keys, key):
    return [[start, end - start] for start, end in runs((keys & key) > 0, 1)]


def main():
    clips, target = sys.argv[1:]
    rng = np.random.default_rng(7)
    travels, idles, flicks = [], [], []
    for clip in recordings.load(clips):
        held = lambda keys: (clip.keys & keys) > 0
        travelling = clip.free & held(FORWARD) & ~held(BACK) & (clip.speed > .12) & (clip.speed < .8)
        standing = clip.free & ~held(FORWARD | LEFT | BACK | RIGHT | JUMP) & (clip.speed < .02)
        on_the_way, waiting = [], []
        for stretches, going in ((runs(travelling, 50), True), (runs(standing, 16), False)):
            for start, end in stretches:
                for first, rest, ticks in strokes(clip, start, end):
                    turn, tilt, pitch = clip.turn[first:rest], clip.tilt[first:rest], clip.pitch[first - 1]
                    flicks.append(flick(turn, tilt))
                    if not -30 < pitch < 55:
                        continue
                    if going:
                        on_the_way.append(travel(clip, start, end, first, rest, ticks))
                    else:
                        waiting.append([round(float(pitch)), steps(turn), steps(tilt), ticks])
        on_the_way = [stroke for stroke in on_the_way if stroke]
        rng.shuffle(on_the_way)
        rng.shuffle(waiting)
        travels += [stroke for stroke, level in on_the_way if level][:LEVEL_PER_CLIP]
        travels += [stroke for stroke, level in on_the_way if not level][:HILLY_PER_CLIP]
        idles += waiting[:IDLE_PER_CLIP]

    flicks, chosen = [f for f in flicks if f], []
    for smallest, largest in zip(FLICK_SIZES, FLICK_SIZES[1:]):
        fitting = [f for f in flicks if smallest <= f[0] < largest]
        chosen += [fitting[i] for i in rng.permutation(len(fitting))[:FLICKS_PER_SIZE]]
    chosen.sort(key=lambda f: f[0])

    library = {
        "source": "OpenAI Video PreTraining contractor recordings, https://github.com/openai/Video-Pre-Training",
        "license": "MIT, Copyright (c) 2022 OpenAI",
        "unit": UNIT,
        "travel": travels,
        "idle": idles,
        "flicks": [[round(float(size), 1), thousandths(along), thousandths(across)] for size, along, across in chosen],
    }
    Path(target).write_text(json.dumps(library, separators=(",", ":")), newline="\n")
    print(f"{len(travels)} strokes on the way, {len(idles)} standing around, {len(chosen)} flicks")


if __name__ == "__main__":
    main()
