# Design — Voice Code Android app

The full view of the architecture. This is the source of truth for the intended architecture. For the reasons, see the [ADL](ADL.md). The structure follows the C4 model, levels 1 to 3.

Diagrams are Mermaid `flowchart` with C4 conventions. Values are uppercase names. Their defaults are in [Default values](#12-default-values), in [SRS.md](SRS.md#default-values), in [QAS.md](QAS.md#default-values), or in the design of the project that defines them.

The app uses one service of another project, only through its API: Voice Code (the design of the project gustaw_voice_code). The app uses its login endpoint and its room protocol. Caddy and a LiveKit server of the target host of Voice Code carry them.

## 1. Overview

The app is the Android front end of Voice Code. The user speaks to a coding agent through a LiveKit room and hears the reply. The app shows the conversation and the commands of Voice Code, and selects the audio device. The app holds no logic of the conversation: the service has it. The logic of the views is in a module with no Android UI. Thus a new UI or a new receiver of the content can be added.

## 2. Architectural drivers

- Functional requirements: [SRS.md](SRS.md). Main features: connection (1), audio (2), speech on the app (3), content (4), content channel (5), configuration (6).
- Quality attributes: [QAS.md](QAS.md). Main drivers:
  - audio round trip (QAS-001), speech with packet loss (QAS-002), echo (QAS-005);
  - network change and screen off (QAS-003, QAS-004);
  - a new UI and a new receiver (QAS-006, QAS-007), tests without a device (QAS-008).
- Constraints:
  - Kotlin. Minimum Android 14 (API 34), target API 36.
  - The LiveKit Android SDK `io.livekit:livekit-android` 2.32.0. ICE over TCP fails with it: the media path is UDP only.
  - The owner's requirements: the UI is separate, so that a new UI with new, more or changed logic ships easily; a design tool is used later. The content of the views can also go over an abstract channel, e.g. to a wireless display.
  - A debug build, installed with adb. No store and no signing key for releases.
  - The build tools are inside the repository, in the gitignored `.local_assets/`. Nothing is installed globally.

## 3. System context (C4 level 1)

System boundary: the app is inside the system. Voice Code, Caddy, the LiveKit server, the STUN servers, the Android system and the audio devices are outside.

```mermaid
flowchart TD
    U["App user<br/><i>person</i>"]
    O["Owner at the PC<br/><i>person, adb</i>"]
    S["Voice Code Android app<br/><i>this system</i>"]
    CA["Caddy<br/><i>external system, reverse proxy of the target host</i>"]
    VC["Voice Code<br/><i>external system, front end livekit_bot</i>"]
    LK["LiveKit server<br/><i>external system</i>"]
    ST["STUN servers<br/><i>external system, public</i>"]
    TTS["Speech engine of Android<br/><i>external system</i>"]
    DEV["Audio devices<br/><i>speaker, earpiece, wired headset, Bluetooth, car</i>"]
    RX["Other receiver<br/><i>external system, e.g. a wireless display, later</i>"]

    U -->|speaks, listens, touches| S
    O -->|installs the APK, puts config.json, adb| S
    S -->|login, HTTPS| CA
    CA -->|login, HTTP| VC
    S -->|signalling, WSS| CA
    CA -->|signalling, WebSocket| LK
    S <-->|audio, UDP| LK
    VC <-->|participant in the room| LK
    S -->|own address, STUN| ST
    S -->|speech items, Android API| TTS
    S <-->|audio in call mode| DEV
    S -->|content items, content channel| RX
```

- **App user:** A user of the user store of Voice Code. Speaks, listens and uses the views.
- **Owner at the PC:** Installs the debug build and puts the local configuration file onto the phone with adb.
- **Caddy:** Gives the public HTTPS of the login endpoint and of the signalling of the LiveKit server.
- **Voice Code:** The service. Its front end livekit_bot checks the login, gives the token and is the other participant of the room. It has the conversation, the history and the commands.
- **LiveKit server:** Carries the audio and the data of the room.
- **STUN servers:** The LiveKit SDK finds the public address of the phone with them.
- **Speech engine of Android:** Speaks the speech items with the speech side `app`.
- **Audio devices:** The input and the output of the audio, selected in call mode.
- **Other receiver:** A later receiver of the content channel. Not part of this design: the app gives its interface (section 6.1).

## 4. Containers (C4 level 2)

```mermaid
flowchart TD
    U["App user"]
    CA["Caddy<br/><i>external system</i>"]
    VC["Voice Code, livekit_bot<br/><i>external system</i>"]
    LK["LiveKit server<br/><i>external system</i>"]
    TTS["Speech engine of Android<br/><i>external system</i>"]
    subgraph S["Voice Code Android app"]
        APP["App<br/><i>Kotlin, Jetpack Compose, LiveKit Android SDK</i><br/>modules core, theme, ui, transport, app"]
        CF[("config.json<br/><i>local configuration file</i>")]
        DF[("Default values<br/><i>file inside the APK</i>")]
    end

    U -->|touches, speaks, listens| APP
    APP -->|POST /v1/login, HTTPS| CA
    CA -->|POST /v1/login, HTTP| VC
    APP -->|signalling, WSS| CA
    CA -->|signalling, WebSocket| LK
    APP <-->|room protocol: audio, text streams, RPC, UDP| LK
    LK <-->|room protocol| VC
    APP -->|speak, Android TextToSpeech| TTS
    APP -->|reads, writes| CF
    APP -->|reads| DF
```

| Container | Technology | Responsibility |
| --- | --- | --- |
| App | Kotlin, Jetpack Compose, LiveKit Android SDK 2.32.0, kotlinx.coroutines, kotlinx.serialization | One APK with the application ID `io.github.npstash.gustaw.voicecode`. The four views, the connection, the audio, the speech of the app and the content channel. |
| `config.json` | JSON file | The local configuration values of the phone (section 8.1). The owner puts it there with adb. The view Settings writes it. |
| Default values | JSON file in the APK | The default value of each key (section 8.1). |

- Voice Code and the LiveKit server are the direct dependencies. The design of the project gustaw_voice_code, section 6.1, gives their interfaces.
- The app stores no content of the conversation (REQ-016).

## 5. Components (C4 level 3)

### 5.1 App

The app has five Gradle modules. The data goes in one direction: `transport` gives events to `core`; `core` makes the states; `ui` draws the states and gives the actions of the user back to `core`.

```mermaid
flowchart TD
    subgraph APPM["module app"]
        WIR["wiring<br/><i>AppGraph</i>"]
        FGS["foreground service<br/><i>VoiceService, type microphone</i>"]
        ACT["activity<br/><i>MainActivity</i>"]
        NOT["notification"]
        PER["permissions<br/><i>AppPermissions</i>"]
    end
    subgraph UIM["module ui"]
        ENT["entry<br/><i>AppUi</i>"]
        SCR["screens<br/><i>one for each view</i>"]
        NAV["navigation"]
    end
    subgraph THM["module theme"]
        TOK["design tokens<br/><i>tokens.json</i>"]
        MTH["Compose theme"]
    end
    subgraph CORE["module core, no Android"]
        PORTS["ports<br/><i>interfaces to transport and app</i>"]
        SES["session<br/><i>connection state, protocol</i>"]
        MOD["model<br/><i>content items, speech items</i>"]
        CCH["content channel"]
        VL["view logic<br/><i>one for each view and the navigation: state and actions</i>"]
        SPP["speech player"]
        CFG["configuration"]
        GATE["voice gate interface"]
    end
    subgraph TRM["module transport"]
        LOGIN["login client"]
        ROOM["room link<br/><i>LiveKit Room</i>"]
        AUD["audio devices<br/><i>call mode, AudioSwitchHandler</i>"]
        CAM["call audio machine<br/><i>states, events and effects, no Android</i>"]
        SPE["speech engine<br/><i>Android TextToSpeech</i>"]
        SND["sound player"]
        AOG["call gate"]
        CFS["config files"]
        NWW["network watch<br/><i>ConnectivityManager</i>"]
    end

    ACT -->|states and action functions| ENT
    ACT -->|collects the states| VL
    ENT --> NAV --> SCR
    SCR -->|actions, through the action functions| VL
    VL -->|Connect, Disconnect, typed command, command run| SES
    VL -->|check and write a value| CFG
    SCR --> MTH --> TOK
    WIR --> FGS
    FGS --> SES
    FGS --> NOT
    SES --> PORTS
    SES --> MOD
    SES -->|content items| CCH
    CCH -->|receiver of the screen| VL
    SES -->|speech items, sounds| SPP
    SPP -->|playback reports| SES
    SPP --> PORTS
    VL --> PORTS
    CFG --> PORTS
    ROOM -->|login| LOGIN
    ROOM -.->|implements| PORTS
    AUD -.->|implements| PORTS
    SPE -.->|implements| PORTS
    SND -.->|implements| PORTS
    AOG -.->|implements| GATE
    ROOM -->|mutes the playback while closed| AOG
    AUD -->|the gate of the view of the machine| AOG
    CFS -.->|implements| PORTS
    NWW -.->|implements| PORTS
    ROOM -->|starts and stops the audio, tells that it left the room| AUD
    AUD -->|events of the system, of the user and of the room link| CAM
    CAM -->|effects: switch on and off, select, timers, view| AUD
    FGS -.->|implements ForegroundControl| PORTS
    PER -.->|implements Permissions| PORTS
    ACT -->|asks the user| PER
```

Module dependencies:

| Module | Depends on | Does not depend on |
| --- | --- | --- |
| `core` | Kotlin, kotlinx.coroutines, kotlinx.serialization | Android, Compose, LiveKit, each other module |
| `theme` | Compose | `core`, `transport`, `app` |
| `ui` | `core`, `theme`, Compose, AndroidX Activity | `transport`, `app`, LiveKit |
| `transport` | `core`, Android, LiveKit Android SDK | `ui`, `theme`, `app` |
| `app` | `core`, `transport` and the UI module; `theme` only through the UI module | — |

- The Gradle task `moduleChecks` checks this table in each run of the tests (section 9).
- The logic of `core` runs on one thread: the main thread of the app. `AppCore` of `core` makes the session, the content channel, the speech player and the view logics from the implementations of the ports.

Module `core` (a Kotlin JVM module):

| Part | Responsibility |
| --- | --- |
| ports | The interfaces that `core` needs from outside: `ServiceLink`, `AudioDevices`, `SpeechEngine`, `SoundPlayer`, `VoiceGate`, `NetworkWatch`, `ConfigStore`, `ForegroundControl`, `Permissions`, `Clock`, `AppLog` (section 6.2). `transport` and `app` implement them. Tests give fakes (QAS-008). |
| session | The state of the connection: Disconnected, Connecting, Connected, Reconnecting, Replaced, Failed. The steps of a connect: the permissions, login, join, Hello with SPEECH_SIDE (`service`), start items (flow 7.1, REQ-003, REQ-012). The rejoin with waits that grow from REJOIN_INTERVAL (5 s) to REJOIN_WAIT_MAX (30 s), and the end of the timed tries after REJOIN_TIME_MAX (5 min) (REQ-004, flow 7.3). It starts the audio of the call after `Welcome` and stops it when the connection ends for good (section 5.1.6). The calls of the room protocol: Hello, typed command, command run, playback report. Puts the content items in the order of `seq` (section 5.1.2). Sends Hello again after each reconnect of the SDK. Mutes the track when the microphone switch is off or the voice gate is closed. Sends the hold of the outputs when the voice gate closes and opens (section 6.1). It is the only owner of the microphone choice of the user. |
| model | The content items and the speech items as Kotlin types. The design of the project gustaw_voice_code, section 8.9, gives their schemas. Parses each item and writes it back as the same JSON. |
| content channel | Gives each content item and each change of the connection state to each receiver, in order (section 6.1, REQ-022, REQ-023). |
| view logic | One logic for each view: Conversation, Commands, Devices, Settings. One more logic holds the navigation: the view that the app shows. Each one has an immutable state and a list of the actions of the user. Its function turns the actions and the content items into new states (section 6.2). The logics of Conversation and Commands get the content only as a receiver of the content channel. |
| speech player | With the speech side `app`: plays the speech items of each output in order with the speech engine, and the sounds with the sound player. Gives the start and the end of each item to the session. The session sends each playback report through `ServiceLink` (REQ-013 to REQ-015). During a hold it plays nothing and drops each item (section 5.1.3). |
| configuration | The keys, their defaults and their checks. Merges the default values and the local values. Gives the effective configuration (REQ-024 to REQ-026). |
| voice gate interface | `VoiceGate`: decides if the audio of the microphone goes out. The session mutes the track while the gate is closed. The implementation is the call gate: closed during a call of the system (REQ-009, REQ-010). |

Module `transport` (an Android library module):

| Part | Responsibility |
| --- | --- |
| login client | `POST /v1/login` at SERVICE_URL (empty) with HTTPS, with LOGIN_TIMEOUT (10 s). Part of `ServiceLink`. |
| room link | The `Room` of the LiveKit SDK. Joins with the token, only at a `wss://` address; a join switches no audio on. A leave tells the audio devices that the room ended. When the session starts the audio after `Welcome`, it switches the audio devices on, makes the track `microphone`, switches it off, publishes it, and shows the mute at the publication: no audio leaves the phone before the session switches the microphone on. It calls the login client for the login. Keeps the track of the join: a mute always switches this track off, with or without a publication, and also mutes the publication `microphone` for the service. Keeps the track published after a full reconnect of the SDK (section 5.1.4). When the service leaves the room, it mutes the track at once and gives the event service left. When the service joins the room, it gives the event service joined. Subscribes the track `speech`. Plays the track `speech` on the audio device (REQ-011). Registers the text stream handlers of the topics `voice_code.content` and `voice_code.speech`. It accepts a text stream only from LIVEKIT_IDENTITY (`voice_code.bot`), and gives the streams in the order in which the SDK gave them. The SDK 2.32.0 does not keep the order of the text streams of a topic: `core` puts the items in order. Performs the RPC calls to LIVEKIT_IDENTITY (`voice_code.bot`) of the service. Gives the room events to `core` as `ServiceLink` events. Mutes the track. |
| audio devices | `CallAudio` and `CallRoute`. The audio mode for calls of the SDK, with the echo cancellation and the noise suppression of the device. Lists and selects the audio devices with `AudioSwitchHandler`. `CallAudio` gives each event of Android to the call audio machine, with the number of the start of the audio. `CallRoute` runs the machine: it keeps the state, gives the events to the transition function in one order on the main thread, and runs the effects. Implements `AudioDevices` (REQ-008, REQ-010). |
| call audio machine | `CallAudioMachine`: the transition function of the audio of the call. It takes a state and an event, and gives the new state and the effects. It has no Android type, no clock and no coroutine. It holds three machines: the life of the audio, the call of the system, and the voice link of the Bluetooth device (section 5.1.5, flow 7.7). |
| speech engine | The speech engines of Android (`TextToSpeech`). Finds and starts an engine that the app can use (section 5.1.3). Speaks one part in its language, with the audio usage for voice communication. Implements `SpeechEngine` (REQ-012, REQ-013). |
| network watch | Gives one item each time Android reports a new default network: the network returns or changes. It does not report the network of the start. Implements `NetworkWatch` (REQ-004). |
| sound player | Plays the WAV of a sound with `AudioTrack`, with the audio usage for voice communication. Implements `SoundPlayer` (REQ-015). |
| call gate | The implementation of `VoiceGate`: the gate is closed during a call of the system, and open at each other time. The audio devices set it from the view of the call audio machine (section 5.1.5). It installs no processing of the microphone audio. |
| config files | Reads the default values from the APK and the local file `config.json`. Writes the local file. An error of the local file is a result with its reason, not an exception (section 8.1). Implements `ConfigStore`. The file `defaults.json` is in the assets of this module. |

Module `theme`:

| Part | Responsibility |
| --- | --- |
| design tokens | The colours, the type, the spacing and the shapes as named tokens in one file `tokens.json`. The format is that of the Design Tokens Community Group. A later design in a design tool exports to this file. |
| Compose theme | A Gradle task makes Kotlin constants from `tokens.json`. The theme maps them to the Material theme of Compose. |

Module `ui`:

| Part | Responsibility |
| --- | --- |
| screens | One composable function for each view. It takes the state of the view and a function for its actions, and draws the state. It holds no logic of the app: no network, no audio, no configuration file. |
| navigation | The bar with the views Conversation, Commands and Settings. The view Devices opens from Conversation. It draws the navigation state of `core` and sends its actions. |
| entry | One composable function `AppUi`: the root of the UI. It takes the states of all views and the action functions. The module `app` calls only this function. |

Module `app` (the Android application module):

| Part | Responsibility |
| --- | --- |
| wiring | `AppGraph`: makes one object of each part for the process and gives the implementations of the ports to `AppCore`. The Gradle property `uiModule` selects the UI module: one dependency of the module. |
| foreground service | `VoiceService`: a foreground service of the type `microphone`. It keeps the process while the app is connecting, connected or reconnecting (REQ-006, QAS-004). The wake lock is held in this time, except while the app makes no timed try to connect (flow 7.3). The objects of the app are in the app graph of the process. It starts at Connect, also before the audio is on, and ends at Disconnect, `Replaced` or `Failed`. |
| notification | The notification of the foreground service: the state of the connection and the action Disconnect. The action "Use" with the name of a Bluetooth device without a voice link, or the action "Release" with the name of the Bluetooth device in use (REQ-010). While the app makes no timed try: the text "No connection. Waits for the network or a tap" and the action "Try now" (REQ-004). |
| activity | `MainActivity`: shows `AppUi` with the states of the view logics. The connection does not depend on it: the activity can end while the service runs. |
| permissions | `AppPermissions`: implements `Permissions`. The activity on the screen asks the user for the permissions that the app does not have. Without an activity, it gives only the present permissions. |

#### 5.1.1 The separate UI

- A view is a pair in `core`: a state type and an action type. The logic of the view is a function of the state, the action and the content item. The section 6.2 gives each pair.
- The module `ui` only draws states and sends actions. A second UI module, e.g. `ui_figma`, implements `AppUi` with the same parameters. It can draw new screens, show more or fewer fields, and group the views in another way.
- New logic for a new UI is a new view logic in `core` with its own state and actions. The old UI module does not use it. The module `transport` does not change (QAS-006).
- The module `app` selects the UI module with one Gradle dependency: the Gradle property `uiModule` (`:ui`).
- The test module `tests/ui_minimal` is a second UI module. The tests build the module `app` with it (QAS-006).
- The design tokens are the only place of the colours, the font sizes, the spacing and the radii. The font weights are in the theme, and a few sizes of one screen (the state dot, the width of an entry) are in that screen. A design tool writes `tokens.json`; the code does not change.

#### 5.1.2 The content channel

- The session checks the schema and `seq` of each content item of the service. Then it gives the item to the content channel. It also gives an item `app.connection` for each change of the connection state (section 8.3).
- The channel has one dispatcher coroutine. It puts each item into the queue of each receiver, in order. Each receiver has its own queue and its own coroutine. Thus a slow receiver does not stop the others.
- Each queue of `core` has a maximum of QUEUE_MAX (5000) items: the room events of the session, the requests and the receiver queues of the channel, the speech items and the playback reports. The channel removes a receiver whose queue is full, with a WARNING: the app does not keep items without a limit. A full queue of another kind drops the new item with a WARNING. The event disconnected is never dropped: the oldest room event makes room for it. The two queues of the room link, for the events and for the text streams in their order, have no limit: the session takes each item at once.
- The receiver of the screen is essential: the channel never removes it. An error of it on one item, or a full queue, gives a WARNING; the receiver gets the next items.
- Each `Welcome` starts a load and gives its number `load`. Each content item and each speech item has the number of its load. The session drops an item of another load with a DEBUG line, before it puts the items in order. While a Hello has no answer, it keeps an item of an unknown load; after `Welcome` it takes the items of the new load and drops the others.
- If no content item with `seq` 1 of the load comes in LOAD_START_WAIT (5 s), the app sends Hello again: the service can lose the start items of a Hello that came before it knew the app. After LOAD_TRIES (3) loads in sequence without this item, the app leaves the room and joins again.
- The carrier does not keep the order of the content items. An item that the app cannot use, e.g. of an unknown type, counts as received if it has `load` and `seq`. The session holds an item with a `seq` above the expected one, and gives the items to the channel in the order of `seq`. If an item does not come in ITEM_ORDER_WAIT (2 s), the session accepts the gap with a WARNING and continues with the lowest `seq` that it has. It drops an item that comes later with a lower `seq`, or again, with a WARNING. Each Hello with the answer `Welcome` starts the order again at `seq` 1.
- The logics of the views Conversation and Commands are one receiver: the receiver of the screen. They get the content only from the channel.
- The answer `Welcome` starts the content, not the item with `seq` 1. The session gives the item `app.connection` `Connected` with the new `load`: each receiver then removes its content. An item `Connected` with the same `load`, and an item `Reconnecting`, do not change the content. A service that started again can give a number that it gave before: the session then first gives an item `Reconnecting` with the load 0, so that each receiver sees a new load.
- A receiver that registers during a connection gets first the items since the last Hello, up to CHANNEL_REPLAY_MAX (2000) items: from the item `app.connection` `Connected` with the new `load`. With more items, it gets the newest ones. Then it gets each new item (REQ-023). An item `app.connection` with another state than `Connected` and `Reconnecting`, or with another `load` than the kept items, removes the kept items. The session gives the load `0` when the connection is lost or the service leaves: a receiver that registers then gets only this item, while the views keep their content until the next `Welcome`.
- A receiver that throws an error gets a WARNING in the logcat. The channel removes it. The other receivers continue.
- A later sender to a wireless display is a new module with a receiver. It writes each item as the JSON of the service, e.g. over Bluetooth or Wi-Fi. `core` and the views do not change (QAS-007).

#### 5.1.3 Speech and audio

- The audio mode for calls is on from the first `Welcome` of a connect until the connection ends for good (section 5.1.6). It gives the echo cancellation, the noise suppression and the gain control of the device. On the S23, the echo cancellation and the noise suppression are hardware; the gain control is software (LiveKit spike, 2026-12-14).
- The device selection of the SDK works only in the audio mode for calls. In this mode, Android routes the input and the output to one device. Thus the view Devices selects one device for both.
- DTX and redundant audio (RED) are on, as the defaults of the SDK.
- The speech engine and the sound player use the audio usage for voice communication. Thus their audio goes to the device of the call, e.g. the hands-free profile of a car. Not verified.
- The carrier does not keep the order of the speech items. The speech player puts them in order: the outputs in the order of their first item, the items of one output by `index`. The item with `last` ends its output. A sound item whose sound did not come yet waits for the item `sounds` for ITEM_ORDER_WAIT (2 s), then plays or gets the report `failed`. An item waits for a missing item before it for ITEM_ORDER_WAIT (2 s); then the player skips the missing item, or ends an output without its last item, with a WARNING. It drops an item of an ended output and an item that comes again.
- A speech item that does not agree with its schema, and that has `output`, `index` and the `load` of the current load, gets the playback report `failed` at its place in the order. An item of a kind that the app does not know is spoken as text.
- The speech engine ends at Disconnect, `Replaced` and `Failed`. A lost connection with a rejoin only stops the speech. The engine starts again at the check of the next connect.
- The check of the speech engine (REQ-012). With SPEECH_SIDE `app`, the session asks the speech player for the check before each Hello of a login; with `service` it starts no check and no engine. An engine that runs is the answer at once: a rejoin does not start it again.
  - The speech engine of `transport` reads the engines of the phone from the package manager (the services of the action `android.intent.action.TTS_SERVICE`) and the default engine from the system setting `tts_default_synth`. It starts the default engine first, then each other engine. It takes the first engine that starts for the app in ENGINE_START_WAIT (2 s) and has a voice for each language of SPEECH_LANGUAGES (`en`, `pl`). The reason of each engine that it does not take goes into a WARNING.
  - Seen on the S23 on 2026-12-16: the only engine is the one of Samsung (`com.samsung.SMT`). It refuses the bind of an app that is not from Samsung, and the start gives the status -1.
  - With no usable engine the session sends Hello with the speech side `service`. The message of the state `Connected` and the view Settings say: "This phone has no speech engine that the app can use. The service speaks. Install an engine, e.g. Speech Services by Google, and connect again." The setting stays.
  - The speech player counts the speech items in sequence that the engine does not speak. At SPEECH_FAILURES_MAX (3) it plays no more item and gives no more report, and tells the session. The session stops the player and sends Hello again in the same room with the speech side `service`: a new load starts (section 6.1). The service speaks until the next Connect of the user, also after a rejoin, with no new check.
  - The session keeps the result "no usable engine" until the next Connect of the user: a rejoin starts no new check and sends Hello with `service`. If the connect is cancelled during the start of an engine, the speech engine of `transport` shuts the engine object down.
  - The service makes an output that waits for its playback reports again for the new side (DESIGN of gustaw_voice_code, function "Connection"). Limit: the speech items that the app reported as `failed` before the new Hello, a maximum of SPEECH_FAILURES_MAX (3) in sequence, are ended for the service; it does not speak them again.
  - The session gives the result of the last check to the logic of Settings: not checked, the name of the engine, or none.
- The speech player plays one speech item at a time. It reports `started` before the first part and `ended` after the last part of each item (REQ-014).
- During a hold of the outputs (section 6.1), the speech player stops the speech engine and the sound player. It drops the item that plays, each item that waits and each item that comes, with no playback report: the service forgot them and sends its outputs again after the hold, as new outputs. The session puts the hold into the queue of the playback reports before it stops the player.
- Piper on the phone is a later implementation of `SpeechEngine`. The speech player does not change.

#### 5.1.4 The microphone track and a full reconnect of the SDK

- The SDK has two kinds of reconnect. A resume keeps the publications and gives no event. A full reconnect gives the events reconnecting and reconnected, and makes a new connection.
- A full reconnect removes the publications of the app. After the event reconnected, the SDK publishes a track again only if its removed publication is not muted.
- The class `Microphone` of `transport` holds the logic. At the event reconnecting, it switches the track off and does not mute the publication. If the removed publication is muted, it removes the mute and keeps the track off. Thus the SDK publishes the track again in each case.
- The unmute of a removed publication switches the track on for a moment. The old connection is closed then, and the new one does not have the track yet: no audio leaves the phone.
- The app does not publish the track itself: the SDK removes such a publication when it starts to publish the tracks again.
- The link gives the event reconnected to the session only when the room has the publication again. The link then mutes the new publication. The session unmutes it after `Welcome`.
- If a connected room has no publication `microphone` for MICROPHONE_RETURN_WAIT (5 s), the link gives the event disconnected, and the app joins again. This also applies if the server removes the track.
- After a join, the SDK gives the room as connected before its data channel is open. A request then fails at once with the RPC error 1505, and the service does not get it. The room link sends such a request again each SEND_RETRY_WAIT (200 ms), for up to SEND_WAIT_MAX (10 s).
- The SDK can end a full reconnect with its event connected in place of the event reconnected. During a full reconnect, the link handles the event connected as the event reconnected.
- After a full reconnect, the track stays off until the session switches the microphone again, also if an unmute from before the reconnect comes late.
- Seen on the S23 with the version 0.1.3: after a full reconnect with the microphone switch off, the publication did not come back, and the wait of MICROPHONE_RETURN_WAIT (5 s) gave the new join. With the switch on, it came back. The source of the SDK 2.32.0 gives no cause: it publishes the track again when the removed publication is not muted, and the app removes that mute. The SDK writes no log line on the device. The new join stays the answer: the SDK stops a track that it cannot publish again, a new room makes a new track, and the audio of the call stays on during the join (section 5.1.6).

#### 5.1.5 The audio route, the voice link of a Bluetooth device, and calls

Facts of Android (seen on an S23 with Android 16):

- A Bluetooth device has a profile and a voice link (SCO). The voice link can close while the profile stays connected, e.g. when the user moves a headset with two hosts to the other host. Android then removes no device: the device switch of the SDK still has the Bluetooth device selected, and nothing opens the link again. A new start of the recording does not open it either.
- While the voice link is open, Android holds it as a voice call of the headset. The button of a headset with two hosts then does not move the headset to the other host, and the phone gets no event of the button. After the app selects another device, the button works. Thus the user releases the device in the app first: the action "Release".
- The end of a voice link comes as a broadcast, up to 0.5 s after its cause. When the audio starts again a short time after its end, the broadcast of the old link comes to the new audio.
- The recording and the playback of the SDK use the audio source and the usage for voice communication. Android moves them with the communication device: the app does not start them again after a change of the route.

The call audio machine holds the logic (REQ-010). Flow 7.7 gives its states, its events, its transition table and its effects. It has three machines and the facts that they share:

| Machine | States | Content |
| --- | --- | --- |
| Life of the audio | `Off`, `On`, `Kept` | The audio mode for calls, the device switch and the voice link are on for a room (`On`), on without a room while the app joins again (`Kept`), or off (section 5.1.6). |
| Call | no call, call | A call of the system has the audio. The call has three sources: a phone call has the audio mode (the modes ringtone, in call and call screening); another app took the audio focus for a time; another app records for voice communication. It is active while one of them is. |
| Voice link | `None`, `Opening`, `Up`, `Retrying`, `Parked`, `Released`, `Suspended` | The link of the wanted Bluetooth device. `None`: the wanted device is no Bluetooth device. `Opening`: the app asked for the link. `Up`: the real route shows a Bluetooth device. `Retrying`: the link did not open or ended, and a new try follows. `Parked`: the link ended while the app has no room, and the app asks again at the next room. `Released`: the app leaves the device alone until the user asks. `Suspended`: a call has the audio. |

- The facts: the devices of the device switch, its selected device, the selections that it did not answer yet, the choice of the user, the kind of the device of the real route, and the settle time. The call machine holds the facts of its sources: the audio mode, the audio focus (held, lost for a time, lost with no end), the number of the recordings for voice communication of all apps, and the number of the recorders of the app that run.
- The cut: one machine with each combination of the three would have 42 states, and most of its rows would be copies. The three machines have few relations, and each relation is one row of the table (the first picture of flow 7.7). The life switches the two others off (`Off` handles no event of the system or of the user); without a room (`Kept`) it parks a link that ends, and the next room starts the tries. The call moves the link to `Suspended` and back. The link reads the facts.
- The audio devices give each report of Android to the machine as it is: the audio mode, the change of the focus, the state of the voice link, the number of the recordings. They give the start and the stop of the recorder of the SDK in the same way. The machine decides what a report means.
- The wanted device is the choice of the user, else the first device of the automatic order. A change of the devices or of the choice gives a new wanted device: the link follows it (rows L1 to L4).
- The outputs are made from the state in one place, after each transition: the device that the device switch must have, the timers that run, and the view (the list of the devices with the device in use, the device that waits and the device that the user can release; the voice gate). The effect is the difference to the state before. No transition sends a selection, starts a timer or changes the view itself.
- Each timer has a kind and a number. A state names its timers by their numbers: the end of a timer that the state does not have is ignored (row X3). Each kind has a maximum of one timer.
- Each event of the system has the number of the start of the audio whose listener gave it. An event of an earlier start is ignored (row X2).
- Android gives no identity to the end of a voice link. The machine identifies it by its state. The link is `Up` only after the real route showed a Bluetooth device. An end in `Opening` belongs to an earlier link or tells that this link did not open; in the settle time it is ignored (row L11), and the timer LinkOpen tells if the link opens.
- The settle time is CALL_WINDOW (3 s). It starts at the start of the audio, when the app leaves a link that was open or opening, when the user asks for a device ("Use", or a selection), and when a call ends with a route that shows the link as up. In this time an end of a link is not an action of the user: a link that was up gets new tries (row L20), a report of a closed link during an ask is ignored (row L11), and a Bluetooth device that shows up gets one new try if its link does not open (row L3).
- The end of a call starts no settle time by itself. After a call the app selects another device and waits 1 s before it asks again (row L51): the report of the end of the link of the call comes in this time, and the state `Retrying` ignores it. Thus a link that ends later is an action of the user (row L21). Only when the route still shows a Bluetooth device at the end of the call, the link is up at once (row L50), and the late report of the link of the call must not release it: this case has the settle time. A report of a closed link removes a Bluetooth route from the facts (row F4), so that row L50 does not use a route from before the report.
- A try is the selection of the Bluetooth device after the selection of another device: this makes Android ask for the link. The same selection again does nothing in the device switch. Each ask waits LINK_OPEN_WAIT (2 s); each of 11 opens in the logs of the S23 took 0.25 s to 0.66 s. The number of new tries depends on the cause:
  - At the start of the audio, and for a device that shows up in the settle time: the first ask, and one new ask after START_RESTORE_WAITS (1 s). A device that is at another host is `Released` after about 5 s.
  - After a call, and after a time without a room: three new asks, after CALL_RESTORE_WAITS (1 s, 3 s, 6 s).
  - An ask of the user, and a device that shows up later than the settle time: one ask, and no new one.
- Without a room (`Kept`), Android can close the voice link: seen on the S23 on 2026-12-16 with the version 0.1.5, about 10 s after the end of the room (section 5.1.6). Without a room no step gives a release that the user did not do. An end of the link gives `Parked` (row L24). An ask with no try left that does not open the link gives `Parked` (row L16). A call that ends with no Bluetooth route gives `Parked`, and starts no tries (row L55). In `Parked` the app sends no selection, and the next room starts the tries of a call (row L60).
- `Released` has three causes: the link ended outside the settle time while the device stays connected and the app has a room (the user moved the device); the link did not open and no try is left; the user selected "Release". The call of the app then uses the next device of the automatic order that is not a Bluetooth device, and the list of the port gives the Bluetooth device as waiting. The app makes no try by itself.
- The app uses a released device again in these cases. The user selects the action "Use" (`useWaiting` of the port), which does not change the choice. The user selects the device or the automatic order in the view Devices. The device connects again: the device switch removes it and adds it, thus it is a new wanted device. The real route shows a Bluetooth device, if the user did not release the device: a route of the system does not take a device that the user released.
- The action "Release" (`releaseBluetooth` of the port) selects the next device at once: Android closes the voice link, and the headset can go to another host. It is no change of the choice. The port offers it while the link is up, while the app asks for the link, while it waits for a new try, and while the link is parked.
- During a call the app sends no selection and starts no try, and the voice gate is closed. The app restores a Bluetooth device after a call if one of these applies: its link was up, opening, in a try or parked at the start of the call; its link ended at most CALL_WINDOW (3 s) before the start; it connected during the call; the user asked for it during the call. At the end of the call the link is up if the real route shows a Bluetooth device. If not, the tries start.
- The rule of the microphone, with privacy first: the voice gate is closed while one source of a call is active.
  - A loss of the focus for a time (`AUDIOFOCUS_LOSS_TRANSIENT`) is a call until the focus is back. A loss in which the app can play with less volume is no call.
  - A loss with no end (`AUDIOFOCUS_LOSS`) is no call by itself: a music player takes the focus in this way, and music alone does not stop the microphone. It ends the source "focus for a time": no event can end it later.
  - Another app that records for voice communication is a call, with and without the focus, and with the microphone of the app on or off. Android gives the recordings of all apps with their audio source, and not their owner. Thus the machine takes the recording of the app out of the number: the reports show another app if the number is higher than the number of the recorders of the app that run. This source covers a call that started before the audio of the app, a call after a loss with no end, and a loss with no end after a loss for a time: the gate stays closed while the other app records.
  - The number of the recorders of the app comes from the state callback of the recorder of the SDK (`AudioRecordStateCallback` of the audio module). The room link sets it through the option of the SDK for the audio module; the SDK itself only writes a log line there. It is the sure fact: the recorder calls it at each start and each stop, also when the SDK stops the recorder at a mute. The other way, the audio session of the recorder in the recordings of Android, is not possible: the SDK gives no access to its recorder or to its session.
  - Each room has its own audio module and its own recorder. The audio devices keep the rooms and the rooms whose recorder runs (`OwnRecorders`). They also keep the rooms that ended while their recorder ran, as stopping recorders: the first reading needs them. A stopping recorder is removed when its stop comes. Its stop can stay away for ever, thus it is also removed when Android reports no more recordings than the recorders that run: no recorder of a room that ended records then. The class `RecordingReports` holds this logic and gives the events to the machine: at a start of the audio first the recorders of the app, then the number of the recordings. A room that the app left has no entry: its recorder is gone with it, also if its stop comes later or never, and a late report of it changes nothing. Thus the stop of an old recorder does not hide the recorder of the next room, and two recorders of the app at the same time are two own recordings.
  - Seen on the S23 with the version 0.1.6: the SDK stops its recorder when the track is muted (`ADM StopRecording`). A closed gate mutes the track. With a rule that counts two recordings, the gate then opened and closed again and again. The count without the own recorder does not change at a mute.
  - The report of Android and the report of the recorder come at different times, in each order. Thus the source follows the reports only after they stayed the same for OTHER_RECORDING_WAIT (500 ms): the timer OtherRecording (rows C6 and C7). This applies to the start and to the end of the source. A start or a stop of the recorder of the app is never a recording of another app.
  - The first reading of the recordings after a start of the audio from `Off` has no wait: if it shows more recordings than the recorders of the app, the source starts at once (row C8). The voice gate is closed from the start of the audio until this reading: no audio of the microphone goes out before it. With no call it opens at the reading, in the same turn as the start. The session does not watch the gate at this time: it starts its watch after the start of the audio (flow 7.1). The room link, which mutes the playback of the SDK with the gate, can get the two changes. The audio devices give the recorders of the app before the reading, in the same turn as the start, and the room publishes the track only after it. Each later change keeps the wait.
  - The recorder of the app is no other app at this first reading. The audio devices also give the number of the recorders whose room ended while they ran and whose stop did not come yet: Android can still have such a recording in its list. The first reading is a call at once only if it shows more recordings than the running recorders and these stopping recorders together. Else the wait applies, with the running recorders only.
  - After a loss with no end the app is not in the focus order, and Android tells it no later change of the focus. The app makes no request for the focus itself. Only the device switch asks for the focus, at each start of the audio from `Off`: at a Connect, and at the first room after AUDIO_KEEP_MAX. A rejoin with the kept audio and the end of a call take no focus: they do not stop the music of the user. Until the next start of the audio, the app sees a call of another app by its recording or by the phone mode.
  - Section 11 gives the limits of this rule.
- A device that is gone at the end of the call is not the wanted device: the automatic order applies. The route of the call during the call (phone, headset, car) does not change this logic.
- A car kit is a Bluetooth device with the hands-free profile: the same logic applies.

The connection to Android (the audio devices, on the main thread):

- The device switch gives its devices and its selected device. The listener of the communication device gives the real route. The broadcast of the SCO audio state gives the state of a voice link. The listener of the audio mode gives the mode. The listener of the audio focus of the device switch gives each change of the focus. The recording callback of the audio manager gives the number of the recordings with the source for voice communication, of all apps. The state callback of the recorder of the SDK gives the start and the stop of the recorder of the app. At each start of the audio from `Off`, the audio devices give the audio mode, the state of the recorder and the number of the recordings of that time.
- The audio devices map each value of Android to a value of the machine with no Android type, and decide nothing. They drop only the first broadcast of the SCO audio state, which is from before the registration.
- The route that the system has at the start of the audio is from before the start. The app does not read it: only a later event shows a voice link.
- The app changes the route only through the device switch, which sets the communication device of Android. The app sets no communication device itself.
- During a try, Android has no communication device until the link is open or the app selects the next device again: the audio can go to the earpiece for a maximum of LINK_OPEN_WAIT (2 s).
- The call gate of `transport` is the implementation of `VoiceGate`. It is closed during a call of the system: the session mutes the track and sends the hold of the outputs (section 6.1), and the microphone switch of the user does not change. The room link mutes the playback of the SDK while the gate is closed: no speech of the service plays into the call.

#### 5.1.6 The life of the audio of the call

- The audio of the call is: the audio mode for calls with the audio focus, the device selection with the voice link of a Bluetooth device (section 5.1.5), and the recording.
- The SDK starts its audio handler when a room starts to connect, and stops it when the room ends. The app gives the SDK a handler that does nothing. The audio devices of `transport` own the device switch of the SDK (`AudioSwitchHandler`). The life machine of the call audio machine says when it is on (flow 7.7, rows A1 to A6).
- The recording of the SDK (WebRTC of the SDK fork, branch `m150_release`, in the library `android-prefixed` 150.7871.10):
  - The SDK starts its recorder when the room starts to send the track: `AudioState::AddSendingStream` starts the recording each time it does not run, and does not look at the mute. This is at the publish of the track, and again when a full reconnect of the SDK makes a new connection.
  - The SDK stops its recorder only in `WebRtcVoiceEngine::OnChannelMuteStateChange`, which runs at a change of the mute of the stream, and when the room sends the track no more. A track that is off already gives no such change. Seen on the S23 with the version 0.1.6: `ADM StopRecording` at a mute.
  - Thus a track that is published while it is off, or sent again while it is off, has a recorder that runs until the next change from on to off. Seen on the S23 with the versions 0.1.6 and 0.1.7: after a rejoin with the microphone switch off the recorder ran with no end; no audio reached the service.
  - The class `Microphone` of `transport` watches the recorder with its state callback. If the recorder runs for RECORDER_OFF_WAIT (300 ms) while this class wants the track off (the microphone switch is off, the voice gate is closed, or a reconnect runs), it makes a change of the track from on to off: the SDK then stops the recorder. A track that the SDK or the server switched off while the class wants it on gets no such stop. The wait lets the report of a stop that is on its way come first. The watch starts at each report of a start, and at each time the class switches the track off. It makes one stop for each start: if the recorder still runs RECORDER_OFF_WAIT (300 ms) after the stop, it writes a WARNING and does nothing more.
  - The class `SilenceGate` of `transport` keeps the audio silent in this change. It has no type of the SDK. It switches the track, and a buffer callback of the track (`setAudioBufferCallback`) gives it each buffer of the recorder: it writes zeros into the buffer while the track must be off. The silence starts before the track goes off, stays during and after the change that stops the recorder, and ends only after the class `Microphone` switched the track on.
  - The start of the recorder at the publish cannot be avoided: the public API of the SDK has no way to publish a track with no start of the recording. The recorder runs for about RECORDER_OFF_WAIT (300 ms) after the publish with the microphone off, and the microphone sign of Android can show for this time. No audio of the microphone goes out in it.
  - Thus the room link makes and publishes the track `microphone` only when the session starts the audio. The recording and the microphone sign of Android are on only while the microphone switch is on, the voice gate is open and the app is connected, and for this short time after a publish. A room without this track is valid for the service: it answers Hello and sends the start items; the first item `state` has `muted` false, and the mute of the track comes with the track.
- The session starts the audio after the answer `Welcome` of each join, before the state `Connected`. A try that fails before it (login, join or Hello) changes no audio mode, opens no voice link, starts no recording and shows no microphone sign of Android (REQ-001). If the microphone is not published, the audio is as before the start: off, or kept. The app leaves the room and tries again.
- The playback of the SDK is muted while the audio is off: the track `speech` of the service does not play before the audio is on. It is also muted while the voice gate is closed (section 5.1.5).
- Android takes the audio mode for calls from an app that plays and records nothing for voice communication for about 6 s. The SDK has a workaround (`CommunicationWorkaround` of the SDK 2.32.0): a silent `AudioTrack` with the usage for voice communication. This track belongs to a room: it plays from the start of the connect of the room until the room is disconnected, and only while the playback of the SDK is stopped. The app does not change this. Not verified: that it has no effect that the user sees during a try that fails.
- Between two rooms nothing of the SDK plays: `leave` disconnects and releases the room, and the next room starts its track only at its connect, after the wait and the login of the session. Seen on the S23 on 2026-12-16: the room ended at 01:08:43, Android set the mode to normal at 01:08:53 ("clear voip mode owner"), and the voice link of the headphones closed.
- Thus the audio devices play their own silence while the life is `Kept`: a looped `AudioTrack` of 100 ms with the usage for voice communication, the content type speech and the static mode, as the track of the SDK. It starts when the room ends and stops when the next room starts the audio, or when the life goes to `Off` (the output "Silence" of flow 7.7). It records nothing: Android shows no microphone sign. Seen on the S23 with the version 0.1.6: with this silence the mode stayed "in communication" for the whole AUDIO_KEEP_MAX (60 s) without a room.
- A connection that ends with a rejoin leaves the room: the life goes to `Kept`, and the mode, the device and the voice link stay (REQ-004, flow 7.10). The track belongs to the room: the recording and the microphone sign of Android end with the room, and no audio goes out. The track of the next room starts them again after its `Welcome`. A voice link that Android closes in this time is parked, and the next room asks for it again (section 5.1.5).
- If no room starts the audio in AUDIO_KEEP_MAX (60 s) after the app left the room, the life goes to `Off`: the mode, the device selection and the voice link end. The session has no timer for it: its state stays `Reconnecting` and its tries go on. The next `Welcome` starts the audio as at a connect. The choice of the user in the view Devices is lost then.
- A full reconnect of the SDK keeps the room: the audio mode, the device and the voice link stay. The track is off (section 5.1.4), and the session mutes it until the next `Welcome`. The new connection of the SDK starts the recorder again, and the app stops it while the track is off. SDK_RECONNECT_MAX (90 s) limits it; AUDIO_KEEP_MAX counts from the end of the room.
- Disconnect, `Replaced` and `Failed` stop the audio at once.
- The foreground service starts at Connect, before the audio: Android allows the start of a service of the type `microphone` only while the app is visible. The wake lock is held from then until the service ends, also during the timed tries. It is released while the app makes no timed try (flow 7.3).
- A call of the system during a rejoin: the call machine lives with the audio, not with a room. It sees the call, and the voice gate is closed when the next room connects.
- The speech side `app`: the speech engine and the sound player play only items of a load, thus only after a `Welcome`.

## 6. Interfaces

### 6.1 Container interfaces

**App: Voice Code.** The app uses two interfaces of Voice Code. The design of the project gustaw_voice_code, section 6.1, defines them:

| Interface | Use by the app |
| --- | --- |
| Login endpoint (`POST /v1/login`) | The module `transport` sends `LoginRequest` with the user ID and the password. It gets `LoginResult`: the address of the LiveKit server, the room, the identity and the token. `401` gives "login failed", `429` gives "blocked" with the time of `retry_after_s` or of the header `Retry-After`, `400` gives the message of the service and no new try. `503`, each other status, an answer that is not valid and a network error give "not available" and a rejoin (REQ-001, REQ-004). The login goes only to an `https://` address. |
| Room protocol | The app is the participant with its user ID as identity. It publishes the track `microphone`. It calls the RPC methods `voice_code.hello`, `voice_code.typed`, `voice_code.run`, `voice_code.playback` and `voice_code.hold` of LIVEKIT_IDENTITY (`voice_code.bot`). It reads the text streams of the topics `voice_code.content` and `voice_code.speech`. It plays the track `speech` of the service. |

- The schemas of the messages are in the design of the project gustaw_voice_code, section 8.9. The module `core` has their Kotlin types.
- The app sends Hello after each join (flow 7.1). It sends no other call before the answer `Welcome`.
- The app sends Hello again after each event reconnected of the SDK: a reconnect of the SDK can be a new join at the server, and the service then waits for a Hello. A Hello that fails there gives a rejoin.
- A full reconnect of the SDK that gives no event reconnected and no event disconnected for SDK_RECONNECT_MAX (90 s) ends the connection: the app leaves the room and logs in again (REQ-004).
- The state `Connected` shows no reason of the state before it, e.g. "The service left the room". It shows only the functions that are off without a permission (REQ-003).
- A call that the service refuses with the error `no_hello` (2002) gives a new Hello, then the same call one more time. Two calls with this error at the same time give one Hello. If the connection ends or the SDK starts a full reconnect before the answer, the app drops the answer, does not repeat the call and gives the call an error.
- The service leaves the room, e.g. at its restart: the app mutes the microphone, shows `Reconnecting` and waits in the room for SERVICE_RETURN_WAIT (5 s). The service joins again in this time: the app sends Hello in the same room. It does not join: the app leaves the room and logs in again, which makes the service join (REQ-004). A full reconnect of the SDK also removes the service from the room: the end of this wait does not end a reconnect of the SDK.
- The service joins while the app is in the room: the app sends Hello, because the service sends nothing before it. During a reconnect of the SDK, the Hello after the reconnect does this.
- The two events can come in the other order. If the service leaves less than SERVICE_RETURN_WAIT (5 s) after its join, the app sends Hello at once: an answer shows that the service is there; an error gives a new login.
- An RPC error of the service gives its message in the view of the call.
- The app sends `voice_code.hold` with `active` true when the voice gate closes, and with `active` false when it opens (flow 7.9). The service then keeps its replies, notices and messages and speaks them after the hold. The hold of the service ends at each Hello and at each end of the connection: the app sends it again after each `Welcome` while the gate is closed. The hold goes out in the queue of the playback reports: a call with the error `no_hello` gets a new Hello as each other call.
- A service before the version 0.1.3 of the room side refuses the hold with `bad_request` (2001); an SDK without the method gives the RPC error 1400. The app writes one INFO line for the first one and continues: the muted playback and the muted track still apply. Each other error of a hold gives a WARNING.
- The item `state` of the service has the field `hold`. The views do not use it: an unknown field is ignored (section 8.3).
- A Hello after a join that the service refuses with `unsupported_protocol` (2003) gives the state `Failed` with its message and no new try. A Hello with the error `bad_request` (2001) comes again after HELLO_RETRY_WAIT (1 s), up to HELLO_TRIES (3) tries: the service gives it while it does not see the app in the room. The RPC error 1400 (method not supported) gets the same tries: the service joined and did not register its methods yet. After the tries, and after each other error of Hello, the app leaves the room and joins again. A Hello in a room that the app did not leave (after a reconnect of the SDK or a join of the service) that fails or is refused, also with 2003, gives the same rejoin. A Hello for a call with the error `no_hello` that fails or is refused only gives the call its error.
- The view Conversation shows a typed command at once, as an entry of the app with its `request`. The `entry` of the service with the kind `typed` and the same text takes its place, also an entry of the history; of two such entries of the history, the newest one. A `delivery` item goes to the entry of its `request`. The service can cut or change the text: when the delivery ends and a `typed` entry of the service came after the entry of the app, that entry gets the delivery result and the entry of the app goes away.
- A new load does not remove a typed command or a running command whose call has no result yet, whose call ended in this load, or whose call failed while the app had no load. Thus the user sees its failure. The entries of the history come before such an entry of the app.
- An address of the service that is not an `https://` address, and a room address that is not a `wss://` address, give the state `Failed` with the reason and no new try. The view Settings refuses such an address of the service.
- A value of the service that the app does not know, e.g. a new entry kind or a new state, gives the value `unknown` in a valid item. The content channel gives a receiver the original JSON text of the service, with the original value and with each field that the app does not know.
- A choice of a command output can have a `note`: the view Commands shows it under the choice.
- The app makes the `request` IDs of the typed commands and of the command runs: a counter of the connection with a random prefix.
- The app uses public STUN servers, as the default of the SDK.
- A disconnect with the reason "duplicate identity" of the SDK is a replaced connection (REQ-005).

**App: LiveKit server.** Signalling over WSS to the `url` of `LoginResult`, through Caddy. Media over UDP to the media port of the server.

**App: configuration files.** The app reads two files (REQ-024). Section 8.1 gives the keys.

| File | Place | Access |
| --- | --- | --- |
| Default values | `defaults.json` in the assets of the APK | Read |
| Local values | `config.json` in the folder of the app for external files: `/sdcard/Android/data/io.github.npstash.gustaw.voicecode/files/` | Read at the start of the app, when the app comes onto the screen and before each login, also a login of a rejoin. The view Settings writes it. The owner puts it there with adb. |

- The app writes the local file as a temporary file, then replaces it. It removes each key whose value is the default. It keeps a key that the defaults do not have, and a value that is not valid.
- adb can write into that folder on the target device with Android 16 (verified with the debug build, 2026-12-15).
- If Android gives no folder for external files, the local file is in the internal folder `files/` of the app. `run.sh config FILE --internal` puts it there with `run-as` of the debug build (section 9).

**App: content channel.** The interface for a receiver of the content of the views (REQ-022, REQ-023). It is in the module `core`.

| Operation | Description |
| --- | --- |
| Register a receiver | Takes a receiver. Gives a registration. The receiver gets the items of the current connection, up to CHANNEL_REPLAY_MAX (2000), then each new item. |
| Unregister | Ends a registration. The receiver gets no more items. |
| Receive an item | The receiver gets one item at a time, in the order of the channel. An item is a content item of the service, or the item `app.connection` (section 8.3). |
| Item as JSON | Each item gives its JSON in the schema of the service. A receiver can send this JSON to another device. |

**App: Android.** The app gives the launcher activity, the foreground service with its notification, and the permissions in section 9. No data of the app leaves the device with the backup or the device transfer of Android.

### 6.2 Component interfaces

#### 6.2.1 Ports of core

| Port | Interface | Implemented by |
| --- | --- | --- |
| `ServiceLink` | Log in at an address with a timeout; join the room with a `LoginResult`, with no audio; start the audio: the audio mode for calls, the device selection, and the microphone of the room, published and muted; leave the room, which keeps the audio for a maximum of AUDIO_KEEP_MAX (60 s); stop the audio; mute the microphone; call an RPC method with a JSON payload; events: reconnecting, reconnected, disconnected with a reason, a text stream item with its topic, the service left the room, the service joined the room, a track of the service | login client and room link of `transport` |
| `AudioDevices` | The list of the audio devices with the device in use and the Bluetooth device that waits for its voice link, and its changes; if the audio mode for calls is on; select a device; select the automatic order; ask for the device that waits; release the Bluetooth device in use (section 5.1.5) | audio devices of `transport` |
| `SpeechEngine` | Check and start an engine that has a voice for each given language, with the answer: the name of the engine, or the reason why none is usable; if it can speak a language; speak one text in one language until the end; stop; end the engine | speech engine of `transport` |
| `SoundPlayer` | Load the sounds of the connect; play one sound until the end; stop | sound player of `transport` |
| `VoiceGate` | Open or closed for the audio of the microphone, and its changes | call gate of `transport` |
| `NetworkWatch` | One item each time the network of the phone returns or changes | network watch of `transport` |
| `ConfigStore` | Read the default values; read the local file, with the answer: its text, that it does not exist, or the reason why the app cannot read it; write the local file in one step, with the answer: the reason if it is not written | config files of `transport` |
| `ForegroundControl` | Start the foreground service, with the answer if the system refused it; end it; update the notification; set and end the idle state, in which the wake lock is released and the notification says that the app waits | foreground service of `app` |
| `Permissions` | Ask for the permissions that a connect needs, and give the answers | permissions of `app` |
| `Clock` | The time now, the elapsed time that a change of the date does not change, and a wait | `app`; tests give a fake |
| `AppLog` | Write a DEBUG line, an INFO line and a WARNING line | `app`, into the logcat with the tag `VoiceCode` |

- The login and the join give their result as the answer of the call. A join that fails leaves the room.
- The system can refuse the foreground service, at its start or later: the session then goes to `Failed` with the reason. The activity is not needed for it.
- The wait for the answer of the permissions dialog is in the permissions part of `app`, not in the activity: a new activity gives the result of a dialog that the activity before it started.
- The session keeps LOGIN_TIMEOUT (10 s) for the login itself. The login client uses the same time for the connect and for the answer.

#### 6.2.2 Views: state and actions

Each view has one state type and one action type in `core`. The state is immutable. A new state replaces the old one. The action is a sealed type.

**Conversation (UI-01, REQ-017, REQ-019):**

| State field | Content |
| --- | --- |
| `connection` | `Disconnected`, `Connecting`, `Connected`, `Reconnecting`, `Replaced` or `Failed` |
| `connectionMessage` | The reason of `Failed`, `Replaced` or `Reconnecting`, the time until the end of a block, or in `Connected` the functions that are off without a permission and the text of a phone with no usable speech engine (section 5.1.3); else null. While the app makes no timed try: "No connection. The app waits for the network or for Try now." |
| `canRetry` | The app waits for the next login, from the session: the view shows the button "Try now", which sends `Connect` (REQ-004) |
| `micOn` | The choice of the user for the microphone, from the session. The field `muted` of the item `state` does not change it |
| `microphoneOff`, `microphoneText`, `shownPhase` | Made from the other fields. `microphoneOff`: the state is `Connected` and the microphone is off; the view then shows the mark "Microphone off" in the state line, and the switch and its text "Microphone off" in the caution colour of the theme. `shownPhase`: the phase of the state line; with `microphoneOff` it is null in place of `Listening` (REQ-019) |
| `conversationState` | `Listening`, `Working`, `Speaking`, `Unknown` for a phase that the app does not know (shown as "Other state"), or null without content; it stays in the state `Reconnecting` |
| `agent`, `agentState` | The current agent and its state |
| `agentChat` | The title and the workspace of the current agent chat, or null |
| `status` | The latest status of the agent, or null |
| `entries` | The conversation entries: ID, kind, text, title, original text, language, the kind of a notice, the agent, time, a mark for the history. An entry of the kind `not_sent` has the title "Not sent: too short to be sure", the text "Heard:" with the texts of the models, and no original text: the service joins the texts of its models with " / "; the app splits the text there if each part has a text and, with an original text, one part is the original text; else it shows the text whole (REQ-017). For a typed command of this connection its `request`, its delivery result (sending, waits, accepted or failed, with the reason; a result that the app does not know is waits) and a mark for an entry that the service did not send yet. The view shows a caption only for waits and for failed with its reason. An entry of the history looks as a new entry |
| `historyLoading` | The entries of the history come and `history_end` did not come yet |
| `device` | The name of the audio device in use |
| `deviceWaiting`, `deviceNote`, `deviceAction` | The name of the Bluetooth device of the choice that has no voice link, or null; the line of the view about it, "No voice link to" with the name; and the label of its action, "Use" with the name (REQ-010) |
| `deviceRelease`, `releaseAction` | The name of the Bluetooth device that the call uses, or null; and the label of its action, "Release" with the name (REQ-010) |
| `canSend` | A typed command can go out now |
| `load` | The load of the content: the load of the last item `Connected` |

| Action | Effect |
| --- | --- |
| `Connect` | REQ-001; while the app waits for the next login, the login comes at once (REQ-004) |
| `Disconnect` | REQ-002 |
| `SetMic(on)` | REQ-007 |
| `SendTyped(text)` | REQ-018 |
| `OpenDevices` | Opens the view Devices |
| `UseDevice` | Asks for the Bluetooth device without a voice link (REQ-010). The notification sends the same action |
| `ReleaseDevice` | Releases the Bluetooth device in use: the voice link closes at once (REQ-010). The notification sends the same action |

**Commands (UI-02):**

| State field | Content |
| --- | --- |
| `available` | The app is connected |
| `administrator` | The user gets the global commands |
| `commands` | The commands of the catalog: ID, number, title |
| `output` | The output of the last command: the command, its lines, its choices with their labels, current values, notes and inputs; or null |
| `load` | The load of the content: the load of the last item `Connected` |
| `running` | The `request` of a command that waits for its output, or null |
| `error` | The message of the service for a call that it refused, or null |

| Action | Effect |
| --- | --- |
| `Run(commandId)` | REQ-021 |
| `Choose(number, value)` | REQ-021; `value` is null for a choice without input |
| `Back` | The choice `0` |

**Devices (UI-03):**

| State field | Content |
| --- | --- |
| `available` | The audio mode for calls is on, i.e. the app is connected |
| `devices` | The audio devices: ID, name, kind (`speaker`, `earpiece`, `wired`, `bluetooth`), selected (the call uses it now), waiting (it is the choice and has no voice link) |
| `selectedByUser` | The ID of the device that the user selected, or null: the automatic order is on (`automatic`) |

| Action | Effect |
| --- | --- |
| `Select(deviceId)` | REQ-010; also for the device of the choice, so that a link that is down gets a try at once |
| `Automatic` | REQ-010 |

**Settings (UI-04):**

| State field | Content |
| --- | --- |
| `values` | Each key of section 8.1: its effective value, and `default` or `local`. The password only as set or not set. `note` of `speech_side` with the value `app`: the speech engine in use ("Speech engine: " and its name), that the phone has none that the app can use, or that the app checks the engine at the next connect (section 5.1.3) |
| `errors` | The reason of each value that is not valid, of a local file that is not valid or that the app cannot read ("The local file cannot be read: " and the reason), of a value that the app did not write ("The local file cannot be written: " and the reason), and of each missing value that a connect needs |
| `unknownKeys` | The local keys that the defaults do not have |
| `pendingConnect` | A change waits for the next login. The view shows "Applies at the next login, also at an automatic one" until the next Connect of the user |

| Action | Effect |
| --- | --- |
| `Set(key, value)` | REQ-025. If the app cannot read or write the local file: the reason at the key, and the file stays (REQ-026) |
| `Reset(key)` | Removes the key from the local file: the default applies. An error of the file: as `Set` |

**Navigation:**

| State field | Content |
| --- | --- |
| `view` | The view that the app shows: `Conversation`, `Commands`, `Devices` or `Settings` |

| Action | Effect |
| --- | --- |
| `Open(view)` | Shows the view |
| `Back` | Shows the view Conversation |

- `OpenDevices` of Conversation opens the view Devices. A Connect with a missing value opens the view Settings (REQ-001).

## 7. Key flows

### 7.1 Connect and first load

Login and join:

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as ui
    participant VL as view logic
    participant SES as session
    participant PER as permissions
    participant FGS as foreground service
    participant TR as transport
    participant CA as Caddy
    participant LK as LiveKit server
    U->>UI: Connect
    UI->>VL: action Connect
    VL->>SES: connect
    SES->>SES: read the configuration, stop if a value is missing
    SES->>PER: ask for the permissions, through Permissions
    PER-->>SES: answers, stop without the permission to record audio
    SES->>FGS: start, type microphone, through ForegroundControl
    SES->>TR: login at SERVICE_URL, through ServiceLink
    TR->>CA: POST /v1/login, HTTPS
    CA-->>TR: 200 LoginResult from livekit_bot
    TR-->>SES: LoginResult
    SES->>TR: join the room with the token, no audio
    TR->>CA: signalling, WSS
    CA->>LK: signalling
    LK-->>TR: joined
    TR-->>SES: joined
```

Hello and first load:

```mermaid
sequenceDiagram
    participant VL as view logic
    participant CCH as content channel
    participant SES as session
    participant TR as transport
    participant LK as LiveKit server
    participant VC as Voice Code, livekit_bot
    participant SP as speech player
    participant TTS as speech engine
    opt SPEECH_SIDE is app
        SES->>SP: check the speech engine
        SP->>TTS: check and start, with en and pl, through SpeechEngine
        TTS-->>SP: the name of the engine, or the reason why none is usable
        SP-->>SES: the result
    end
    SES->>TR: RPC voice_code.hello (protocol 1, the speech side), through ServiceLink
    TR->>LK: RPC voice_code.hello
    LK->>VC: Hello
    VC-->>LK: Welcome
    LK-->>TR: Welcome
    TR-->>SES: Welcome
    SES->>TR: start the audio, through ServiceLink
    TR->>TR: call mode and device selection on, make the track microphone, off
    TR->>LK: publish the track microphone, muted, UDP
    TR-->>SES: started
    SES->>CCH: app.connection Connected
    SES->>TR: unmute the microphone, if the switch is on and the voice gate is open
    VC->>LK: text streams: catalog, state, entries, history_end
    LK->>TR: text streams of the topic voice_code.content
    TR->>SES: items, through the events of ServiceLink
    SES->>SES: parse, check seq
    SES->>CCH: each item, in order
    CCH->>VL: each item, receiver of the screen
```

- The speech side of the Hello is SPEECH_SIDE. With `app` and no speech engine that the app can use, it is `service` (section 5.1.3).
- With the speech side `app`, the item `sounds` of the topic `voice_code.speech` goes to the speech player.
- A gap in `seq` gives a WARNING in the logcat. The app continues.
- A missing value of the configuration opens the view Settings with the reason at its key. A refused permission to record audio gives the state `Failed`. A refusal of another permission shows in the message of the state `Connected` (REQ-003).
- The Connect of the user switches the microphone on (REQ-007). A rejoin and a reconnect of the SDK keep the last choice of the user. The room has no track `microphone` from the join until `Welcome`: a login, a join or a Hello that fails switches no audio on and starts no recording (section 5.1.6). The track is muted in the state `Reconnecting`. A mute of the user applies at once in each state with a room; an unmute applies in the state `Connected`.
- The new states of the view logics go to the activity. It gives them to `AppUi`.

### 7.2 Spoken command with the speech on the app

```mermaid
sequenceDiagram
    actor U as App user
    participant DEV as audio device
    participant TR as transport
    participant VC as Voice Code, through the LiveKit server
    participant SES as session
    participant SPP as speech player
    participant TTS as speech engine
    U->>DEV: speaks
    DEV->>TR: microphone audio, call mode
    TR->>VC: audio, UDP
    VC->>TR: speech item sound 2
    TR->>SES: item of the topic voice_code.speech
    SES->>SPP: sound 2
    SPP->>SES: sound 2 started, then ended
    SES->>TR: playback reports, through ServiceLink
    TR->>VC: RPC voice_code.playback (started), then (ended)
    VC->>TR: content items entry spoken, state Working
    VC->>TR: content item entry reply
    VC->>TR: speech items 0 and 1 of the output, 1 is last
    TR->>SES: speech items
    SES->>SPP: queue the items
    SPP->>SES: item 0 started
    SES->>TR: playback report, through ServiceLink
    TR->>VC: RPC voice_code.playback (item 0, started)
    SPP->>TTS: speak each part of item 0 in its language
    TTS->>DEV: speech in call mode
    TTS-->>SPP: done
    SPP->>SES: item 0 ended
    SES->>TR: playback report, through ServiceLink
    TR->>VC: RPC voice_code.playback (item 0, ended)
    SPP->>TTS: speak the parts of item 1
    SPP->>SES: item 1 started, then ended
    SES->>TR: playback reports, through ServiceLink
    TR->>VC: RPC voice_code.playback (item 1, started), then (item 1, ended)
```

- The items come over text streams: no item is lost with packet loss (QAS-002). The speech player puts them in order (section 5.1.3). The speech engine speaks them without a gap.
- The app does not wait for an answer of the service between two items. A playback report tells the service only the progress.
- The speech player has no link to the service. Only `transport` talks to the service: it implements `ServiceLink`.

### 7.3 Network change and rejoin

```mermaid
sequenceDiagram
    participant NET as Network
    participant TR as transport, LiveKit SDK
    participant SES as session
    participant CA as Caddy
    participant LK as LiveKit server
    NET->>TR: Wi-Fi to mobile network
    TR->>SES: reconnecting
    SES->>SES: state Reconnecting, app.connection to the channel
    alt the SDK connects again
        TR->>TR: wait for the track microphone in the room
        TR->>SES: reconnected
        SES->>TR: Hello, through ServiceLink
        TR->>LK: RPC voice_code.hello
        LK->>TR: Welcome and the start items of livekit_bot
        SES->>SES: state Connected
    else the connection ends for good
        TR->>SES: disconnected, reason not duplicate identity
        SES->>TR: leave the room, the audio stays on
        loop waits from REJOIN_INTERVAL to REJOIN_WAIT_MAX, until connected, Disconnect or the end of REJOIN_TIME_MAX
            NET->>TR: the network returns or changes
            TR->>SES: a change of the network: no wait, through NetworkWatch
            SES->>TR: login and join, through ServiceLink
            TR->>CA: POST /v1/login, then the signalling of the join
            TR->>LK: join, UDP
        end
        SES->>TR: Hello, through ServiceLink
        TR->>LK: RPC voice_code.hello
        LK->>TR: Welcome and the start items of livekit_bot
        SES->>TR: start the audio: the microphone of the new room, through ServiceLink
        TR->>SES: start items, the views replace their content
    end
```

- After a try that fails, the app waits before the next login: REJOIN_INTERVAL (5 s), then two times the wait before, up to REJOIN_WAIT_MAX (30 s), or REJOIN_INTERVAL if it is longer. After a connection that ends, the same wait is the minimum time between the starts of two logins, also when each connect works and the connection ends at once.
- A connection that worked for REJOIN_STABLE_TIME (30 s) or more gives the next login at once, and the next wait is REJOIN_INTERVAL (5 s) again.
- A change of the network (`NetworkWatch`) and a Connect of the user end a wait: the login comes at once. A change of the network during a try gives the next login with no wait. A Connect outside of a wait starts nothing. The session state has the mark `waiting` during a wait: the view Conversation then shows "Try now".
- The timed tries end REJOIN_TIME_MAX (5 min) after the loss of the connection, or after the Connect of the user if no connection came. A wait that started before this time still gives its try. Then the session makes no timed try: the state stays `Reconnecting` with the message "No connection. The app waits for the network or for Try now.", the mark `waiting` is set, and the session sets the idle state of `ForegroundControl`.
- In the idle state the foreground service stays, the wake lock is released, and the notification has the text "No connection. Waits for the network or a tap" and the action "Try now". The service stays so that the process lives and gets the change of the network, and because Android starts a service of the type `microphone` only while the app is visible.
- A change of the network, "Try now" and Connect end the idle state: the wake lock is held again, and the tries start with REJOIN_INTERVAL (5 s) for REJOIN_ROUND_TIME (1 min). Then the idle state starts again. Not verified: that Android gives the change of the network to the app while the processor sleeps.
- The audio of the call stays on while the app joins again, for a maximum of AUDIO_KEEP_MAX (60 s) (section 5.1.6, flow 7.10).
- The time between two logins is elapsed time: a change of the date of the device does not change it.
- When the service leaves the room, the app first waits for it in the room (section 6.1), then the same flow applies.
- The conversation and its agent session stay in the service (QAS-003).
- Not verified: the events of the SDK on a network change. In the spike, a silent stall of 42 s gave no event. A hard cut of 5 s gave no Reconnecting event.

### 7.4 Replaced by a second device

```mermaid
sequenceDiagram
    participant A1 as App on device 1
    participant LK as LiveKit server
    participant A2 as App on device 2
    A2->>LK: join with the same identity
    LK-->>A1: disconnected, reason duplicate identity
    A1->>A1: state Replaced, message replaced by another device
    A1->>A1: end the foreground service, no rejoin
```

### 7.5 Change of a setting

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as ui
    participant VL as logic of Settings
    participant CFG as configuration
    participant CS as config files
    U->>UI: new value of a key
    UI->>VL: action Set(key, value)
    VL->>CFG: check the value
    alt valid
        CFG->>CS: write config.json with the local values
        VL-->>UI: state with the value, local, pendingConnect
    else not valid
        VL-->>UI: state with the reason, old value
    end
```

- The session reads the effective configuration before each login, also a login of a rejoin (REQ-025): a change applies at the next login, also at an automatic one. The view Conversation takes CHAT_ENTRIES_MAX only at a Connect of the user.

### 7.6 A second receiver

```mermaid
sequenceDiagram
    participant RX as second receiver
    participant CCH as content channel
    participant SCR as receiver of the screen
    participant SES as session
    RX->>CCH: register
    CCH-->>RX: the items since the last Hello, up to CHANNEL_REPLAY_MAX
    SES->>CCH: new item
    CCH->>SCR: the item, in its queue
    CCH->>RX: the item, in its queue
```

### 7.7 The audio of the call: states and transitions

The call audio machine (section 5.1.5). The code has the same rows: the enumeration `Row` of `CallAudioMachine` names each row, and each transition gives the rows that it used.

The relations of the three machines and of the settle time:

```mermaid
flowchart LR
    LIFE["Life of the audio"]
    CALL["Call of the system"]
    LINK["Voice link"]
    SETTLE["Settle time"]
    LIFE -->|"Off: no call (A4, A5)"| CALL
    LIFE -->|"Off: None (A4, A5). Kept: Parked in place of Released (L16, L24, L55). Start: the tries (L60)"| LINK
    LIFE -->|"Start from Off: starts (A1). Off: ends (A4, A5)"| SETTLE
    CALL -->|"start: Suspended (L15, L23, L34, L42, L63). End: back (L50, L51, L52, L55)"| LINK
    LINK -->|"the app leaves an open link, the user asks, or L50: starts"| SETTLE
    SETTLE -->|"an end of a link is no action of the user (L3, L11, L20)"| LINK
```

The life of the audio:

```mermaid
stateDiagram-v2
    [*] --> Off
    Off --> On: Start / switch on, settle time, gate closed until the first reading (A1)
    On --> Kept: RoomLeft / timer Keep, silence on (A2)
    Kept --> On: Start / silence off (A3)
    Kept --> Off: timer Keep ended / switch off, silence off (A4)
    On --> Off: Stop / switch off (A5)
    Kept --> Off: Stop / switch off, silence off (A5)
```

The call of the system:

```mermaid
stateDiagram-v2
    [*] --> NoCall
    NoCall --> Call: a source starts / gate closed (C1)
    Call --> Call: a source starts or ends, and one is active (C2)
    Call --> NoCall: the last source ends / gate open (C3)
    NoCall --> NoCall: a report that starts no source / only the fact (C5)
```

The source "another app records" of the call. `FirstReading`: the audio started and the first number of the recordings did not come yet. `Agrees`: the reports of the recordings agree with the source. `Differs`: they do not, and the timer OtherRecording runs:

```mermaid
stateDiagram-v2
    [*] --> FirstReading: Start from Off / gate closed (A1)
    FirstReading --> Agrees: Recordings, more recordings than own recorders / the source starts at once (C8 with C1, or with C2 during another call)
    FirstReading --> Agrees: Recordings, the reports agree with no source / gate open (C5), or only the fact during another call (C2)
    FirstReading --> Differs: Recordings, the reports differ and an own recorder stops / timer OtherRecording (C6)
    Agrees --> Differs: Recordings or OwnRecordings, the reports differ from the source / timer OtherRecording (C6)
    Differs --> Agrees: Recordings or OwnRecordings, the reports agree again / the timer is cancelled (C7)
    Differs --> Agrees: timer OtherRecording ended / the source takes the reports (C1, C2 or C3)
```

The settle time:

```mermaid
stateDiagram-v2
    [*] --> NoSettle
    NoSettle --> Settle: A1, an open link that is left, L32, L40, L50 / timer Settle
    Settle --> Settle: the same rows / a new timer Settle
    Settle --> NoSettle: timer Settle ended (W1)
    Settle --> NoSettle: the life goes to Off (A4, A5)
```

The voice link of the wanted Bluetooth device, without the rows of a new wanted device:

```mermaid
stateDiagram-v2
    [*] --> None
    Opening --> Up: Route Bluetooth (L10)
    Opening --> Retrying: did not open, a try is left (L13)
    Opening --> Released: did not open, no try left (L12)
    Opening --> Released: Release (L14)
    Opening --> Parked: did not open, no try left, no room (L16)
    Opening --> Suspended: a call starts (L15)
    Up --> Retrying: the link ends in the settle time (L20)
    Up --> Released: the link ends (L21)
    Up --> Parked: the link ends without a room (L24)
    Up --> Released: Release (L22)
    Up --> Suspended: a call starts (L23)
    Retrying --> Opening: timer Retry ended (L30)
    Retrying --> Up: Route Bluetooth (L31)
    Retrying --> Opening: Use or Choose (L32)
    Retrying --> Released: Release (L33)
    Retrying --> Suspended: a call starts (L34)
    Released --> Opening: Use or Choose (L40)
    Released --> Up: Route Bluetooth, not released by the user (L41)
    Released --> Suspended: a call starts (L42)
    Released --> Released: timer Recent ended (L43)
    Suspended --> Up: the call ends, restore, the route shows Bluetooth (L50)
    Suspended --> Retrying: the call ends, restore (L51)
    Suspended --> Released: the call ends, no restore (L52)
    Suspended --> Suspended: Use or Choose / restore (L53)
    Suspended --> Suspended: Release / no restore (L54)
    Suspended --> Parked: the call ends, restore, no room, no Bluetooth route (L55)
    Parked --> Retrying: Start (L60)
    Parked --> Up: Route Bluetooth (L61)
    Parked --> Released: Release (L62)
    Parked --> Suspended: a call starts (L63)
```

The voice link at a new wanted device (rows L1 to L4). These rows start in each state. From a state with a device, "new" is another Bluetooth device. During a call the link is `None` or `Suspended`: thus L4 starts only in these two states, and L2 and L3 do not start in `Suspended`:

```mermaid
stateDiagram-v2
    None --> Up: new device, no call, the route shows it (L2)
    None --> Opening: new device, no call (L3)
    None --> Suspended: new device, call (L4)
    Opening --> None: no Bluetooth device is wanted (L1)
    Opening --> Up: new device, no call, the route shows it (L2)
    Opening --> Opening: new device, no call (L3)
    Up --> None: no Bluetooth device is wanted (L1)
    Up --> Up: new device, no call, the route shows it (L2)
    Up --> Opening: new device, no call (L3)
    Retrying --> None: no Bluetooth device is wanted (L1)
    Retrying --> Up: new device, no call, the route shows it (L2)
    Retrying --> Opening: new device, no call (L3)
    Parked --> None: no Bluetooth device is wanted (L1)
    Parked --> Up: new device, no call, the route shows it (L2)
    Parked --> Opening: new device, no call (L3)
    Released --> None: no Bluetooth device is wanted (L1)
    Released --> Up: new device, no call, the route shows it (L2)
    Released --> Opening: new device, no call (L3)
    Suspended --> None: no Bluetooth device is wanted (L1)
    Suspended --> Suspended: new device, call (L4)
```

Events:

| Event | From | Content |
| --- | --- | --- |
| `Start` | room link | The session starts the audio for a room, after `Welcome` |
| `RoomLeft` | room link | The app left the room and joins again |
| `Stop` | room link | The connection ended for good |
| `Devices` | device switch | The devices and the selected device |
| `Route` | Android | The kind of the device that the system uses for the call |
| `LinkState` | Android | The state of a voice link: open, opening, closed, error, or another value |
| `Mode` | Android | The audio mode of the system: normal, ringtone, in call, in communication, call screening, or another value |
| `FocusChanged` | Android | The change of the audio focus of the app: gain, loss with no end, loss for a time, loss with less volume, or another value |
| `Recordings` | Android | The number of the recordings with the source for voice communication, of all apps |
| `OwnRecordings` | recorders of the SDK | A recorder of the app started or stopped, or its room ended: the number of the recorders of the app that run, and the number of those whose room ended while they ran and whose stop did not come yet |
| `Use`, `Release`, `Choose` | user | The actions "Use" and "Release"; a selection of a device or of the automatic order in the view Devices |
| `TimerEnded` | executor | The end of a timer, with its kind and its number |

The meaning of the reports of Android. The machine decides it, not the audio devices:

| Report | Meaning |
| --- | --- |
| `Mode` ringtone, in call or call screening | The source "phone call" is active. Each other mode ends it. The mode "in communication" is no source: it is the mode of the app itself, or of another app, and Android does not tell which. |
| `FocusChanged` loss for a time | The source "focus for a time" is active. |
| `FocusChanged` gain | The focus is held. The source "focus for a time" ends. |
| `FocusChanged` loss with no end | The focus is lost. The source "focus for a time" ends: this loss is no call. |
| `FocusChanged` loss with less volume, another value | Nothing (row X5). |
| `Recordings`, `OwnRecordings` | The reports show another app if the number of the recordings is higher than the number of the recorders of the app that run. The source "another app records" takes this value after it stayed for OTHER_RECORDING_WAIT (500 ms). |
| The first `Recordings` after A1 | The first reading. If the number of the recordings is higher than the running and the stopping recorders of the app together, the source "another app records" starts at once (row C8). Else the rule of the line before applies. The gate is closed before this event. With no call it opens at this event (row C5); during another call, e.g. a phone call, the row is C2 and the gate stays closed. |
| `LinkState` closed or error | "Link closed": a voice link ended, or it did not open. A Bluetooth route is not known any more (row F4). |
| `LinkState` open, opening, another value | Nothing (row X5). The event `Route` shows an open link. |

Timers:

| Timer | Runs while | Time | Row at its end |
| --- | --- | --- | --- |
| Keep | the life is `Kept` | AUDIO_KEEP_MAX (60 s) | A4 |
| LinkOpen | the link is `Opening` | LINK_OPEN_WAIT (2 s) | L12, L13 |
| Retry | the link is `Retrying` | the next value of the waits of the link: START_RESTORE_WAITS (1 s) or CALL_RESTORE_WAITS (1 s, 3 s, 6 s) | L30 |
| Settle | the settle time | CALL_WINDOW (3 s) | W1 |
| Recent | the link is `Released` after an end without a call | CALL_WINDOW (3 s) | L43 |
| OtherRecording | the reports of the recordings do not agree with the source "another app records" | OTHER_RECORDING_WAIT (500 ms) | C1 or C2 if the source starts; C3 or C2 if it ends |

Transition table. "Link ends" is "link closed", or `Route` with a device that is no Bluetooth device. "A source" is one of the three sources of a call. With `TimerEnded` OtherRecording, the source "another app records" takes the value of the reports. The source always changes then: it starts (C1 with no call before, else C2), or it ends (C3 if no other source is active, else C2). A row of the call also gives the row of the link state: e.g. C1 with L23. The tries of a link are: none (one ask), the tries of a start (one new ask), or the tries of a call (three new asks).

| Row | Machine | State | Event | Guard | Next state | Action |
| --- | --- | --- | --- | --- | --- | --- |
| A1 | life | `Off` | `Start` | — | `On` | Switch the device switch and the listeners on, with a new number of the audio. The facts start empty. The settle time starts, with the tries of a start. The voice gate is closed until the first `Recordings`. |
| A2 | life | `On` | `RoomLeft` | — | `Kept` | The timer Keep starts. The silence starts. The link and the call stay. |
| A3 | life | `Kept` | `Start` | — | `On` | The timer Keep is cancelled. The silence stops. A parked link: L60. |
| A4 | life | `Kept` | `TimerEnded` Keep | the number is the one of the state | `Off` | Switch off. The silence stops. Each machine and each fact starts again. A WARNING. |
| A5 | life | `On`, `Kept` | `Stop` | — | `Off` | As A4, with no WARNING. |
| A6 | life | `On`; `Off`, `Kept`; `Off` | `Start`; `RoomLeft`; `Stop` | — | same | Ignored. |
| C1 | call | no call | `Mode`, `FocusChanged`, `Recordings`, `OwnRecordings`, `TimerEnded` OtherRecording | a source starts | call | The gate is closed. An INFO with the source. The link goes to `Suspended` (L15, L23, L34, L42, L63). |
| C2 | call | call | `Mode`, `FocusChanged`, `Recordings`, `OwnRecordings`, `TimerEnded` OtherRecording | a fact changes, and a source is active after it | call | Only the facts change. |
| C3 | call | call | `Mode`, `FocusChanged`, `Recordings`, `OwnRecordings`, `TimerEnded` OtherRecording | no source is active after it | no call | The gate is open. The link leaves `Suspended` (L50, L51, L52, L55). |
| C4 | call | each | `Mode`, `FocusChanged`, `Recordings`, `OwnRecordings` | no fact changes | same | Ignored. |
| C5 | call | no call | `Mode`, `FocusChanged`, `Recordings`, `OwnRecordings` | a fact changes, and no source starts | no call | Only the facts change, e.g. the focus is lost with no end. |
| C6 | call | each | `Recordings`, `OwnRecordings` | the reports do not agree with the source "another app records" any more, and no timer OtherRecording runs | same | The fact changes. The timer OtherRecording starts. The source does not change. |
| C7 | call | each | `Recordings`, `OwnRecordings` | the reports agree with the source again, and the timer OtherRecording runs | same | The fact changes. The timer is cancelled. |
| C8 | call | no call, call | the first `Recordings` after A1 | more recordings than the running and the stopping recorders of the app together | call | The source "another app records" starts at once, with no timer. Then C1. If another source is active already, e.g. a phone call that the audio mode showed before this reading, then C2: the call stays, and the source stays after the end of the phone call. |
| F1 | facts | not `Off` | `Devices` | — | — | The devices and the selected device. The selections that the switch answered are removed; a new list of devices removes each one. A choice whose device is gone is removed. Then L1 to L4. |
| F2 | facts | not `Off` | `Route` | — | — | The kind of the device of the route. Then the row of the link state. |
| F3 | facts | not `Off` | `Choose` | the device is in the list, or it is the automatic order | — | The choice. Then L1 to L4; if the link stays, as `Use`. |
| F4 | facts | not `Off` | link closed | the route of the facts is Bluetooth | — | The route is not known. Then the row of the link state. |
| W1 | facts | settle time | `TimerEnded` Settle | the number is the one of the state | — | The settle time is over. |
| L1 | link | each but `None` | `Devices`, `Choose` | the wanted device is no Bluetooth device | `None` | From `Opening` or `Up`: the settle time starts. |
| L2 | link | each but `Suspended` | `Devices`, `Choose` | a new wanted Bluetooth device; no call; the route shows Bluetooth and the switch has the device | `Up` | From `Opening` or `Up` with another device: the settle time starts. |
| L3 | link | each but `Suspended` | `Devices`, `Choose` | a new wanted Bluetooth device; no call; not L2 | `Opening` | The timer LinkOpen starts. From `Devices` in the settle time: the tries of a start. From `Devices` later than the settle time, and from `Choose`: one ask, no new try. From `Opening` or `Up` with another device: the settle time starts. |
| L4 | link | `None`, `Suspended` | `Devices`, `Choose` | a new wanted Bluetooth device; call | `Suspended`, restore | — |
| L10 | link | `Opening` | `Route` Bluetooth | — | `Up` | An INFO. |
| L11 | link | `Opening` | link closed | settle time | same | Ignored: the end can be of an earlier link or of an earlier ask. The timer LinkOpen tells if this link opens. |
| L12 | link | `Opening` | link closed outside the settle time; `TimerEnded` LinkOpen | no try is left; a room | `Released` | A WARNING. |
| L13 | link | `Opening` | as L12 | a try is left | `Retrying` | The timer Retry starts. A WARNING. |
| L14 | link | `Opening` | `Release` | — | `Released` by the user | The settle time starts. |
| L15 | link | `Opening` | C1 | — | `Suspended`, restore | — |
| L16 | link | `Opening` | as L12 | no try is left; no room: the life is `Kept` | `Parked` | No selection. A WARNING. |
| L20 | link | `Up` | link ends | a room; settle time | `Retrying`, no try until now | The tries of the settle time: of a start, or of a call after L50. The timer Retry starts. A WARNING. |
| L21 | link | `Up` | link ends | a room; no settle time | `Released` | The timer Recent starts. A WARNING. |
| L22 | link | `Up` | `Release` | — | `Released` by the user | The settle time starts. An INFO. |
| L23 | link | `Up` | C1 | — | `Suspended`, restore | — |
| L24 | link | `Up` | link ends | no room: the life is `Kept` | `Parked` | No selection. A WARNING. |
| L30 | link | `Retrying` | `TimerEnded` Retry | the number is the one of the state | `Opening` | The timer LinkOpen starts. One more try is counted. |
| L31 | link | `Retrying` | `Route` Bluetooth | — | `Up` | — |
| L32 | link | `Retrying` | `Use`; `Choose` with the same wanted device | — | `Opening` | No try follows this one. The settle time starts. |
| L33 | link | `Retrying` | `Release` | — | `Released` by the user | — |
| L34 | link | `Retrying` | C1 | — | `Suspended`, restore | — |
| L40 | link | `Released` | `Use`; `Choose` with the same wanted device | — | `Opening` | No try follows this one. The settle time starts. |
| L41 | link | `Released` | `Route` Bluetooth | not released by the user | `Up` | — |
| L42 | link | `Released` | C1 | — | `Suspended` | Restore only while the timer Recent runs. |
| L43 | link | `Released` | `TimerEnded` Recent | the number is the one of the state | `Released` | A call that starts later is not the cause. |
| L50 | link | `Suspended` | C3 | restore; the route shows Bluetooth | `Up` | The settle time starts, with the tries of a call. |
| L51 | link | `Suspended` | C3 | restore; not L50; a room | `Retrying`, no try until now | The tries of a call. The timer Retry starts. A WARNING. |
| L52 | link | `Suspended` | C3 | no restore | `Released` | Released by the user, if it was before the call or the user released it in the call. |
| L53 | link | `Suspended` | `Use`; `Choose` with the same wanted device | no restore | `Suspended`, restore | — |
| L54 | link | `Suspended` | `Release` | restore, or not released by the user | `Suspended`, no restore, by the user | — |
| L55 | link | `Suspended` | C3 | restore; not L50; no room: the life is `Kept` | `Parked` | No selection and no try. |
| L60 | link | `Parked` | A3 | — | `Retrying`, no try until now | The tries of a call. The timer Retry starts. A WARNING. |
| L61 | link | `Parked` | `Route` Bluetooth | — | `Up` | — |
| L62 | link | `Parked` | `Release` | — | `Released` by the user | — |
| L63 | link | `Parked` | C1 | — | `Suspended`, restore | — |

Events that a state ignores on purpose:

| Row | State | Event | Reason |
| --- | --- | --- | --- |
| LI | `None` | `Use`, `Release`, link closed, `Route` | No Bluetooth device is wanted. `Route` changes only the fact. |
| LI | `Opening` | `Use`, `Choose` with the same device, `Route` not Bluetooth | The app waits for the link already. The route does not show the link yet. |
| LI | `Up` | `Use`, `Choose` with the same device, `Route` Bluetooth | The link is up. |
| LI | `Retrying` | link closed, `Route` not Bluetooth | The link is closed already. |
| LI | `Parked` | link closed, `Route` not Bluetooth, `Use`, `Choose` with the same device | The link is closed already. The next room asks for it. |
| LI | `Released` | link closed, `Route` not Bluetooth, `Release`; `Route` Bluetooth after a release of the user | The app leaves the device alone. A route of the system does not take a device that the user released. |
| LI | `Suspended` | link closed, `Route`, `Use` with restore, `Release` after a release | The call has the audio. `Route` and F4 change only the fact. |
| X1 | `Off` | each event of the system and of the user | The audio is off. |
| X2 | each | an event of the system with the number of an earlier start of the audio | The event is of the audio that ended. |
| X3 | each | `TimerEnded` of a timer that the state does not have | The timer is of an earlier state. |
| X4 | each | `Choose` of a device that is not in the list | The device is gone. |
| X5 | each | `LinkState` open, opening or another value; `FocusChanged` loss with less volume or another value | The report tells nothing to the machine. |

Outputs. Each one is made from the new state after each transition; the effect is the difference to the state before.

| Output | Rule |
| --- | --- |
| Selection in the device switch | `Off` or call: none. `None`: the wanted device. `Opening`, `Up`: the Bluetooth device. `Retrying`, `Released`: the next device of the automatic order that is not a Bluetooth device. `Parked`: none. A selection goes out only if the device switch does not have it after its last selection. |
| Timers | The table of the timers above. A timer starts when the state gets it, and is cancelled when the state loses it. |
| Silence | On while the life is `Kept` (section 5.1.6). |
| Device in use (list of the port) | `Up`: the Bluetooth device. Else the device of the real route, if it is no Bluetooth device. Else, with a link: the next device that is not a Bluetooth device; in `Suspended` with a Bluetooth route: the Bluetooth device. Else the wanted device. |
| Device that waits | The Bluetooth device in `Released`, in `Retrying`, and in `Suspended` without restore. The view shows the line "No voice link to" and the action "Use". |
| Device to release | The Bluetooth device in `Opening`, `Up`, `Retrying` and `Parked`. The view shows the action "Release". |
| Voice gate | Closed during a call, and from A1 until the first `Recordings`. Open in `Off`. |

### 7.8 The user moves the headphones to another host and back

The headphones are in use: the link is `Up`. Android gives no event of the button of the headphones while the voice link is open (section 5.1.5).

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as ui
    participant VL as view logic
    participant AUD as audio devices
    participant CAM as call audio machine
    participant SYS as Android, device switch
    U->>UI: Release, with the name of the headphones
    UI->>VL: action ReleaseDevice
    VL->>AUD: releaseBluetooth, through AudioDevices
    AUD->>CAM: event Release
    CAM-->>AUD: Released by the user (L22): select the speaker, timer Settle, view
    AUD->>SYS: select the speaker
    AUD-->>VL: list: the speaker in use, the headphones wait
    VL-->>UI: "No voice link to", action Use
    SYS-->>AUD: the voice link is closed, the route is the speaker
    AUD->>CAM: events LinkState closed, Route speaker
    CAM-->>AUD: only the facts (F2), the link ignores them (LI)
    U->>SYS: button of the headphones: to the other host, later back
    alt the headphones connected again
        SYS-->>AUD: devices without the headphones, then with them
        AUD->>CAM: events Devices
        CAM-->>AUD: None (L1), then Opening (L3): timer LinkOpen
        SYS-->>AUD: the route is the headphones
        AUD->>CAM: event Route Bluetooth
        CAM-->>AUD: Up (L10): view
    else the headphones stayed connected
        U->>UI: Use, with the name of the headphones
        UI->>VL: action UseDevice
        VL->>AUD: useWaiting, through AudioDevices
        AUD->>CAM: event Use
        CAM-->>AUD: Opening, no more try (L40): select the headphones, timers LinkOpen and Settle
        AUD->>SYS: select the headphones
        SYS-->>AUD: the route is the headphones
        AUD->>CAM: event Route Bluetooth
        CAM-->>AUD: Up (L10): view
    end
    AUD-->>VL: list: the headphones in use
    VL-->>UI: action Release
```

- The headphones do not take the link in LINK_OPEN_WAIT (2 s) after "Use": the timer LinkOpen ends, the link is `Released` again (L12), and no try follows.
- "Use" starts the settle time: a report of a closed link that comes after it can be of the ask before, and it is ignored (L11).
- While the link is `Opening` or `Retrying`, the view also shows the action "Release": the user can stop the asks of the app.
- The user moves the headphones with no release, e.g. from a host that gives the button: the link ends outside the settle time, and the link is `Released` (L21). The same line and the same action show.

### 7.9 A phone call

The headphones are in use: the link is `Up`. The speech side is `service`.

```mermaid
sequenceDiagram
    participant SYS as Android, device switch
    participant AUD as audio devices
    participant CAM as call audio machine
    participant AOG as call gate
    participant SES as session
    participant ROOM as room link
    participant VC as Voice Code, through the LiveKit server
    SYS-->>AUD: audio mode ringtone or in call
    AUD->>CAM: event Mode in call
    CAM-->>AUD: call (C1), Suspended with restore (L23): view with the gate closed
    AUD->>AOG: closed
    AOG-->>SES: closed, through VoiceGate
    SES->>ROOM: mute the microphone, through ServiceLink
    SES->>ROOM: RPC voice_code.hold (active true), through ServiceLink
    ROOM->>VC: RPC voice_code.hold
    AOG-->>ROOM: closed: mute the playback of the SDK
    SYS-->>AUD: the call takes the voice link: the route, the SCO state closed
    AUD->>CAM: events Route, LinkState closed
    CAM-->>AUD: only the facts (F2, F4), the link ignores them (LI)
    SYS-->>AUD: audio mode normal
    AUD->>CAM: event Mode normal
    alt the route shows the headphones
        CAM-->>AUD: no call (C3), Up (L50): timer Settle, view with the gate open
    else the call closed the voice link
        CAM-->>AUD: no call (C3), Retrying (L51): select the speaker, timer Retry, view with the gate open
        AUD->>SYS: select the speaker
        AUD->>CAM: event TimerEnded Retry, after 1 s
        CAM-->>AUD: Opening (L30): select the headphones, timer LinkOpen
        AUD->>SYS: select the headphones
        SYS-->>AUD: the route is the headphones
        AUD->>CAM: event Route Bluetooth
        CAM-->>AUD: Up (L10): view
    end
    AUD->>AOG: open
    AOG-->>SES: open, through VoiceGate
    SES->>ROOM: unmute the microphone, if the switch is on
    SES->>ROOM: RPC voice_code.hold (active false), through ServiceLink
    ROOM->>VC: RPC voice_code.hold
    AOG-->>ROOM: open: play the track speech again
    VC->>ROOM: the outputs that it kept, on the track speech
```

- The tries of a call: the app asks 1 s after the end of the call. An ask that does not open the link in LINK_OPEN_WAIT (2 s) gives the second ask after 3 s, and the third ask after 6 s (L13, L30). After the third ask that does not open the link, the link is `Released` (L12).
- If the only report in the call is the closed link, the route of the facts is not a Bluetooth route any more (F4): the end of the call gives the tries (L51), not `Up`.
- After L50, a link that ends at most CALL_WINDOW (3 s) after the end of the call gets the tries of a call (L20). After L51, no settle time runs: a link that opened and ends again is `Released` (L21), e.g. the user moved the headphones to another host.
- A call of another app: the event is `FocusChanged` loss for a time, or the end of the timer OtherRecording after a report of a recording of another app (C6), in place of `Mode`. The rows are the same. The closed gate mutes the track and the SDK stops its recorder: the reports `OwnRecordings` and `Recordings` of this stop change no source (C2, or C6 and C7).
- A call that ends while the life is `Kept`, with no Bluetooth route: the link is `Parked` (L55), not `Retrying`.
- The speech side `app`: the session sends the hold, then stops the speech player (section 5.1.3). The service sends the kept outputs as new speech items after the hold.
- A `Welcome` during the call: the session sends the hold again (section 6.1).

### 7.10 A lost connection with a rejoin

The headphones are in use: the life is `On` and the link is `Up`.

```mermaid
sequenceDiagram
    participant LK as LiveKit server
    participant SES as session
    participant ROOM as room link
    participant AUD as audio devices
    participant CAM as call audio machine
    participant SYS as Android, device switch
    ROOM->>SES: disconnected
    SES->>ROOM: leave, through ServiceLink
    ROOM->>AUD: the room ended
    AUD->>CAM: event RoomLeft
    CAM-->>AUD: Kept (A2): timer Keep, silence on. The link stays Up
    AUD->>SYS: play silence for voice communication
    loop tries of the session (flow 7.3)
        SES->>ROOM: login, join, Hello
        ROOM->>LK: join, RPC voice_code.hello
    end
    alt Welcome before the end of the timer Keep
        SES->>ROOM: start the audio, through ServiceLink
        ROOM->>LK: publish the track microphone, muted
        ROOM->>AUD: start
        AUD->>CAM: event Start
        CAM-->>AUD: On (A3): the timer Keep is cancelled, silence off
        AUD->>SYS: stop the silence
    else no Welcome in AUDIO_KEEP_MAX
        AUD->>CAM: event TimerEnded Keep
        CAM-->>AUD: Off (A4): switch off, silence off, view not active
        AUD->>SYS: stop the silence and the device switch: the mode, the device and the voice link end
        SES->>ROOM: start the audio, after a later Welcome
        ROOM->>AUD: start
        AUD->>CAM: event Start
        CAM-->>AUD: On (A1): switch on with a new number, timer Settle
        AUD->>SYS: start the device switch
        ROOM->>LK: publish the track microphone, muted
        SYS-->>AUD: devices with the headphones selected
        AUD->>CAM: event Devices
        CAM-->>AUD: Opening with the tries of a start (L3): timer LinkOpen
        SYS-->>AUD: the end of the voice link of the audio before
        AUD->>CAM: event LinkState closed
        CAM-->>AUD: ignored (L11)
        SYS-->>AUD: the route is the headphones
        AUD->>CAM: event Route Bluetooth
        CAM-->>AUD: Up (L10): view
    end
```

- The end of the old voice link can come before the devices: the link is `None` then, and the event is ignored (LI).
- If the system shows a Bluetooth route before the end of the old link, the link is `Up`, and the end in the settle time gives a try (L20), not `Released`. This is the order that the log of the S23 with the version 0.1.3 shows.
- A link that does not open at the start gets one new ask after START_RESTORE_WAITS (1 s) (L13, L30). If this ask does not open the link in LINK_OPEN_WAIT (2 s), the link is `Released` (L12): about 5 s after the start.
- Android closes the voice link while the life is `Kept`: the link is `Parked` (L24), and the app sends no selection. The `Start` of the next room gives `Retrying` with the tries of a call (A3, L60). If the system shows a Bluetooth route before that, the link is `Up` (L61).
- An ask that does not open the link while the life is `Kept`, with no try left, gives `Parked` (L16), not `Released`.
- The focus was lost with no end before the rejoin: the `Start` of the next room does not ask for it (A3). The music of the user goes on.
- A microphone that is not published leaves the audio as it was: `Off` after a start from `Off`, `Kept` with its running timer else.

## 8. Data model

### 8.1 Configuration files

The default file `defaults.json` holds each key. The local file `config.json` holds only the keys that differ. Both are JSON objects with the same keys.

```json
{
  "service_url": "https://<host name of the login endpoint>",
  "user": "<user ID>",
  "password": "<password>",
  "speech_side": "app"
}
```

| Key | Type | Default | Check |
| --- | --- | --- | --- |
| `service_url` | string | empty: SERVICE_URL | An `https://` address with a host and no path |
| `user` | string | empty | A user ID: 1 to 32 characters of `a-z`, `0-9`, `_` and `-` |
| `password` | string | empty | Not empty for a connect |
| `speech_side` | string | `service`: SPEECH_SIDE | `service` or `app` |
| `login_timeout_s` | number | 10: LOGIN_TIMEOUT | 1 to 60 |
| `rejoin_interval_s` | number | 5: REJOIN_INTERVAL | 1 to 300 |
| `chat_entries_max` | integer | 500: CHAT_ENTRIES_MAX | 50 to 5000 |

- The local file can exist and not be readable: no permission (e.g. a file that another user of the system put there), an input error, a text that is not UTF-8, or a folder with the name of the file. The config files then give the reason, with the path and the error of the system and nothing of the content. The configuration uses the default values and gives the problem "The local file cannot be read: " with the reason. The app starts; a Connect shows the missing values (REQ-026).
- A local file with no content, or with only white space, is as no file: no problem shows, the default values apply, and the view Settings can write it. It has no value that a write can lose.
- While the app cannot read the local file, or the file is not a valid JSON object, it does not write it: a write would replace values that the app does not know, e.g. the password. The view Settings shows the reason at the value with "The value is not written". The user corrects or removes the file with adb. A write goes to a temporary file, which then replaces the local file in one step. If it fails, the temporary file is removed and the local file stays. The view Settings shows the reason at the value.
- `run.sh config FILE` first reads `adb get-state` and stops if no device is ready; the message of adb with the cause stays visible (no adb program, no device, more than one device). It writes the file as the user of the app (`run-as`) into a temporary file `config.json.new` in the folder of the target, compares its size, and moves it onto `config.json`: a transfer that fails leaves the file from before and no empty file, and the message names the folder. Then it reads the file as the app, and stops with an error if the app cannot read it. If `run-as` is not possible (the app is not installed, or it is not the debug build), the command says so, pushes the file as the shell user in the same two steps, and tells the user to look at the view Settings. Not tested on a device.
- The view Settings shows only if a password is set. No log gets the password or the token (REQ-027). The text form of each object with a password or a token leaves it out, also the action of the view Settings that sets a value.
- The password is plain text in `config.json`. The follow-up is [#1](https://github.com/npstash/gustaw_voice_code_android/issues/1).
- The defaults file names no host and no user.

### 8.2 View states

The states and the actions of the views are in section 6.2.2. The view logics keep outside them only the calls that have no result yet, the last request of a command, and CHAT_ENTRIES_MAX. A new connection starts each state again, except Settings and the navigation. The state of Devices starts again when the audio goes off: the choice of the user is lost.

### 8.3 Content items as received

- The content items and the speech items are JSON objects. The design of the project gustaw_voice_code, section 8.9, gives their schemas. Each text stream holds one item.
- The model of `core` has one Kotlin type for each item type: `state`, `entry`, `history_end`, `delivery`, `catalog`, `command_output`, `speech` and `sounds`. An unknown field is ignored. A value of a field that the app does not know gives the value `unknown`. An item of an unknown type, an item that does not agree with its schema and an item `app.connection` from the service are dropped with a WARNING in the logcat.
- Each item of the service has the field `load` (section 5.1.2). An item without it is not valid.
- The content channel also carries the item `app.connection` of the app. It has the envelope fields of the service (`type`, `load`, `seq`, `time`) and these fields:

| Field | Type | Content |
| --- | --- | --- |
| `type` | string | `app.connection` |
| `load` | integer | The load of the last `Welcome`; `0` without one, and again `0` when the connection is lost, the service leaves or the session ends |
| `seq` | integer | `0`: the item is not from the service |
| `time` | string | UTC, ISO 8601 with milliseconds |
| `connection` | string | `Disconnected`, `Connecting`, `Connected`, `Reconnecting`, `Replaced` or `Failed` |
| `message` | string? | The reason of `Failed`, `Replaced` or `Reconnecting`; in `Connected` the functions that are off without a permission, and the text of a phone with no usable speech engine |
| `user` | string? | The user ID |
| `administrator` | boolean? | From `Welcome`: the user gets the global commands |
| `speech_side` | string? | From `Welcome` |

## 9. Deployment

- The app runs on the target device: a phone of the user. The owner builds the debug build on a PC and installs it with adb.
- The build tools are inside the repository, in `.local_assets/` (gitignored). `run.sh` of the repository installs them there and uses them. Nothing is installed globally.
- The phone is attached to a Windows PC. adb is `adb.exe` of Windows, also from WSL.

| Command | Use |
| --- | --- |
| `run.sh setup` | Downloads the JDK and the Android command-line tools into `.local_assets/toolchain/`, with a SHA-256 check. Installs the platform, the build tools and the platform tools with `sdkmanager`. It does not accept a licence: it copies the accepted licence files from the folder ANDROID_LICENSES_DIR. Each other command that builds runs it first. |
| `run.sh test` | The static analysis, the tests on the JVM, the checks of the module dependencies and the check of a second UI module. CI runs it. |
| `run.sh lint` | The static analysis only. |
| `run.sh build` | The debug build with the Gradle wrapper: `.local_assets/build/app/outputs/apk/debug/app-debug.apk`. |
| `run.sh install` | `adb install -r` of the debug build. |
| `run.sh grant` | Gives the app the permissions to record audio, to show notifications and to connect to Bluetooth devices, with adb. |
| `run.sh start`, `run.sh stop` | Starts the launcher activity. Stops the app. |
| `run.sh config FILE` | Puts FILE as `config.json` into the folder of the app with `run-as`, or with `adb push` if `run-as` is not possible (section 8.1). With `--internal`, it uses the internal folder `files/` and only `run-as`. |
| `run.sh config-show` | Prints `config.json` of the device, without the password. |
| `run.sh logcat [SECONDS]` | Prints the logcat lines of the process of the app: the lines until now; with SECONDS, these lines and then the new lines of the time. |
| `run.sh gradle ARGS` | Runs the Gradle wrapper with the toolchain of the project. |
| `run.sh screenshot NAME` | Saves a screenshot of the device as `.local_assets/device/NAME.png`. |
| `run.sh phone COMMAND` | Operates the app on the device for the manual tests: reads and taps its views, sets the microphone switch, shows the recordings and the audio mode, and turns Wi-Fi or the network off for a time. `run.sh phone` prints the commands. |
| `run.sh roundtrip --vault NAME --system NAME ROOM URL [--clicks N] [--verbose]` | Runs the measuring program of the audio round trip, `tests/roundtrip/roundtrip.py` (QAS-001). It makes a Python runtime in `.local_assets/roundtrip/` from the pinned `tests/roundtrip/requirements.txt`. ROOM is the room of the test user, URL is the `wss://` address of the LiveKit server. The key and the secret of the LiveKit server come from the credential store of maya-auth: the system NAME of the vault NAME, secrets `api_key` and `api_secret`. Thus the program runs below the folder that holds the vault. |

- `run.sh` reads the variables ADB (the adb program), ANDROID_SERIAL (the device) and ANDROID_LICENSES_DIR from the environment, or from the file `.local_assets/local.env`.
- The build output, the Gradle home, the home of the Android tools and the temporary files are in `.local_assets/`.
- On a GitHub runner, `run.sh` uses the JDK 17 and the Android SDK of the runner.

Test phases of `run.sh test`:

| Phase | Gradle task | Folder |
| --- | --- | --- |
| Static analysis | `staticAnalysis` | each module. The checks of the sources (`SourceRulesTest` in `tests/core/`) run with the unit tests. `run.sh test` also runs mypy in strict mode on `tests/roundtrip/` |
| Unit tests and component tests | `unitTests` | `tests/core/`, `tests/transport/`, `tests/ui/` |
| Functional tests | `unitTests` | `tests/core/`, class `FunctionalTest` |
| QAS tests | `moduleChecks`, `secondUiCheck` | `tests/ui_minimal/`, the root build file, the build file of `app` |

- Each phase runs, also after a failure. The manual tests are in [STP.md](STP.md).

| Tool | Version |
| --- | --- |
| JDK | Temurin 17 |
| Gradle (wrapper) | 8.14.3 |
| Android Gradle Plugin | 8.13.2 |
| Kotlin | 2.2.21 |
| Android build tools | 36.1.0 |
| Android command-line tools | 19.0 |
| Android platform | API 36 |
| Python, for the measuring program of the audio round trip | 3.12 or later, of the host |

### 9.1 Target device

| Item | Value |
| --- | --- |
| Model | Samsung Galaxy S23 (SM-S911B) |
| SoC | Qualcomm Snapdragon 8 Gen 2 for Galaxy |
| Memory | 8 GB |
| OS | Android 16 |
| Audio | Hardware echo cancellation and noise suppression in call mode (LiveKit spike, 2026-12-14) |

### 9.2 Dependencies

| Dependency | Container | Use |
| --- | --- | --- |
| `io.livekit:livekit-android` 2.32.0 | App | Room, tracks, text streams, RPC, audio devices. It brings WebRTC `io.github.webrtc-sdk:android-prefixed` 150.7871.10 and audioswitch from JitPack |
| Jetpack Compose (BOM 2025.10.01), Material 3, Material icons core | App, `ui`, `theme` | The UI |
| AndroidX Activity Compose 1.11.0 | App, `ui` | The activity with Compose, the back button |
| kotlinx.coroutines 1.10.2 | App, `core` | Flows and coroutines |
| kotlinx.serialization 1.9.0 | App, `core` | JSON of the items and of the configuration |
| JUnit 4.13.2, kotlin-test, kotlinx-coroutines-test | `core`, `transport`, `ui` | Tests on the JVM |
| AndroidX Test JUnit 1.3.0 | `ui` | The runner of the tests that draw the views |
| Robolectric 4.16 with its Android runtime `android-all-instrumented`, Roborazzi 1.82.0, Compose UI test | `ui` | Tests that draw the views on the JVM. The build resolves the Android runtime as a dependency: a test opens no connection |

- The file `gradle/libs.versions.toml` pins each version.
- The manifest has the permissions `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `POST_NOTIFICATIONS` and `WAKE_LOCK`.
- The manifest removes the permissions `CAMERA` and `FOREGROUND_SERVICE_MEDIA_PROJECTION` and the screen capture service that the LiveKit SDK merges in.
- The app allows only HTTPS and WSS. It has no cleartext traffic.
- The manifest turns off the backup of Android for the app, and its data extraction rules exclude each domain from the cloud backup and from the device transfer: the local file holds the password.
- The manifest declares the query for the speech engine of the system (`android.intent.action.TTS_SERVICE`). Without it the app does not see the engine.
- The foreground service holds a partial wake lock while it runs: the connection continues with the screen off, on battery too (QAS-004). It holds it during the timed tries to join again too: without it the processor sleeps with the screen off, and the next try does not start. It releases it while the app makes no timed try (flow 7.3).
- The measuring program of the audio round trip uses the LiveKit Python SDK `livekit` 1.3.0, `livekit-api` 2.0.1 and `numpy` 2.5.4; mypy 1.20.2 checks it.
- The Gradle task `manifestCheck` of `moduleChecks` checks these items in the merged manifest. Of the permissions it checks `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE` and `WAKE_LOCK` by name, and that `CAMERA` is not there.
- `run.sh` checks the SHA-256 of `gradle/wrapper/gradle-wrapper.jar` before each call of Gradle, against the value that Gradle publishes for the version.
- A signing key for releases is a later, separate security choice.

## 10. Architecture decisions

The decisions are in the [ADL](ADL.md). The project has no ADR yet.

## 11. Open issues

The open issues are in the [GitHub issues](https://github.com/npstash/gustaw_voice_code_android/issues) of the repository.

- The password is plain text in `config.json` ([#1](https://github.com/npstash/gustaw_voice_code_android/issues/1)).

Not verified (LiveKit spike of 2026-12-14: an S23 with Android 16, ICE over TCP through USB):

- Wi-Fi, a mobile network and a cell change.
- A car, echo by ear, long runs and the battery.
- The events of the SDK on a network change (flow 7.3).
- That the speech engine of Android sends its audio to the device of the call (section 5.1.3).
- The release APK on the phone.

Not verified with the service (debug build of 2026-12-15; the service was not deployed):

- The error of the service for a Hello that comes too early.
- The wake lock, the data extraction rules and the refused start of the foreground service on a device.
- `run.sh config FILE --internal` and `run.sh config-show` with a device.
- The views, the permissions dialog and the foreground service on the target device: the device was locked. The tests draw each view on the JVM.
- The sounds and the speech of the app with the speech side `app`: the only engine of the target device refuses the app (section 5.1.3).

Not verified on a device (version 0.1.1):

- The logic of section 5.1.5 on the target device, except the loss of the link and the connect of a headset, which the log of the version 0.1.1 shows: that a new selection opens a link again without a new connect of the device, the route during a try, a phone call and its end, a call of another app with the audio focus, a car kit, the closed voice gate and the muted playback during a call, and the action "Use" in the notification on the lock screen. The logic follows the log of the S23 of 2026-12-15 and the source of the audio service of Android 14 (`AudioDeviceBroker`, `BtHelper`); the source of Android 15 and 16 was not read. The tests use a fake of these events.
- The times CALL_WINDOW, START_RESTORE_WAITS and CALL_RESTORE_WAITS with a real headset and a real call. LINK_OPEN_WAIT follows the logs of the S23: each of 11 opens took 0.25 s to 0.66 s.
- If Android gives the app the audio of the microphone during a call. The app does not use it: the voice gate is closed.

Not verified on a device (version 0.1.4):

- Section 5.1.6 on the target device: that a try that fails shows no microphone sign and changes no route; the release after AUDIO_KEEP_MAX.
- The network watch: the events of Android at a change from Wi-Fi to the mobile network and at a return of the network.

Not verified on a device (version 0.1.5):

- The call audio machine on the target device: the action "Release" in the view and in the notification on the lock screen, and that the button of the headphones works after it; the tries at the start of the audio; the start of the audio less than 0.5 s after its end. The tests give the orders of the events of the logs of the S23 with the versions 0.1.0, 0.1.1 and 0.1.3.
- If the type of the communication device that Android reports without a voice link is a Bluetooth type. The log of the S23 does not tell it; the settle time covers the case.
- The idle state: the release of the wake lock, the change of the network with a sleeping processor, and the action "Try now" of the notification.
- The hold of the outputs with the service, with the two speech sides.

Limits of the rule of the microphone (section 5.1.5):

- Android does not tell which app has a recording or an audio mode. The app sees a call of another app only through a loss of the focus for a time, or through a recording with the source for voice communication that is not its own. A call of another app that takes the focus with no end, or that had the focus before the start of the audio, and that records with another audio source or does not record: the app does not see it, and the voice gate is open.
- The source "another app records" starts and ends OTHER_RECORDING_WAIT (500 ms) after the report: audio of the microphone can go out for this time after the start of a recording of another app, if no other source closed the gate before. The first reading after a start of the audio has no wait.
- The first reading takes a recording as the one of another app at once. A recording of the app that no recorder of a room reports, and that runs at a start of the audio, is then a call at once, until it ends. Not seen in the tests; not verified on a device.
- A recorder of the app whose room ended while it ran is a stopping recorder until its stop comes, or until Android reports no more recordings than the recorders that run. In this time, at a start of the audio, one recording of another app is not a call at once: the wait of 500 ms applies.
- At each start of the audio the voice gate closes and, with no call, opens again in the same turn. The session does not watch the gate then. Not verified on a device: that the user sees or hears nothing of this change.
- A Bluetooth device that the app released, or whose link the user took away, stays `Released`: the app never asks for its voice link by itself. The app uses it again after the action "Use", a selection in the view Devices, or a new connection of the device. When Android reports the voice link open, the app uses it again too, but not after the action "Release" (row L41, section 5.1.5). Seen in the log of the S23 of 2026-12-16 with headphones with two hosts (Razer): the headphones stayed connected, and no event reached Android between the release and "Use". Thus the app cannot know when the headphones are back at the phone.
- The machine takes the recordings of the app out of the number by the reports of its recorders. A recording of the app that no recorder of a room reports, or a recorder whose room ended and that still records, counts as another app after OTHER_RECORDING_WAIT (500 ms). Not seen in the tests; not verified on a device.
- After each publish of the track with the microphone off, the recorder of the SDK runs for about RECORDER_OFF_WAIT (300 ms), and the microphone sign of Android can show (section 5.1.6). The public API of the SDK gives no way to avoid this start. Seen on the S23 with the version 0.1.8: the recorder stopped about 0.4 s after a rejoin with the switch off, after the flight mode and after a new start of the service; 0 of 8 clicks were heard with the switch off; the audio round trip with the switch on was 416 ms, and 434 ms after a rejoin.
- The app makes one stop for each start of the recorder. If the recorder still runs after it, the app writes the WARNING "The recorder of the SDK still runs while the microphone is off" and makes no other try: the recorder then runs until the next change of the microphone switch.
- The reports of the start and of the stop come from the threads of the recorder. When the SDK stops a recorder, it waits a maximum of 2 s for the end of its thread. After this time the report of the stop of the old thread can come after the report of the start of the next one: the app then has the recorder of the room as stopped while it runs. The next report corrects it. Not seen on a device.
- Not verified on a device: the stop of the recorder after a full reconnect of the SDK with the switch off, and after the end of a call with the switch off.
- The audio mode "in communication" of another app is no source of a call: the app has this mode itself, and Android gives no owner.
- The request for the focus at the start of the audio is the one of the device switch. If Android refuses it or delays it, e.g. during a phone call, the machine has the focus as held; the audio mode shows the phone call.
- After a loss of the focus with no end the app stays without the focus until the next start of the audio from `Off` (a Connect, or the first room after AUDIO_KEEP_MAX). In this time Android tells the app no loss of the focus for a time: a call of another app that does not record for voice communication and is no phone call is not seen.
- Not verified on a device: each event of the focus of this rule, a recording of another app, and the state callback of the recorder. Seen on the S23 with the version 0.1.6: with the own recording alone the gate is open (audio round trip of 442 ms). The tests use a fake of these events, in which the recorder of the app stops at a mute.

Not verified on a device (version 0.1.6):

- That the voice link of a headset stays while the app has no room (section 5.1.6). The mode stayed in the test of the version 0.1.6.
- That a parked link opens again with the tries of a call at the next room.
- The start rule with headphones that are at another host: one new ask, and `Released` after about 5 s.
- The check of the speech engines with more than one engine, and the name that the view Settings shows. The public API of Android does not tell which engine a `TextToSpeech` object uses after a fallback of Android to another engine.
- That the service speaks an output again after a new Hello with the speech side `service` (section 5.1.3).
- `run.sh config FILE` with `run-as`, and the check that the app can read the file.

## 12. Default values

The values of the app are in [SRS.md](SRS.md#default-values), in [QAS.md](QAS.md#default-values) and in this table. The values of the service, e.g. LIVEKIT_IDENTITY (`voice_code.bot`) and TOKEN_TTL (60 s), are in the documents of the project gustaw_voice_code.

| Name | Default | Unit | Configuration key | Meaning |
| --- | --- | --- | --- | --- |
| ITEM_ORDER_WAIT | 2 | s | — | Maximum wait for a content item or a speech item that is missing in the order |
| QUEUE_MAX | 5000 | items | — | Maximum number of items in one queue of the app |
| HELLO_TRIES | 3 | tries | — | Tries of a Hello that gets `bad_request` or the RPC error 1400 |
| HELLO_RETRY_WAIT | 1 | s | — | Wait between two tries of Hello |
| LOAD_START_WAIT | 5 | s | — | Maximum wait for the first content item of a load |
| LOAD_TRIES | 3 | loads | — | Loads in sequence without a first content item, before the app joins again |
| SERVICE_RETURN_WAIT | 5 | s | — | Maximum wait in the room for a service that left it |
| MICROPHONE_RETURN_WAIT | 5 | s | — | Maximum wait in a connected room for the publication of the microphone |
| SEND_RETRY_WAIT | 200 | ms | — | Wait between two tries to send a request while the data channel is not open |
| SEND_WAIT_MAX | 10 | s | — | Maximum time in which the app tries to send a request |
| SDK_RECONNECT_MAX | 90 | s | — | Maximum time of a full reconnect of the SDK with no event after it, before the app joins again |
| LINK_OPEN_WAIT | 2 | s | — | Maximum wait for the voice link of a Bluetooth device after its selection |
| CALL_WINDOW | 3 | s | — | The settle time: the time in which an end of a voice link is not an action of the user (section 5.1.5). Also the maximum time between the end of a voice link and the start of a call in which the call is the cause |
| START_RESTORE_WAITS | 1 | s | — | Wait before the one new try to open a voice link that did not open at the start of the audio; no try follows it |
| CALL_RESTORE_WAITS | 1, 3, 6 | s | — | Wait before each new try to open the voice link, after a call and after a time without a room; no try follows the last one |
| RECORDER_OFF_WAIT | 300 | ms | — | Wait before the app stops a recorder of the SDK that runs while the track is off |
| OTHER_RECORDING_WAIT | 500 | ms | — | Time that the reports must show a recording of another app, or its end, before the call machine takes it |
| SPEECH_LANGUAGES | `en`, `pl` | — | — | Languages for which a speech engine must have a voice, so that the app can use it |
| SPEECH_FAILURES_MAX | 3 | items | — | Speech items in sequence that the speech engine does not speak, before the service speaks |
| ENGINE_START_WAIT | 2 | s | — | Maximum wait for the start of one speech engine |
