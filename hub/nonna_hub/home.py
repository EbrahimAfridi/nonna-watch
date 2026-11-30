"""E8: the home's settings as the family app saves them in homes/{id} (docs/firestore-schema.md).

The hub follows them while it runs: Whisper's languages and the help words, the fine words of the
voice check, and the family's own recording of the check-in question (D49). Firestore data comes
from outside the hub, so anything missing or malformed falls back to the defaults (D24, D27): a
setting can change a check, but never switch one off by accident.
"""

import base64
import hashlib
from collections.abc import Iterable, Mapping
from dataclasses import dataclass
from datetime import datetime

from nonna_hub.categories import MIN_CONFIDENCE
from nonna_hub.help_words import DEFAULT_HELP_WORDS, LANGUAGES
from nonna_hub.rules import THUD_SILENCE_MS, WATER_NOTICE_MS
from nonna_hub.voice_check import ANSWER_WINDOW_MS, FINE_WORDS

DEFAULT_LANGUAGES = ("it", "en")  # without Firestore, or for a home that lists none
OFFLINE_AFTER_MS = 5 * 60_000  # CONTEXT.md section 4: no heartbeat from a listener for 5 min
HEARTBEAT_MS = 5 * 60_000  # the hub's Firestore heartbeats, which the cloud and the family app read
MAX_WORDS = 50  # per language
MAX_WORD_CHARS = 60
MAX_CLIP_CHARS = 300_000  # the contract caps a clip at 200 KB, about 270 KB as base64
MAX_MIME_CHARS = 40


@dataclass(frozen=True)
class CheckInClip:
    clip_id: str  # new for every recording (D49)
    mime: str
    data_b64: str


@dataclass(frozen=True)
class Thresholds:
    """The times and thresholds of the home's `settings` map, in the hub's units."""

    min_confidence: float = MIN_CONFIDENCE
    thud_silence_ms: int = THUD_SILENCE_MS
    answer_window_ms: int = ANSWER_WINDOW_MS
    offline_after_ms: int = OFFLINE_AFTER_MS
    heartbeat_ms: int = HEARTBEAT_MS
    water_notice_ms: int = WATER_NOTICE_MS


# The settings the hub uses: key -> (Thresholds field, hub units per setting unit, lowest, highest).
# B's routine checks read the others (longSilenceMinutes, routine...) themselves.
SETTINGS = {
    "minConfidence": ("min_confidence", 1, 0.05, 0.95),
    "thudSilenceSeconds": ("thud_silence_ms", 1000, 3, 120),
    "voiceCheckSeconds": ("answer_window_ms", 1000, 10, 120),
    "offlineMinutes": ("offline_after_ms", 60_000, 1, 60),
    "heartbeatMinutes": ("heartbeat_ms", 60_000, 1, 30),
    "waterRunningMinutes": ("water_notice_ms", 60_000, 5, 240),
}


@dataclass(frozen=True)
class HomeSettings:
    languages: tuple[str, ...]
    help_words: Mapping[str, tuple[str, ...]]  # for every language, so one added later has words at once
    fine_words: Mapping[str, tuple[str, ...]]
    clip: CheckInClip | None
    thresholds: Thresholds = Thresholds()


def read_home(home: dict, fallback_languages: Iterable[str]) -> HomeSettings:
    saved = home.get("languages")
    languages = tuple(dict.fromkeys(code for code in saved if code in LANGUAGES)) if isinstance(saved, list) else ()
    return HomeSettings(
        languages or tuple(fallback_languages),
        words_by_language(home.get("helpWords"), DEFAULT_HELP_WORDS),
        words_by_language(home.get("fineWords"), FINE_WORDS),
        read_clip(home.get("checkInClip")),
        read_thresholds(home.get("settings")),
    )


def read_thresholds(saved: object) -> Thresholds:
    """The home's times and thresholds; one that is missing, not a number or out of range keeps its default."""
    saved = saved if isinstance(saved, dict) else {}
    values = {}
    for key, (name, unit, lowest, highest) in SETTINGS.items():
        value = saved.get(key)
        if isinstance(value, int | float) and not isinstance(value, bool) and lowest <= value <= highest:
            values[name] = value if unit == 1 else int(value * unit)
    return Thresholds(**values)


def custom_thresholds(thresholds: Thresholds) -> list[str]:
    """The settings that differ from the defaults, as "thudSilenceSeconds 5", for the hub's console."""
    defaults = Thresholds()
    changed = []
    for key, (name, unit, _lowest, _highest) in SETTINGS.items():
        value = getattr(thresholds, name)
        if value != getattr(defaults, name):
            changed.append(f"{key} {value / unit:g}")
    return changed


def words_by_language(saved: object, defaults: Mapping[str, Iterable[str]]) -> dict[str, tuple[str, ...]]:
    """Each language's saved words, or its defaults where none were saved or they look wrong.

    An empty list also gets the defaults, so a language never ends up with no help words at all.
    """
    saved = saved if isinstance(saved, dict) else {}
    words = {}
    for language in LANGUAGES:
        entries = saved.get(language)
        valid = (
            isinstance(entries, list)
            and 0 < len(entries) <= MAX_WORDS
            and all(isinstance(word, str) and 0 < len(word.strip()) <= MAX_WORD_CHARS for word in entries)
        )
        words[language] = tuple(word.strip() for word in entries) if valid else tuple(defaults[language])
    return words


def read_clip(clip: object) -> CheckInClip | None:
    """The family's recording, or None if there is none or it is not a usable audio clip."""
    if not isinstance(clip, dict):
        return None
    data, mime = clip.get("base64"), clip.get("mime")
    if not (isinstance(data, str) and 0 < len(data) <= MAX_CLIP_CHARS):
        return None
    if not (isinstance(mime, str) and mime.startswith("audio/") and len(mime) <= MAX_MIME_CHARS):
        return None
    try:
        base64.b64decode(data, validate=True)
    except ValueError:  # binascii.Error, or characters outside ASCII
        return None
    recorded = clip.get("recordedAt")
    if isinstance(recorded, datetime):
        clip_id = str(int(recorded.timestamp() * 1000))
    else:  # saved before D49 added recordedAt: the content still tells one recording from another
        clip_id = hashlib.sha256(data.encode()).hexdigest()[:16]
    return CheckInClip(clip_id, mime, data)


def clip_message(clip: CheckInClip | None) -> dict:
    """The contract's checkin_clip; clip_id null tells the phone the recording was deleted."""
    if clip is None:
        return {"type": "checkin_clip", "clip_id": None}
    return {"type": "checkin_clip", "clip_id": clip.clip_id, "mime": clip.mime, "data_b64": clip.data_b64}
