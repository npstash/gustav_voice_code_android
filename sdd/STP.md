# Software Test Plan (STP) — gustaw_voice_code_android

The tests of the Android app. `run.sh test` runs the tests of the module `core` on the JVM. CI runs it. The tests of `core` use fakes of the ports of section 6.2.1 of [DESIGN.md](DESIGN.md).

## 1. Unit tests

| Test | Description | API |
| --- | --- | --- |
| **MISSING:** a unit test of the content items | Parses a valid and an invalid example of each item type of the service, and writes each valid item back as JSON. Expected: each valid item gives its Kotlin type and the same JSON; an unknown field is ignored; an item of an unknown type is dropped. | model of `core` |
| **MISSING:** a unit test of the content channel with two receivers | Registers the receiver of the screen and a second receiver, then publishes 1000 items of all types. Expected: both receivers get 100 % of the items in the same order (QAS-007). | content channel |
| **MISSING:** a unit test of a slow and a failed receiver | Registers a receiver that waits, one that throws an error and one normal receiver, then publishes items. Expected: the normal receiver gets each item at once; the slow one gets each item later in order; the failed one is removed. | content channel |
| **MISSING:** a unit test of the replay of the content channel | Publishes the start items and more items of a connection, then registers a receiver. Expected: the receiver gets the items since the last Hello, at most CHANNEL_REPLAY_MAX, then each new item. | content channel |
| **MISSING:** a unit test of the connect of the session | Runs Connect with a fake `ServiceLink` that answers the login, the join and Hello. Expected: the calls come in the order login, join, Hello with SPEECH_SIDE; the item `app.connection` Connected goes to the channel; the start items follow in order. | session |
| **MISSING:** a unit test of the failed logins | Lets the fake `ServiceLink` answer `401`, `429` with `retry_after_s`, `503` and no answer in LOGIN_TIMEOUT. Expected: `Failed` with "login failed" and no retry; `Failed` with the time of the block and no retry; `Reconnecting` with a retry every REJOIN_INTERVAL for `503` and the timeout. | session |
| **MISSING:** a unit test of the rejoin | Lets the fake `ServiceLink` report a disconnect with another reason than duplicate identity, with a fake clock. Expected: a login and a join every REJOIN_INTERVAL until one works; then Hello; Disconnect stops the tries. | session |
| **MISSING:** a unit test of a replaced connection | Lets the fake `ServiceLink` report a disconnect with the reason duplicate identity. Expected: the state `Replaced` with its message; no rejoin; the foreground service ends. | session |
| **MISSING:** a unit test of the check of `seq` | Gives items with a gap in `seq`. Expected: a WARNING; each item goes to the channel. | session |
| **MISSING:** a unit test of the speech player | Gives the speech items of two outputs with parts in two languages to a fake `SpeechEngine`. Expected: the items play in order, each part in its language; `started` comes before the first part and `ended` after the last part of each item; a failed item gives `failed` and the next item plays. | speech player |
| **MISSING:** a unit test of the sounds | Gives the item `sounds`, then a speech item with a sound. Expected: the fake `SoundPlayer` plays the sound of the number, with the reports. | speech player |
| **MISSING:** a unit test of the logic of Conversation | Gives actions and content items: history entries, `history_end`, new entries, `state`, `delivery`. Expected: the history replaces the entries; new entries come at the end; at most CHAT_ENTRIES_MAX entries; the delivery result is at its entry; `SendTyped` without a connection sends nothing. | logic of Conversation |
| **MISSING:** a unit test of the logic of Log | Gives `log` items and changes the level filter, for an administrator and for another user. Expected: the lines at or above the filter; at most LOG_LINES_MAX lines; `available` is false for another user. | logic of Log |
| **MISSING:** a unit test of the logic of Commands | Gives a `catalog`, runs a command, gets a `command_output` with choices, and selects a choice with a value. Expected: the call `voice_code.run` has the command, the choice and the value; the state shows the output and the choices; a new connection starts the view empty. | logic of Commands |
| **MISSING:** a unit test of the logic of Devices | Gives device lists of a fake `AudioDevices` and selects a device, then removes it. Expected: the selected device is marked; after its removal, the automatic order is on. | logic of Devices |
| **MISSING:** a unit test of the configuration | Merges default values with local values that are valid, not valid and unknown. Expected: valid local values win; a value that is not valid gives its default and a reason; an unknown key is listed and not used. | configuration |
| **MISSING:** a unit test of the logic of Settings | Sets a valid value, a value that is not valid, and resets a key, with a fake `ConfigStore`. Expected: the local file gets only the keys that differ; a value that is not valid keeps the old value; the password shows only as set. | logic of Settings |

