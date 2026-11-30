"""D48: every alert also rings the family app, besides going to Telegram.

One data-only FCM message per alert, to every phone of every member of the home, in the format of
android/README.md ("The push message"). A second message with the same alertId replaces the
notification, so an alert is pushed again when its voice check result or follow-up comes.

Pushes wait in a queue for one background thread and go out in order, so an update never overtakes
its alert. A push that fails is dropped: the alert is in Firestore and on Telegram anyway.
"""

import queue
import threading
import time
from collections.abc import Callable

import firebase_admin
from firebase_admin import credentials, messaging
from google.cloud import firestore
from google.cloud.firestore_v1.base_query import FieldFilter

TTL_S = 3600  # a phone that is off for longer gets no ring for an hour-old alert; it is in the Alerts tab
EMAILS_PER_QUERY = 30  # Firestore's limit for an "in" filter
MAX_PHONES = 500  # FCM's limit for one multicast


def firebase_app(key_path: str) -> firebase_admin.App:
    return firebase_admin.initialize_app(credentials.Certificate(key_path), name="nonna-hub")


class FamilyPush:
    def __init__(
        self,
        db: firestore.Client,
        home_id: str,
        app: firebase_admin.App | None = None,
        send: Callable = messaging.send_each_for_multicast,
    ):
        self._db = db
        self.home_id = home_id
        self._app = app
        self._send = send
        self._pushes: queue.Queue = queue.Queue()
        threading.Thread(target=self._push_forever, daemon=True).start()

    def push(self, alert_id: str, kind: str, severity: str, room: str, message: str, time_ms: int) -> None:
        """Queue one alert's push. Every value is a string, as FCM requires; room is empty for the whole home."""
        self._pushes.put(
            {
                "homeId": self.home_id,
                "alertId": alert_id,
                "type": kind,
                "severity": severity,
                "room": room,
                "message": message,
                "timeMs": str(time_ms),
            }
        )

    def flush(self, timeout_s: float) -> None:
        """Wait for the queued pushes, at most timeout_s: when the hub stops, and in tests."""
        deadline = time.monotonic() + timeout_s
        while self._pushes.unfinished_tasks and time.monotonic() < deadline:
            time.sleep(0.05)

    def _push_forever(self) -> None:
        while True:
            data = self._pushes.get()
            try:
                self._send_to_family(data)
            except Exception as error:  # the alert is in Firestore and on Telegram anyway
                print(f"Push of {data['alertId']} to the family app failed: {error}")
            finally:
                self._pushes.task_done()

    def _send_to_family(self, data: dict) -> None:
        phones = self._phones()
        if not phones:
            return
        message = messaging.MulticastMessage(
            fids=[fid for _, fid in phones],
            data=data,
            # High priority wakes a sleeping phone at once; a notice may wait (android/README.md).
            android=messaging.AndroidConfig(priority="high" if data["severity"] == "alert" else "normal", ttl=TTL_S),
        )
        batch = self._send(message, app=self._app)
        failures = []
        for (user, fid), response in zip(phones, batch.responses, strict=True):
            if isinstance(response.exception, messaging.UnregisteredError):
                # That phone signed out or removed the app (D48).
                user.update({"fcmInstallationIds": firestore.ArrayRemove([fid])})
            elif response.exception:  # FCM answers per phone instead of raising, so say why here
                failures.append(f"{type(response.exception).__name__}: {response.exception}")
        if failures:
            print(f"Push of {data['alertId']} failed for {len(failures)} of {len(phones)} phones: {failures[0]}")

    def _phones(self) -> list[tuple[firestore.DocumentReference, str]]:
        """(user document, Firebase installation id) for each phone of each member of the home."""
        home = self._db.collection("homes").document(self.home_id).get().to_dict() or {}
        emails = sorted({email.lower() for email in home.get("memberEmails", []) if isinstance(email, str)})
        phones = {}
        for start in range(0, len(emails), EMAILS_PER_QUERY):
            batch = emails[start : start + EMAILS_PER_QUERY]
            for user in self._db.collection("users").where(filter=FieldFilter("email", "in", batch)).stream():
                for fid in user.to_dict().get("fcmInstallationIds", []):
                    if isinstance(fid, str) and fid:
                        phones.setdefault(fid, user.reference)
        return [(user, fid) for fid, user in phones.items()][:MAX_PHONES]
