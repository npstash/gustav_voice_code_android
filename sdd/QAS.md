# Quality Attribute Scenarios — Voice Code Android app

Quality attribute scenarios in the ADD (SEI) format. Each scenario is measurable and testable. The artifacts are the containers and the modules of [DESIGN.md](DESIGN.md). Each scenario names the architecture decision that supports it. The decisions are in the [ADL](ADL.md).

Values are uppercase names. Their defaults are in [Default values](#default-values), in [SRS.md](SRS.md#default-values), in [DESIGN.md](DESIGN.md#12-default-values), or in the document that the table names.

---

## QAS-001 — Audio round trip

- **Quality attribute:** Performance
- **Source of stimulus:** A test program of the service, in the room of a test user
- **Stimulus:** Plays a click into the room. The speaker of the phone plays it, and the microphone of the phone takes it back into the room.
- **Environment:** The target device with the speech side `service`, its speaker on, in a quiet room. Once on Wi-Fi, once on a mobile network. The LiveKit server runs on the target host of the service.
- **Artifact:** The app: module `transport`, audio in call mode; the LiveKit server
- **Response:** The click returns to the test program.
- **Response measure:** Time from the send of the click to its return ≤ ROUND_TRIP_MAX (500 ms), on Wi-Fi and on a mobile network.
- **Related ADR:** —. Decision: WebRTC over UDP, with the LiveKit server on the target host.
- **Verification (test):** M-07 (manual).

## QAS-002 — Speech of the app on a link with packet loss

- **Quality attribute:** Performance
- **Source of stimulus:** The service
- **Stimulus:** Sends the speech items of a reply of 200 words.
- **Environment:** The speech side `app`. A link with PACKET_LOSS (10 %) between the phone and the LiveKit server.
- **Artifact:** The app: speech player in `core`, speech engine in `transport`
- **Response:** The app speaks each item with its own speech engine, after the item before.
- **Response measure:** Gaps in the speech of one reply = 0
- **Related ADR:** —. Decision: speech items in place of audio.
- **Verification (test):** M-08 (manual).

## QAS-003 — Change of the network

- **Quality attribute:** Availability
- **Source of stimulus:** The network
- **Stimulus:** Changes from Wi-Fi to a mobile network, or changes the cell.
- **Environment:** The app is connected and idle. The screen is off.
- **Artifact:** The app: module `transport`, connection logic in `core`; the conversation of the service
- **Response:** The audio returns without an action of the user. The conversation and its agent session continue.
- **Response measure:** Time from the change to the return of the audio ≤ RESUME_MAX (5 s). Changed agent sessions = 0.
- **Related ADR:** —. Decision: the conversation lives in the service, not in the connection.
- **Verification (test):** M-03 (manual).

## QAS-004 — Screen off

- **Quality attribute:** Availability
- **Source of stimulus:** The user
- **Stimulus:** Switches the screen off during a connection, for SCREEN_OFF_TIME (30 min).
- **Environment:** The app is connected. The user gives a spoken command every 5 min.
- **Artifact:** The app: foreground service in the module `app`
- **Response:** The connection and the audio continue.
- **Response measure:** Interruptions of the audio = 0
- **Related ADR:** —. Decision: the connection and the audio are in a foreground service, not in the UI.
- **Verification (test):** M-04 (manual).

## QAS-005 — No echo commands

- **Quality attribute:** Performance
- **Source of stimulus:** The service
- **Stimulus:** Speaks replies through the speaker of the phone, or through the car over Bluetooth. Nobody talks.
- **Environment:** The app is connected, the microphone is on, for the length of 10 replies.
- **Artifact:** The app: audio in call mode in `transport`
- **Response:** The echo cancellation removes the speech of the service from the microphone.
- **Response measure:** Utterances of the echo at the service = 0
- **Related ADR:** —. Decision: call mode with the echo cancellation of the device.
- **Verification (test):** M-02 (manual).

## QAS-006 — A second UI module

- **Quality attribute:** Modifiability
- **Source of stimulus:** A developer
- **Stimulus:** Adds a second UI module that replaces the default UI module, e.g. after a design in a design tool. It has new or changed screens on the same states and actions.
- **Environment:** Development time.
- **Artifact:** The modules `ui`, `core`, `transport` and `app`
- **Response:** The app builds and runs with the second UI module. The module `app` selects it.
- **Response measure:** Changed files in `core` and `transport` = 0
- **Related ADR:** —. Decision: the states and the actions are in `core`; the drawing is in `ui`.
- **Verification (test):** the Gradle tasks `secondUiCheck` and `moduleChecks` of `run.sh test`, with the test UI module `tests/ui_minimal`.

## QAS-007 — A second receiver of the content channel

- **Quality attribute:** Modifiability
- **Source of stimulus:** A developer
- **Stimulus:** Registers a second receiver at the content channel, e.g. a sender to a wireless display.
- **Environment:** A connection with entries, states and command outputs.
- **Artifact:** The content channel in `core`
- **Response:** The second receiver gets each content item that the views get.
- **Response measure:** Items of the views that the second receiver gets = 100 %, in the same order.
- **Related ADR:** —. Decision: the content items are the unit of the channel.
- **Verification (test):** `ContentChannelTest.twoReceiversGetEachItemInTheSameOrder`.

## QAS-008 — Tests of the logic

- **Quality attribute:** Testability
- **Source of stimulus:** CI
- **Stimulus:** Runs the tests of the logic of the app.
- **Environment:** GitHub Actions, on the JVM, with no device, no emulator and no network.
- **Artifact:** The module `core`
- **Response:** The tests run with fakes of the ports of `core`.
- **Response measure:** Tests of the logic that need a device, an emulator or the network = 0
- **Related ADR:** —. Decision: `core` has no Android UI and no dependency on the transport.
- **Verification (test):** the workflow `tests.yml` with `run.sh test`; the Gradle task `moduleChecks`. The build downloads the build tools and each library, also the Android runtime of the view tests, before the tests run; a test opens no connection.

## Scenario register

| ID | Attribute | Measure | ADR | Test |
| :-: | :-: | :-: | :-: | :-: |
| QAS-001 | Performance | ≤ ROUND_TRIP_MAX (500 ms) on Wi-Fi and on a mobile network | — | manual |
| QAS-002 | Performance | 0 gaps at PACKET_LOSS (10 %) | — | manual |
| QAS-003 | Availability | ≤ RESUME_MAX (5 s), 0 changed agent sessions | — | manual |
| QAS-004 | Availability | 0 interruptions in SCREEN_OFF_TIME (30 min) | — | manual |
| QAS-005 | Performance | 0 echo utterances | — | manual |
| QAS-006 | Modifiability | 0 changed files in `core` and `transport` | — | automatic |
| QAS-007 | Modifiability | 100 % of the items, in the same order | — | automatic |
| QAS-008 | Testability | 0 tests that need a device, an emulator or the network | — | automatic |

## Default values

| Name | Default | Unit | Configuration key | Meaning |
| --- | --- | --- | --- | --- |
| ROUND_TRIP_MAX | 500 | ms | — | Maximum audio round trip from the service through the phone back to the service |
| PACKET_LOSS | 10 | % | — | Packet loss of the test link of QAS-002 |
| RESUME_MAX | 5 | s | — | Maximum time from a change of the network to the return of the audio |
| SCREEN_OFF_TIME | 30 | min | — | Time with the screen off in QAS-004 |
