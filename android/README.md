# Android

The Kotlin apps of Nonna Watch, in one Gradle project:

- `:listener`: the app on the phones around the house. It records the room and streams the audio
  to the hub (`docs/api-contract.md`), or, in phone-only mode, checks it itself and writes alerts
  to Firestore (A10).
- `:family`: the family's app: sign in with Google, today's timeline, the alerts and the home's
  settings, live from Firestore (A7).
- `:core`: code both apps share: the room ids and the protocol (messages and audio frames).

## Setup (once)

1. Install Android Studio. It brings Java, the Android SDK and the emulator.
2. In Android Studio, open the `android` folder (not the repository root). It writes
   `local.properties` with the SDK path. That file is gitignored; never commit it.
3. Put `google-services.json` in `android/family/` **and** in `android/listener/`: the same file,
   which lists both apps. B sends it privately (D34, D42); it holds the Firebase project's keys, is
   gitignored, and is never committed or pasted anywhere. Neither app builds without it, and so
   neither do `gradlew test` and `gradlew assembleDebug`.
4. The first build of the listener needs the internet: it downloads the sound model for
   phone-only mode (A10, below) and keeps it in `android/listener/models/` (gitignored).

## Build and test

In Android Studio, pick the `listener` or the `family` run configuration and press Run. From a
terminal in `android/` (Windows PowerShell):

```
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat testDebugUnitTest assembleDebug
```

On a Mac: `JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew testDebugUnitTest assembleDebug`.

## Listener: listening (A2)

Fill in the hub settings (next section), pick the room, tap **Start listening** and allow the
microphone (and notifications, on Android 13+). A notification "Listening · Kitchen" appears and
stays while the phone listens; it is Android's rule that a microphone in the background is always
visible. The status line counts the seconds recorded; under it, a drawing shows how loud each
second of the last minute was (A4, below).

- Audio is recorded as the hub expects it: 16 kHz, mono, 16-bit, in one-second chunks, with the
  `VOICE_RECOGNITION` source so the phone does not boost a quiet room.
- Each second goes to the hub and is then thrown away. Nothing is saved on the phone.
- Listening goes on with the screen off and the app closed: the service holds a partial WakeLock
  and a Wi-Fi lock.
- **Stop listening** turns the microphone off; Android's microphone indicator disappears.
- The room cannot change while listening: the hub learns it once, when the phone connects.
- If Android kills the service, it does not come back by itself, because Android gives the
  microphone only to an app started from the screen. Open the app and tap Start again; the same
  after a reboot.

### Set battery to Unrestricted (once on every listener phone)

Phone makers stop apps that run in the background to save battery, and the listener is exactly
such an app. On each listener phone:

1. Long-press the Nonna Listener icon → **App info** (or Settings → Apps → Nonna Listener).
2. **Battery** (on some phones "App battery usage") → **Unrestricted**.

Some makers add their own limits on top. Usually:

- **Samsung:** also Settings → Battery → Background usage limits → **Never sleeping apps** → add
  Nonna Listener.
- **Xiaomi, Redmi, POCO:** also turn on **Autostart** for the app, set its battery saver to **No
  restrictions**, and lock the app in the recent-apps screen (padlock).

For other makers and newer menus, see https://dontkillmyapp.com. Do this before the one-hour
screen-off test (milestone M2) and before the demo.

## Listener: connecting to the hub (A3)

The phone keeps one WebSocket open to the hub, as `docs/api-contract.md` describes: it says
hello, waits for the hub's welcome, then sends one audio frame per second and a heartbeat (battery,
charging, paused) every 30 s.

Settings, filled in once per phone and kept on it:

- **Hub address**: the hub prints it when it starts, for example
  `ws://192.168.43.12:8000/ws/listener`. Hotspot addresses change between sessions, so check it
  each time.
- **Token**: `HUB_TOKEN` from the hub's `hub/.env` (see `hub/README.md`). It is kept only in the
  app's private storage on the phone and never written to the log.
- **Room**: one listener per room.

The second status line shows the link to the hub:

- `connected to <hub> · 40 s sent`: audio is reaching the hub.
- `hub not reachable. Trying again in 8 s`: the phone tries again by itself after 1, 2, 4, 8 and
  16 s, then every 30 s. Audio heard meanwhile is dropped, not kept for later. After Wi-Fi comes
  back it reconnects within 30 s.
- The phone stops for good, and the first line says why, when the hub refuses the token, when
  another phone takes over the same room, or when the hub rejects the hello. Fix the setting and
  tap Start again.

**Pause** turns the microphone and the light sensor off; the link and the heartbeats stay, so the
hub shows the room as paused, not offline. The family can pause and resume from the hub too.

