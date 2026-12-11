"""Make synthetic help-word and ordinary-speech clips with the Mac's own voices (C6), when nobody can record.

    uv run python -m nonna_exp.tts_clips          # 20 help clips per language, 5 ordinary-talk clips per language

Every speaker name starts with "tts" (help_it_ttsgrandma_01.wav), so the report can keep these apart from real
voices. Italian and English use five voices each; Hindi has one voice (Lekha), and so do Urdu (the same Hindi voice:
spoken Hindi and Urdu are one language) and Bosnian (Lana, a Croatian voice; the help words are the same), so
those vary the speaking rate instead. Each clip gets 1 s of silence before and 1.5 s after, so the hub's speech
detector sees the speech end. Needs macOS (`say`) and ffmpeg. Existing files are kept.
"""

from __future__ import annotations

import argparse
import subprocess
import tempfile
from collections.abc import Iterator
from pathlib import Path

from nonna_exp import DATA

HELP = {
    "it": (["Alice", "Grandma (Italian (Italy))", "Grandpa (Italian (Italy))", "Flo (Italian (Italy))",
            "Rocko (Italian (Italy))"],
           ["aiuto", "aiuto! aiuto!", "aiutami, sono caduta", "soccorso"]),
    "en": (["Samantha", "Daniel", "Grandma (English (US))", "Grandpa (English (UK))", "Aman"],
           ["help", "help! help!", "help me, I fell", "somebody help me"]),
    "hi": (["Lekha"], ["बचाओ", "बचाओ! बचाओ!", "मदद करो, मैं गिर गई", "कोई मदद करो"]),
    "ur": (["Lekha"], ["मदद", "मदद! मदद!", "बचाओ, मैं गिर गई हूँ", "अरे बचाओ"]),
    "bs": (["Lana"], ["upomoć", "upomoć! upomoć!", "pomozite, pala sam", "pomoć"]),
}
SPEECH = {
    "it": (["Alice", "Grandma (Italian (Italy))"],
           ["che ore sono?", "oggi fa bel tempo", "ho fatto il caffè", "dove sono gli occhiali?", "ciao, come stai?"]),
    "en": (["Samantha", "Grandma (English (US))"],
           ["what time is it?", "the weather is nice today", "I made some coffee", "where are my glasses?",
            "hello, how are you?"]),
    "hi": (["Lekha"], ["आज मौसम अच्छा है", "चाय बन गई", "क्या समय हुआ है", "मेरा चश्मा कहाँ है", "नमस्ते, आप कैसे हैं"]),
    "bs": (["Lana"], ["koliko je sati?", "danas je lijepo vrijeme", "skuhala sam kafu", "gdje su mi naočale?",
                      "zdravo, kako si?"]),
}
RATES = (150, 175, 200, 225, 250)   # words per minute, for a language with a single voice
HELP_PER_LANGUAGE = 20
SPEECH_PER_LANGUAGE = 5


def clips(kind: str, table: dict, per_language: int) -> Iterator[tuple[str, str, int | None, str]]:
    """(text, voice, rate or None, file name) for each clip, numbered per speaker."""
    for lang, (voices, phrases) in table.items():
        if len(voices) > 1:
            jobs = [(text, voice, None) for voice in voices for text in phrases]
        else:
            jobs = [(text, voices[0], rate) for rate in RATES for text in phrases]
        taken: dict[str, int] = {}
        for text, voice, rate in jobs[:per_language]:
            speaker = "tts" + voice.split(" ")[0].lower()
            taken[speaker] = taken.get(speaker, 0) + 1
            yield text, voice, rate, f"{kind}_{lang}_{speaker}_{taken[speaker]:02d}.wav"


def speak(text: str, voice: str, rate: int | None, out: Path, work: Path) -> None:
    raw = work / "raw.wav"
    rate_args = ["-r", str(rate)] if rate else []
    subprocess.run(["say", "-v", voice, *rate_args, "-o", str(raw), "--data-format=LEI16@16000", text], check=True)
    subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(raw), "-af",
                    "adelay=1000:all=1,apad=pad_dur=1.5", "-ar", "16000", "-ac", "1", str(out)], check=True)


def main(argv: list[str] | None = None) -> None:
    ap = argparse.ArgumentParser(description="Make synthetic help-word and speech clips with Mac voices (C6).")
    ap.add_argument("--data", type=Path, default=DATA, help="where the test set lives (default: experiments/data)")
    args = ap.parse_args(argv)
    args.data.mkdir(parents=True, exist_ok=True)

    made = kept = 0
    with tempfile.TemporaryDirectory() as work:
        for text, voice, rate, name in [*clips("help", HELP, HELP_PER_LANGUAGE),
                                        *clips("speech", SPEECH, SPEECH_PER_LANGUAGE)]:
            if (args.data / name).exists():
                kept += 1
                continue
            speak(text, voice, rate, args.data / name, Path(work))
            made += 1
    print(f"{made} clips made in {args.data}, {kept} were already there.")


if __name__ == "__main__":
    main()
