# Where the actors' movements come from

The actors in [`stage.sc`](../scarpet/stage.sc) turn their heads and strafe with movements recorded from
real players. This folder holds the scripts that make the motion library
([`human.json`](../scarpet/stage.data/human.json), 94 KB) from those recordings, and the one that checks
the result. You only need them to change the library; playing scenes needs none of this.

## Rebuild the library

Python 3.12 or newer:

```sh
pip install -r requirements.txt
python download.py library.txt clips/library
python build_library.py clips/library ../scarpet/stage.data/human.json
```

The same recordings give the same file, byte for byte.

## Check the actors

`detect.py` trains a classifier to tell actors from real players and prints how well it does: 0.5 means it
cannot tell them apart, 1.0 that it always can. Two more lists of recordings, which the library was not made
from, are there to compare with: `held_out.txt` has other sessions of mostly the same people,
`strangers.txt` other people.

```sh
python download.py held_out.txt clips/held_out
python download.py strangers.txt clips/strangers
python detect.py clips/strangers tracks.csv
python detect.py clips/held_out clips/strangers    # players against other players, for comparison
```

`tracks.csv` has one row per actor and tick; the comment at the top of [`detect.py`](detect.py) lists the
columns. The results so far are in [FINDINGS.md](../FINDINGS.md#do-they-move-like-players).

## The recordings

They were made by contractors playing Minecraft for OpenAI's
[Video PreTraining](https://github.com/openai/Video-Pre-Training) project, and OpenAI released them with that
repository. It is MIT licensed and names no other license for the recordings; its
[license text](../scarpet/stage.data/human.LICENSE.txt) sits next to the library.

The library holds single mouse strokes, 1,298 of them from the way somewhere and from standing around plus
315 stroke shapes, with no player names, positions or whole sessions.
