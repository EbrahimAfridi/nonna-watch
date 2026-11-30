from types import SimpleNamespace

from firebase_admin import messaging

from nonna_hub.push import FamilyPush


class MembersDb:
    """As much of firestore.Client as FamilyPush reads: homes/maria's members and the users' phones."""

    def __init__(self, member_emails, users):
        self.member_emails = member_emails
        self.users = users  # uid -> user document
        self.updates = []  # (uid, fields) for each update()

    def collection(self, name):
        return Collection(self, name)


class Collection:
    def __init__(self, db, name):
        self.db = db
        self.name = name
        self.emails = []

    def document(self, doc_id):
        return Document(self.db, doc_id)

    def where(self, filter):
        assert (filter.field_path, filter.op_string) == ("email", "in")
        self.emails = filter.value
        return self

    def stream(self):
        for uid, user in self.db.users.items():
            if user["email"] in self.emails:
                yield SimpleNamespace(reference=Document(self.db, uid), to_dict=lambda user=user: user)


class Document:
    def __init__(self, db, doc_id):
        self.db = db
        self.doc_id = doc_id

    def get(self):
        return SimpleNamespace(to_dict=lambda: {"memberEmails": self.db.member_emails})

    def update(self, fields):
        self.db.updates.append((self.doc_id, fields))


class FakeFcm:
    """Stand-in for messaging.send_each_for_multicast: the given installation ids are no longer registered."""

    def __init__(self, unregistered=()):
        self.unregistered = set(unregistered)
        self.messages = []

    def __call__(self, message, app=None):
        self.messages.append(message)
        gone = messaging.UnregisteredError("Requested entity was not found.")
        return SimpleNamespace(
            responses=[SimpleNamespace(exception=gone if fid in self.unregistered else None) for fid in message.fids]
        )


def family(fcm, users=None):
    users = users or {
        "luca": {"email": "luca@gmail.com", "fcmInstallationIds": ["luca-phone", "luca-tablet"]},
        "dua": {"email": "dua@uniroma1.it", "fcmInstallationIds": ["dua-phone"]},
        "someone": {"email": "someone@else.com", "fcmInstallationIds": ["not-a-member"]},
    }
    return MembersDb(["Luca@gmail.com", "dua@uniroma1.it"], users), fcm


def test_an_alert_goes_data_only_to_every_phone_of_every_member():
    db, fcm = family(FakeFcm())
    pusher = FamilyPush(db, "maria", send=fcm)

    pusher.push("help_word_kitchen_1795698192400", "help_word", "alert", "kitchen", "Help word heard.", 1795698192400)
    pusher.flush(5)

    [message] = fcm.messages
    assert sorted(message.fids) == ["dua-phone", "luca-phone", "luca-tablet"]
    assert message.data == {
        "homeId": "maria",
        "alertId": "help_word_kitchen_1795698192400",
        "type": "help_word",
        "severity": "alert",
        "room": "kitchen",
        "message": "Help word heard.",
        "timeMs": "1795698192400",
    }
    assert message.notification is None  # with one, Android would show it without the call buttons
    assert (message.android.priority, message.android.ttl) == ("high", 3600)


def test_a_notice_does_not_wake_the_phone():
    db, fcm = family(FakeFcm())
    pusher = FamilyPush(db, "maria", send=fcm)

    pusher.push("water_running_bathroom_1", "water_running", "notice", "bathroom", "Water running.", 1)
    pusher.flush(5)

    assert fcm.messages[0].android.priority == "normal"


def test_a_phone_that_signed_out_is_removed_from_its_member():
    db, fcm = family(FakeFcm(unregistered=["luca-tablet"]))
    pusher = FamilyPush(db, "maria", send=fcm)

    pusher.push("thud_kitchen_1", "thud", "alert", "kitchen", "Possible fall.", 1)
    pusher.flush(5)

    [(uid, fields)] = db.updates
    assert uid == "luca" and fields["fcmInstallationIds"].values == ["luca-tablet"]


def test_a_home_whose_members_have_no_phones_sends_nothing():
    db, fcm = family(FakeFcm(), users={"luca": {"email": "luca@gmail.com"}})
    pusher = FamilyPush(db, "maria", send=fcm)

    pusher.push("thud_kitchen_1", "thud", "alert", "kitchen", "Possible fall.", 1)
    pusher.flush(5)

    assert fcm.messages == []


def test_a_push_fcm_refuses_is_reported(capsys):
    class RefusingFcm(FakeFcm):
        def __call__(self, message, app=None):
            self.messages.append(message)
            refused = messaging.ThirdPartyAuthError("Auth error from APNS or Web Push Service")
            return SimpleNamespace(responses=[SimpleNamespace(exception=refused) for _ in message.fids])

    db, fcm = family(RefusingFcm())
    pusher = FamilyPush(db, "maria", send=fcm)

    pusher.push("thud_kitchen_1", "thud", "alert", "kitchen", "Possible fall.", 1)
    pusher.flush(5)

    assert "Push of thud_kitchen_1 failed for 3 of 3 phones: ThirdPartyAuthError" in capsys.readouterr().out
    assert db.updates == []  # only phones that signed out are removed
