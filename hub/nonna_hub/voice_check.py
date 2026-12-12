"""The voice check: the phone asks "Are you okay?" and the hub listens for the answer.

Follows "Voice check, end to end" in docs/api-contract.md. The server decides what to do with the
answer (CONTEXT.md section 4); this module decides what counts as an answer.
"""

import asyncio
import re
from collections.abc import Iterable, Mapping
from dataclasses import dataclass, field

from nonna_hub.help_words import find_phrases, words
from nonna_hub.protocol import now_ms
from nonna_hub.rules import Alert
from nonna_hub.speech import Utterance

ASK_PLAYED_TIMEOUT_S = 20  # contract: no ask_played within 20 s means the check failed
ANSWER_WINDOW_MS = 30_000  # contract: answers count for 30 s after the question ends (voiceCheckSeconds)
ANSWER_WAIT_S = 35  # those 30 s plus time for a late answer to get through Whisper
ECHO_MARGIN_MS = 300  # speech starting this soon after the question may still be the question
MAX_QUESTION_MS = 15_000  # the contract caps the recorded question at about 15 s
WINDOW_LEAD_MS = 1_000  # a YAMNet window starts up to a second before the sound in it

# Until E8 reads the home's settings: what the phone says when the family recorded no clip.
QUESTIONS = {
    "it": ("Stai bene?", "it-IT"),
    "en": ("Are you okay?", "en-US"),
    "hi": ("क्या आप ठीक हैं?", "hi-IN"),
    "ur": ("کیا آپ ٹھیک ہیں؟", "ur-PK"),
    "bs": ("Jesi li dobro?", "bs-BA"),
}

FINE_WORDS = {
    "it": ("sto bene", "tutto bene", "tutto a posto", "bene"),
    "en": ("fine", "okay", "ok", "all right", "alright", "all good"),
    "hi": ("ठीक", "ٹھیک", "theek", "thik"),
    "ur": ("ٹھیک", "ठीक", "theek", "thik"),
    "bs": ("dobro", "u redu", "okej", "ok"),
}

# "Non sto bene", "I'm not okay" and "ठीक नहीं" contain a fine word but mean the opposite. Any
# negation stops an answer from counting as fine, so a check errs towards alerting.
NEGATIONS = {"non", "no", "not", "nope", "ne", "nisam", "nije", "नहीं", "नही", "نہیں", "nahi", "nahin"}
# English "don't" and "isn't", found before words() splits them at the apostrophe. A lone "t" would
# also catch the Italian "t'ho detto" ("I told you"), which is not a negation.
CONTRACTED_NOT = re.compile(r"n['’]t\b")
# A negation right beside a fine word says she is not okay ("non sto bene", "not okay", "ठीक नहीं").
# Not "no", "nope" or the Bosnian "ne": "No, sto bene" and "Ne, dobro sam" mean "no, I'm fine".
NOT_WORDS = NEGATIONS - {"no", "nope", "ne"}
NEGATION_AFTER = ("hi", "ur")  # Hindi and Urdu put it after the word: "ठीक नहीं", "theek nahi"


def is_question(said: Utterance, sent_ms: int, ended_ms: int | None) -> bool:
    """Whether this speech may be the question itself, which can contain "bene" or "aiuto"."""
    return overlaps_question(said.start_ms, said.end_ms, sent_ms, ended_ms)


def overlaps_question(start_ms: int, end_ms: int, sent_ms: int, ended_ms: int | None) -> bool:
    """Whether a sound from start_ms to end_ms may be the phone playing the question.

    Until the phone reports when the question ended, anything that ends after it was sent counts.
    """
    if end_ms <= sent_ms:
        return False
    return ended_ms is None or start_ms < ended_ms + ECHO_MARGIN_MS