### Connecting the emulator to a hub on the same PC

Start the hub on the PC (`hub/README.md`, "Let phones connect"), then use the address
`ws://10.0.2.2:8000/ws/listener` in the app: `10.0.2.2` is the emulator's name for the PC it runs
on. The hub prints `kitchen connected: Google sdk_gphone…` and then the sounds it hears. A real
phone instead uses the address the hub prints, on the same Wi-Fi or hotspot.

### On the emulator

The emulator's microphone hears nothing until you turn it on, and it is off again after every
emulator start: in the emulator's **⋯** (Extended controls) → **Microphone**, turn on **Virtual
microphone uses host audio input**. On Windows, also allow it under Settings → Privacy & security
→ Microphone → **Let desktop apps access your microphone**.

The emulator is for development only. For the demo, never run it on the hub laptop (D12); use real
phones.

## Listener: sound level and light (A4)

**The level drawing** (the form's "2D graphics" item) is drawn with Compose's Canvas under the
status line: one bar per second for the last minute, newest on the right, taller when louder. A
silent second is a thin line, so an empty box means no audio is arriving at all. The bars use a
decibel scale (the top 60 dB): a quiet room fills about a third, speech near the phone about three
quarters. Only these 60 numbers are kept, never the sound. After a pause the drawing starts empty.

**The light sensor** (the form's "MEMS sensor" item, D13) is the one next to the screen that
auto-brightness uses. While the phone listens, the line `Light: bright · 112 lux` shows its
reading, and each change goes to the hub as a `light` message (docs/api-contract.md):

- **dark** below 10 lux, **bright** above 30 lux. In between nothing changes, so a lamp near a
  limit does not flicker between the two.
- Only changes are sent. The first reading after Start (or after a pause) only sets the state:
  the light was already on or off, so the hub gets no "light on" for it.
- The message has the time of the change. The hub prints
  `kitchen      light dark (3 lux) at 03:12:40.5`.
- A change while the hub cannot be reached waits on the phone and goes later (A5, below).
- No permission is needed. A phone without a light sensor still listens; the line says so.

Known limits:

- The hub only prints light changes so far; they do not reach Firestore or the family app yet
  (edge track).
- Some phones turn the light sensor off with the screen. Check on each listener phone (below).
- A hand passing over the phone counts as dark and then bright again.

### Test the level drawing and the light on the emulator

1. Turn on the emulator's microphone (above), start listening, and talk: the bars grow while you
   speak. Silence gives thin lines.
2. In the emulator's **⋯** → **Virtual sensors** → **Additional sensors**, move **Light** to 200,
   then to 3, then to 20, then to 100. The light line follows each move. With the hub connected
   it prints `light dark` at 3, nothing at 20 (between the limits) and `light bright` at 100; at
   200 it prints `light bright` only if the slider started below 20.
3. Tap **Pause**: the drawing and the light line go away. Moving the slider now sends nothing.

### Test the light on a real phone

With the hub running, cover the sensor (top edge, near the front camera) with a finger: the hub
prints `light dark`; take the finger away: `light bright`. Then press the power button to turn the
screen off, wait 10 s, and cover and uncover the sensor again. If the hub prints nothing, that
phone stops the sensor with the screen off; note it for the report.

## Listener: light changes wait for the hub (A5)

When the hub cannot be reached (the hotspot dropped, the hub laptop restarted), the phone keeps
listening, but sound heard meanwhile is thrown away: the contract never keeps audio. Light changes
are small, so they wait instead, in a local database (Room, the form's "Local DB" item):

- Every light change is saved first and sent from there. After the next welcome the waiting ones
  go out, the oldest first, each with the time it happened (the contract allows this), and are
  then deleted. The hub prints them with that time, so a line can say 23:40 while the clock says
  23:55.
- While some wait, the hub line says so: `Hub: hub not reachable. Trying again in 8 s · 2 light
  changes waiting`.
- They survive Stop, closing the app and a restart of the phone; the next time the phone connects
  they are sent.
- Only light changes are kept. Not audio (the contract), not heartbeats (only the battery now
  matters), not a check-in answer (after a lost connection the hub has already alerted).
- Limits: changes older than 24 hours are deleted, and at most 500 are kept, the newest. A change
  saved for another room is deleted when the phone starts in a new room, since the hub would file
  it under the new one.
- The database is in the app's private storage and is not backed up (`allowBackup="false"`). A
  database problem (for example a full phone) is logged and listening goes on.

Known limit: the hub sends no receipt for a light message, so a change handed to the connection in
the moment it breaks can still be lost. Fixing that needs a protocol change.

### Test it (emulator or phone, with the hub)

1. Start listening while the hub runs. Move the emulator's Light slider (or cover the phone's
   sensor) once: the hub prints the change at once.
2. Make the hub unreachable: stop the hub (Ctrl+C), or turn on airplane mode on the phone. The hub
   line says `hub not reachable`.
3. Move the slider to 3, wait a little, then to 100. The hub line ends with `2 light changes
   waiting`.
4. Start the hub again (or turn airplane mode off). Within 30 s the phone reconnects, the hub
   prints `light dark` and `light bright` with the earlier times, and `waiting` disappears.
5. Through a restart: repeat step 2 and 3, then tap **Stop listening**, swipe the app away, open it
   and tap **Start listening** with the hub running. The waiting changes are sent after the welcome.

To see the database itself, run the app from Android Studio and open **View → Tool Windows → App
Inspection → Database Inspector**: the table `waiting_lights` in `listener.db` fills while the hub
is out of reach and empties after the reconnect.

## Listener: the check-in question (A6)

When the hub wants to know if she is all right (for example a thud and then 10 s of silence), it
sends `ask`. The phone then:

1. Plays the family's recorded question if the hub has sent one, otherwise speaks the hub's text
   ("Stai bene?") in the home's language with the phone's text-to-speech.
2. Plays it as an **alarm**, so it is heard when the phone is on silent or vibrate.
3. Keeps streaming the microphone meanwhile.
4. Tells the hub when the question ended (`ask_played`). The hub ignores the question itself and
   listens for 30 s: "sto bene" means no alert; "aiuto", "non sto bene", or no answer, alerts the
   family.

The third status line shows the last question: `Check-in question: played at 14:02:31`, or
`not played, …` and why. When it cannot play, the phone says so at once and the hub alerts the
family straight away instead of waiting 20 s.

| Sent to the hub | Meaning | Fix |
|---|---|---|
| `no_audio_output` | The alarm volume is at zero, or Do Not Disturb is on total silence. | Turn the alarm volume up. |
| `no_voice_for_language` | Text-to-speech has no voice for the home's language. | Settings → System → Languages → Text-to-speech output → the engine's settings → Install voice data. Menu names differ by maker. |
| `no_text_to_speech` | The phone has no text-to-speech. | Install "Speech Services by Google" from the Play Store. |
| `text_to_speech_failed`, `playback_failed` | It started but did not work. | Try the Test button; restart the phone. |
| `timeout` | It had not finished after 20 s, when the hub stops waiting. | Try the Test button. |
| `busy` | The hub asked again while a question was playing. The hub promises not to. | Tell the hub developer. |
| `paused` | The listener is paused (its Pause button, or the family paused it), so it does not speak; it answers at once instead of playing. | Nothing; tap Resume to listen again. |

### Test the question (no hub needed)

Under **Check-in question**, pick a language and tap **Test the question**. The phone speaks it as
an alarm and shows `played, 1.8 s` or why it could not. It works without a hub and while not
listening. Do this on every listener phone before the demo, especially for Urdu and Bosnian,
which some phones have no voice for (`docs/api-contract.md`). The test always uses the phone's
voice, never the family's recording.

### Test with the hub

1. Start listening with the hub's address and token.
2. On the hub's `/docs` page (`http://<hub address>:8000/docs`), click Authorize, enter the token,
   and run `POST /ask` with your room.
3. The phone speaks the question. The hub prints `asked: Stai bene?`, then `check-in question
   played`, then the result of the check.
4. Stay silent: the check ends with no answer. Say "sto bene": the check ends with fine.

### The family's recording

The hub sends `checkin_clip` after the welcome when the family has recorded a question, and again
when it changes. The phone keeps it in its private storage, replaces it with the next one, and
deletes it when the family deletes theirs (`clip_id: null`). That recording is the family's
message, not sound from the home, which is never saved. The family records it in the family app
(A8, Settings → Check-in question); without a recording, the phone speaks the text.

### Why the phone's voice goes through a file

The phone's voice is written to a short file in the app's cache and played from the app, then the
file is deleted. Text-to-speech normally plays its sound inside the voice app, and Android 17 may
silence a background app's sound unless it comes from a foreground service the person started on
screen. The listening service is one (the Start button), so sound played from the app itself is
allowed.

## Family app: sign-in, today, alerts, settings (A7)

The family's app reads the home from Firestore (`docs/firestore-schema.md`) and shows it live: a
new sound or alert appears about a second after the hub writes it.

- **Sign in with Google.** Use the Google account that is in the home's `memberEmails` (for the
  team, your Sapienza account, D42). Firebase keeps you signed in. The security rules show a home
  only to its members, so another account sees "not in any home yet".
- **The home.** With one home it opens by itself; with more, you pick one and the app remembers it.
- **Today**: today's sounds, the newest on top: "Water tap, faucet · Kitchen · 08:12 · 2 min".
  "Today" and all times are in the home's time zone (`Europe/Rome` for Maria), not the phone's,
  and at the home's midnight the list starts over. Only the hub's sound names are shown, never
  what was said (D25).
- **Alerts**: the newest 50, with what happened, the room and time, the message the family got,
  the voice check (all well, asked for help, no answer, could not play, waiting), the follow-up,
  and the status (new, seen by…, resolved by…). Marking an alert seen or resolved comes with the
  notifications (A8).
- **Settings**: the home's languages, help words per language (separated by commas), and family
  contacts. Save writes only these fields, which the rules allow; what someone else saves shows up
  until you start editing. The hub follows them live (E8, D53): a saved change reaches the phones
  already connected, without a restart. A hub started with `--languages` uses those languages
  instead of the saved ones.

Push notifications and call buttons came with A8, the timeline chart and the offline copy in Room
with A9, the photo and the home's location with A12 (below).

### What sign-in needs

- `google-services.json` in `android/family/` (Setup, above).
- The SHA-1 of the PC that builds the app, registered in Firebase by B (D34):
  `.\gradlew.bat :family:signingReport`, the `SHA1` of the `debug` variant. Each PC has its own.
- On the emulator, an image **with Google Play** (Device Manager shows the Play Store icon), and the
  Google account added in the emulator's Settings → Accounts. A real phone works as it is.

### Test it

1. Run the `family` configuration and tap **Sign in with Google**; pick the account. Maria's home
   opens on **Today**.
2. With the hub running with Firestore (E6), make a sound near a listener (tap water, talk): it
   appears on top of Today within about a second. The seed's fake history (C4) shows under Today
   only for today's part of it.
3. **Alerts** lists the home's alerts. On the hub's machine, a help word ("aiuto") makes a new one
   appear at the top.
4. **Settings**: untick and tick a language, change a help word, add a contact, **Save**. The page
   says "Saved." In the Firebase console (Firestore → `homes/maria`), the fields have changed.
   **Undo changes** goes back to what is saved.
5. **Sign out**, then sign in with a Google account that is not in `memberEmails`: the app says it
   is not in any home (M4: "a second Google account cannot read the home").

### When sign-in does not work

| The app says | Usually means |
|---|---|
| Android found no Google account to use… | No Google account on the phone, or this PC's SHA-1 is not registered in Firebase. |
| Sign-in did not work: … developer console … | This PC's SHA-1 is not registered, or `google-services.json` is older than the registration. |
| This account is not in any home yet | The email is not in `homes/{id}.memberEmails` (lowercase). |
| Firestore refused: this account is not in the home's memberEmails | The same, for one list; or the rules changed. |
| Firestore cannot be reached; check the internet | No network; the lists show what Firestore kept. |

## Family app: alerts on the phone (A8)

- **Push notifications.** A new alert pops up on every signed-in family member's phone, also with
  the app closed. Two channels, which can be set apart in Android's settings: **Alerts** (help
  word, fall, screaming, glass, smoke alarm, a phone or the hub offline) ring and pop up;
  **Notices** (water left running, a phone working again) arrive quietly. On Android 13+ the app
  asks for the notification permission right after sign-in; if it is refused, the Alerts tab says
  how to turn it on. Tapping a notification opens the Alerts tab.
