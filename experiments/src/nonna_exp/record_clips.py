"""Record numbered takes for the test set (C6) from the laptop's microphone, as 16 kHz mono WAV in data/.

    uv run python -m nonna_exp.record_clips help_it_ebrahim --takes 5      # "aiuto" five times, 4 s each
    uv run python -m nonna_exp.record_clips thud_bag --takes 20             # drop the bag after each Enter
    uv run python -m nonna_exp.record_clips tv_rai1 --seconds 3600          # an hour of TV in the room
    uv run python -m nonna_exp.record_clips --list-devices                  # pick another microphone with --device

The first argument is the name without the take number, by the rules in testset.py: help_<lang>_<speaker>,
speech_<lang>_<speaker>, thud_<detail>, scream_<detail>, smoke_<detail>, kitchen_<detail>, tv_<detail>, ... .
Takes are numbered after the ones already in data/, so a second session never overwrites the first.
Press Enter before each take; Ctrl+C during a long recording stops it and keeps what was recorded.

These are recordings of people who agreed to it, for testing only. data/ is not in git and nothing is uploaded.
On a Mac, the first run asks for microphone access for the terminal (or VS Code); refused, every take is silent.
"""

from __future__ import annotations

import argparse
import math
import queue
import re
import wave
from collections.abc import Iterable
from pathlib import Path

import numpy as np
import sounddevice

from nonna_exp import DATA
from nonna_exp.testset import parse

SAMPLE_RATE = 16_000   # what the hub listens at (api-contract.md)
FULL_SCALE = 32_767


def check_prefix(prefix: str) -> None:
    """Refuse a name testset.py would not understand, before anyone records under it."""
    if re.search(r"_\d+$", prefix):
        raise ValueError(f"{prefix}: leave out the take number; it is added for you")
    parse(Path(f"{prefix}_01.wav"))     # raises ValueError with the reason


def next_names(prefix: str, existing: Iterable[str], takes: int) -> list[str]:
    """File names for the next `takes` takes, numbered after the highest one already there."""
    taken = re.compile(rf"^{re.escape(prefix)}_(\d+)\.wav$")
    last = max((int(m[1]) for name in existing if (m := taken.match(name))), default=0)
    return [f"{prefix}_{n:02d}.wav" for n in range(last + 1, last + 1 + takes)]


def level_warning(samples: np.ndarray) -> str | None:
    """A word for a take that is silent, too quiet or clipped (16-bit samples); None if it is fine."""
    peak = int(np.abs(samples.astype(np.int32)).max()) if samples.size else 0
    if peak < 100:
        return "silent: check the microphone (and the terminal's microphone permission)"
    if peak < 1_000:
        return f"very quiet (peak {20 * math.log10(peak / FULL_SCALE):.0f} dBFS): move closer or speak up"
    if peak >= FULL_SCALE - 1:
        return "clipped: move the microphone further away"
    return None


def record(path: Path, seconds: float, device: int | str | None) -> np.ndarray:
    """Record to path as it comes in, so Ctrl+C keeps what was recorded. Returns the samples."""
    blocks: queue.Queue = queue.Queue()
    wanted = int(seconds * SAMPLE_RATE)
    got = []
    with wave.open(str(path), "wb") as out:
        out.setnchannels(1)
        out.setsampwidth(2)
        out.setframerate(SAMPLE_RATE)
        stream = sounddevice.InputStream(samplerate=SAMPLE_RATE, channels=1, dtype="int16", device=device,
                                         callback=lambda block, _frames, _time, _status: blocks.put(block.copy()))
        with stream:
            try:
                count = 0
                while count < wanted:
                    block = blocks.get()[: wanted - count, 0]
                    out.writeframes(block.tobytes())
                    got.append(block)
                    count += len(block)
            except KeyboardInterrupt:
                print(" stopped early;", end="")
    return np.concatenate(got) if got else np.zeros(0, dtype=np.int16)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description="Record numbered test-set takes from the microphone (C6).")
    ap.add_argument("prefix", nargs="?", help="e.g. help_it_ebrahim, thud_bag, kitchen_tap, tv_rai1")
    ap.add_argument("--takes", type=int, default=1, help="how many takes (default 1)")
    ap.add_argument("--seconds", type=float, default=4, help="length of each take (default 4)")
    ap.add_argument("--device", help="microphone number or name from --list-devices (default: the system's)")
    ap.add_argument("--list-devices", action="store_true", help="show the microphones and stop")
    ap.add_argument("--data", type=Path, default=DATA, help="where the test set lives (default: experiments/data)")
    args = ap.parse_args(argv)

    if args.list_devices:
        print(sounddevice.query_devices())
        return
    if not args.prefix:
        ap.error("give a name such as help_it_ebrahim (or --list-devices)")
    try:
        check_prefix(args.prefix)
    except ValueError as e:
        raise SystemExit(str(e)) from None
    device = int(args.device) if args.device and args.device.isdigit() else args.device
    args.data.mkdir(parents=True, exist_ok=True)

    names = next_names(args.prefix, (p.name for p in args.data.glob("*.wav")), args.takes)
    for i, name in enumerate(names, 1):
        try:
            input(f"take {i}/{len(names)} ({name}, {args.seconds:g} s): press Enter, then make the sound ")
        except KeyboardInterrupt:
            raise SystemExit(f"\nStopped before take {i}; the takes before it are saved.") from None
        print("  recording ...", end="", flush=True)
        samples = record(args.data / name, args.seconds, device)
        warning = level_warning(samples)
        print(f" saved {name}" + (f"  WARNING {warning}" if warning else ""))
    print(f"Done: {len(names)} take(s) in {args.data}")


if __name__ == "__main__":
    main()
