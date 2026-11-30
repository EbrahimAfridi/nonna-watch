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

from nonna_hub.help_words import DEFAULT_HELP_WORDS, LANGUAGES
from nonna_hub.voice_check import FINE_WORDS

DEFAULT_LANGUAGES = ("it", "en")  # without Firestore, or for a home that lists none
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
class HomeSettings:
    languages: tuple[str, ...]
    help_words: Mapping[str, tuple[str, ...]]  # for every language, so one added later has words at once
    fine_words: Mapping[str, tuple[str, ...]]
    clip: CheckInClip | None


def read_home(home: dict, fallback_languages: Iterable[str]) -> HomeSettings:
    saved = home.get("languages")
    languages = tuple(dict.fromkeys(code for code in saved if code in LANGUAGES)) if isinstance(saved, list) else ()
    return HomeSettings(
        languages or tuple(fallback_languages),
        words_by_language(home.get("helpWords"), DEFAULT_HELP_WORDS),
        words_by_language(home.get("fineWords"), FINE_WORDS),
        read_clip(home.get("checkInClip")),
    )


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