- **Call buttons** on the notification, at most three (Android shows no more):
  **Call Maria** (the family contact whose role is `self`, Maria's own phone), **Call Rosa** (the
  first contact whose role is `neighbour`), and **Call 112**, always. A contact without a number is
  left out. The buttons open the dialer with the number filled in; the person presses call. Put
  Maria's own number in Settings → Family contacts with the role `self`.
- **Seen and Resolved** in the Alerts tab move the alert forward (`sent` → `seen` → `resolved`)
  with your email and the time, so the rest of the family sees someone is on it. Resolving a new
  alert also marks it seen. The rules allow only forward.
- **The check-in question in your voice**, at the bottom of Settings: Record (at most 10 s, it
  stops by itself), Play, Save recording or Discard; later Play or Delete. It is saved in
  `homes/{id}.checkInClip` as base64 (Path B), about 40 KB, in the home's first language, with a
  `recordedAt` time for the hub to use as `clip_id`. The microphone permission is asked when you
  tap Record.
- **Which phones get the pushes.** Since FCM 25.1.0 a phone registers by its *Firebase
  installation ID* (the old token calls are deprecated; the manifest turns the new way on with
  `firebase_messaging_installation_id_enabled`). After sign-in the app registers the phone, and
  the id goes into `users/{uid}.fcmInstallationIds`, with `email`, `displayName` and `homes`.
  Sign out first removes the id and unregisters the phone (at most 5 s without network; sign-out
  then goes ahead, and FCM still refuses messages to an unregistered phone).

