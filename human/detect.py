"""Measures how well a classifier can tell actors from real players by the way they travel.

    python detect.py clips/held_out tracks.csv [more.csv ...]
    python detect.py clips/held_out clips/strangers

Prints the area under the ROC curve: 0.5 means the classifier cannot tell them apart, 1.0 that it
always can. The range behind it is how far chance could have moved it. "file" judges the tracks as
they are, "viewer" only what another player's client gets to see: every second tick, angles in steps
of 1/256 turn, positions in steps of 1/4096 block. Don't use the recordings that the actors' movements
were taken from.

People differ, too. The second form compares two groups of players with each other, which shows how
low a score can be expected to get.

A track file has one row per actor and tick with at least the columns actor, x, y, z, yaw and pitch,
with positions, angles in degrees and 20 ticks a second. With the columns goal_x and goal_z it also judges the
middle of a run and the last blocks before the goal separately. Actors and players are compared over
3 seconds on foot, forward on open, flat ground, so record a few dozen runs in a superflat world.
"""
import csv
import sys
from pathlib import Path

import numpy as np
from sklearn.ensemble import RandomForestClassifier
from sklearn.metrics import roc_auc_score
from sklearn.model_selection import StratifiedGroupKFold

import recordings
from recordings import BACK, FORWARD, runs, wrap

WINDOW = 60  # ticks
WINDOWS_PER_CLIP = 8
NEAR = 8  # blocks from the goal that count as arriving


def features(x, y, z, yaw, pitch, viewer):
    """What the classifier gets to see of three seconds of movement."""
    yaw = np.unwrap(yaw, period=360)
    # Recordings store positions more exactly than track files or packets do: that must not be a tell.
    place = 1 / 4096 if viewer else 1e-4
    x, z = np.round(x / place) * place, np.round(z / place) * place
    if viewer:
        step = 360 / 256
        x, z, yaw, pitch = x[::2], z[::2], np.round(yaw[::2] / step) * step, np.round(pitch[::2] / step) * step
    turn, tilt = np.diff(yaw), np.diff(pitch)
    speed = np.hypot(np.diff(x), np.diff(z))
    course = np.unwrap(np.degrees(np.arctan2(-np.diff(x), np.diff(z))), period=360)
    off_course = wrap(yaw[1:] - course)
    curve = np.abs(wrap(np.diff(course)))
    view = np.hypot(turn, tilt)
    moving = view > 1e-3
    strokes = [end - start for start, end in runs(moving, 1)]
    rests = [end - start for start, end in runs(~moving, 1)]
    return [
        # rhythm of the mouse
        moving.mean(), len(strokes), max(rests, default=0), max(strokes, default=0), np.mean(strokes) if strokes else 0,
        # speed of the view
        *np.percentile(view, (50, 75, 90, 97)), view.max(), view.std(), memory(turn), memory(view),
        np.abs(np.diff(view)).mean(), np.abs(np.diff(view)).max(),
        # where the player looks
        *np.percentile(off_course, (10, 50, 90)), np.abs(off_course).mean(), off_course.std(),
        pitch.mean(), pitch.std(), np.ptp(pitch), np.ptp(yaw), np.abs(tilt).sum(), np.abs(turn).sum(),
        (np.abs(tilt) < 1e-3)[moving].mean() if moving.any() else 0,
        # how the player moves
        round(speed.std() / speed.mean(), 2), round(speed.min() / np.median(speed), 1),
        round(speed.max() / np.median(speed), 1), round(np.abs(np.diff(speed)).mean() / speed.mean(), 2),
        *np.percentile(curve, (50, 90)), curve.max(), np.hypot(x[-1] - x[0], z[-1] - z[0]) / max(speed.sum(), 1e-6),
    ]


def memory(values):
    """How much a value resembles the one a tick earlier."""
    return 0 if values.std() < 1e-6 else float(np.corrcoef(values[:-1], values[1:])[0, 1])


