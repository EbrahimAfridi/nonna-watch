# The hub as a container, for Cloud Run (C8): the same code and models as on the laptop.
# Build from the repository root, because the hub uses the cloud package for the routine checks (E9).
# Cloud Run runs amd64:  docker build --platform linux/amd64 -f hub/Dockerfile -t nonna-hub .
FROM python:3.12-slim

# sounddevice loads PortAudio when it is imported, although a server never opens a microphone.
# tzdata lets TZ below work: the slim image only knows UTC.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libportaudio2 tzdata \
    && rm -rf /var/lib/apt/lists/*

COPY --from=ghcr.io/astral-sh/uv:0.12.18 /uv /usr/local/bin/uv
# A download that stalls for longer than uv's default 30 s, as on a phone hotspot, would fail the build.
ENV UV_PYTHON_DOWNLOADS=never UV_COMPILE_BYTECODE=1 UV_LINK_MODE=copy UV_HTTP_TIMEOUT=300

# The hub finds the cloud package at ../cloud, as in the repository.
COPY cloud/pyproject.toml /app/cloud/
COPY cloud/src /app/cloud/src
WORKDIR /app/hub
# Dependencies first, so a change to the code or the README neither reinstalls them nor downloads
# Whisper again; only the hub itself needs the README. uv's downloads stay in a BuildKit cache outside
# the image, so a build that fails on a bad connection keeps what it already fetched.
COPY hub/pyproject.toml hub/uv.lock ./
RUN --mount=type=cache,target=/root/.cache/uv uv sync --locked --no-dev --no-install-project

# YAMNet and Whisper go into the image, so a cold start never waits for a download. Only the files
# that say which models to fetch come first, so a change elsewhere in the code downloads nothing.
COPY hub/nonna_hub/__init__.py hub/nonna_hub/audio.py hub/nonna_hub/sound.py hub/nonna_hub/speech.py \
     hub/nonna_hub/help_words.py ./nonna_hub/
RUN .venv/bin/python -c "from nonna_hub.sound import SoundClassifier; from nonna_hub.speech import Transcriber; SoundClassifier(); Transcriber()"

COPY hub/README.md ./
COPY hub/nonna_hub ./nonna_hub
RUN --mount=type=cache,target=/root/.cache/uv uv sync --locked --no-dev

# HUB_TOKEN (and optionally TELEGRAM_BOT_TOKEN, TELEGRAM_CHAT_ID, HUB_ID, HOME_ID,
# GOOGLE_APPLICATION_CREDENTIALS) come from Cloud Run's settings, never from the image.
# Cloud Run sets PORT. The hub prints local times, which Experiment 1's scripts compare with the
# laptop's clock, so TZ is the demo home's zone instead of Cloud Run's UTC; change it there if needed.
ENV PATH="/app/hub/.venv/bin:$PATH" PYTHONUNBUFFERED=1 HF_HUB_OFFLINE=1 PORT=8080 TZ=Europe/Rome
EXPOSE 8080
CMD ["nonna-hub", "serve"]
