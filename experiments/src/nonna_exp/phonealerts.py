"""Read the timing of phone-only alerts from Firestore (Experiment 1, the phone-only setup).

In phone-only mode (A10) there is no hub and no hub.log. The phone decides by itself and writes the alert to
homes/{home}/alerts with source "phone" and its own hop times (android/listener/.../local/PhoneSync.kt):

    timings.capturedMs   the sound was heard (the start of its YAMNet window), on the phone's clock
    timings.aiDoneMs     the phone decided it is an alert, on the phone's clock

Firestore adds the time it stored the document (create_time, on Google's clock). That gives the same three
hops as the hub's rows (hublog.py), each timed from the sound:

    received_s   0: the audio never leaves the phone
    detected_s   the phone decided
    sent_s       Firestore stored the alert, so the family app can show it: the counterpart of the hub's
                 "Telegram accepted". The phone's own alertSentMs is when it handed the alert to Firestore's
                 library, before any network, so it is not used.

As for the hub's rows, the phone's clock must be right: turn on automatic time before a run. Reading needs the
service-account key (cloud/README.md, C1), or --emulator.
"""

from __future__ import annotations

import time
from collections.abc import Callable, Iterable
from datetime import datetime

from google.cloud.firestore_v1.base_query import FieldFilter
from nonna_cloud.db import connect

from nonna_exp.hublog import AlertTiming

POLL_S = 1.0   # how often to look; the times come from the document, so this does not change them


def clock(epoch_ms: float) -> str:
    """Epoch ms -> 'HH:MM:SS.t' on this laptop's clock, the form trials.py gives a trial's start."""
    t = datetime.fromtimestamp(epoch_ms / 1000)
    return t.strftime("%H:%M:%S.") + str(t.microsecond // 100_000)


def timing(doc: dict, stored: datetime) -> AlertTiming | None:
    """A phone alert document and the time Firestore stored it -> its hops. None if it has no timings."""
    hops = doc.get("timings") or {}
    captured, decided = hops.get("capturedMs"), hops.get("aiDoneMs")
    if captured is None or decided is None:
        return None
    return AlertTiming(
        room=doc["room"], at=clock(captured), kind=doc["type"], detail=doc.get("detail") or "",
        received_s=0.0,
        detected_s=round((decided - captured) / 1000, 3),
        sent_s=round((stored.timestamp() * 1000 - captured) / 1000, 3),
        status="sent",
    )


def phone_timings(snapshots: Iterable) -> list[AlertTiming]:
    """The phone's own alerts among these Firestore snapshots, as timings. The hub's alerts are left out."""
    found = []
    for snapshot in snapshots:
        doc = snapshot.to_dict()
        if doc.get("source") == "phone" and (t := timing(doc, snapshot.create_time)) is not None:
            found.append(t)
    return found


def alerts_collection(home: str, emulator: bool):
    return connect(emulator=emulator).collection("homes").document(home).collection("alerts")


def alerts_since(alerts, start: datetime) -> list[AlertTiming]:
    """Phone alerts for sounds at or after `start`, oldest first.

    `start` must carry its time zone: Firestore reads a naive time as UTC. Only `time` is filtered in the
    query, so it needs no composite index; the source is checked here.
    """
    query = alerts.where(filter=FieldFilter("time", ">=", start)).order_by("time")
    return phone_timings(query.stream())


def wait_for_phone_alert(
    fetch: Callable[[], list[AlertTiming]],
    timeout_s: float,
    accept: Callable[[AlertTiming], bool],
    poll_s: float = POLL_S,
) -> AlertTiming | None:
    """Ask `fetch` every poll_s seconds until it returns an alert that `accept` takes. None after timeout_s."""
    deadline = time.monotonic() + timeout_s
    while True:
        for alert in fetch():
            if accept(alert):
                return alert
        if time.monotonic() >= deadline:
            return None
        time.sleep(poll_s)
