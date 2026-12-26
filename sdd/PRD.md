# Product Requirements Document (PRD) — Voice Code Android app

**SDD template version:** 2

## Terms

- **App, system:** the Android app of Voice Code.
- **Service:** Voice Code: its front end livekit_bot and its voice client. The requirements of the project gustav_voice_code give the behaviour of the service.
- **Owner:** the person who builds the app, installs it with adb and puts the local configuration file onto the phone.
- **User:** as in the requirements of the project gustav_voice_code.
- **Conversation:** the conversation of the user at the service. The service keeps it when the connection ends.
- **Connection:** only the network link: the app in the LiveKit room of its user.
- **View:** a screen of the app with one purpose: Conversation, Commands or Settings.
- **UI module:** a Gradle module that draws the views from their states and sends the actions of the user.

## 1. Goal and context

- **Problem:** The owner speaks to the coding agent of Voice Code through the Discord app. Discord gives no own views for the conversation and the commands. The owner has no control of the audio path, the echo and the audio devices.
- **Why now:** PRD-OI-01
- **Vision:** An own phone app speaks with Voice Code over WebRTC, hands-free in the car. It has views for the conversation and the commands.

## 2. Target group

- **Main users:** The owner, and the other users of the user store of Voice Code.
- **Personas / segments:** The developer in a car, with the phone in a holder and the car audio over Bluetooth. The same developer at a desk, for maintenance.
- **Key needs:** Speak commands and hear replies without hands and without a screen. See the conversation and the commands when a screen is safe to use. A connection that stays up in the background and over network changes.

## 3. Success criteria (metrics)

| Metric | Current state | Target |
| :-: | :-: | :-: |
| Audio round trip on Wi-Fi and on a mobile network | 416 ms on the target device (version 0.1.8). PRD-OI-02 | A maximum of 500 ms on each of the two networks |
| A drive with commands over the car audio, with no echo command | PRD-OI-03 | 0 commands from the echo of the replies |

## 4. Scope

### In scope

- An Android app for one phone of each user, with three views: conversation, commands and settings. The lists of the audio devices are in the views conversation and settings. It has no view of the log of the service.
- Login with a user ID and a password at the front end livekit_bot of Voice Code. Audio and content go through a LiveKit room.
- The speech of the replies, made by the service.
- Operation in the background with the screen off, and a reconnect after a network change.
- Audio devices of the phone, wired headsets and Bluetooth devices, also a car.
- A UI that a new UI module can replace, e.g. after a design in a design tool.
- A debug build that the owner installs with adb. The configuration comes from files.

### Out of scope (non-goals)

- A store.
- A storage of the conversation on the phone. The history is on the service.
- A voice gate on the phone.
- The design in a design tool. The app only gives the interface for it.
- Other platforms than Android 14 and later.

## 5. User stories

### S-01 — Hands-free talk with a coding agent

As a user, I talk hands-free with a coding agent through my own Android app, also while I drive.

## 6. Drivers

- **D-01** — The owner has no control of the audio path, the echo and the audio devices in the Discord app. The own app controls them.
- **D-02** — The user speaks commands and hears replies without hands and without a screen, also in a car.
- **D-03** — The connection stays up in the background and over network changes.
- **D-04** — The UI is separate, so that a new UI with new, more or changed logic ships easily. A design tool is used later.

## 7. Constraints

- **C-01** — The app is the front end of Voice Code. It uses the service only through its login endpoint and its room protocol. The conversation, its history and its logic are in the service.
- **C-02** — The app runs on Android 14 and later.
- **C-03** — The owner installs the app with adb. The app is in no store.
- **C-04** — The automatic tests run on a GitHub runner. It has no Android device and no emulator.

## 8. Open issues

- **PRD-OI-01** — The reason to do this now.
- **PRD-OI-02** — A measurement of the audio round trip for each of the two networks.
- **PRD-OI-03** — A test in the car.
