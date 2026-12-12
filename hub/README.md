# Hub

The edge part of Nonna Watch: a laptop in the house that labels room sounds with YAMNet and, in
later steps, receives audio from the listener phones and turns speech into help-word alerts.
Audio stays in memory and is never written to disk.

## Setup (once)

1. Install uv: https://docs.astral.sh/uv/getting-started/installation/
2. `cd hub` and `uv sync`. This installs Python 3.12 and the dependencies into `hub/.venv`.

The first run downloads Google's YAMNet model (4 MB) into `hub/models/` and checks its SHA-256.

## Run

```
uv run nonna-hub listen               # the laptop microphone (Ctrl+C to stop)
uv run nonna-hub listen a.wav b.mp3   # audio files instead
uv run nonna-hub listen --raw a.wav   # YAMNet's top three labels every half second
```

It prints one line per household event: when it started and ended, the category (water, toilet,
door, glass, ... see `nonna_hub/categories.py`), the peak score from 0 to 1, and the YAMNet label
behind it. An event ends after more than a second without its sound. `--raw` shows what YAMNet
hears before the categories, which helps when tuning them.

## Help words

`listen` and `serve` also write down speech with Whisper and look for help words. Whisper (`base`,
141 MB) downloads into `hub/models/whisper/` on first use, once; that took 9 minutes on our
connection. Whisper never guesses the language: it runs once per language the home speaks.

```
uv run nonna-hub listen --languages it,en,hi
uv run --env-file .env nonna-hub serve --languages it,en
```

Codes: `it` Italian, `en` English, `hi` Hindi, `ur` Urdu, `bs` Bosnian; the default is `it,en`.
With Firestore set up, `serve` takes the languages, help words and fine words from the family app
instead (see Firestore below), and `--languages` overrides only the languages. Each language adds
time: on the M1, a 2 s phrase takes 0.7 s to write down in two languages and 2 s in all five, and
8 s of speech 1.4 s and 3.8 s. A help word is reported about 1 to 3 s after the person stops
speaking.

