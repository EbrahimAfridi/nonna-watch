import base64
from datetime import UTC, datetime

from nonna_hub.help_words import DEFAULT_HELP_WORDS, LANGUAGES
from nonna_hub.home import MAX_CLIP_CHARS, Thresholds, clip_message, custom_thresholds, read_home
from nonna_hub.voice_check import FINE_WORDS

AUDIO = base64.b64encode(b"\x00\x00\x00\x20ftypM4A " + bytes(64)).decode()
RECORDED_AT = datetime(2026, 11, 29, 0, 58, 56, 956000, tzinfo=UTC)


def test_the_homes_languages_keep_their_order_without_unknown_or_repeated_ones():
    assert read_home({"languages": ["hi", "xx", "it", "hi"]}, ("it", "en")).languages == ("hi", "it")


def test_a_home_without_usable_languages_falls_back():
    assert read_home({}, ("it", "en")).languages == ("it", "en")
    assert read_home({"languages": "it"}, ("it", "en")).languages == ("it", "en")
    assert read_home({"languages": ["xx"]}, ("it", "en")).languages == ("it", "en")


def test_saved_words_are_used_and_missing_or_broken_ones_fall_back_to_the_defaults():
    saved = {"it": ["aiuto", " soccorso "], "en": [], "hi": "bachao", "bs": [1, 2]}

    help_words = read_home({"helpWords": saved}, ("it",)).help_words

    assert help_words["it"] == ("aiuto", "soccorso")
    assert [help_words[language] for language in ("en", "hi", "bs", "ur")] == [
        tuple(DEFAULT_HELP_WORDS[language]) for language in ("en", "hi", "bs", "ur")
    ]
    assert set(help_words) == set(LANGUAGES)  # a language added later has words at once


def test_fine_words_follow_the_same_rules():
    fine_words = read_home({"fineWords": {"it": ["tranquillo"]}}, ("it",)).fine_words

    assert fine_words["it"] == ("tranquillo",) and fine_words["en"] == tuple(FINE_WORDS["en"])


def test_a_recording_is_identified_by_when_it_was_recorded():
    clip = read_home({"checkInClip": {"mime": "audio/mp4", "base64": AUDIO, "recordedAt": RECORDED_AT}}, ("it",)).clip

    assert clip.clip_id == str(int(RECORDED_AT.timestamp() * 1000))
    assert clip_message(clip) == {"type": "checkin_clip", "clip_id": clip.clip_id, "mime": "audio/mp4", "data_b64": AUDIO}


def test_a_recording_that_is_not_usable_audio_is_left_out():
    unusable = [
        {"mime": "audio/mp4", "base64": "not base64!", "recordedAt": RECORDED_AT},
        {"mime": "audio/mp4", "base64": "ÄÖÜ=", "recordedAt": RECORDED_AT},
        {"mime": "text/html", "base64": AUDIO, "recordedAt": RECORDED_AT},
        {"mime": "audio/mp4", "base64": "A" * (MAX_CLIP_CHARS + 4), "recordedAt": RECORDED_AT},
        {"mime": "audio/mp4", "recordedAt": RECORDED_AT},
        "a string, not a map",
    ]
    for clip in unusable:
        assert read_home({"checkInClip": clip}, ("it",)).clip is None, clip
    assert clip_message(None) == {"type": "checkin_clip", "clip_id": None}


def test_the_settings_map_becomes_the_hubs_times_and_thresholds():
    saved = {"minConfidence": 0.4, "thudSilenceSeconds": 5, "voiceCheckSeconds": 45, "offlineMinutes": 2,
             "heartbeatMinutes": 1, "waterRunningMinutes": 30, "longSilenceMinutes": 60}

    thresholds = read_home({"settings": saved}, ("it",)).thresholds

    assert thresholds == Thresholds(0.4, 5_000, 45_000, 120_000, 60_000, 1_800_000)
    assert custom_thresholds(thresholds)[:2] == ["minConfidence 0.4", "thudSilenceSeconds 5"]


def test_a_setting_that_is_missing_not_a_number_or_out_of_range_keeps_its_default():
    saved = {"thudSilenceSeconds": "5", "voiceCheckSeconds": True, "offlineMinutes": 0, "waterRunningMinutes": 10_000}

    assert read_home({"settings": saved}, ("it",)).thresholds == Thresholds()
    assert read_home({"settings": "not a map"}, ("it",)).thresholds == Thresholds()
    assert custom_thresholds(Thresholds()) == []