def human_windows(folder, rng):
    windows, players = [], []
    for number, clip in enumerate(recordings.load(folder)):
        forward = ((clip.keys & FORWARD) > 0) & ((clip.keys & BACK) == 0)
        mine = []
        for start, end in runs(clip.free & forward & (clip.speed > .12) & (clip.speed < .45), WINDOW + 1):
            for first in range(start, end - WINDOW, WINDOW // 4):
                part = slice(first, first + WINDOW + 1)
                if np.ptp(clip.y[part]) <= .05:
                    mine.append([clip.x[part], clip.y[part], clip.z[part], clip.yaw[part], clip.pitch[part]])
        mine = [mine[i] for i in rng.permutation(len(mine))[:WINDOWS_PER_CLIP]]
        windows += mine
        players += [number] * len(mine)
    return windows, players


def tracks(files):
    """The columns of every actor in every file."""
    for file in files:
        actors = {}
        with open(file, newline="") as rows:
            for row in csv.DictReader(rows):
                actors.setdefault(row["actor"], []).append(row)
        for rows in actors.values():
            yield {column: np.array([float(row[column]) for row in rows])
                   for column in ("x", "y", "z", "yaw", "pitch", "goal_x", "goal_z") if column in rows[0]}


def actor_windows(files, phase):
    windows, actors = [], []
    for number, t in enumerate(tracks(files)):
        speed = np.hypot(recordings.per_tick(t["x"]), recordings.per_tick(t["z"]))
        for start, end in runs((speed > .12) & (speed < .45), WINDOW + 1):
            for first in range(start, end - WINDOW, WINDOW // 2):
                part, last = slice(first, first + WINDOW + 1), first + WINDOW
                if np.ptp(t["y"][part]) > .05:
                    continue
                if phase != "all":
                    arriving = np.hypot(t["goal_x"][last] - t["x"][last], t["goal_z"][last] - t["z"][last]) < NEAR
                    same_goal = len(np.unique(t["goal_x"][part])) == 1
                    if arriving != (phase == "arriving") or (not arriving and (first - start < 15 or not same_goal)):
                        continue
                windows.append([t[column][part] for column in ("x", "y", "z", "yaw", "pitch")])
                actors.append(number)
    return windows, actors


def tell_apart(people, actors, viewer):
    """How well a random forest does on players and actors it has not seen: the score and its 90% range."""
    (human, players), (staged, roles) = people, actors
    x = np.nan_to_num(np.array([features(*window, viewer) for window in human + staged]))
    y = np.r_[np.zeros(len(human)), np.ones(len(staged))]
    groups = np.r_[players, [10000 + role for role in roles]]
    guess = np.zeros(len(y))
    for train, test in StratifiedGroupKFold(5, shuffle=True, random_state=1).split(x, y, groups):
        forest = RandomForestClassifier(400, min_samples_leaf=3, class_weight="balanced", n_jobs=-1, random_state=1)
        guess[test] = forest.fit(x[train], y[train]).predict_proba(x[test])[:, 1]
    # Windows of one player are alike, so chance picks whole players and whole actors.
    rng, members = np.random.default_rng(5), {group: np.where(groups == group)[0] for group in np.unique(groups)}
    sides = [np.unique(groups[y == side]) for side in (0, 1)]
    scores = []
    for _ in range(400):
        drawn = np.concatenate([members[group] for side in sides for group in rng.choice(side, len(side))])
        scores.append(roc_auc_score(y[drawn], guess[drawn]))
    return roc_auc_score(y, guess), *np.percentile(scores, (5, 95))


def report(name, people, others):
    scores = ["{} {:.2f} ({:.2f}-{:.2f})".format(kind, *tell_apart(people, others, kind == "viewer"))
              for kind in ("file", "viewer")]
    print(f"{name}: {len(others[0])} windows, {', '.join(scores)}")


def main():
    clips, files = sys.argv[1], sys.argv[2:]
    rng = np.random.default_rng(3)
    people = human_windows(clips, rng)
    print(f"{len(people[0])} windows from {len(set(people[1]))} recordings of real players, compared with")
    if Path(files[0]).is_dir():
        return report("other players", people, human_windows(files[0], rng))
    phases = ("all", "mid-run", "arriving") if "goal_x" in next(tracks(files)) else ("all",)
    for phase in phases:
        windows, actors = actor_windows(files, phase)
        if len(windows) < 25:
            print(f"actors, {phase}: only {len(windows)} windows, record more")
            continue
        chosen = rng.permutation(len(windows))[:2 * len(people[0])]
        report(f"actors, {phase}", people, ([windows[i] for i in chosen], [actors[i] for i in chosen]))


if __name__ == "__main__":
    main()
