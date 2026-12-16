# Product Requirements Document (Living PRD) — Voice Code Android app

Change the stable core of this document only through a pull request. User stories are GitHub Issues. They are linked below.

## 1. Goal and context

- **Problem:** The owner speaks to the coding agent of Voice Code through the Discord app. Discord gives no own views for the conversation and the commands. The owner has no control of the audio path, the echo and the audio devices.
- **Why now:** **MISSING:** the reason to do this now.
- **Vision:** An own phone app speaks with Voice Code over WebRTC, hands-free in the car. It has views for the conversation and the commands.

## 2. Target group

- **Main users:** The owner, and the other users of the user store of Voice Code.
- **Personas / segments:** The developer in a car, with the phone in a holder and the car audio over Bluetooth. The same developer at a desk, for maintenance.
- **Key needs:** Speak commands and hear replies without hands and without a screen. See the conversation and the commands when a screen is safe to use. A connection that stays up in the background and over network changes.

## 3. Success criteria (metrics)

| Metric | Current state | Target |
| :-: | :-: | :-: |
| Audio round trip on Wi-Fi and on a mobile network | 416 ms on the target device (version 0.1.8). **MISSING:** a measurement for each of the two networks | QAS-001 |
| A drive with commands over the car audio, with no echo command | **MISSING:** a test in the car | QAS-005 |

## 4. Scope

### In scope

- An Android app for one phone of each user, with four views: conversation, commands, devices and settings. It has no view of the log of the service.
- Login with a user ID and a password at the front end livekit_bot of Voice Code. Audio and content go through a LiveKit room.
- The speech of the replies on the service or on the phone, as the user selects.
- Operation in the background with the screen off, and a reconnect after a network change.
- Audio devices of the phone, wired headsets and Bluetooth devices, also a car.
- An abstract content channel: the content of the views can go to more receivers, e.g. a wireless display.
- A UI that a new UI module can replace, e.g. after a design in a design tool.
- A debug build that the owner installs with adb. The configuration comes from files.

### Out of scope (non-goals)

- A release build, a signing key and a store.
- A storage of the conversation on the phone. The history is on the service.
- A voice gate on the phone, and Piper on the phone.
- The design in a design tool and the receiver of a wireless display. The app only gives the interfaces for them.
- Other platforms than Android 14 and later.

## 5. Functional requirements

Write the required behaviour of the system as requirements in [SRS.md](SRS.md).

## 6. Non-functional requirements

Write measurable quality attributes as scenarios in [QAS.md](QAS.md). Each line links to its QAS.

- **Performance:** QAS-001, QAS-002, QAS-005
- **Security:** Not applicable for the app. The login and the room are in the design of the project gustaw_voice_code.
- **Scalability:** Not applicable. Each app has one user.
- **Availability:** QAS-003, QAS-004
- **Modifiability:** QAS-006, QAS-007
- **Testability:** QAS-008

## 7. User stories (living layer — GitHub Issues)

Add them progressively. Each entry links to its issue.

| # | Story | Requirements | Link |
| :-: | :-: | :-: | :-: |
| 1 | As a user, I talk hands-free with a coding agent through my own Android app, also while I drive. | REQ-001 to REQ-027 | — |