## 2. Component tests

| Test | Description | API |
| --- | --- | --- |
| **MISSING:** a component test of the config files | Reads `defaults.json` of the APK and a local `config.json` in a test folder, and writes a change. Expected: the values of both files; the write replaces the file in one step and keeps only the local keys. | config files of `transport` |

## 3. Functional tests

| Test | Description | Requirement |
| --- | --- | --- |
| **MISSING:** a functional test of connect and disconnect | Runs Connect and Disconnect through the logics of `core` with fakes of all ports. Expected: the foreground service starts and ends; the views get the start items; after Disconnect the views are empty. | REQ-001, REQ-002, REQ-016 |
| **MISSING:** a functional test of the microphone switch | Switches the microphone off and on. Expected: the fake `ServiceLink` gets a mute and an unmute; the connection stays. | REQ-007 |
| **MISSING:** a functional test of the typed command | Sends a typed command and gets `entry` and `delivery` items. Expected: the call `voice_code.typed` with the text; the entry shows waits, then accepted. | REQ-018 |
| **MISSING:** a functional test of the speech side | Connects with each value of SPEECH_SIDE. Expected: Hello has the value; with `app`, the speech items go to the speech player. | REQ-012 to REQ-015 |
| **MISSING:** a functional test of a second receiver | Registers a second receiver during a connection. Expected: it gets the items of the connection, then each new item, in the order of the screen. | REQ-022, REQ-023 |

## 4. Integration tests

| Test | Description | Requirement or QAS |
| --- | --- | --- |
| **MISSING:** an integration test with the service | Runs the module `transport` on the target device against livekit_bot of Voice Code and a LiveKit server, with a test user. Expected: the login, the join, Hello, the start items, a typed command with its reply, and a command run with its output. | REQ-001, REQ-017, REQ-018, REQ-021 |

## 5. QAS tests

| Test | Description | QAS |
| --- | --- | --- |
| **MISSING:** a test of a second UI module | Builds the app with a test UI module that implements `AppUi` with other screens. Expected: the build passes; the change touches no file of `core` and `transport`. | QAS-006 |
| **MISSING:** a test of the content channel with two receivers | See the unit test of the content channel with two receivers. | QAS-007 |
| **MISSING:** a check of the tests of `core` in CI | Runs the tests of `core` in CI with no device, no emulator and no network. Expected: all tests pass; `core` has no dependency on Android, Compose or LiveKit. | QAS-008 |
| **MISSING:** a test program of the audio round trip | A participant of the room that plays a click and finds its return in the audio of the app. It measures the time. It is the tool of M-07. | QAS-001 |

## 6. Manual tests