Done by the hub, not the app:

- **The pushes.** On Spark there are no Cloud Functions, so the hub sends them with the Firebase
  Admin SDK (FCM is free on Spark): one for every alert it raises, and again when the alert's voice
  check result or follow-up comes (D48, D52, `hub/nonna_hub/push.py`). Phone-only alerts (A10)
  get no push. To test the app without the hub, use the Firebase console (below).
- **The recording.** The hub reads `homes/{id}.checkInClip` and sends it to each listener phone
  as `checkin_clip` (docs/api-contract.md), when the phone connects and again whenever the
  recording changes (E8, D49). The listener plays it (A6).

Left out:

- `timings.alertReceivedMs`: the schema says the family app adds it, but the rules let the app
  change only `status`, `answeredBy`, `seenAt` and `resolvedAt`, so it is left out.

### The push message

What the hub sends (`hub/nonna_hub/push.py`). One FCM message per alert, to each phone of each
member of the home:

- **To:** every id in `users/{uid}.fcmInstallationIds` of each user whose `email` is in
  `homes/{homeId}.memberEmails`. Send it with `fid`, not `token`: these are installation ids.
- **Data only:** no `notification` part. With one, Android shows the message itself while the app
  is closed, without the call buttons.
- **All data values are strings** (FCM's rule), and the keys are exactly these:

| Key | Needed | Example | Meaning |
|---|---|---|---|
| `homeId` | yes | `maria` | The home's document id. |
| `alertId` | yes | `help_word_bathroom_1795698192400` | The alert's document id in `homes/{homeId}/alerts`. A second message with the same `alertId` replaces the notification instead of adding one: send again when the voice check result or the follow-up comes. |
| `type` | no | `help_word` | D32's names; the notification's title says it in words ("Help word heard"). |
| `severity` | no | `alert` | `alert` rings on the Alerts channel; `notice` arrives quietly. Missing: `alert`. |
| `room` | no | `bathroom` | A room id (D22), or empty for the whole home. |
| `message` | no | `Maria may need help. Heard 'aiuto' in the bathroom at 14:03.` | The alert's `message`, the notification's text. Missing: the title. |
| `timeMs` | no | `1795698192400` | The alert's `time` in Unix ms, shown as the notification's time. |

The whole message (FCM HTTP v1):

```json
{
  "message": {
    "fid": "<one id from users/{uid}.fcmInstallationIds>",
    "android": { "priority": "high", "ttl": "3600s" },
    "data": {
      "homeId": "maria",
      "alertId": "help_word_bathroom_1795698192400",
      "type": "help_word",
      "severity": "alert",
      "room": "bathroom",
      "message": "Maria may need help. Heard 'aiuto' in the bathroom at 14:03.",
      "timeMs": "1795698192400"
    }
  }
}
```

`priority: high` wakes a sleeping phone at once; a notice may use `normal`. `ttl: 3600s`: a phone
that is off for longer gets no ring for an hour-old alert; it is in the Alerts tab anyway.

With the Python Admin SDK (`firebase-admin` 7.5.0 or newer, which has `fids`):

```python
from firebase_admin import messaging

batch = messaging.send_each_for_multicast(messaging.MulticastMessage(
    fids=fids,  # at most 500
    data={"homeId": "maria", "alertId": alert_id, "type": "help_word", "severity": "alert",
          "room": "bathroom", "message": text, "timeMs": str(time_ms)},
    android=messaging.AndroidConfig(priority="high", ttl=3600),
))
```

An id whose send fails with "not found" (`messaging.UnregisteredError`) belongs to a phone that
signed out or removed the app: remove it from that `users/{uid}.fcmInstallationIds`.

### Test it

1. Run the `family` configuration and sign in; allow notifications.
2. **Settings → Family contacts:** add Maria's number with the role `self` (any number for a test),
   keep the neighbour, **Save**.
3. **A push without the hub:** in the Firebase console, **Messaging → New campaign →
   Notifications**, any title and text, target the app `app.nonnawatch.family`, and under
   **Additional options → Custom data** add `homeId` = `maria`, `alertId` = `test-1`, `type` =
   `help_word`, `room` = `bathroom`. With the app **open**, the notification "Help word heard ·
   Bathroom" comes with **Call Maria**, **Call Neighbour**, **Call 112**; each opens the dialer.
   With the app **closed**, Android shows the console's own title and text without buttons
   (the console always adds a `notification` part), and tapping it opens the Alerts tab. The
   console's "Send test message" asks for an old-style token, which this app no longer has.
4. **Alerts tab:** tap **Seen** on a new alert, then **Resolved**. In the Firebase console
   (Firestore → `homes/maria/alerts/…`) `status`, `answeredBy`, `seenAt` and `resolvedAt` change.
5. **Settings → Check-in question:** **Record**, say "Mamma, stai bene?", **Stop**, **Play**,
   **Save recording**. `homes/maria` gets `checkInClip`. **Play** and **Delete** work on the saved one.
6. **Sign out:** `users/{uid}.fcmInstallationIds` in Firestore loses this phone's id.

## Family app: today's chart and the phone's copy (A9)

- **The chart.** At the top of Today, drawn on a Canvas: the home's day from midnight to midnight
  in the home's time zone, one row per room that had sounds, one bar per sound, lines at 00, 06,
  12, 18 and 24, and a line at now that moves on each minute. The colour says the kind of sound:
  **Safety** (scream, crying, thud, glass, smoke alarm), **Water** (tap, toilet), **Cooking,
  chores**, **Voice, steps**, **Doors, phone** (also doorbell and alarm clock), **TV, other**.
  The legend under the chart shows only today's kinds; the colours (Okabe and Ito's) are told
  apart also with colour blindness. A two-second door still gets a thin bar. On the days the
  clocks change (23 or 25 hours) the hours stay where they belong. TalkBack reads "Chart of
  today's sounds by room: Kitchen 12 sounds, …". The list stays under the chart.
