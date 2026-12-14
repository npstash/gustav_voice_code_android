# Architecture Decision Log (ADL)

## Log

- 20261214-01 Nestor f234473eef92 The Android app is the project gustaw_voice_code_android in its own public repository, with the full SDD
- 20261214-02 Nestor f234473eef92 The audio transport is WebRTC with LiveKit: the LiveKit Android SDK in the app and a self-hosted LiveKit server on the target host of Voice Code
- 20261214-03 Nestor f234473eef92 The network path is public: signalling over WSS on a host name of Caddy, media on one UDP port that the router forwards; no Tailscale and no WireGuard
- 20261214-04 Nestor f234473eef92 The media path is UDP only, because ICE over TCP fails with the LiveKit Android SDK 2.32.0
- 20261214-05 Nestor f234473eef92 All content goes through the LiveKit room as text streams and RPC; one HTTPS call before the join gives the token; without a connection the app shows nothing live
- 20261214-06 Nestor f234473eef92 The app stores no conversation; it loads the last entries of the history of the service at each connect; the log view starts with the lines of the log buffer and the command view starts empty
- 20261214-07 Nestor f234473eef92 The app selects the speech side at the connect: the service sends audio, or the app speaks speech items and reports the start and the end of each playback
- 20261214-08 Nestor f234473eef92 The app proves its user with a user ID and a password; the password is plain text in the local configuration file of the app
- 20261214-09 Nestor f234473eef92 The app joins the room of its user with the user ID as identity; a reconnect after a long break asks for a new token
- 20261214-10 Nestor f234473eef92 The app is in Kotlin, for Android 14 (API 34) and later, target API 36; the reference device is a Galaxy S23 with Android 16
- 20261214-11 Nestor f234473eef92 The app has the modules core, ui, transport, app and theme with one direction of data; core holds an immutable state, the actions and the logic of each view and has no Android UI; ui only draws states and sends actions; a new UI is a new ui module on the same states
- 20261214-12 Nestor f234473eef92 The theme module holds colours, type and spacing as tokens, the import target of a later design in a design tool
- 20261214-13 Nestor f234473eef92 An abstract content channel carries the content items in the schemas of the service; the screen of the phone is one receiver among others
- 20261214-14 Nestor f234473eef92 The speech of the app goes through a speech engine interface; the first implementation is the speech engine of Android; Piper on the phone comes later behind the same interface
- 20261214-15 Nestor f234473eef92 The app has no voice gate: it sends a continuous stream with DTX and the service finds the utterances; a gate interface exists with always open as the only implementation
- 20261214-16 Nestor f234473eef92 The audio uses call mode with the echo cancellation and the device selection of the device; a car over Bluetooth uses the hands-free profile
- 20261214-17 Nestor f234473eef92 A foreground service of the type microphone holds the connection and the audio while the app is connected
- 20261214-18 Nestor f234473eef92 The default values are in a file inside the app; the local file config.json in the folder of the app holds the values that differ and comes onto the phone with adb; the view Settings shows and changes it
- 20261214-19 Nestor f234473eef92 The application ID is io.github.npstash.gustaw.voicecode; the app is a debug build installed with adb; a signing key for releases is a later security choice
- 20261214-20 Nestor 9388557910da The app has no view of the log of the service; it has four views: conversation, commands, device selection and settings
- 20261214-21 Nestor 9388557910da The view Commands shows the structured command catalog of the service as buttons, with the choices and a field for a value
- 20261214-22 Nestor 9388557910da With the speech side app, the app keeps the sounds that the service sends at the connect and plays a sound when a speech item names it
- 20261214-23 Nestor 9388557910da After a connect the microphone is on; a failed or blocked login gives no automatic retry; an unavailable service or a timeout gives a rejoin every REJOIN_INTERVAL with no limit
- 20261214-24 Nestor 9388557910da The view Devices selects one device for the input and the output, because call mode routes both to one device; without a selection the order is Bluetooth, wired headset, speaker; the app does not store the selection
- 20261214-25 Nestor 0bec779b66e7 The content channel also carries the item app.connection; a receiver that registers during a connection first gets the items since the last Hello, up to CHANNEL_REPLAY_MAX; each receiver has its own queue, so that a slow receiver does not stop the others
- 20261214-26 Nestor 0bec779b66e7 core defines the ports ServiceLink, AudioDevices, SpeechEngine, SoundPlayer, VoiceGate, ConfigStore, ForegroundControl and Clock; transport and app implement them; the speech engine, the sound player and the always open gate are in transport
- 20261214-27 Nestor 0bec779b66e7 The UI module has one entry AppUi with the states and the action functions of all views; the module app selects the UI module with one Gradle dependency
- 20261214-28 Nestor 0bec779b66e7 The design tokens are one file tokens.json in the format of the Design Tokens Community Group; the build makes the Kotlin constants of the theme from it
- 20261214-29 Nestor 0bec779b66e7 The app sends Hello with the protocol version and the speech side after each join, and sends no other call before the answer Welcome