def starts_during_question(start_ms: int, sent_ms: int, ended_ms: int | None) -> bool:
    """Whether a sound event began while the phone was playing the question.

    For the timeline only: a TV or a tap that was already running, or the thud that started the
    check, began earlier and still counts as activity.
    """
    question_end_ms = ended_ms if ended_ms is not None else sent_ms + MAX_QUESTION_MS
    return sent_ms - WINDOW_LEAD_MS <= start_ms < question_end_ms + ECHO_MARGIN_MS


def answer(said: Utterance, fine_words: Mapping[str, Iterable[str]] = FINE_WORDS) -> tuple[str, str] | None:
    """("help", word), ("not_fine", "not okay") or ("fine", phrase) if this speech answers the check.

    A plain "No" (or "No, no", "नहीं") is the answer to "Are you okay?" too: not okay.
    None otherwise, also for a looser negation ("I don't feel okay"): the check then waits, and
    without a clear answer it ends as no answer, which alerts as well.
    """
    if said.help_words:
        return "help", said.help_words[0]
    for language, text in said.texts.items():
        if negated := not_fine(language, text, fine_words.get(language, ())):
            return "not_fine", negated
    for text in said.texts.values():
        spoken = words(text)
        if spoken and all(word in NEGATIONS for word in spoken):
            return "not_fine", " ".join(spoken)
    for text in said.texts.values():
        if CONTRACTED_NOT.search(text.casefold()) or any(word in NEGATIONS for word in words(text)):
            return None
    for language, text in said.texts.items():
        fine = find_phrases(text, fine_words.get(language, ()))
        if fine:
            return "fine", fine[0]
    return None


def not_fine(language: str, text: str, phrases: Iterable[str]) -> str | None:
    """The fine phrase with the negation beside it ("not okay", "non sto bene"), if the text has one."""
    spoken = words(text)
    for phrase in phrases:
        wanted = words(phrase)
        for i in range(len(spoken) - len(wanted) + 1):
            if not wanted or spoken[i : i + len(wanted)] != wanted:
                continue
            if language in NEGATION_AFTER:
                after = spoken[i + len(wanted)] if i + len(wanted) < len(spoken) else ""
                if after in NOT_WORDS:
                    return f"{phrase} {after}"
                continue
            before = spoken[i - 1] if i > 0 else ""
            if before in NOT_WORDS:
                return f"{before} {phrase}"
            if before == "t" and i > 1 and spoken[i - 2].endswith("n"):  # "isn't okay", split at the apostrophe
                return f"not {phrase}"
    return None


def new_future() -> asyncio.Future:
    return asyncio.get_running_loop().create_future()


@dataclass
class VoiceCheck:
    """One check in one room. The phone and the speech fill the futures; the server awaits them."""

    ask_id: str
    reason: str  # an alert kind, a routine finding (routine_missing, long_silence) or "manual"
    alert: Alert | None = None  # the hub alert behind it, if any
    alert_sent: bool = False  # True when the alert went out at once and the check only adds a follow-up
    detected: tuple[int, int] | None = None  # (hub received, AI done) for an alert that waits for the check
    sent_ms: int = field(default_factory=now_ms)
    ended_ms: int | None = None  # when the phone finished playing the question, in phone time
    played: asyncio.Future = field(default_factory=new_future)
    answered: asyncio.Future = field(default_factory=new_future)
    done: asyncio.Future = field(default_factory=new_future)  # (outcome, detail) once the check is over
    fine_words: Mapping[str, Iterable[str]] = field(default_factory=lambda: FINE_WORDS)  # the home's (E8)
    answer_window_ms: int = ANSWER_WINDOW_MS  # the home's voiceCheckSeconds (E8)

    def hear(self, said: Utterance) -> None:
        """Settle the check with the first speech after the question that says fine or help."""
        if self.answered.done() or self.ended_ms is None or said.start_ms > self.ended_ms + self.answer_window_ms:
            return
        result = answer(said, self.fine_words)
        if result:
            self.answered.set_result(result)