A help word counts only in a short stretch of speech, at most 15 different words: a call for help
is short, and speech is cut at every half second of silence. In a longer stretch, a TV, a
conversation, or Whisper making up sentences in a language nobody spoke ("I'm going to help you
now..."), it is ignored. Each language ticked is one more chance for Whisper to make one up.

`listen` prints everything Whisper heard. `serve` prints only phrases with a help word, so the hub
keeps no running record of what is said at home.

If the microphone only ever shows `Silence`, give your terminal app microphone access:

- macOS: System Settings > Privacy & Security > Microphone
- Windows: Settings > Privacy & security > Microphone > Let desktop apps access your microphone

## Let phones connect

Once per laptop, create `hub/.env` with a random token. The file is gitignored; share the token
with teammates privately, never in git, a chat group or a URL. (The command refuses to overwrite an
existing `.env`.)

```
uv run python -c "import secrets; open('.env', 'x').write('HUB_TOKEN=' + secrets.token_urlsafe(24) + '\n')"
```

Start the hub:

```
uv run --env-file .env nonna-hub serve
```

It prints the address for the listener app, such as `ws://192.168.43.12:8000/ws/listener`, then
each phone's events with its room. If macOS or Windows asks whether to accept incoming
connections, allow it (Windows: private networks).

No phone yet? In a second terminal, a fake phone streams audio files or the laptop mic exactly as
the app will (docs/api-contract.md):

```
uv run --env-file .env nonna-hub fake-phone --room kitchen a.wav b.wav
uv run --env-file .env nonna-hub fake-phone --room bedroom
```

To try `/devices` and `/ask` from a browser, open http://localhost:8000/docs, click Authorize and
paste the token from `.env`.

## Alerts and Telegram

The rules in `nonna_hub/rules.py` raise an alert at once for a help word, screaming, crying or
moaning, glass breaking and a smoke alarm, and for a thud followed by 10 s without any sound of
movement. Each kind alerts at most once per room per minute. `serve` prints every alert with its
timing, which Experiment 1 uses:

```
kitchen      23:16:22.5   ALERT        help_word aiuto   received +0.6 s, detected +2.8 s
kitchen      23:16:22.5   SENT         +3.4 s after the sound
```

`serve` also sends alerts to the family's Telegram group. `listen` only prints them, so testing
with files never reaches the family. To set Telegram up once:

1. In Telegram, message @BotFather, send `/newbot` and follow the steps. It gives you a bot token.
2. Add the bot to the family group and send `/start` in the group.
3. Add `TELEGRAM_BOT_TOKEN=<the token>` to `hub/.env`. Share the token privately, never in git.
4. Run `uv run --env-file .env nonna-hub telegram-test`. It lists the chats the bot has seen; add
   the group's id (it starts with `-`) as `TELEGRAM_CHAT_ID=<id>` to `hub/.env`.
5. Run `telegram-test` again: a test message should appear in the group.

Without these two settings the hub still runs, and alerts only appear in its console.

Two notices need no sound: a room whose phone sends nothing, not even a heartbeat, for 5 minutes
is reported offline (and again when it is back), and a tap running for 20 minutes gets a gentle
note.

## Firestore (E6)

With two more lines in `hub/.env`, `serve` stores what the family app shows, in the format of
`docs/firestore-schema.md`: one document per event when it ends, each alert at once (updated when its
voice check ends and when Telegram confirms), and heartbeats for the hub and each phone every 5
minutes. Writes wait while the internet is down and go out when it is back. `listen` never writes.

```
HOME_ID=maria
GOOGLE_APPLICATION_CREDENTIALS=/Users/<you>/.config/nonna-watch/firebase-service-account.json
```

Keep the service-account key outside the repository; B shares it privately.

With Firestore, the hub also:

- follows the home's settings from the family app while it runs (E8): Whisper's languages, the help
  and fine words, the family's own recording of the check-in question, which every phone gets
  after it connects and whenever it changes, and the times in `settings`: `thudSilenceSeconds`,
  `voiceCheckSeconds`, `offlineMinutes`, `heartbeatMinutes`, `waterRunningMinutes` and
  `minConfidence` (for the sounds without a tuned threshold of their own; thud, glass, speech and
  TV keep theirs). Missing, malformed or out-of-range settings fall back to the defaults, so a
  setting can change a check but never switch one off.
- rings the family app for every alert (D48): one push to each phone of each person in the home's
  `memberEmails` who signed in to the app, and again when the voice check result or follow-up
  comes, which replaces the notification.

### Routine and silence checks (E9, billing Path B)

`serve --routine-checks` also runs B's checks from `cloud/` every 15 minutes: a room whose usual
sounds have not happened yet today, or a whole home silent for 45 minutes at an hour she is usually
active. The hub asks "Are you okay?" first (in that room, or in every room for a silent home) and
reports only without a reassuring answer. It is off by default because the demo home `maria` has
only fake history, so it would report missing routines every day.

## Voice check

The phone asks "Are you okay?" and the hub listens for 30 s after the question ends. After a help
word it asks in the language the word was heard in ("madad" → `کیا آپ ٹھیک ہیں؟`, "help" →
`Are you okay?`), otherwise in the home's first language (`Stai bene?` for `--languages it,en`).
A recording the family saved in the family app always plays instead, whatever the language: the
phone decides that. Delete it to hear the question in each help word's language.

- Thud or glass: the hub asks first and alerts only on a help word, "not okay", no answer, or a
  phone that cannot play the question.
- Help word, screaming or crying: the alert goes out at once; the answer follows it as a message,
  reassuring ("sto bene") or not ("non sto bene", which rings the family app again).

Fine words are in `nonna_hub/voice_check.py`. A negation right beside a fine word ("non sto bene",
"I'm not okay", "ठीक नहीं", "nisam dobro") ends the check at once as not okay. Any other negation
("I don't feel okay") never counts as fine either, so the check waits and errs towards alerting. A
plain "no" on its own ("No", "No, no") is the answer "not okay", but before a fine word it is not:
"No, sto bene" means "no, I'm fine". Everything heard while the question
plays is ignored, because the question itself says "bene".

A paused phone has its microphone off, so the hub never asks it: a thud or glass there alerts at
once, `POST /ask` answers 409, and routine checks skip that room until it is resumed.

To try it, connect a fake phone (it pretends to play the question for 2 s) and start a check from
http://localhost:8000/docs (`POST /ask`), then answer into the laptop mic. A check started through
`POST /ask`, such as B's `/ask` command in Telegram, tells the group the answer, that nobody
answered, or that the question could not play.

## Test

```
uv run pytest
```

## Container (E10)

Billing Path B (D59) dropped Cloud Run (C8), so nothing deploys this image. It stays for anyone
who wants to run the hub in a container; the Cloud Run notes below apply only if Cloud Run comes
back.

`hub/Dockerfile` builds the same hub with YAMNet and Whisper inside, so a cold start downloads
nothing. Build it from the repository root, because the hub uses the `cloud/` package for the
routine checks. Cloud Run runs amd64, so on a Mac with Apple Silicon keep `--platform linux/amd64`:

```
docker build --platform linux/amd64 -f hub/Dockerfile -t nonna-hub .
docker run --rm -p 8080:8080 -e HUB_TOKEN=<token> nonna-hub
```

The build needs BuildKit: Docker Desktop, or Docker 23 or later (elsewhere set `DOCKER_BUILDKIT=1`).
The first build downloads about 400 MB, and Cloud Run pulls a 393 MB image. A build that fails on a
slow connection keeps what it downloaded, so run it again. On a Mac with Apple Silicon the image runs
under emulation, several times slower (a help word took 6 s instead of 1 to 3 s), so never time
Experiment 1 in the container on a Mac: run the hub directly with `uv run --env-file .env nonna-hub serve`.

The image holds no secrets: pass `HUB_TOKEN` (and optionally `TELEGRAM_BOT_TOKEN`,
`TELEGRAM_CHAT_ID`, `HUB_ID`) as environment variables, on Cloud Run through Secret Manager.
Arguments after the image name replace the default command, for example
`nonna-hub serve --languages it,en,hi`.

Cloud Run settings that matter for the hub (C8, dropped by D59; kept in case it comes back):

- `--memory 1Gi --cpu 2`: the hub needs about 0.5 GB, and Whisper is faster with two CPUs.
- `--timeout 3600`: Cloud Run cuts a WebSocket after the request timeout (at most 60 min); the
  listener app reconnects, as the contract says.
- `--min-instances 0 --max-instances 3` (budget guardrails, section 11 of CONTEXT.md). The first
  phone after a quiet spell waits for a cold start; Experiment 1 times warm instances.
- Phones connect to `wss://<service-url>/ws/listener`.
- Firestore: set `HOME_ID`, and mount the service-account key from Secret Manager as a file with
  `GOOGLE_APPLICATION_CREDENTIALS` pointing at it. Without both, the hub runs but stores nothing.