- **This phone's copy (Room).** Today shows a copy kept in the app's database (`family.db`,
  tables `cached_events` and `cached_days`). While the tab is open, each answer from Firestore's
  server replaces that home's copy and notes the time. Without internet Today still opens with
  the day as it last was:
  - for the first 5 s nothing extra shows (the server usually answers within a second);
  - then **"Offline · last updated 14:02"**, or "Offline · nothing saved on this phone yet today";
  - if Firestore refuses, **"Not updating: … · last updated 14:02"** in red, and the copy stays.
  - At the home's midnight Today starts over; the first answer of the new day deletes yesterday's.
  - **Sign out deletes the copy** of every home, so the next person on this phone sees none of it.
- Firestore keeps its own copy on the phone too. The app uses Firestore's answers from that copy
  only to notice that it is offline: what Today shows always came from the server, and "last
  updated" says when.
- No new library: the same Room 2.8.5 and KSP as the listener (A5).

### Test events in Firestore

The chart needs sounds from **today**. Three ways:

1. **The hub** (Ebrahim's PC, E6) with a listener phone: tap water or talk near the phone. Each
   sound shows on Today about a second after it ends.
2. **B's seed tool** (C4), on a PC that has `uv` (B's or Ebrahim's, not this one). From `cloud/`:
   `uv run python -m nonna_cloud.seed --days 0 --today-until 10:30` writes Maria's usual day up
   to 10:30, and no history (`--days 0`). Pick a time before now, or bars show up after the now
   line. It keeps the home's settings, its events
   have `source` = `seed`, and running it again overwrites the same ones. Leave out `--clear`: it
   deletes all seed events, also the history the routine checks learn from.
3. **By hand** in the Firebase console: **Firestore Database → `homes` → `maria` → `events` →
   Add document**, **Auto-ID**, with these fields (the hub also writes `deviceId` and
   `confidence`; the app does not need them):

| Field | Type | Example |
|---|---|---|
| `room` | string | `kitchen` (or `bathroom`, `bedroom`, `living_room`, `hallway`) |
| `sound` | string | `Water tap, faucet` (the list shows it) |
| `category` | string | `water` (the bar's colour: `thud`, `speech`, `cooking`, `door`, `tv_music`, …) |
| `start` | timestamp | today 08:10 |
| `end` | timestamp | today 08:12, not before `start` |
| `source` | string | `seed`, so B's `--clear` can remove it later |

The console's time picker uses the browser's time zone, and the chart uses Rome's; on a PC in
Italy they are the same. The console writes past the security rules, so it needs only access to
the Firebase project (D42).

### Test it

1. Put four or five events from today in Firestore, in two or three rooms and with different
   categories. Run `family` and sign in: **Today** shows the chart over the list, a row per room,
   and the now line at the right place for Rome's time.
2. Add one more in the console: a new bar and a new row in the list appear within a second or two.
3. **Offline:** turn on aeroplane mode (on the emulator: swipe down twice, **Airplane mode**).
   Within some seconds "Offline · last updated …" shows over the chart, and the chart stays.
4. **Offline from the start:** with aeroplane mode still on, swipe the app away in Recents and open
   it again: Today shows the same chart at once, and after 5 s "Offline · last updated …".
5. Turn aeroplane mode off: the line goes away, and events added meanwhile appear.
6. **The copy itself:** in Android Studio, **App Inspection → Database Inspector →
   `family.db`** shows `cached_events` (today's events) and `cached_days` (when they were saved).
   **Sign out**, refresh the inspector: both tables are empty.

## Family app: the photo and the home's location (A12)

Two more parts of **Settings**, under the check-in question, each saved on its own (D60):

- **Photo of Maria.** **Take a photo** opens the camera (CameraX; **Flip** switches to the front
  one). ML Kit's face detector checks the picture on the phone, offline: its model is inside the
  app. With no face, or more than one, the app says so and the camera stays open. With exactly
  one, it crops a square around the face (1.8 times the face's size), shrinks it to 320 × 320 px
  and shows it to keep or retake. **Save photo** writes it into `homes/{id}.photo` as a base64
  JPEG of a few tens of KB (Path B: no Cloud Storage; the rules cap it at 200,000 characters). It
  then shows, round, next to the home's name for every member. **Delete** removes it.
- **Where the home is.** **Save my current location**, tapped while standing in the home, asks for
  location access, takes the phone's position from Google's fused location (GPS, Wi-Fi and cell
  towers, so it also works indoors) and saves it as `homes/{id}.location`, a geopoint. A position
  that could be more than 100 m off is refused, with a note: that includes every approximate one,
  which Android blurs to about 2 km, so allow **precise** location when asked. Every alert card then has a **Directions** button that opens
  Google Maps with the way there; **Open in Maps** under the saved position does the same.

Only the cropped photo and the two coordinates leave the phone; the full picture stays on it.

### Test it

1. Settings → **Take a photo**, allow the camera. Point it at a wall and tap **Capture**: "No face
   found…", and the camera stays open. Point it at one person: the cropped circle appears.
   **Save photo**: "Saved…", and the photo shows next to "Maria's home" at the top. In the
   Firebase console, `homes/maria.photo` has `mime`, `base64` and `takenAt`.
2. A picture of two people: "2 faces found…".
3. Settings → **Save my current location**, allow location: "Saved…" and the coordinates appear.
   On **Alerts**, each card has **Directions**, which opens Maps with the route to that point.
4. Deny the camera or the location permission: the app says where to allow it. Allow only the
   approximate location: "Not saved: this position could be … m off", and nothing is saved.

On the emulator the camera shows a made-up room with no face; set the AVD's front or back camera
to **Webcam0** (Device Manager → Edit → Advanced settings) to use the laptop's. Its location is
the one set in Extended controls → Location.

## Listener: phone-only mode (A10)

**Where the sound goes** is a new setting on the listener, the `target` of
`docs/firestore-schema.md`:

- **Hub**: streams to the hub on the home network, as before.
- **Cloud**: the same protocol to the hub's Cloud Run copy (C8), with its own address
  (`wss://…/ws/listener`) and token. Both addresses are kept, so switching for an experiment needs
  no retyping. Unused: C8 was dropped with billing Path B (D59), so there is no Cloud Run hub to
  connect to.
- **Phone only**: no hub. The phone runs YAMNet itself and writes alerts to Firestore.

### What phone-only mode does

- **YAMNet on the phone** through MediaPipe's audio classifier (`tasks-audio` 1.2.3), the form's
  "on-device NN model". It is Google's `yamnet.tflite`, **the same file the hub runs** (D21). The
  build downloads it from Google's versioned address and checks its SHA-256 (the hub's), so it
  cannot change or be swapped; the label list inside it is unpacked next to it. A copy stays in
  `listener/models/` (gitignored), so later builds, also after a clean, need no internet.
- **The hub's ears and rules.** The same 0.975 s windows overlapping by half, the same 19
  household categories with the same labels and thresholds (`hub/nonna_hub/categories.py`), and
  the same rules (`rules.py`): a scream, crying or moaning, breaking glass or a smoke alarm alerts
  at once; a thud alerts if 10 s pass without a sign of life (speech, steps, a door, a cough,
  cooking, the toilet, grooming; a TV does not count); each kind at most once a minute. Unit tests
  read the hub's Python files and the security rules and fail if the phone's copy drifts.
- **Five kinds of alert**, the ones the rules let a phone create: `scream`, `distress`, `thud`,
  `glass`, `smoke_alarm`, with `source` = `phone`, the hub's id (`thud_kitchen_<ms>`) and the hub's
  message ("Nonna Watch: Screaming heard in the kitchen at 14:03:12."). `timings` has
  `capturedMs` (when it was heard), `aiDoneMs` (when the phone decided) and `alertSentMs` (when it
  handed the alert to Firestore), for Experiment 1. The rules let nobody change an alert
  afterwards, so the phone cannot add a later time.
- **Heartbeat**: `homes/{id}/devices/listener-<room>` every 5 minutes, with `target` = `local`, the
  battery, and `online` = false when listening stops.
- **Without internet** the alert waits in Firestore's queue on the phone and goes out when the
  internet is back; the screen says "not in Firestore yet" until then.
- **Signed in as a family member** (Google, as in the family app): the rules let only someone in
  the home's `memberEmails` write. With one home it is chosen by itself.

What it does **not** do (D4): no help words ("aiuto" needs Whisper), and no "Are you okay?"
question, because the phone cannot understand the answer; so a thud or glass alerts without it,
unlike the hub. No running-water notice, no timeline events and no light changes (the rules do
not let a phone write them), and so the light sensor stays off. No push and no Telegram message
either: the hub sends those only for its own alerts. The family sees the alert in the family app's
Alerts tab.

The screen shows "Phone only: alerts go to Maria's home · 2 alerts saved", **"Hearing: water
(Water tap, faucet, 64 %)"** (the strongest sound on the list in the last second, to check a test
sound by eye), and "Last alert: Screaming in the kitchen at 14:03:12, saved in Firestore".

**Size:** MediaPipe's engine is about 30 MB for each kind of phone processor, stored uncompressed
so it loads straight from the app. The listener carries three: 64-bit and 32-bit ARM for phones,
and x86_64 for the emulator; the old 32-bit x86 emulator type is left out. The debug app is about
113 MB, the family app about 19 MB. It is 16 KB-page aligned, so it also runs on the newest phones.

### What it needs

- `google-services.json` in `android/listener/` (Setup, above). The listener app
  (`app.nonnawatch.listener`) is already registered in the Firebase project.
- **The SHA-1 of the PC that builds the app, registered for the listener app** in Firebase
  (Project settings → Your apps → the listener → Add fingerprint): `.\gradlew.bat
  :listener:signingReport`, `SHA1` of `debug`. Each app needs it, even with the same SHA-1.
- A Google account on the phone that is in `homes/maria.memberEmails`.
- The current `cloud/firestore.rules` **deployed** in Firebase (B): Firestore → Rules shows
  `validPhoneAlert`.

### Test it

On a real phone (the emulator's microphone works too, but a real room is the test):

1. Run `listener`. Under **Where the sound goes** pick **Phone only**, tap **Sign in with Google**
   and pick the account: "Signed in as …" and "Home: Maria". Pick the room, **Start listening**.
2. "Phone only: loading the sound model…", then "alerts go to Maria's home · 0 alerts saved".
   Talk, run the tap, close a door: the **Hearing** line follows (speech, water, door).
3. **Scream**, or play a screaming clip from a laptop near the phone. Within a second or two:
   "Last alert: Screaming in the kitchen at …, saved in Firestore". The family app's **Alerts**
   tab shows it, and the Firebase console has `homes/maria/alerts/scream_kitchen_<ms>` with
   `source` = `phone` and `timings`. A second scream within the minute does not alert again.
4. **Thud:** drop a heavy bag near the phone and stay still and quiet: after 10 s "Thud, then no
   movement". Again, but talk or walk within the 10 s: no alert. YAMNet scores thuds weakly; if
   **Hearing** never says "thud", try something heavier or closer.
5. **Glass:** play a breaking-glass clip: "Glass breaking", at once.
6. **Offline:** aeroplane mode on, make a scream: "not in Firestore yet", and the first line
   counts it. Aeroplane mode off: "saved in Firestore", and the alert appears in the family app.
7. **Heartbeat:** the console's `homes/maria/devices/listener-kitchen` has `target` = `local` and
   `lastHeartbeat` now. **Stop listening**: `online` turns false.
8. Pick **Hub** again and start: it streams to the hub exactly as before.

### When it does not work

| The listener says | Usually means |
|---|---|
| Not listening: sign in with Google first… | Sign in under **Phone only**. |
| Android found no Google account to use… / Sign-in did not work: … developer console … | No Google account on the phone, or this PC's SHA-1 is not registered **for the listener app**. |
| … is not in any home's memberEmails | Add the email to `homes/maria.memberEmails` (lowercase). |
| refused by Firestore: PERMISSION_DENIED … / heartbeat refused | The rules in Firebase are older than `cloud/firestore.rules`, or the account is not a member. |
| Not listening: the sound model could not be loaded … | The app was built without the model; build again with the internet on. |
