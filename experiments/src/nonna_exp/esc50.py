"""Fetch ESC-50 clips for the test set (C6): glass and crying to catch, household sounds that must not alert.

    uv run python -m nonna_exp.esc50                      # all 80 glass/crying clips + 10 of each household class
    uv run python -m nonna_exp.esc50 --per-negative-class 40   # every household clip (about 1,100 in all)

ESC-50 (K. J. Piczak, 2015) is 2,000 five-second clips in 50 classes, 40 each, licensed CC BY-NC 3.0: free for a
course project; cite it in the report. The first run downloads the whole dataset from GitHub (about 600 MB) into
data/.esc50/ and keeps it, so later runs only copy. The clips are 44.1 kHz; the hub reads any rate itself.

Each clip is copied to data/ as esc50_<class>_<id>.wav, the name testset.py reads: glass_breaking must give
"glass", crying_baby "distress", and every other class nothing (a false alarm if it does). Files already in
data/ are kept.
"""

from __future__ import annotations

import argparse
import csv
import io
import os
import re
import urllib.request
import zipfile
from collections import defaultdict
from pathlib import Path

from nonna_exp import DATA
from nonna_exp.testset import ESC50_POSITIVE

ZIP_URL = "https://github.com/karolpiczak/ESC-50/archive/refs/heads/master.zip"
POSITIVE = tuple(ESC50_POSITIVE)    # glass_breaking, crying_baby: every clip is taken
HOUSEHOLD = (
    # inside the home
    "door_wood_knock", "door_wood_creaks", "footsteps", "clapping", "can_opening", "washing_machine",
    "vacuum_cleaner", "clock_alarm", "clock_tick", "keyboard_typing", "mouse_click",
    # water, close to the hub's own water and toilet categories (those are notices, never alerts)
    "water_drops", "pouring_water", "toilet_flush", "rain",
    # her own body
    "coughing", "sneezing", "laughing", "snoring", "breathing", "brushing_teeth", "drinking_sipping",
    # pets, and loud sounds through the window that could pass for a thud or a scream
    "dog", "cat", "thunderstorm", "fireworks", "siren",
)
CLIP_NAME = re.compile(r"^\d-\d+-[A-Z]-\d+\.wav$")   # ESC-50's own names, e.g. 1-100038-A-14.wav
CLASS_NAME = re.compile(r"^[a-z_]+$")


def out_name(category: str, filename: str) -> str:
    """esc50_<class>_<id>.wav, e.g. esc50_glass_breaking_1-100038-A-14.wav (the id has no underscore)."""
    return f"esc50_{category}_{Path(filename).stem}.wav"


def picks(rows: list[dict], per_negative_class: int) -> list[tuple[str, str]]:
    """(ESC-50 file name, our file name) for every positive clip and the first N of each household class."""
    by_class = defaultdict(list)
    for row in rows:
        category, filename = row["category"], row["filename"]
        if CLASS_NAME.match(category) and CLIP_NAME.match(filename):
            by_class[category].append(filename)
    chosen = []
    for category in POSITIVE + HOUSEHOLD:
        files = sorted(by_class[category])
        if category in HOUSEHOLD:
            files = files[:per_negative_class]
        chosen += [(f, out_name(category, f)) for f in files]
    return chosen


def download(url: str, dest: Path) -> None:
    """Download once to dest; a half-finished download stays as .part and is started again next time."""
    dest.parent.mkdir(parents=True, exist_ok=True)
    part = dest.with_name(dest.name + ".part")
    request = urllib.request.Request(url, headers={"User-Agent": "nonna-watch-experiments"})
    with urllib.request.urlopen(request) as response, part.open("wb") as f:
        done, shown = 0, 0
        while block := response.read(1 << 20):
            f.write(block)
            done += len(block)
            if done - shown >= 50 << 20:
                print(f"  {done >> 20} MB", flush=True)
                shown = done
    os.replace(part, dest)


def extract(zip_path: Path, data: Path, per_negative_class: int) -> tuple[int, int]:
    """Copy the chosen clips out of the ESC-50 zip into data/. Returns (copied, already there)."""
    data.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(zip_path) as z:
        names = z.namelist()
        meta = next(n for n in names if n.endswith("meta/esc50.csv"))
        audio = {Path(n).name: n for n in names if "/audio/" in n and n.endswith(".wav")}
        rows = list(csv.DictReader(io.TextIOWrapper(z.open(meta), encoding="utf-8")))
        copied = kept = 0
        for filename, ours in picks(rows, per_negative_class):
            target = data / ours
            if target.exists():
                kept += 1
                continue
            target.write_bytes(z.read(audio[filename]))
            copied += 1
    return copied, kept


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description="Fetch ESC-50 clips for the test set (C6).")
    ap.add_argument("--per-negative-class", type=int, default=10, help="household clips per class (max 40)")
    ap.add_argument("--data", type=Path, default=DATA, help="where the test set lives (default: experiments/data)")
    ap.add_argument("--zip", type=Path, help="an ESC-50 zip you already have, instead of downloading it")
    args = ap.parse_args(argv)

    zip_path = args.zip or args.data / ".esc50" / "ESC-50-master.zip"
    if not zip_path.exists():
        print(f"Downloading ESC-50 (about 600 MB) to {zip_path} ...")
        download(ZIP_URL, zip_path)
    if not zipfile.is_zipfile(zip_path):
        raise SystemExit(f"{zip_path} is not a zip file. Delete it and run again.")
    copied, kept = extract(zip_path, args.data, args.per_negative_class)
    print(f"{copied} clips copied to {args.data}, {kept} were already there.")
    print("ESC-50 is CC BY-NC 3.0: cite K. J. Piczak, 'ESC: Dataset for Environmental Sound Classification', 2015.")


if __name__ == "__main__":
    main()
