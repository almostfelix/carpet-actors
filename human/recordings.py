"""Loads the recordings of real players that download.py saved. One row is one game tick."""
from pathlib import Path
from types import SimpleNamespace

import numpy as np

COLUMNS = ("time", "yaw", "pitch", "x", "y", "z", "keys", "buttons", "menu")
KEYS = ("w", "a", "s", "d", "space", "left.shift", "left.control")
FORWARD, LEFT, BACK, RIGHT, JUMP, SNEAK, SPRINT = (1 << i for i in range(len(KEYS)))
TICK = 50  # milliseconds


def load(folder):
    """Every recording in the folder, as arrays by column name plus the change per tick.

    Leaves out recordings that did not run at 20 ticks per second.
    """
    for file in sorted(Path(folder).glob("*.npz"), key=lambda f: f.name):
        clip = SimpleNamespace(**dict(zip(COLUMNS, np.load(file)["ticks"].T)))
        clip.keys = clip.keys.astype(int)
        clip.lasted = per_tick(clip.time)
        if abs(np.median(clip.lasted[1:]) - TICK) > 3:
            continue
        clip.turn, clip.tilt = per_tick(clip.yaw), per_tick(clip.pitch)
        clip.speed = np.hypot(per_tick(clip.x), per_tick(clip.z))
        # Ticks of plain play: no menu open, no lag, no sudden jump of the view, no mouse button held.
        clip.free = (clip.menu == 0) & (clip.lasted < 90) & (np.abs(clip.turn) < 90) & (clip.buttons == 0)
        yield clip


def per_tick(values):
    return np.diff(values, prepend=values[0])


def runs(mask, shortest):
    """(start, end) of every stretch where the mask holds for at least that many ticks."""
    edges = np.diff(np.concatenate([[0], mask.astype(int), [0]]))
    return [(int(a), int(b)) for a, b in zip(np.where(edges == 1)[0], np.where(edges == -1)[0]) if b - a >= shortest]


def wrap(angle):
    """The same direction between -180 and 180 degrees."""
    return (angle + 180.0) % 360.0 - 180.0
