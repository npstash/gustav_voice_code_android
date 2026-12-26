# Quality Attribute Scenarios (QAS) — Voice Code Android app

**SDD template version:** 2

## Terms

- **App, system:** the Android app of Voice Code.
- **Service:** Voice Code: its front end livekit_bot and its voice client. The requirements of the project gustav_voice_code give the behaviour of the service.
- **User:** as in the requirements of the project gustav_voice_code.
- **Agent session, agent chat:** as in the requirements of the project gustav_voice_code.
- **Conversation:** the conversation of the user at the service. The service keeps it when the connection ends.
- **Connection:** only the network link: the app in the LiveKit room of its user.
- **UI module:** a Gradle module that draws the views from their states and sends the actions of the user.
- **Port:** an interface that the module `core` needs from outside. The modules `transport` and `app` implement it.

---

## QAS-001 — Audio round trip

- **Quality attribute:** Performance
- **Source of stimulus:** A test program of the service, in the room of a test user
- **Stimulus:** Plays a click into the room. The speaker of the phone plays it, and the microphone of the phone takes it back into the room.
- **Environment:** The target device with its speaker on, in a quiet room. Once on Wi-Fi, once on a mobile network. The LiveKit server runs on the target host of the service.
- **Artifact:** The audio path of the app in call mode, through the LiveKit server
- **Response:** The click returns to the test program.
- **Response measure:** Time from the send of the click to its return ≤ ROUND_TRIP_MAX (500 ms), on Wi-Fi and on a mobile network.

## QAS-003 — Change of the network

- **Quality attribute:** Availability
- **Source of stimulus:** The network
- **Stimulus:** Changes from Wi-Fi to a mobile network, or changes the cell.
- **Environment:** The app is connected and idle. The screen is off.
- **Artifact:** The connection of the app, and the conversation of the service
- **Response:** The audio returns without an action of the user. The conversation and its agent session continue.
- **Response measure:** Time from the change to the return of the audio ≤ RESUME_MAX (5 s). Changed agent sessions = 0.

## QAS-004 — Screen off

- **Quality attribute:** Availability
- **Source of stimulus:** The user
- **Stimulus:** Switches the screen off during a connection, for SCREEN_OFF_TIME (30 min).
- **Environment:** The app is connected. The user gives a spoken command every 5 min.
- **Artifact:** The connection and the audio of the app in the background
- **Response:** The connection and the audio continue.
- **Response measure:** Interruptions of the audio = 0

## QAS-005 — No echo commands

- **Quality attribute:** Performance
- **Source of stimulus:** The service
- **Stimulus:** Speaks replies through the speaker of the phone, or through the car over Bluetooth. Nobody talks.
- **Environment:** The app is connected, the microphone is on, for the length of 10 replies.
- **Artifact:** The audio of the app in call mode
- **Response:** The echo cancellation removes the speech of the service from the microphone.
- **Response measure:** Utterances of the echo at the service = 0

## QAS-006 — A second UI module

- **Quality attribute:** Modifiability
- **Source of stimulus:** A developer
- **Stimulus:** Adds a second UI module that replaces the default UI module, e.g. after a design in a design tool. It has new or changed screens on the same states and actions.
- **Environment:** Development time.
- **Artifact:** The user interface of the app, and the logic behind it
- **Response:** The app builds and runs with the second UI module. The module `app` selects it.
- **Response measure:** Changed files in `core` and `transport` = 0

## QAS-008 — Tests of the logic

- **Quality attribute:** Testability
- **Source of stimulus:** CI
- **Stimulus:** Runs the tests of the logic of the app.
- **Environment:** GitHub Actions, on the JVM, with no device, no emulator and no network.
- **Artifact:** The logic of the app
- **Response:** The tests run with fakes of the ports of `core`.
- **Response measure:** Tests of the logic that need a device, an emulator or the network = 0

## Scenario register

| ID | Attribute | Measure |
| :-: | :-: | :-: |
| QAS-001 | Performance | ≤ ROUND_TRIP_MAX (500 ms) on Wi-Fi and on a mobile network |
| QAS-003 | Availability | ≤ RESUME_MAX (5 s), 0 changed agent sessions |
| QAS-004 | Availability | 0 interruptions in SCREEN_OFF_TIME (30 min) |
| QAS-005 | Performance | 0 echo utterances |
| QAS-006 | Modifiability | 0 changed files in `core` and `transport` |
| QAS-008 | Testability | 0 tests that need a device, an emulator or the network |

## PRD map

| PRD entry | Scenarios |
| --- | --- |
| S-01 | QAS-001, QAS-003, QAS-004, QAS-005 |
| D-01 | QAS-001, QAS-005 |
| D-02 | QAS-005 |
| D-03 | QAS-003, QAS-004 |
| D-04 | QAS-006 |
| C-01 | QAS-003 |
| C-02 | none |
| C-03 | none |
| C-04 | QAS-008 |

## Open issues

None.

## Default values

| Name | Default | Unit | Configuration key | Meaning |
| --- | --- | --- | --- | --- |
| ROUND_TRIP_MAX | 500 | ms | — | Maximum audio round trip from the service through the phone back to the service |
| RESUME_MAX | 5 | s | — | Maximum time from a change of the network to the return of the audio |
| SCREEN_OFF_TIME | 30 | min | — | Time with the screen off in QAS-004 |
