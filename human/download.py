"""Downloads a list of recordings and keeps only how the player moved.

    python download.py library.txt clips/library        2.4 GB, for build_library.py
    python download.py held_out.txt clips/held_out      1.6 GB, for detect.py: other sessions,
                                                        mostly of the people in library.txt
    python download.py strangers.txt clips/strangers    0.8 GB, for detect.py: other people

The recordings are what contractors played for OpenAI's Video PreTraining project, a few megabytes of
JSON lines each. What is kept of them (see COLUMNS in recordings.py) is about 60 KB each. Files that
are already there are not downloaded again.
"""
import json
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

from recordings import COLUMNS, KEYS

SERVER = "https://openaipublic.blob.core.windows.net/minecraft-rl/"


def movement(line):
    """One line of a recording as a row of COLUMNS, or None if it has no game state."""
    # The inventory and statistics that follow the movement are most of the line: don't parse them.
    inventory = line.find(b'"inventory"')
    if inventory < 0:
        return None
    tick = json.loads(line[:line.rfind(b",", 0, inventory)] + b"}")
    pressed = tick["keyboard"]["keys"]
    keys = sum(1 << i for i, key in enumerate(KEYS) if "key.keyboard." + key in pressed)
    buttons = sum(1 << b for b in set(tick["mouse"]["buttons"]) if 0 <= b < 3)
    return (tick["milli"], tick["yaw"], tick["pitch"], tick["xpos"], tick["ypos"], tick["zpos"],
            keys, buttons, tick["isGuiOpen"])


def download(path, folder):
    target = folder / (Path(path).stem + ".npz")
    if target.exists():
        return
    with urllib.request.urlopen(SERVER + path, timeout=60) as lines:
        rows = [row for row in map(movement, lines) if row]
    ticks = np.array(rows, dtype=np.float64)
    assert ticks.shape[1] == len(COLUMNS)
    unfinished = target.with_suffix(".part")
    with open(unfinished, "wb") as file:
        np.savez_compressed(file, ticks=ticks)
    unfinished.replace(target)
    print(f"{target.stem}: {len(ticks)} ticks", flush=True)


def main():
    paths, folder = Path(sys.argv[1]).read_text().split(), Path(sys.argv[2])
    folder.mkdir(parents=True, exist_ok=True)
    with ThreadPoolExecutor(12) as pool:
        for _ in pool.map(lambda path: download(path, folder), paths):
            pass


if __name__ == "__main__":
    main()
