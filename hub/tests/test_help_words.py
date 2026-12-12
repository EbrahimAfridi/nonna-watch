from nonna_hub.help_words import DEFAULT_HELP_WORDS, find_help_words, find_phrases, words


def test_case_punctuation_and_stretched_shouts_do_not_matter():
    assert find_phrases("AIUTO!! Aiutooo...", DEFAULT_HELP_WORDS["it"]) == ["aiuto"]


def test_italian_elisions_still_match():
    assert find_phrases("Ho bisogno d'aiuto", DEFAULT_HELP_WORDS["it"]) == ["aiuto"]
    assert find_phrases("Chiamate l’aiuto!", DEFAULT_HELP_WORDS["it"]) == ["aiuto"]


def test_only_whole_words_match():
    assert find_phrases("That was really helpful, thanks.", DEFAULT_HELP_WORDS["en"]) == []


def test_bosnian_matches_with_or_without_the_accent():
    assert find_phrases("Upomoć!", DEFAULT_HELP_WORDS["bs"]) == ["upomoć"]
    assert find_phrases("upomoc", DEFAULT_HELP_WORDS["bs"]) == ["upomoc"]


def test_hindi_words_keep_their_vowel_signs():
    assert words("मैं ठीक हूँ।") == ["मैं", "ठीक", "हूँ"]
    assert find_phrases("बचाओ! बचाओ!", DEFAULT_HELP_WORDS["hi"]) == ["बचाओ"]


def test_urdu_matches_with_arabic_punctuation():
    assert find_phrases("مدد؟ بچاؤ!", DEFAULT_HELP_WORDS["ur"]) == ["بچاؤ", "مدد"]


def test_hindi_matches_when_whisper_writes_it_in_urdu_script():
    assert find_phrases("بچاو, بچاو", DEFAULT_HELP_WORDS["hi"]) == ["بچاو"]


def test_urdu_matches_when_whisper_adds_vowel_marks():
    assert find_phrases("بَچاؤ!", DEFAULT_HELP_WORDS["ur"]) == ["بچاؤ"]


def test_a_phrase_matches_only_as_a_whole():
    assert find_phrases("ok, I'm fine now", ["i'm fine"]) == ["i'm fine"]
    assert find_phrases("I'm not fine", ["i'm fine"]) == []


def test_a_help_word_counts_in_a_call_for_help_even_a_long_one():
    assert find_help_words("Help!", ["help"]) == ["help"]
    assert find_help_words("Help, I fell down in the kitchen and I can't get up, please help me", ["help"]) == ["help"]
    assert find_help_words("Aiuto, aiuto, sono caduta in cucina, non riesco ad alzarmi, aiutatemi",
                           DEFAULT_HELP_WORDS["it"]) == ["aiuto", "aiutatemi"]


def test_a_help_word_in_a_long_stretch_of_talk_is_not_a_call():
    made_up = ("I'm going to help you now. I'm going to tell you everything that I've told you before. "
               "I'm going to go to the temple.")       # Whisper, writing English that nobody spoke
    assert find_help_words(made_up, ["help"]) == []


def test_whisper_stuck_repeating_a_help_word_is_still_a_call():
    assert find_help_words("Help! " * 30, ["help"]) == ["help"]