| Test | Description | Requirement or QAS |
| --- | --- | --- |
| M-01 | Preconditions: Voice Code runs with livekit_bot on; the debug build is on the target device; `config.json` has SERVICE_URL, the user, the password and SPEECH_SIDE `service`. 1. Open the app and select Connect. Expected: the permissions are asked the first time; the state goes to "connected"; the entries of the history show; sound 1 plays. 2. Say a short command, e.g. "what is the date today", and stop speaking. Expected: sound 2, then the spoken command shows as an entry; sound 3 plays; the state shows Working and a status. 3. Wait for the reply. Expected: the reply shows as an entry and is spoken; sound 1 plays; the state shows Listening. 4. Switch the microphone off and speak. Expected: no command goes out; the state shows the mute. 5. Switch the microphone on, type a command and send it. Expected: the entry shows waits or accepted, then the reply comes. 6. Select Disconnect. Expected: the state goes to "disconnected"; the views are empty; the notification is gone. | REQ-001, REQ-002, REQ-007, REQ-011, REQ-017, REQ-018, REQ-019 |
| M-02 | Preconditions: as M-01; the phone is in the car, connected to the car over Bluetooth; the engine runs. 1. Connect. Expected: the view Devices shows the car as the selected Bluetooth device. 2. Give a command whose reply is long, e.g. "explain the design of this project". Expected: the reply is spoken through the car. 3. Stay silent for the length of 10 replies, with a new command after each reply. Expected: the service gets no utterance from the speech of the replies: no entry and no sound 2 between the commands. 4. Repeat steps 2 and 3 with the speaker of the phone in a quiet room. Expected: the same. | REQ-008, REQ-010, QAS-005 |
| M-03 | Preconditions: as M-01; the phone is on Wi-Fi and has mobile data; the screen is off. 1. Connect and give a command. Expected: the reply is spoken. 2. Switch Wi-Fi off. Expected: the audio returns within RESUME_MAX (5 s); the state shows "reconnecting" and then "connected". 3. Give a command. Expected: the reply comes in the same agent session: the status in the view Commands shows the same agent session ID as before. 4. Drive through an area with a cell change while connected. Expected: the audio returns within RESUME_MAX (5 s) after each change. | REQ-004, QAS-003 |
| M-04 | Preconditions: as M-01. 1. Connect and switch the screen off. Expected: the notification shows "connected". 2. Give a spoken command every 5 min for SCREEN_OFF_TIME (30 min). Expected: each command goes out and each reply is spoken; the audio has no interruption. 3. Switch the screen on. Expected: the app shows each command and reply of the time. | REQ-006, QAS-004 |
| M-05 | Preconditions: as M-01; a Bluetooth headset and a wired headset are available. 1. Connect and open the view Devices. Expected: the speaker, the earpiece and the connected devices are listed. 2. Connect the Bluetooth headset. Expected: it is in the list; with Automatic, it is selected. 3. Select the speaker. Expected: the audio goes to the speaker at once. 4. Switch the Bluetooth headset off. Expected: it is removed; the app uses the automatic order and shows the new device. | REQ-010, UI-04 |
| M-06 | Preconditions: as M-01; a second phone with the debug build and the same `config.json`. 1. Connect on phone 1 and give a long command. 2. Connect on phone 2 while the command runs. Expected: phone 1 shows "replaced by another device" and does not connect again; phone 2 shows the history and gets the reply of the command. | REQ-005 |
| M-07 | Preconditions: the test program of the audio round trip joins the room of a test user; the target device is connected with SPEECH_SIDE `service`, the speaker on, in a quiet room. 1. On Wi-Fi, start the test program for 20 clicks. Expected: the median round trip is at most ROUND_TRIP_MAX (500 ms). 2. Switch Wi-Fi off, and repeat on the mobile network. Expected: the same. | QAS-001 |
| M-08 | Preconditions: as M-01 with SPEECH_SIDE `app`; a packet loss of PACKET_LOSS (10 %) on the UDP media port of the LiveKit server, e.g. with netem on the target host. 1. Connect and give a command with a reply of about 200 words. Expected: the phone speaks the whole reply with no gap inside a sentence and no missing sentence. 2. Remove the packet loss. | REQ-013, QAS-002 |
| M-09 | Preconditions: the debug build is on the target device; a `config.json` with a SERVICE_URL that is not valid and one unknown key. 1. Put the file with `run.sh config`. Open the view Settings. Expected: the reason of the value that is not valid; the default is used; the unknown key is listed. 2. Change the value in the view to a valid address. Expected: "applies at the next connect"; the value is marked local. 3. Read `config.json` with adb. Expected: it holds only the keys that differ from the defaults. | REQ-024, REQ-025, REQ-026, REQ-027, UI-05 |
| M-10 | Preconditions: as M-01. 1. Set a wrong password in the view Settings and select Connect. Expected: "login failed"; no new try. 2. Select Connect four more times. Expected: "login failed" each time. 3. Set the right password and select Connect. Expected: "blocked" with the time until the end of the block. 4. Select Connect after the end of the block. Expected: a successful connect. | REQ-001 |

## 7. Other tests

| Test | Description |
| --- | --- |
| **MISSING:** the static analysis | Runs the Kotlin compiler with warnings as errors and the Android lint of the debug build. Expected: no error. |
