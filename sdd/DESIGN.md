# Design — Voice Code Android app

**SDD template version:** 2

## Terms

- **Content item:** one message of the service with content for the views: a state, a conversation entry or a command output.
- **Welcome:** the answer of the service to Hello. It starts the content of the views.
- **Load:** the content that the service gives after one Welcome. Each Welcome gives the number of its load, and each content item has this number.
- **Hold:** the time in which the service speaks nothing for the app and drops the speech of this time. The app sets it with the participant attribute `voice_code.hold`.
- **Settle time:** the time CALL_WINDOW in which the end of a voice link is not an action of the user.
- **Resume:** a reconnect of the LiveKit SDK that keeps the publications and gives no event.
- **Full reconnect:** a reconnect of the LiveKit SDK that gives the events reconnecting and reconnected, and makes a new connection.
- **Idle state:** the state in which the app makes no timed try to connect. The wake lock is released, and the notification says that the app waits for the network.
- **Design tool:** the program in `design/` that reads the design file and writes `theme/tokens.json`.

## 1. Constraints

### 1.1 Design constraints

- **DC-01** — The code is Kotlin. The minimum API level is 34 (C-02), and the target is API 36.
- **DC-02** — The app uses the LiveKit Android SDK `io.livekit:livekit-android` 2.32.0. ICE over TCP fails with it: the media path is UDP only.
- **DC-03** — The APK of a release is a debug build with the signature of the release key.
- **DC-04** — The build tools are inside the repository, in the gitignored `.local_assets/`. Nothing is installed globally.

### 1.2 PRD map

| Entry | DESIGN items |
| --- | --- |
| D-01 | AC-01, AC-04, 5.1.3, 5.1.5 |
| D-02 | AC-04, KF-02 |
| D-03 | AC-02, AC-03, KF-03, KF-09 |
| D-04 | AC-05, 5.1.1, 6.2.2, 9.3 |
| D-06 | 5.1.4, 5.1.6, 6.1 |
| D-07 | KF-10, KF-11, 6.2.1, 6.2.3, 8.1, 9.2 |
| C-01 | AC-02, 3, 6.1 |
| C-02 | DC-01, 9.1 |
| C-03 | KF-12, 6.1, 9 |
| C-04 | AC-06, 9 |
| DC-01 | 4, 5.1, 9 |
| DC-02 | AC-01, 6.1, 9.2 |
| DC-03 | 9 |
| DC-04 | 9 |

## 2. Architecture choices

### AC-01 — Media over UDP, through a LiveKit server on the target host of the service

- **Scenarios:** QAS-001
- **Requirements:** REQ-008, REQ-011
- **ADRs:** none

The audio goes as WebRTC media over UDP between the app and the LiveKit server (DC-02). The LiveKit server runs on the target host of the service. The reverse proxy of the service carries only the login and the signalling: it is not in the media path. The app finds its public address with the STUN servers.

```mermaid
sequenceDiagram
    participant DEV as Audio devices
    participant APP as App
    participant ST as STUN servers
    participant LK as LiveKit server
    APP->>ST: own public address, STUN
    LK->>APP: audio of the room, UDP
    APP->>DEV: playback, call mode
    DEV->>APP: microphone audio, call mode
    APP->>LK: audio of the track microphone, UDP
```

### AC-02 — The conversation is in the service, not in the connection

- **Scenarios:** QAS-003
- **Requirements:** REQ-004, REQ-016
- **ADRs:** none

The app holds no state of the conversation (C-01). After a change of the network, the LiveKit SDK resumes the connection, or the app logs in and joins again; a change of the network gives the login at once (KF-03). After each join the app sends Hello, and the service gives the content of the start. The agent session of the service does not depend on the connection.

```mermaid
sequenceDiagram
    participant SYS as Android
    participant NWW as network watch
    participant SES as session
    participant ROOM as room link
    participant LK as LiveKit server
    SYS->>NWW: the network changes
    NWW->>SES: a change of the network, through NetworkWatch
    SES->>ROOM: login, join and Hello, with no wait
    ROOM->>LK: join, RPC voice_code.hello
    LK-->>ROOM: Welcome and the start items of Voice Code
    ROOM-->>SES: the same conversation and agent session
```

### AC-03 — The connection and the audio are in a foreground service

- **Scenarios:** QAS-004
- **Requirements:** REQ-006
- **ADRs:** none

The session, the room and the audio are objects of the process, not of the activity. A foreground service keeps the process while the app is connecting, connected or reconnecting, and holds a wake lock (section 5.1). The activity only shows the states: it can end while the service runs.

```mermaid
flowchart TD
    FGS["foreground service"] -->|keeps the process, holds the wake lock| SES["session"]
    SES -->|room and audio, through ServiceLink| ROOM["room link"]
    ACT["activity"] -.->|collects the states, can end| VL["view logic"]
    SES -->|changes of the connection state| VL
```

### AC-04 — Call mode with the echo cancellation of the device

- **Scenarios:** QAS-005
- **Requirements:** REQ-008
- **ADRs:** none

The audio devices of `transport` use the audio mode for calls from `Welcome` until the end of the connection: the echo cancellation and the noise suppression of the device take the speech of the service out of the audio of the microphone. A car with Bluetooth uses the hands-free profile. The app installs no processing of the microphone audio.

```mermaid
sequenceDiagram
    participant SES as session
    participant ROOM as room link
    participant AUD as audio devices
    participant SYS as Android
    participant LK as LiveKit server
    SES->>ROOM: start the audio, after Welcome
    ROOM->>AUD: start
    AUD->>SYS: audio mode for calls, device selection
    SYS-->>ROOM: microphone audio, with the echo cancellation of the device
    ROOM->>LK: audio of the track microphone
```

### AC-05 — The states and the actions are in core, the drawing is in ui

- **Scenarios:** QAS-006
- **Requirements:** none
- **ADRs:** none

The module `core` holds the state of each view and its actions. A UI module only draws a state and sends the actions (section 5.1.1). The module `app` selects the UI module with the Gradle property `uiModule`: one dependency. The modules `core` and `transport` depend on no UI module.

```mermaid
flowchart TD
    APP["module app"] -.->|depends on, selected by uiModule| UI["module ui"]
    APP -.->|depends on, in place of ui| UI2["second UI module"]
    UI -->|states and actions| CORE["module core"]
    UI2 -->|states and actions| CORE
    APP -.->|depends on| TR["module transport"]
    TR -.->|depends on| CORE
```

### AC-06 — The module core has no Android and no transport

- **Scenarios:** QAS-008
- **Requirements:** none
- **ADRs:** none

The module `core` is a Kotlin JVM module. It depends on no Android library, no LiveKit library and no other module. It uses the transport and the phone only through its ports (section 6.2.1). A test gives a fake of each port, and runs on the JVM.

```mermaid
flowchart TD
    subgraph CORE["module core"]
        LOGIC["session, view logic, configuration, access"] --> PORTS["ports"]
    end
    TR["module transport"] -.->|implements| PORTS
    APP["module app"] -.->|implements| PORTS
    FAKES["fakes of the tests"] -.->|implement| PORTS
```

## 3. System context (C4 level 1)

System boundary: the app is inside the system. Voice Code, its reverse proxy, the LiveKit server, the STUN servers, Android, Android Auto and the audio devices are outside.

```mermaid
flowchart TD
    U["App user<br/><i>person</i>"]
    O["Owner at the PC<br/><i>person, adb</i>"]
    S["Voice Code Android app<br/><i>this system</i>"]
    CA["Reverse proxy<br/><i>external system, of the service</i>"]
    VC["Voice Code<br/><i>external system, front end livekit_bot</i>"]
    LK["LiveKit server<br/><i>external system</i>"]
    ST["STUN servers<br/><i>external system, public</i>"]
    DEV["Audio devices<br/><i>speaker, earpiece, wired headset, Bluetooth, car</i>"]
    AA["Android Auto<br/><i>external system, app of the phone with the car screen</i>"]
    AND["Android<br/><i>external system, the system of the phone</i>"]

    U -->|speaks, listens, touches| S
    U -->|touches the car screen| AA
    AA -->|binds the car service, shows the car view| S
    O -->|installs the APK, puts config.json, adb| S
    S -->|login, HTTPS| CA
    CA -->|login, HTTP| VC
    S -->|signalling, WSS| CA
    CA -->|signalling, WebSocket| LK
    S <-->|audio, UDP| LK
    VC <-->|participant in the room| LK
    S -->|own address, STUN| ST
    S <-->|audio in call mode| DEV
    S <-->|audio mode, audio focus, device events, network changes, lock, notifications| AND
    classDef external stroke-dasharray: 4 3
    class U,CA,VC,LK,AA external
```

- **App user:** A user of the user store of Voice Code. Speaks, listens and uses the views.
- **Owner at the PC:** Installs the debug build and puts the local configuration file onto the phone with adb.
- **Reverse proxy:** Gives the public HTTPS of the login endpoint and of the signalling of the LiveKit server. The design of the project gustav_voice_code gives it.
- **Voice Code:** The service. Its front end livekit_bot checks the login, gives the token and is the other participant of the room. It has the conversation, the history and the commands.
- **LiveKit server:** Carries the audio and the data of the room.
- **STUN servers:** The LiveKit SDK finds the public address of the phone with them.
- **Audio devices:** The input and the output of the audio, selected in call mode.
- **Android:** The system of the phone. It gives the audio mode, the audio focus, the events of the audio devices and of the network, the lock of the phone and the notifications (section 6.1).
- **Android Auto:** Shows the car view of the app on the car screen, and gives it the touches of the user (section 6.1).

## 4. Containers (C4 level 2)

```mermaid
flowchart TD
    U["App user"]
    CA["Reverse proxy<br/><i>external system</i>"]
    VC["Voice Code<br/><i>external system, front end livekit_bot</i>"]
    LK["LiveKit server<br/><i>external system</i>"]
    AA["Android Auto<br/><i>external system</i>"]
    AND["Android<br/><i>external system</i>"]
    O["Owner at the PC"]
    subgraph S["Voice Code Android app"]
        APP["App<br/><i>Kotlin, Jetpack Compose, LiveKit Android SDK</i><br/>modules core, theme, background, ui, transport, car_projection, app"]
        CF[("config.json<br/><i>local configuration file</i>")]
        DF[("Default values<br/><i>file inside the APK</i>")]
    end

    U -->|touches, speaks, listens| APP
    U -->|touches the car screen| AA
    AA -->|binds the car service, shows the car view| APP
    APP -->|POST /v1/login, HTTPS| CA
    CA -->|POST /v1/login, HTTP| VC
    APP -->|signalling, WSS| CA
    CA -->|signalling, WebSocket| LK
    APP <-->|room protocol: audio, text streams, RPC, UDP| LK
    LK <-->|room protocol| VC
    APP -->|reads, writes| CF
    APP -->|reads| DF
    APP <-->|audio mode, audio focus, device events, network changes, lock, notifications| AND
    O -->|installs the APK, adb| APP
    O -->|puts the file, adb| CF
    classDef external stroke-dasharray: 4 3
    class U,CA,VC,LK,AA external
```

| Container | Technology | Responsibility |
| --- | --- | --- |
| App | Kotlin, Jetpack Compose, LiveKit Android SDK 2.32.0, kotlinx.coroutines, kotlinx.serialization | One APK with the application ID `io.github.npstash.gustav.voicecode`. The four views, the car view, the connection and the audio. The code is Kotlin, in one Gradle module for each part of section 5.1; the logic of the views is in the module `core`, which has no Android UI. |
| `config.json` | JSON file | The local configuration values of the phone (section 8.1). The owner puts it there with adb. The view Settings writes it. |
| Default values | JSON file in the APK | The default value of each key (section 8.1). |

- Voice Code and the LiveKit server are the direct dependencies. The design of the project gustav_voice_code gives their interfaces: the login endpoint and the room protocol.
- The app stores no content of the conversation (REQ-016).

## 5. Components (C4 level 3)

### 5.1 App

The app has six Gradle modules, and the module `car_projection` when the build has the library file of the Gustav Android Auto SDK (section 9). The data goes in one direction: `transport` gives events to `core`; `core` makes the states; `ui` draws the states and gives the actions of the user back to `core`.

```mermaid
flowchart TD
    subgraph APPC["App"]
    subgraph APPM["module app"]
        WIR["wiring<br/><i>AppGraph</i>"]
        FGS["foreground service<br/><i>VoiceService</i>"]
        ACT["activity<br/><i>MainActivity</i>"]
        NOT["notification"]
        PER["permissions<br/><i>AppPermissions</i>"]
        PAC["access of the phone<br/><i>lock, disconnect alert, exit</i>"]
    end
    subgraph UIM["module ui"]
        ENT["entry<br/><i>AppUi</i>"]
        SCR["screens<br/><i>one for each view</i>"]
        NAV["navigation"]
    end
    subgraph CPM["module car_projection, only with the library file of the SDK"]
        CSV["car service<br/><i>Android Auto binds to it</i>"]
        CSC["car screen<br/><i>the view Conversation on the car screen</i>"]
    end
    subgraph THM["module theme"]
        TOK["design tokens<br/><i>tokens.json from the design file</i>"]
        MTH["Compose theme"]
    end
    subgraph CORE["module core, no Android"]
        PORTS["ports<br/><i>interfaces to transport and app</i>"]
        SES["session<br/><i>connection state, protocol</i>"]
        MOD["model<br/><i>content items</i>"]
        VL["view logic<br/><i>one for each view and the navigation: state and actions</i>"]
        CFG["configuration"]
        GATE["voice gate interface"]
        ACC["access<br/><i>unlock, time limits, disconnect alert</i>"]
    end
    subgraph TRM["module transport"]
        LOGIN["login client"]
        ROOM["room link<br/><i>LiveKit Room</i>"]
        AUD["audio devices<br/><i>call mode, AudioSwitchHandler</i>"]
        CAM["call audio machine<br/><i>states, events and effects, no Android</i>"]
        AOG["call gate"]
        CFS["config files"]
        NWW["network watch<br/><i>ConnectivityManager</i>"]
    end
    end

    ACT -->|states and action functions| ENT
    ACT -->|collects the states| VL
    ENT --> NAV --> SCR
    SCR -->|actions, through the action functions| VL
    VL -->|Connect, Disconnect, typed command, command run| SES
    VL -->|check and write a value| CFG
    SCR -.->|uses| MTH
    MTH -.->|constants made from| TOK
    WIR --> FGS
    FGS --> SES
    FGS --> NOT
    SES --> PORTS
    SES -.->|uses the types| MOD
    SES -->|content items, changes of the connection state| VL
    VL --> PORTS
    CFG --> PORTS
    ROOM -->|login| LOGIN
    ROOM -.->|implements| PORTS
    AUD -.->|implements| PORTS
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
    ACT -->|start and visibility| ACC
    VL -->|Connect waits for the unlock| ACC
    ACC -->|stop, voice off| SES
    ACC --> PORTS
    PAC -.->|implements DeviceLock, DisconnectAlert, AppExit| PORTS
    WIR -->|states, action functions and sound| CSC
    CSV -->|names the screen| CSC
    CSC -->|draws the view Conversation| ENT
    CSC -->|actions, Connect without unlock| VL
    CSC -->|visibility of the car view| ACC
```

Module dependencies:

| Module | Depends on | Does not depend on |
| --- | --- | --- |
| `core` | Kotlin, kotlinx.coroutines, kotlinx.serialization | Android, Compose, LiveKit, each other module |
| `theme` | Compose | `core`, `transport`, `app` |
| `background` | Compose | each other module, LiveKit |
| `ui` | `core`, `theme`, `background`, Compose, AndroidX Activity | `transport`, `app`, LiveKit |
| `transport` | `core`, Android, LiveKit Android SDK | `ui`, `theme`, `app` |
| `car_projection` | `core`, `ui`, Compose, the Gustav Android Auto SDK; `theme` and `background` only through `ui` | `transport`, `app`, LiveKit |
| `app` | `core`, `transport` and the UI module; `theme` only through the UI module; `car_projection` and the Gustav Android Auto SDK when the build has the car view | — |

- The Gradle task `moduleChecks` checks this table in each run of the tests (section 9).
- The logic of `core` runs on one thread: the main thread of the app. `AppCore` of `core` makes the session and the view logics from the implementations of the ports.

Module `core` (a Kotlin JVM module):

| Part | Responsibility |
| --- | --- |
| ports | The interfaces that `core` needs from outside: `ServiceLink`, `AudioDevices`, `VoiceGate`, `NetworkWatch`, `ConfigStore`, `ForegroundControl`, `Permissions`, `Clock`, `AppLog`, `DeviceLock`, `DisconnectAlert`, `AppExit` (section 6.2). `transport` and `app` implement them. Tests give fakes (QAS-008). |
| session | The state of the connection: Disconnected, Connecting, Connected, Reconnecting, Replaced, Failed. The steps of a connect: the permissions, login, join, Hello, start items (KF-01, REQ-003). The rejoin with waits that grow from REJOIN_INTERVAL (5 s) to REJOIN_WAIT_MAX (30 s), and the end of the timed tries after REJOIN_TIME_MAX (5 min) (REQ-004, KF-03). It starts the audio of the call after `Welcome` and stops it when the connection ends for good (section 5.1.6). The calls of the room protocol: Hello, typed command, command run, hold, replay, user settings, password. Puts the content items in the order of `seq` and gives them to the view logics (section 5.1.2). Sends Hello again after each reconnect of the SDK. Mutes the track while the microphone or the voice is off, or the voice gate is closed. Sends the hold while the app can play no audio of the service (section 6.1). Sends the start and the stop of a replay (REQ-028). It is the only owner of the settings of the user for the microphone and the voice. |
| model | The content items as Kotlin types. The room protocol of gustav_voice_code gives their schemas. Parses each item. |
| view logic | One logic for each view: Conversation, Commands, Settings, one for the list of the audio devices in the view Conversation, and one for the view User settings with the password. One more logic holds the navigation: the view that the app shows. Each one has an immutable state and a list of the actions of the user. Its function turns the actions and the content items into new states (section 6.2). The logics of Conversation, Commands and the user settings get each content item and each change of the connection state from the session. The logic of Conversation also gets the starts of the sound of the service from `SoundMeter` (REQ-042). |
| configuration | The keys, their defaults and their checks. Merges the default values and the local values. Gives the effective configuration (REQ-024 to REQ-026). |
| access | The unlock with the lock of the phone: at the first start of the screen in the process and at Connect, valid for UNLOCK_VALID_TIME (30 min), again after UNLOCK_RENEW_TIME (12 h) while the app is connected and visible. A Connect of the car view needs no unlock: the access asks when the phone screen comes to the front during this connection (section 6.2.3). A failed unlock stops the session and closes the screen (REQ-031). The visibility of the app, from the activity. The visibility of the car view, from the car screen. The time limits of a connection: the voice off without a new conversation entry, the disconnect after the voice off and after the time in the background (REQ-032 to REQ-034). Each running time starts again from zero at a change of its value. A time limit has no effect while the car view is visible (section 6.2.3). The disconnect alert for each end of the connection without a Disconnect of the user: the sound with the voice on and no call, else the notification (REQ-035). |
| voice gate interface | `VoiceGate`: decides if the audio of the microphone goes out. The session mutes the track while the gate is closed. The implementation is the call gate: closed during a call of the system (REQ-009, REQ-010). |

Module `transport` (an Android library module):

| Part | Responsibility |
| --- | --- |
| login client | `POST /v1/login` at SERVICE_URL (empty) with HTTPS, with LOGIN_TIMEOUT (10 s). Part of `ServiceLink`. |
| room link | The `Room` of the LiveKit SDK. Joins with the token, only at a `wss://` address; a join switches no audio on. A leave tells the audio devices that the room ended. When the session starts the audio after `Welcome`, it switches the audio devices on, makes the track `microphone`, switches it off, publishes it, and shows the mute at the publication: no audio leaves the phone before the session switches the microphone on. It calls the login client for the login. Keeps the track of the join: a mute always switches this track off, with or without a publication, and also mutes the publication `microphone` for the service. Keeps the track published after a full reconnect of the SDK (section 5.1.4). When the service leaves the room, it mutes the track at once and gives the event service left. When the service joins the room, it gives the event service joined. Subscribes the track `speech` only while the voice is on, also after a subscription of the SDK; without it the SDK plays nothing (REQ-007). Switches off the silence that the SDK plays as a call while no speech plays; the audio devices keep the audio mode for calls themselves. Plays the track `speech` on the audio device (REQ-011). Registers the text stream handler of the topic `voice_code.content`. It accepts a text stream only from LIVEKIT_IDENTITY (`voice_code.bot`), and gives the streams in the order in which the SDK gave them. The SDK 2.32.0 does not keep the order of the text streams of a topic: `core` puts the items in order. Performs the RPC calls to LIVEKIT_IDENTITY (`voice_code.bot`) of the service. Gives the room events to `core` as `ServiceLink` events. Mutes the track. |
| audio devices | The audio mode for calls of the SDK, with the echo cancellation and the noise suppression of the device. Lists and selects the audio devices with the device switch of the SDK, and the hearing aids and the headsets that Android hides itself (section 5.1.5). Leaves out the devices that the user switched off. Gives each event of Android to the call audio machine and runs its effects. Implements `AudioDevices` (REQ-008, REQ-010). |
| sound meter | Takes the audio of the microphone and the audio that the app plays, as the SDK gives them. For the microphone, it makes the level of 16 frequency bands for the flames. For the audio of the service, it makes the strength of the speech for the circle, and finds each start of its sound after a silence, with the time of `Clock`, for the highlight of the spoken words. It keeps no audio, and nothing of it goes to the service. Implements `SoundMeter` (REQ-029, REQ-042). |
| call audio machine | Decides the audio of the call from a state and an event: when the audio is on, which device it uses, when the app asks for a voice link, and if a call of the system is active (section 5.1.5, KF-06). It has no Android type, no clock and no coroutine. |
| network watch | Gives one item each time Android reports a new default network: the network returns or changes. It does not report the network of the start. Implements `NetworkWatch` (REQ-004). |
| call gate | The implementation of `VoiceGate`: the gate is closed during a call of the system, and open at each other time. The audio devices set it from the view of the call audio machine (section 5.1.5). It installs no processing of the microphone audio. |
| config files | Reads the default values from the APK and the local file `config.json`. Writes the local file. Reads and writes the file `devices.json` with the output devices that the app saw. An error of the local file is a result with its reason, not an exception (section 8.1). Implements `ConfigStore`. The file `defaults.json` is in the assets of this module. |

Module `theme`:

| Part | Responsibility |
| --- | --- |
| design tokens | The look of the views as named tokens in one file `tokens.json`: the colours, the text styles, the spacing and the corners of the theme, and the look of each part and state of the view Conversation, the seven tones and the flames of the background (REQ-029). The format is that of the Design Tokens Community Group, with the added types `boolean` and `axis`. The design tool `design/` writes the file from the design file `figma/design.fig` (section 9.3). `run.sh build` runs it before the build; `run.sh test` checks that the file agrees with the design file. The app has one dark theme. |
| Compose theme | A Gradle task makes Kotlin constants from `tokens.json`. The theme maps them to the Material theme of Compose and gives the look of each part of the view Conversation as typed values. |

Module `background`:

| Part | Responsibility |
| --- | --- |
| background | One composable function `VoiceBackground`: it draws the background of a view from a style, a base colour, the look of the flames (their colours and their line), a flag "moving" and a function that gives the latest sound (16 bands and the strength of speech, each from 0 to 1). It reads the sound only when it draws, about 30 times in one second, and draws nothing while the view is not on the screen or the phone saves power. A new colour fades in 300 ms. The style "Flames" is a shader of the graphics system of Android (AGSL); a phone that cannot compile it gets the plain colour. More styles can be added in this module (REQ-029). |

Module `ui`:

| Part | Responsibility |
| --- | --- |
| screens | One composable function for each view. It takes the state of the view and a function for its actions, and draws the state. It holds no logic of the app: no network, no audio, no configuration file. The view Conversation draws the background of the module `background` behind its content; the view Settings also draws the device settings. |
| navigation | The menu of the view Conversation with the views Commands, App settings and User settings and the exit, and the button Close of these views. It draws the navigation state of `core` and sends its actions. |
| entry | Two composable functions. `AppUi` is the root of the UI: it takes the states of all views, the sound, the clock and the action functions. The module `app` calls only this function. `CarUi` is the view Conversation alone, for the screen of a car: without the menu, without the command field and without Copy. It does not use the density of the car: it sets its own density, so that its area has the height of `screen/ConversationCar` (section 9.3) or, in a narrow area, the width of its buttons. The font size setting of Android still applies. It takes the states and the actions of Conversation, Commands, Audio devices and Settings, the sound and the clock. The module `car_projection` calls only this function. |

Module `car_projection` (an Android library module, in the build only with the library file of the Gustav Android Auto SDK):

| Part | Responsibility |
| --- | --- |
| car service | The exported service that Android Auto binds to (section 6.1). It names the car screen, and lets the SDK verify the signing certificate of Android Auto before the car view shows. When the service ends, the car view is not visible. |
| car screen | The car view (REQ-037): it draws `CarUi` of the module `ui` on the area that Android Auto gives, from the states of its source, and sends the actions to its source (section 6.2.3). It sends `ConnectWithoutUnlock` in place of `Connect`. It tells its source when the car view is visible. When the car view loses the front at the start of the call of the app, it asks Android Auto to start the car view again (section 6.1). It holds no logic of the app. |

Module `app` (the Android application module):

| Part | Responsibility |
| --- | --- |
| wiring | `AppGraph`: makes one object of each part for the process and gives the implementations of the ports to `AppCore`. The Gradle property `uiModule` selects the UI module: one dependency of the module. In a build with the car view, it gives the module `car_projection` its source at the start of the app (section 6.2.3). |
| foreground service | `VoiceService`: a foreground service of the type `microphone`, or `phoneCall` while Android refuses the first type (section 5.1.6). It keeps the process while the app is connecting, connected or reconnecting (REQ-006, QAS-004). The wake lock is held in this time, except while the app makes no timed try to connect (KF-03). The objects of the app are in the app graph of the process. It starts at Connect, also before the audio is on, and ends at Disconnect, `Replaced` or `Failed`. |
| notification | The notification of the foreground service: the state of the connection, and the actions Disconnect, "Mute" or "Unmute", and "Voice off" or "Voice on" (REQ-006). The action "Voice on" is not there during a call. While the app makes no timed try: the text "No connection. Waits for the network" (REQ-004). |
| activity | `MainActivity`: shows `AppUi` with the states of the view logics. The connection does not depend on it: the activity can end while the service runs. Its first start in the process starts the unlock. Its start makes the app visible. Its stop makes the app invisible only while the screen is on and not locked (REQ-034). |
| access of the phone | Implements `DeviceLock` with `KeyguardManager` and `BiometricPrompt` of Android: a biometric (weak or strong) or the credential of the device. Each error of the prompt is a failed unlock; a wrong try is not. Implements `DisconnectAlert`: two falling tones of 250 ms each with the usage media, and a notification of the channel "Disconnect" with high importance. Implements `AppExit`: it finishes the activity, and the app stays in the recent apps; for the exit (REQ-041) it ends the foreground service, removes the app from the recent apps and ends the process. |
| permissions | `AppPermissions`: implements `Permissions`. The activity on the screen asks the user for the permissions that the app does not have. Without an activity, it gives only the present permissions. |

#### 5.1.1 The separate UI

- A view is a pair in `core`: a state type and an action type. The logic of the view is a function of the state, the action and the content item. The section 6.2 gives each pair.
- The module `ui` only draws states and sends actions. A second UI module, e.g. `ui_figma`, implements `AppUi` with the same parameters. It can draw new screens, show more or fewer fields, and group the views in another way.
- New logic for a new UI is a new view logic in `core` with its own state and actions. The old UI module does not use it. The module `transport` does not change (QAS-006).
- The module `app` selects the UI module with one Gradle dependency: the Gradle property `uiModule` (`:ui`).
- The car view is a second UI on the states and the actions of `core`. It draws the view Conversation of the module `ui`: a build with another UI module has no car view.
- The test module `tests/ui_minimal` is a second UI module. The tests build the module `app` with it (QAS-006).
- The design file is the only place of the look of the views: the colours, the text styles, the sizes, the gaps, the paddings, the corners and the outlines. The design tool writes `tokens.json` from it; the code does not change. The code keeps which parts a view has and their order.

#### 5.1.2 The path of the content items

- The session checks the schema and `seq` of each content item of the service. Then it gives the item to the view logics Conversation, Commands and User settings. It also gives them each change of the connection state (section 8.3).
- The session and the view logics run on the same thread. The session gives an item directly: no queue is between them.
- After an error of a view logic on one item or on one change, the other view logic still gets it, and each view logic gets the next ones.
- Each queue of `core` has a maximum of QUEUE_MAX (5000) items: the room events of the session and the changes of the hold. A full queue drops the new item. The event disconnected is never dropped: the oldest room event makes room for it. The two queues of the room link, for the events and for the text streams in their order, have no limit: the session takes each item at once.
- Each `Welcome` starts a load and gives its number `load`. Each content item has the number of its load. The session drops an item of another load, before it puts the items in order. While a Hello has no answer, it keeps an item of an unknown load; after `Welcome` it takes the items of the new load and drops the others.
- If no content item with `seq` 1 of the load comes in LOAD_START_WAIT (5 s), the app sends Hello again: the service can lose the start items of a Hello that came before it knew the app. After LOAD_TRIES (3) loads in sequence without this item, the app leaves the room and joins again.
- The carrier does not keep the order of the content items. An item that the app cannot use, e.g. of an unknown type, counts as received if it has `load` and `seq`. The session holds an item with a `seq` above the expected one, and gives the items to the view logics in the order of `seq`. If an item does not come in ITEM_ORDER_WAIT (2 s), the session accepts the gap and continues with the lowest `seq` that it has. It drops an item that comes later with a lower `seq`, or again. Each Hello with the answer `Welcome` starts the order again at `seq` 1.
- The answer `Welcome` starts the content, not the item with `seq` 1. The session gives the change `Connected` with the new `load`: each view logic then removes its content. A change `Connected` with the same `load`, and a change `Reconnecting`, do not change the content. A service that started again can give a number that it gave before: the session then first gives a change `Reconnecting` with the load 0, so that each view logic sees a new load.

#### 5.1.3 Audio

- The audio mode for calls is on from the first `Welcome` of a connect until the connection ends for good (section 5.1.6). It gives the echo cancellation, the noise suppression and the gain control of the device. On the S23, the echo cancellation and the noise suppression are hardware; the gain control is software (LiveKit spike, 2026-12-14).
- The device selection of the SDK works only in the audio mode for calls. In this mode, Android routes the input and the output to one device. Thus the list of the audio devices selects one device for both.
- DTX and redundant audio (RED) are on, as the defaults of the SDK.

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
- While the voice link is open, Android holds it as a voice call of the headset. The button of a headset with two hosts then does not move the headset to the other host, and the phone gets no event of the button. After the app closes the voice link, the button works. Thus the user switches the voice off first, or selects another device.
- The end of a voice link comes as a broadcast, up to 0.5 s after its cause. When the audio starts again a short time after its end, the broadcast of the old link comes to the new audio.
- The recording and the playback of the SDK use the audio source and the usage for voice communication. Android moves them with the communication device: the app does not start them again after a change of the route.

- The end of a voice link has no identity: the report can be of an earlier link.
- The device switch finds a connected Bluetooth device some time after its start.

Rules of the voice link (REQ-010). KF-06 gives the states:

- The app wants the device of the choice of the user, else the first device of the automatic order. In the settle time, a choice that is not in the list stays: the device switch can find the device later. After it, the choice ends and the automatic order applies.
- A voice link is in use only after the route of Android showed a Bluetooth device. A report of an open link only starts the wait for the route again, one time.
- An ask for a link waits for the route for LINK_OPEN_WAIT (5 s). Seen on the S23: a headset gave the route after 0.25 s to 0.66 s; a car opened the link after 0.9 s and gave the route after 2.35 s.
- A new ask waits for the report of the end of an earlier link, at the latest LINK_CLOSE_WAIT (3 s): Android can drop an ask during the end of a link, and the late report of the end looks like a failure of the new ask.
- The settle time is CALL_WINDOW (3 s). It starts at the start of the audio, at each ask of the user, when the app leaves a link, and at the end of a call with a link that is still open. In it, the end of a link is not an action of the user.
- The number of new asks after a failure depends on the cause:
  - At the start of the audio, and for a device that shows up in the settle time: one, after START_RESTORE_WAITS (1 s).
  - After a call, and after a time without a room: three, after CALL_RESTORE_WAITS (1 s, 3 s, 6 s).
  - After a tap of the user, and for a device that shows up later: none.
- With no ask left, or when an open link ends outside the settle time, the app leaves the device alone and uses the next device of the automatic order that is not a Bluetooth device. The list marks the device with "no voice link".
- The app uses such a device again in these cases: the user taps the device, or Automatic if it is the first device of the order; the device connects again; the route of Android shows it.
- Without a room, the app never gives a device up: the next room asks for the link again, as after a call.
- A car kit is a Bluetooth device with the hands-free profile: the same rules apply.

Voice off (REQ-007):

- The audio mode for calls, the audio focus, the device switch and the voice link end at once. Thus a headset is free for another host, and the music of another app can go on. The room stays, with the track `microphone` muted.
- The choice of the device stays until the voice is on again or the connection ends.
- The app still watches the audio mode and the recordings of the phone: it knows if a call is active. It does not see a call that shows only in the audio focus, because it has no focus then.
- Voice on starts the audio as after a Connect.

Rules of a call (REQ-010), with privacy first. The voice gate is closed while one of these sources is active:

- A phone call: Android has the audio mode ringtone, in call or call screening. The mode "in communication" is no source: the app has it itself, and Android gives no owner.
- Another app took the audio focus for a time. A loss of the focus with no end, e.g. by a music player, is no call. The app asks for the focus only at the start of the audio: it does not stop the music of the user later.
- Another app records for voice communication. Android gives the number of these recordings and not their owner. Thus the app takes its own recorders out of the number, as the recorders report their start and stop. The reports come in each order: the source starts and ends only after the number stayed the same for OTHER_RECORDING_WAIT (500 ms). The first reading after a start of the audio has no wait, and the voice gate is closed until it.
- At each start of the audio the voice gate closes and, with no call, opens again in the same turn. The session mutes no track and sends no hold for this change.
- During a call the app selects no device and asks for no link. After the call it uses the Bluetooth device again if the device was in use or asked for at the start of the call, if its link ended at most CALL_WINDOW (3 s) before the start, if it connected during the call, or if the user tapped it during the call.
- While the voice gate is closed, the session mutes the track and sends the hold (section 6.1), and the room link mutes the playback of the SDK. The settings of the user do not change.
- When the voice goes on, the session ends the hold only after the room link reports the track `speech` again, or after SPEECH_TRACK_WAIT (2 s). Thus the service speaks nothing that the app cannot play yet.

Other rules:

- An event of an earlier start of the audio, and the end of a timer that does not apply any more, change nothing.
- The app changes the route only through the call, the device switch and the selection of the hearing aids. During an ask, the audio can go to the earpiece until the link is open or the app selects the next device.
- The device switch of the SDK does not list a hearing aid with the profile ASHA (the Android type "hearing aid"). The audio devices find it themselves among the devices that Android offers for calls, and select it themselves; the device switch then selects its own device again at each change of its list, and the audio devices select the hearing aid again. A hearing aid has no microphone for apps: the microphone of the phone records.
- While hearing aids are connected, Android offers no headset and no car for calls, and does not open the voice link of a headset for a call (seen on the S23 on 2026-12-17: six asks with no try of the link). The headset profile of Bluetooth still lists them. Then the audio devices add each connected headset to the list.
- The audio devices use each headset and each car through a call in the call system of Android (`TelecomManager.addCall`), with and without hearing aids. The call system opens the voice link, also while hearing aids are connected (seen on the S23 on 2026-12-24 with a headset). A headset and a car get the signals of a phone call.
  - The class `SystemCall` of `transport` has a maximum of one call. The call starts when the machine selects a Bluetooth device. It ends when the machine selects another kind of device, or when the audio goes off. A new call waits for the end of the call before it.
  - A call starts on the device that Android selects. The app then asks for its device by the name. Only this device counts as the Bluetooth route.
  - During the call, the call system reports the route. The app removes its own selection of a device, and does not use the reports of the voice link that say "closed".
  - The device switch of the SDK has the Bluetooth devices at the end of its order: it does not open a voice link itself.
  - The call system takes the audio focus for the call of the app. This loss of the focus is no other call. If the focus is still lost 1 s after the end of the call, another app has it.
  - The call system asks the app to hold its call when the user takes another call. The app then ends its own call, and the machine starts a new one after the other call.
  - The user ends the call with a button of the car or of the headset: the port `AudioDevices` gives an item of `hangUps`, and the voice goes off.
  - Each time the call becomes active, the port `AudioDevices` gives an item of `callStarts`.
  - The phone account of the app has no entries in the call log.
- A headset, a car and a wired headset use their own microphone. The choice of the microphone applies only with hearing aids and the speaker; the phone records then.

##### Known limits

- Android does not tell which app has a recording or an audio mode. The app sees a call of another app only through a loss of the focus for a time, or through a recording with the source for voice communication that is not its own. A call of another app that takes the focus with no end, or that had the focus before the start of the audio, and that records with another audio source or does not record: the app does not see it, and the voice gate is open.
- The source "another app records" starts and ends OTHER_RECORDING_WAIT (500 ms) after the report: audio of the microphone can go out for this time after the start of a recording of another app, if no other source closed the gate before. The first reading after a start of the audio has no wait.
- The first reading takes a recording as the one of another app at once. A recording of the app that no recorder of a room reports, and that runs at a start of the audio, is then a call at once, until it ends.
- A recorder of the app whose room ended while it ran is a stopping recorder until its stop comes, or until Android reports no more recordings than the recorders that run. In this time, at a start of the audio, one recording of another app is not a call at once: the wait of 500 ms applies.
- A Bluetooth device whose link the user took away is left alone: the app uses it again after a tap in the list, after a new connection of the device, or when Android reports its route. Seen in the log of the S23 of 2026-12-16 with headphones with two hosts: the headphones stayed connected, and no event reached Android when they were free again. Thus the app cannot know when the headphones are back at the phone.
- While the voice is off, the app has no audio focus: a call of another app that shows only in the focus is not seen, and the voice can go on during it.
- The machine takes the recordings of the app out of the number by the reports of its recorders. A recording of the app that no recorder of a room reports, or a recorder whose room ended and that still records, counts as another app after OTHER_RECORDING_WAIT (500 ms).
- After each publish of the track with the microphone off, the recorder of the SDK runs for about RECORDER_OFF_WAIT (300 ms), and the microphone sign of Android can show (section 5.1.6). The public API of the SDK gives no way to avoid this start. Seen on the S23 with the version 0.1.8: the recorder stopped about 0.4 s after a rejoin with the switch off, after the flight mode and after a new start of the service; 0 of 8 clicks were heard with the switch off; the audio round trip with the switch on was 416 ms, and 434 ms after a rejoin.
- The app makes one stop for each start of the recorder. If the recorder still runs after it, the app makes no other try: the recorder then runs until the next change of the microphone switch.
- The reports of the start and of the stop come from the threads of the recorder. When the SDK stops a recorder, it waits a maximum of 2 s for the end of its thread. After this time the report of the stop of the old thread can come after the report of the start of the next one: the app then has the recorder of the room as stopped while it runs. The next report corrects it.
- The audio mode "in communication" of another app is no source of a call: the app has this mode itself, and Android gives no owner.
- The request for the focus at the start of the audio is the one of the device switch. If Android refuses it or delays it, e.g. during a phone call, the machine has the focus as held; the audio mode shows the phone call.
- After a loss of the focus with no end the app stays without the focus until the next start of the audio from `Off` (a Connect, or the first room after AUDIO_KEEP_MAX). In this time Android tells the app no loss of the focus for a time: a call of another app that does not record for voice communication and is no phone call is not seen.

#### 5.1.6 The life of the audio of the call

- The audio of the call is: the audio mode for calls with the audio focus, the device selection with the voice link of a Bluetooth device (section 5.1.5), and the recording.
- The SDK starts its audio handler when a room starts to connect, and stops it when the room ends. The app gives the SDK a handler that does nothing. The audio devices of `transport` own the device switch of the SDK (`AudioSwitchHandler`). The call audio machine says when it is on (KF-06).
- The recording of the SDK (WebRTC of the SDK fork, branch `m150_release`, in the library `android-prefixed` 150.7871.10):
  - The SDK starts its recorder when the room starts to send the track: `AudioState::AddSendingStream` starts the recording each time it does not run, and does not look at the mute. This is at the publish of the track, and again when a full reconnect of the SDK makes a new connection.
  - The SDK stops its recorder only in `WebRtcVoiceEngine::OnChannelMuteStateChange`, which runs at a change of the mute of the stream, and when the room sends the track no more. A track that is off already gives no such change. Seen on the S23 with the version 0.1.6: `ADM StopRecording` at a mute.
  - Thus a track that is published while it is off, or sent again while it is off, has a recorder that runs until the next change from on to off. Seen on the S23 with the versions 0.1.6 and 0.1.7: after a rejoin with the microphone switch off the recorder ran with no end; no audio reached the service.
  - The class `Microphone` of `transport` watches the recorder with its state callback. If the recorder runs for RECORDER_OFF_WAIT (300 ms) while this class wants the track off (the microphone switch is off, the voice gate is closed, or a reconnect runs), it makes a change of the track from on to off: the SDK then stops the recorder. A track that the SDK or the server switched off while the class wants it on gets no such stop. The wait lets the report of a stop that is on its way come first. The watch starts at each report of a start, and at each time the class switches the track off. It makes one stop for each start: if the recorder still runs RECORDER_OFF_WAIT (300 ms) after the stop, it does nothing more.
  - The class `SilenceGate` of `transport` keeps the audio silent in this change. It has no type of the SDK. It switches the track, and a buffer callback of the track (`setAudioBufferCallback`) gives it each buffer of the recorder: it writes zeros into the buffer while the track must be off. The silence starts before the track goes off, stays during and after the change that stops the recorder, and ends only after the class `Microphone` switched the track on.
  - The start of the recorder at the publish cannot be avoided: the public API of the SDK has no way to publish a track with no start of the recording. The recorder runs for about RECORDER_OFF_WAIT (300 ms) after the publish with the microphone off, and the microphone sign of Android can show for this time. No audio of the microphone goes out in it.
  - Thus the room link makes and publishes the track `microphone` only when the session starts the audio. The recording and the microphone sign of Android are on only while the microphone switch is on, the voice gate is open and the app is connected, and for this short time after a publish. A room without this track is valid for the service: it answers Hello and sends the start items; the first item `state` has `muted` false, and the mute of the track comes with the track.
- The session starts the audio after the answer `Welcome` of each join, before the state `Connected`. A try that fails before it (login, join or Hello) changes no audio mode, opens no voice link, starts no recording and shows no microphone sign of Android (REQ-001). If the microphone is not published, the audio is as before the start: off, or kept. The app leaves the room and tries again.
- The playback of the SDK is muted while the audio is off: the track `speech` of the service does not play before the audio is on. It is also muted while the voice gate is closed (section 5.1.5).
- Android takes the audio mode for calls from an app that plays and records nothing for voice communication for about 6 s. The SDK has a workaround (`CommunicationWorkaround` of the SDK 2.32.0): a silent `AudioTrack` with the usage for voice communication. This track belongs to a room: it plays from the start of the connect of the room until the room is disconnected, and only while the playback of the SDK is stopped. The app does not change this. The design relies on the fact that this track has no effect that the user sees during a try that fails.
- Between two rooms nothing of the SDK plays: `leave` disconnects and releases the room, and the next room starts its track only at its connect, after the wait and the login of the session. Seen on the S23 on 2026-12-16: the room ended at 01:08:43, Android set the mode to normal at 01:08:53 ("clear voip mode owner"), and the voice link of the headphones closed.
- Thus the audio devices play their own silence while the app has no room: a looped `AudioTrack` of 100 ms with the usage for voice communication, the content type speech and the static mode, as the track of the SDK. It starts when the room ends and stops when the next room starts the audio, or when the audio goes off. It records nothing: Android shows no microphone sign. Seen on the S23 with the version 0.1.6: with this silence the mode stayed "in communication" for the whole AUDIO_KEEP_MAX (60 s) without a room.
- A connection that ends with a rejoin leaves the room: the mode, the device and the voice link stay (REQ-004, KF-09). The track belongs to the room: the recording and the microphone sign of Android end with the room, and no audio goes out. The track of the next room starts them again after its `Welcome`. The next room asks again for a voice link that Android closes in this time (section 5.1.5).
- If no room starts the audio in AUDIO_KEEP_MAX (60 s) after the app left the room, the audio goes off: the mode, the device selection and the voice link end. The session has no timer for it: its state stays `Reconnecting` and its tries go on. The next `Welcome` starts the audio as at a connect. The choice of the audio device is lost then.
- A full reconnect of the SDK keeps the room: the audio mode, the device and the voice link stay. The track is off (section 5.1.4), and the session mutes it until the next `Welcome`. The new connection of the SDK starts the recorder again, and the app stops it while the track is off. SDK_RECONNECT_MAX (90 s) limits it; AUDIO_KEEP_MAX counts from the end of the room.
- Disconnect, `Replaced` and `Failed` stop the audio at once.
- The foreground service starts at Connect, before the audio: Android allows the start of a service of the type `microphone` only while the phone shows the app.
  - After a Connect from the car view, Android refuses this type. The service then starts with the type `phoneCall`. Android Auto passes its access to the microphone on to the app, but only while the car shows the app. With another app on the whole screen of the car, Android gives silence in place of the microphone (seen on the S23 on 2026-12-24 with the Desktop Head Unit).
  - Each time that the phone or the car shows the app, the app starts the service again. On the phone, the service gets the type `microphone` and keeps it until the end of the connection. In the car, Android gives the microphone back at this start; without it, the microphone stayed silent.
  - A call in the call system, with a notification in the style of a call too, does not give the microphone (tried on the S23 on 2026-12-24).
- The phone shows the app only while its lock screen is off. Android starts the activity below the lock screen too, e.g. at the end of a phone call, and cancels a prompt there.
- The wake lock is held from then until the service ends, also during the timed tries. It is released while the app makes no timed try (KF-03).
- With the voice off, a rejoin starts no audio: the room gets the muted track, and the audio stays off.
- A call of the system during a rejoin: the app sees it without a room, and the voice gate is closed when the next room connects.

## 6. Interfaces

### 6.1 Container interfaces

**App: Voice Code.** The app uses two interfaces of Voice Code. The design of the project gustav_voice_code defines them:

| Interface | Use by the app |
| --- | --- |
| Login endpoint (`POST /v1/login`) | The module `transport` sends `LoginRequest` with the username and the password. It gets `LoginResult`: the address of the LiveKit server, the room, the identity, the token and the session ID. `401` gives "login failed", `429` gives "blocked" with the time of `retry_after_s` or of the header `Retry-After`, `400` gives the message of the service and no new try. `503`, each other status, an answer that is not valid and a network error give "not available" and a rejoin (REQ-001, REQ-004). The login goes only to an `https://` address. |
| Room protocol | The app is the participant with its user ID as identity. It publishes the track `microphone`. It calls the RPC methods `voice_code.hello`, `voice_code.typed`, `voice_code.run`, `voice_code.replay`, `voice_code.settings`, `voice_code.set_setting` and `voice_code.change_password` of LIVEKIT_IDENTITY (`voice_code.bot`). It sets its participant attributes `voice_code.hold` and `voice_code.guard_enabled`. It reads the text streams of the topic `voice_code.content`. It plays the track `speech` of the service on the audio device (REQ-011). |

- The room protocol of gustav_voice_code gives the schemas of the messages. The module `core` has their Kotlin types.
- The app sends Hello after each join (KF-01), with the session ID of its last login. It sends no other call before the answer `Welcome`.
- The app sends Hello again after each event reconnected of the SDK: a reconnect of the SDK can be a new join at the server, and the service then waits for a Hello. A Hello that fails there gives a rejoin.
- A full reconnect of the SDK that gives no event reconnected and no event disconnected for SDK_RECONNECT_MAX (90 s) ends the connection: the app leaves the room and logs in again (REQ-004).
- The state `Connected` shows no reason of the state before it, e.g. "The service left the room". It shows only the functions that are off without a permission (REQ-003), or that the audio of the service does not come (REQ-011).
- A call that the service refuses with the error `no_hello` (2002) gives a new Hello, then the same call one more time. Two calls with this error at the same time give one Hello. If the connection ends or the SDK starts a full reconnect before the answer, the app drops the answer, does not repeat the call and gives the call an error.
- A call or a Hello that the service refuses with the error `session_ended` (2008) ends the connection: the app leaves the room and logs in again (REQ-040).
- The answers to the requests of the user settings and of the password come as content items with the `request` of the call (section 8.3).
- The service leaves the room, e.g. at its restart: the app mutes the microphone, shows `Reconnecting` and waits in the room for SERVICE_RETURN_WAIT (5 s). The service joins again in this time: the app sends Hello in the same room. It does not join: the app leaves the room and logs in again, which makes the service join (REQ-004). A full reconnect of the SDK also removes the service from the room: the end of this wait does not end a reconnect of the SDK.
- The service joins while the app is in the room: the app sends Hello, because the service sends nothing before it. During a reconnect of the SDK, the Hello after the reconnect does this.
- The app does not get the track `speech` that the service published for SPEECH_TRACK_MISSING_WAIT (5 s), while the voice is on and the voice gate is open: the app leaves the room and logs in again. It does this one time until the track comes or the user selects Connect (REQ-011).
- The two events can come in the other order. If the service leaves less than SERVICE_RETURN_WAIT (5 s) after its join, the app sends Hello at once: an answer shows that the service is there; an error gives a new login.
- An RPC error of the service gives its message in the view of the call.
- The app sets the attribute `voice_code.hold` to `true` when the voice gate closes or the user switches the voice off, and to `false` when both allow speech again (KF-08). The service speaks nothing during the hold and drops the speech of this time; the texts come as content items. The changes of the hold go out in their order. The user can replay an entry (REQ-028).
- The app sets the two attributes before each Hello: a new participant of the app has no attributes. The service applies them at each Hello and at each change after it. An empty value is no value.
- The attribute `voice_code.guard_enabled` carries APP_GUARD (REQ-030): `true` or `false`. A change in the view Settings sets it at once during a connection.
- The app sends `voice_code.replay` with the ID of a conversation entry and `active`. The item `state` shows the entry in the field `replay` while the replay plays or waits. A refused start gives its message at the entry. A service before the version 0.2.0 refuses the call.
- The item `state` of the service has the field `hold`. The views do not use it (section 8.3).
- A Hello after a join that the service refuses with `unsupported_protocol` (2003) gives the state `Failed` with its message and no new try. A Hello with the error `bad_request` (2001) comes again after HELLO_RETRY_WAIT (1 s), up to HELLO_TRIES (3) tries: the service gives it while it does not see the app in the room. The RPC error 1400 (method not supported) gets the same tries: the service joined and did not register its methods yet. After the tries, and after each other error of Hello, the app leaves the room and joins again. A Hello in a room that the app did not leave (after a reconnect of the SDK or a join of the service) that fails or is refused, also with 2003, gives the same rejoin. A Hello for a call with the error `no_hello` that fails or is refused only gives the call its error.
- The view Conversation shows a typed command at once, as an entry of the app with its `request`. The `entry` of the service with the kind `typed` and the same text takes its place, also an entry of the history; of two such entries of the history, the newest one. A `delivery` item goes to the entry of its `request`. The service can cut or change the text: when the delivery ends and a `typed` entry of the service came after the entry of the app, that entry gets the delivery result and the entry of the app goes away.
- A new load does not remove a typed command or a running command whose call has no result yet, whose call ended in this load, or whose call failed while the app had no load. Thus the user sees its failure. The entries of the history come before such an entry of the app.
- An address of the service that is not an `https://` address, and a room address that is not a `wss://` address, give the state `Failed` with the reason and no new try. The view Settings refuses such an address of the service.
- A value of the service that the app does not know, e.g. a new entry kind or a new state, gives the value `unknown` in a valid item.
- A choice of a command output can have a `note`: the view Commands shows it under the choice.
- The app makes the `request` IDs of the typed commands, of the command runs and of the requests for the user settings and the password: a counter of the connection with a random prefix.
- The app uses public STUN servers, as the default of the SDK.
- A disconnect with the reason "duplicate identity" of the SDK is a replaced connection: the app on a second device joined with the same identity. The session goes to the state `Replaced` with the message "Replaced by another device", ends the foreground service and does not join again (REQ-005).
- A refused permission to record audio gives the state `Failed` (REQ-003).
- The Connect of the user switches the microphone on (REQ-007). A rejoin and a reconnect of the SDK keep the last choice of the user. The room has no track `microphone` from the join until `Welcome`: a login, a join or a Hello that fails switches no audio on and starts no recording (section 5.1.6). The track is muted in the state `Reconnecting`. A mute of the user applies at once in each state with a room; an unmute applies in the state `Connected`.
- The service makes the speech of the reply.
- After a try that fails, the app waits before the next login: REJOIN_INTERVAL (5 s), then two times the wait before, up to REJOIN_WAIT_MAX (30 s), or REJOIN_INTERVAL if it is longer. After a connection that ends, the same wait is the minimum time between the starts of two logins, also when each connect works and the connection ends at once.
- A connection that worked for REJOIN_STABLE_TIME (30 s) or more gives the next login at once, and the next wait is REJOIN_INTERVAL (5 s) again.
- A change of the network (`NetworkWatch`) ends a wait: the login comes at once. A change of the network during a try gives the next login with no wait. A Connect of the user during the tries starts nothing.
- The timed tries end REJOIN_TIME_MAX (5 min) after the loss of the connection, or after the Connect of the user if no connection came. A wait that started before this time still gives its try. Then the session makes no timed try: the state stays `Reconnecting` with the message "No connection. The app waits for the network.", and the session sets the idle state of `ForegroundControl`.
- In the idle state the foreground service stays, the wake lock is released, and the notification has the text "No connection. Waits for the network". The service stays so that the process lives and gets the change of the network, and because Android starts a service of the type `microphone` only while the app is visible.
- A change of the network ends the idle state: the wake lock is held again, and the tries start with REJOIN_INTERVAL (5 s) for REJOIN_ROUND_TIME (1 min). Then the idle state starts again. The design relies on the fact that Android gives the change of the network to the app while the processor sleeps.
- The audio of the call stays on while the app joins again, for a maximum of AUDIO_KEEP_MAX (60 s) (section 5.1.6, KF-09).
- The time between two logins is elapsed time: a change of the date of the device does not change it.
- The conversation and its agent session stay in the service (QAS-003).

**App: LiveKit server.** Signalling over WSS to the `url` of `LoginResult`, through the reverse proxy of the service. Media over UDP to the media port of the server.

**App: configuration files.** The app reads two files (REQ-024). Section 8.1 gives the keys.

| File | Place | Access |
| --- | --- | --- |
| Default values | `defaults.json` in the assets of the APK | Read |
| Local values | `config.json` in the folder of the app for external files: `/sdcard/Android/data/io.github.npstash.gustav.voicecode/files/` | Read at the start of the app, when the app comes onto the screen and before each login, also a login of a rejoin. The view Settings writes it. The owner puts it there with adb. |

- The app writes the local file as a temporary file, then replaces it. It removes each key whose value is the default. It keeps a key that the defaults do not have, and a value that is not valid.
- adb can write into that folder on the target device with Android 16 (verified with the debug build, 2026-12-15).
- If Android gives no folder for external files, the local file is in the internal folder `files/` of the app. `run.sh config FILE --internal` puts it there with `run-as` of the debug build (section 9).

**App: Android.** The app gives the launcher activity, the foreground service with its notification, and the permissions in section 9. No data of the app leaves the device with the backup or the device transfer of Android.

**App: Android Auto.** The app gives Android Auto the car view (REQ-037). The module `car_projection` has this interface, with the Gustav Android Auto SDK. A build without the car view does not have it.

| Operation | Description |
| --- | --- |
| Discovery | The manifest has the application meta-data `com.google.android.gms.car.application` with an XML descriptor. The descriptor names the uses `service` and `projection`. Android Auto then has the app in its launcher. |
| Bind | Android Auto binds to the exported car service, from its own app. The service has the action `android.intent.action.MAIN` with the categories `com.google.android.gms.car.category.CATEGORY_PROJECTION` and `CATEGORY_PROJECTION_OEM`. The bind starts the process of the app if it does not run. It starts no activity: the app does not come to the front on the phone. The service does not check which app binds to it. |
| Check of Android Auto | The app loads code of the Android Auto app that is on the phone. Before the load, it verifies the signing certificate of that app. It trusts the first release certificate of Android Auto, as the current signer or as a part of the proven signing history. If the check fails, the app loads no code and shows no car view. |
| Car screen | The app draws the car view in its own process, on the area that Android Auto gives it. Android Auto gives the touches of the user and the state of the screen. The car view is visible from the state started until the screen stops, the screen ends or the car service ends. |
| Return to the front | Android Auto shows its own view of a call when the call of the app starts (REQ-010). If the car view was in front then, the app asks Android Auto to start the car screen of the car service again. Android Auto can ignore the request: the app asks one more time, then stops. |

- The app needs no lock of the phone for this interface (REQ-031). Section 6.2.3 gives the rules.
- The audio of the app does not use Android Auto: it uses the audio devices of the phone (section 5.1.5).
- The manifest entries of this interface are in section 9.2.

### 6.2 Component interfaces

#### 6.2.1 Ports of core

| Port | Interface | Implemented by |
| --- | --- | --- |
| `ServiceLink` | Log in at an address with a timeout; join the room with a `LoginResult`, with no audio; start the audio: the audio mode for calls, the device selection, and the microphone of the room, published and muted; set the voice of the user on or off: off ends the audio and keeps the room, and a start of the audio then only publishes the muted microphone; leave the room, which keeps the audio for a maximum of AUDIO_KEEP_MAX (60 s); stop the audio; mute the microphone; call an RPC method with a JSON payload; events: reconnecting, reconnected, disconnected with a reason, a text stream item of the topic `voice_code.content`, the service left the room, the service joined the room, a track of the service | login client and room link of `transport` |
| `AudioDevices` | The list of the audio devices with the device in use, the Bluetooth device that waits for its voice link and the choice of the user, and its changes; each device that the phone offers now; if the audio mode for calls is on; select a device, also the one of the choice, which asks for its voice link again; select the automatic order; select the microphone; set the devices that the app must not use (section 5.1.5) | audio devices of `transport` |
| `SoundMeter` | The latest level of the microphone: 16 bands; the latest strength of the speech of the service; silence when no sound came for 200 ms; one item for each start of the sound of the service after a silence, with its time of `Clock` | sound meter of `transport` |
| `VoiceGate` | Open or closed for the audio of the microphone, and its changes | call gate of `transport` |
| `NetworkWatch` | One item each time the network of the phone returns or changes | network watch of `transport` |
| `ConfigStore` | Read the default values; read the local file, with the answer: its text, that it does not exist, or the reason why the app cannot read it; write the local file in one step, with the answer: the reason if it is not written; read and write the list of the audio devices | config files of `transport` |
| `ForegroundControl` | Start the foreground service, with the answer if the system refused it; end it; update the notification; set and end the idle state, in which the wake lock is released and the notification says that the app waits | foreground service of `app` |
| `Permissions` | Ask for the permissions that a connect needs, and give the answers | permissions of `app` |
| `Clock` | The elapsed time that a change of the date does not change, and a wait | `app`; tests give a fake |
| `AppLog` | Write a line into the log of the app, with one of three operations: debug, info and warning. `run.sh logcat` prints the log (section 9) | `app`, into the logcat with the tag `VoiceCode`. It writes the info lines and the warning lines also into the file `log.txt` in the folder of the app for external files. The file has a maximum size: the file `log.1.txt` holds the lines before it. The lines have no password |
| `DeviceLock` | If the phone has a lock; ask the user for the lock and give unlocked, or failed with the reason. The request waits until the screen of the app can show the prompt | access of the phone of `app` |
| `DisconnectAlert` | Play the disconnect sound with the media volume; show the notification of an end with its reason | access of the phone of `app` |
| `AppExit` | Close the screen of the app; or end the app with its service and its process | access of the phone of `app` |

- The login and the join give their result as the answer of the call. A join that fails leaves the room.
- The system can refuse the foreground service, at its start or later: the session then goes to `Failed` with the reason. The activity is not needed for it.
- The wait for the answer of the permissions dialog is in the permissions part of `app`, not in the activity: a new activity gives the result of a dialog that the activity before it started.
- The session keeps LOGIN_TIMEOUT (10 s) for the login itself. The login client uses the same time for the connect and for the answer.

The voice off and on with headphones in use (KF-07):

- The headphones do not take the link: the app asks one more time, then uses the next device and marks the headphones with "no voice link". A tap on them asks again.
- The user moves the headphones with the voice on, e.g. from a host that gives the button: the link ends, and the app leaves the headphones alone in the same way.

A call with headphones in use (KF-08):

- An ask that does not open the link gives the next asks of CALL_RESTORE_WAITS. After the last one, the app leaves the headphones alone.
- A call of another app shows as a loss of the audio focus for a time or as a recording of another app, in place of the audio mode. The steps are the same.
- With the voice off, the hold is active already: the call sends nothing. During the call the voice cannot go on.

A rejoin with headphones in use (KF-09):

- The report of the end of the old voice link can come after the new start of the audio. In the settle time it does not give the device up (section 5.1.5).
- Android closes the voice link while the app has no room: the app selects no other device, and the next room asks for the link again.
- A microphone that is not published leaves the audio as it was: off, or kept with its running time limit.

The unlock and the end of a connection by the app (KF-10):

- A login that fails, a block, a second device and an end of the foreground service by the system also give the alert (REQ-035). Disconnect of the user gives none.
- Only one prompt shows at a time: a second request waits for the first one, and a valid unlock then approves it.
- The renewal after UNLOCK_RENEW_TIME (12 h) waits while the app is invisible or not connected. A prompt that shows when the app goes to the background ends, and the app asks again when it comes to the front.
- Each time limit stops while its condition does not hold, and starts again from zero.

The states of the audio of the call (KF-06):

- `Kept`: the audio mode, the device and the voice link stay. The app plays silence and records nothing.
- `VoiceOff`: no audio mode, no device and no voice link. The app sees only if a call is active.
- When the app wants another device, the states start again for the new device. With a device that is no Bluetooth device, the app has no voice link.

The states of the voice link of the Bluetooth device that the app wants (KF-06):

| State | Device in use | Mark in the list |
| --- | --- | --- |
| `Asked` | The next device that is not a Bluetooth device, until the route shows the Bluetooth device | — |
| `InUse` | The Bluetooth device | — |
| `Waiting`, `LeftAlone` | The next device of the automatic order that is not a Bluetooth device | "no voice link" |
| `NextRoom` | No selection goes out until the next room | — |
| `InCall` | The app selects no device | "no voice link" if the device was left alone before |

#### 6.2.2 Views: state and actions

Each view has one state type and one action type in `core`. The state is immutable. A new state replaces the old one. The action is a sealed type.

**Conversation** (UI-01, REQ-017, REQ-019):

| State field | Content |
| --- | --- |
| `connection` | `Disconnected`, `Connecting`, `Connected`, `Reconnecting`, `Replaced` or `Failed` |
| `connectionMessage` | The reason of `Failed`, `Replaced` or `Reconnecting`, the time until the end of a block, or in `Connected` the functions that are off without a permission; else null. While the app makes no timed try: "No connection. The app waits for the network." |
| `micOn`, `voiceOn` | The settings of the user for the microphone and for the voice, from the session. The field `muted` of the item `state` does not change them. The icon of each button shows the setting (REQ-007) |
| `callActive` | A call of the phone or of another app has the audio |
| `notice` | The note of the app for the lines of the work: "Voice off: no reply for N min" after REQ-032, until the voice goes on or the connection ends; else null. The view shows it after `connectionMessage` |
| `micActive`, `voiceActive` | The facts, made from the other fields. `voiceActive`: the state is `Connected`, the voice is on and no call is active. `micActive`: also the microphone is on. The colour of each button shows the fact |
| `canSetMic`, `canSetVoice` | The button can be used: in `Connecting`, `Connected` and `Reconnecting`. `canSetVoice` is false during a call with the voice off |
| `shownPhase` | The phase of the state line. While `micActive` is false, it is null in place of `Listening` (REQ-019) |
| `conversationState` | `Listening`, `Transcribing`, `Working`, `Speaking`, `Unknown` for a phase that the app does not know (shown as "Other state"), or null without content; it stays in the state `Reconnecting` |
| `agent`, `agentState` | The current agent and its state |
| `agentChat` | The title and the workspace of the current agent chat, or null |
| `status` | The latest status of the agent, or null |
| `entries` | The conversation entries: ID, kind, text, original text, language, the kind of a notice, the agent, time, a mark for the history. For a typed command of this connection its `request`, its delivery result (sending, waits, accepted or failed, with the reason; a result that the app does not know is waits) and a mark for an entry that the service did not send yet. The view shows a caption only for waits and for failed with its reason. An entry of the history looks as a new entry. A reply and a notice can be copied; with an ID, they can be spoken again (REQ-028) |
| `historyLoading` | The entries of the history come and `history_end` did not come yet |
| `replay` | The ID of the entry whose replay plays or waits, or null |
| `replayFailure` | The ID of the entry whose replay the service refused, and the reason; or null |
| `canReplay` | Equal to `voiceActive` |
| `tone`, `soundSource` | Made from the other fields: the colour of the background and the sound that moves it (REQ-029) |
| `canSend` | A typed command can go out now |
| `load` | The load of the content: the load of the last change `Connected` |
| `speech` | The speech of a reply, a notice or a replay whose words the view highlights: the ID of its entry, the word times that came, and the time of its first sound; or null (REQ-042). The first `speech_timing` of an entry starts it. The time comes one time: from the newest start of the sound of the service in SOUND_EARLY_MAX (1 s) before it, else from the first start after it. A start of the sound while another speech plays with the phase Speaking belongs to that speech. Words of another entry, or words that start at or before the start of the last known word, start a new speech, e.g. a replay. The end of the phase Speaking removes the speech; an entry with another ID removes a speech that has no time yet |

| Action | Effect |
| --- | --- |
| `Connect` | REQ-001; while the app waits for the next login, the login comes at once (REQ-004) |
| `ConnectWithoutUnlock` | As `Connect`, with no request for the lock. The car view sends it in place of `Connect` (section 6.2.3, REQ-031) |
| `Disconnect` | REQ-002 |
| `SetMic(on)` | REQ-007 |
| `SendTyped(text)` | REQ-018 |
| `SetVoice(on)` | REQ-007. The notification sends the same action |
| `Replay(entryId)` | REQ-028: starts the replay, or stops it if the entry is the one in `replay` |

**Commands** (UI-02):

| State field | Content |
| --- | --- |
| `available` | The app is connected |
| `commands` | The commands of the catalog: ID, number, title |
| `output` | The output of the last command: the command, its lines, its choices with their labels, current values, notes and inputs; or null |
| `load` | The load of the content: the load of the last change `Connected` |
| `running` | The `request` of a command that waits for its output, or null |
| `error` | The message of the service for a call that it refused, or null |

| Action | Effect |
| --- | --- |
| `Run(commandId)` | REQ-021 |
| `Choose(number, value)` | REQ-021; `value` is null for a choice without input |
| `Back` | The choice `0` |

**Audio devices** (the lists in the view Conversation, UI-01, and in the view Settings, UI-04):

| State field | Content |
| --- | --- |
| `available` | The audio mode for calls is on: the user can select a device |
| `devices` | The output devices in the order of the list: the Bluetooth devices, the hearing aids, the wired headset, the speaker. Each one with its ID, name, kind, selected (the call uses it now) and waiting (the app wants it and it has no voice link). The earpiece is not in the list. While the voice is off: the devices from before, with no mark |
| `input` | The choice of the microphone: Automatic or the phone. `ownMicrophone`: the device in use that brings its own microphone, made from the other fields |
| `known` | Each output device that the app saw, with its kind, if the app can use it, and if it is connected now |
| `selectedByUser` | The ID of the device that the user selected, or null: the automatic order is on (`automatic`) |

| Action | Effect |
| --- | --- |
| `Select(deviceId)` | REQ-010; also for the device of the choice, so that the app asks for its link again |
| `Automatic` | REQ-010 |
| `SelectInput(input)` | REQ-010 |
| `SetEnabled(deviceId, enabled)` | REQ-010; not for the speaker |
| `Remove(deviceId)` | REQ-010; only for a device that is not connected |

**Settings** (the view App settings, UI-04):

| State field | Content |
| --- | --- |
| `values` | Each key of section 8.1: its effective value, and `default` or `local`. The password only as set or not set |
| `errors` | The reason of each value that is not valid, of a local file that is not valid or that the app cannot read ("The local file cannot be read: " and the reason), of a value that the app did not write ("The local file cannot be written: " and the reason), and of each missing value that a connect needs |
| `pendingConnect` | A change waits for the next login. The view shows "Applies at the next login, also at an automatic one" until the next Connect of the user. A change of a key that applies at once does not wait (REQ-025) |
| `background` | BACKGROUND (`flames`) |
| `highlightReach` | HIGHLIGHT_REACH (8 letters) |

| Action | Effect |
| --- | --- |
| `Set(key, value)` | REQ-025. If the app cannot read or write the local file: the reason at the key, and the file stays (REQ-026) |
| `Reset(key)` | Removes the key from the local file: the default applies. An error of the file: as `Set` |

**User settings** (UI-05):

| State field | Content |
| --- | --- |
| `available` | The app is connected: a change is possible |
| `settings` | The user settings of the last answer: name, title, kind (`choice` or `text`), value, default, if the default applies, and the permitted values with their titles |
| `running` | A request waits for its answer |
| `error` | The reason of a refused request, with the name of the setting, or null |
| `password` | The change of the password: `Idle`, `Running`, `Changed`, or `Refused` with the reason |
| `load` | The load of the content: the load of the last change `Connected` |

| Action | Effect |
| --- | --- |
| `Refresh` | REQ-038: reads the user settings. The view sends it when it opens during a connection |
| `Set(name, value)` | REQ-038; `value` is null for the default of the service |
| `ChangePassword(current, new, repeated)` | REQ-039 |
| `PasswordSeen` | Removes the result of the last change of the password |

**Navigation:**

| State field | Content |
| --- | --- |
| `view` | The view that the app shows: `Conversation`, `Commands`, `Settings` or `UserSettings` |

| Action | Effect |
| --- | --- |
| `Open(view)` | Shows the view |
| `Back` | Shows the view Conversation |
| `Quit` | REQ-041 |

- A Connect with a missing value opens the view Settings, with the reason at its key (REQ-001).
- The new states of the view logics go to the activity. It gives them to `AppUi`.
- The view Conversation takes CHAT_ENTRIES_MAX only at a Connect of the user.

#### 6.2.3 Source of the car view

The module `app` gives the car view one source. The car view uses `core` only through it.

| Item of the source | Content |
| --- | --- |
| States | The states of Conversation, of Settings and of the audio devices (section 6.2.2) |
| Sound | The function that gives the latest sound, for the background (REQ-029) |
| Clock | The function that gives the time of `Clock`, for the highlight of the spoken words (REQ-042) |
| Actions | The action functions of Conversation and of the audio devices |
| Visible | The car view calls it with true when it is on the car screen, and with false when it goes away. It goes to the access of `core` |
| Call starts | One item each time the call of the app becomes active (section 5.1.5). The car view uses it for the return to the front (section 6.1) |
| Log | The port `AppLog` |

The unlock (REQ-031, KF-11):

- No action of the source asks for the lock. The car view sends `ConnectWithoutUnlock` in place of `Connect`. Each other action is the same as on the phone.
- The session starts the foreground service at this Connect as section 5.1.6 says.
- An action of the car view is no unlock: it does not start UNLOCK_VALID_TIME (30 min) and UNLOCK_RENEW_TIME (12 h).
- After `ConnectWithoutUnlock` starts a connection, the access asks for the lock one time, when the phone screen comes to the front during this connection. A phone without a lock, or an unlock of the last UNLOCK_VALID_TIME (30 min), approves the connection with no prompt. After the approval, the connection is as one that started on the phone.
- A failed unlock ends the connection and closes the screen, as KF-10 shows.
- The first start of the phone screen in the process asks for the lock, also during such a connection: the user gets one prompt.
- The value Visible of the car view does not change the visibility of the app: only the phone screen counts for the renewal after UNLOCK_RENEW_TIME (12 h) and for the background (REQ-034).

The time limits (REQ-032 to REQ-034, KF-11):

- Each time runs as without the car view, with the values of the configuration. The car view does not stop a time and does not start it again.
- A time that ends while Visible is true has no effect. The access holds the effect, and applies it when Visible goes to false.
- A held effect goes away when its time starts again from zero or stops, e.g. after a new conversation entry or when the voice goes on.
- The time of REQ-033 runs only while the setting of the voice is off. While the access holds the voice off of REQ-032, the voice is on and this time does not run.
- The access applies the held effects of one moment in one order: the voice off first, then one stop of the session. The reason of the stop is the reason of the limit whose time ended first; of two equal times, the reason of the voice off. The stop gives one disconnect alert (REQ-035).

## 7. Key flows

### KF-01 — Connect and first load

- **Story, requirements or operations:** REQ-001, REQ-003

Login and join:

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as screens
    participant VL as view logic
    participant SES as session
    participant CFG as configuration
    participant CFS as config files
    participant DF as Default values
    participant CF as config.json
    participant PER as permissions
    participant FGS as foreground service
    participant TR as room link
    participant CA as Reverse proxy
    participant LK as LiveKit server
    U->>UI: Connect
    UI->>VL: action Connect
    VL->>SES: connect
    SES->>CFG: read the effective configuration
    CFG->>CFS: read the two files, through ConfigStore
    CFS->>DF: read defaults.json
    CFS->>CF: read config.json
    CFG-->>SES: the values, stop if a value is missing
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
    participant SES as session
    participant TR as room link
    participant LK as LiveKit server
    participant VC as Voice Code
    SES->>TR: RPC voice_code.hello (protocol 1, the version of the app), through ServiceLink
    TR->>LK: RPC voice_code.hello
    LK->>VC: Hello
    VC-->>LK: Welcome
    LK-->>TR: Welcome
    TR-->>SES: Welcome
    SES->>TR: start the audio, through ServiceLink
    TR->>TR: call mode and device selection on, make the track microphone, off
    TR->>LK: publish the track microphone, muted, UDP
    TR-->>SES: started
    SES->>VL: connection state Connected
    SES->>TR: unmute the microphone, if the switch is on and the voice gate is open
    VC->>LK: text streams: catalog, state, entries, history_end
    LK->>TR: text streams of the topic voice_code.content
    TR->>SES: items, through the events of ServiceLink
    SES->>SES: parse, check seq
    SES->>VL: each item, in order
```

### KF-02 — Spoken command

- **Story, requirements or operations:** S-01

```mermaid
sequenceDiagram
    actor U as App user
    participant DEV as Audio devices
    participant TR as room link
    participant LK as LiveKit server
    participant SES as session
    participant VL as view logic
    U->>DEV: speaks
    DEV->>TR: microphone audio, call mode
    TR->>LK: audio of the track microphone, UDP
    LK->>TR: content items of Voice Code: entry spoken, state Working
    TR->>SES: items of the topic voice_code.content
    SES->>VL: each item, in order
    LK->>TR: content items of Voice Code: entry reply, state Speaking
    LK->>TR: audio of the track speech of Voice Code, UDP
    TR->>DEV: speech of the service, call mode
```

### KF-03 — Network change and rejoin

- **Story, requirements or operations:** REQ-004

```mermaid
sequenceDiagram
    participant NET as Android
    participant NWW as network watch
    participant TR as room link
    participant SES as session
    participant CA as Reverse proxy
    participant LK as LiveKit server
    NET->>TR: Wi-Fi to mobile network, seen by the LiveKit SDK
    TR->>SES: reconnecting
    SES->>SES: state Reconnecting, the change goes to the view logics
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
            NET->>NWW: the network returns or changes
            NWW->>SES: a change of the network: no wait, through NetworkWatch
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

### KF-05 — Change of a setting

- **Story, requirements or operations:** REQ-025

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as screens
    participant VL as view logic
    participant CFG as configuration
    participant CS as config files
    participant CF as config.json
    U->>UI: new value of a key
    UI->>VL: action Set(key, value)
    VL->>CFG: check the value
    alt valid
        CFG->>CS: write the local values, through ConfigStore
        CS->>CF: write a temporary file, then replace the file
        VL-->>UI: state with the value, local, pendingConnect
    else not valid
        VL-->>UI: state with the reason, old value
    end
```

### KF-06 — The audio of the call: states and transitions

- **Story, requirements or operations:** REQ-007, REQ-010

The audio of the call is off, on, kept without a room, or off by the user (section 5.1.5, section 5.1.6, section 6.2.1):

```mermaid
stateDiagram-v2
    [*] --> Off
    Off --> On: the session starts the audio
    On --> Kept: the app left the room
    Kept --> On: the next room starts the audio
    Kept --> Off: no room in AUDIO_KEEP_MAX
    On --> Off: the connection ended for good
    Kept --> Off: the connection ended for good
    Off --> VoiceOff: the user switches the voice off
    On --> VoiceOff: the user switches the voice off
    Kept --> VoiceOff: the user switches the voice off
    VoiceOff --> On: the user switches the voice on
    VoiceOff --> Off: the connection ended for good
```

The voice link of the Bluetooth device that the app wants, while the audio is on or kept:

```mermaid
stateDiagram-v2
    [*] --> Asked: the app wants a Bluetooth device
    Asked --> InUse: the route shows the device
    Asked --> Waiting: the link did not open, an ask is left
    Asked --> LeftAlone: the link did not open, no ask is left
    Waiting --> Asked: the wait ended and no earlier link is open
    InUse --> Waiting: the link ended in the settle time
    InUse --> LeftAlone: the link ended later
    InUse --> NextRoom: the link ended without a room
    Asked --> NextRoom: no ask is left, without a room
    NextRoom --> Waiting: the next room starts the audio
    LeftAlone --> Asked: a tap of the user, or a new connection of the device
    LeftAlone --> InUse: the route shows the device
    InUse --> InCall: a call starts
    Asked --> InCall: a call starts
    Waiting --> InCall: a call starts
    LeftAlone --> InCall: a call starts
    InCall --> InUse: the call ended, the route shows the device
    InCall --> Waiting: the call ended, the device was in use before
    InCall --> LeftAlone: the call ended, the device was left alone before
```

### KF-07 — The user moves the headphones to another host and back

- **Story, requirements or operations:** REQ-007, REQ-010

The headphones are in use. Android gives no event of the button of the headphones while the voice link is open (section 5.1.5). Thus the user switches the voice off first.

```mermaid
sequenceDiagram
    actor U as App user
    participant UI as screens
    participant SES as session
    participant ROOM as room link
    participant AUD as audio devices
    participant SYS as Android
    participant LK as LiveKit server
    U->>UI: Voice, off
    UI->>SES: SetVoice(off), through the view logic
    SES->>ROOM: mute the microphone
    SES->>ROOM: attribute voice_code.hold true
    ROOM->>LK: participant attributes, for Voice Code
    SES->>ROOM: voice off
    ROOM->>AUD: voice off
    AUD->>SYS: stop the device switch: the mode, the focus and the voice link end
    U->>SYS: button of the headphones: to the other host, later back
    LK-->>ROOM: texts of the replies of Voice Code, as content items
    U->>UI: Voice, on
    UI->>SES: SetVoice(on), through the view logic
    SES->>ROOM: voice on
    ROOM->>AUD: start
    AUD->>SYS: start the device switch, select the device of the choice
    SYS-->>AUD: the route is the headphones
    SES->>ROOM: unmute the microphone, if its setting is on
    SES->>ROOM: attribute voice_code.hold false
    ROOM->>LK: participant attributes, for Voice Code
```

### KF-08 — A phone call

- **Story, requirements or operations:** REQ-010

The headphones are in use.

```mermaid
sequenceDiagram
    participant SYS as Android
    participant AUD as audio devices
    participant AOG as call gate
    participant SES as session
    participant ROOM as room link
    participant LK as LiveKit server
    SYS-->>AUD: audio mode ringtone or in call
    AUD->>AOG: closed
    AOG-->>SES: closed, through VoiceGate
    SES->>ROOM: mute the microphone
    SES->>ROOM: attribute voice_code.hold true
    ROOM->>LK: participant attributes, for Voice Code
    AOG-->>ROOM: closed: mute the playback of the SDK
    SYS-->>AUD: the call takes the voice link
    SYS-->>AUD: audio mode normal
    AUD->>AOG: open
    AOG-->>SES: open, through VoiceGate
    SES->>ROOM: unmute the microphone, if its setting is on
    SES->>ROOM: attribute voice_code.hold false
    ROOM->>LK: participant attributes, for Voice Code
    AOG-->>ROOM: open: play the track speech again
    opt the call closed the voice link
        AUD->>SYS: select the speaker, then the headphones after 1 s
        SYS-->>AUD: the route is the headphones
    end
```

### KF-09 — A lost connection with a rejoin

- **Story, requirements or operations:** REQ-004

The headphones are in use, and the voice is on.

```mermaid
sequenceDiagram
    participant LK as LiveKit server
    participant SES as session
    participant ROOM as room link
    participant AUD as audio devices
    participant SYS as Android
    ROOM->>SES: disconnected
    SES->>ROOM: leave, through ServiceLink
    ROOM->>AUD: the room ended
    AUD->>SYS: play silence for voice communication
    loop tries of the session (KF-03)
        SES->>ROOM: login, join, Hello
        ROOM->>LK: join, RPC voice_code.hello
    end
    alt Welcome in AUDIO_KEEP_MAX
        SES->>ROOM: start the audio, through ServiceLink
        ROOM->>LK: publish the track microphone, muted
        ROOM->>AUD: start
        AUD->>SYS: stop the silence
    else no Welcome in AUDIO_KEEP_MAX
        AUD->>SYS: stop the silence and the device switch: the mode, the device and the voice link end
        SES->>ROOM: start the audio, after a later Welcome
        ROOM->>AUD: start
        AUD->>SYS: start the device switch
        ROOM->>LK: publish the track microphone, muted
        SYS-->>AUD: devices with the headphones
        AUD->>SYS: ask for the voice link
        SYS-->>AUD: the route is the headphones
    end
```

### KF-10 — Unlock and the end of a connection by the app

- **Story, requirements or operations:** REQ-031, REQ-033, REQ-034, REQ-035

```mermaid
sequenceDiagram
    actor U as App user
    participant VL as view logic
    participant ACC as access
    participant PAC as access of the phone
    participant SES as session
    U->>VL: Connect
    VL->>ACC: unlock
    alt the phone has no lock, or the last unlock is younger than UNLOCK_VALID_TIME
        ACC-->>VL: unlocked
    else
        ACC->>PAC: ask for the lock, through DeviceLock
        PAC-->>ACC: unlocked or failed
    end
    alt unlocked
        ACC-->>VL: unlocked
        VL->>SES: connect (KF-01)
    else failed
        ACC->>SES: stop with the reason
        ACC->>PAC: close the screen, through AppExit
    end
    Note over ACC,SES: later: a time limit ends (REQ-033, REQ-034)
    ACC->>SES: stop with the reason
    SES-->>ACC: the end without a Disconnect of the user, with the voice and the call before it
    alt the voice was on and no call was active
        ACC->>PAC: the disconnect sound, through DisconnectAlert
    else
        ACC->>PAC: the notification with the reason, through DisconnectAlert
    end
```

### KF-11 — The car view: unlock and time limits

- **Story, requirements or operations:** REQ-037

```mermaid
sequenceDiagram
    actor U as App user
    participant AA as Android Auto
    participant CSV as car service
    participant CSC as car screen
    participant VL as view logic
    participant ACC as access
    participant PAC as access of the phone
    participant SES as session
    U->>AA: selects the app in the launcher of the car
    AA->>CSV: bind
    CSV->>CSV: verifies the signing certificate of Android Auto
    CSV->>CSC: makes the car screen
    CSC-->>AA: the view Conversation
    AA->>CSC: the screen started
    CSC->>ACC: the car view is visible
    U->>AA: touches Connect on the car screen
    AA->>CSC: the touch
    CSC->>VL: ConnectWithoutUnlock
    VL->>SES: connect, with no unlock (KF-01)
    VL->>ACC: the connection started without an unlock
    Note over ACC,SES: a time limit ends (REQ-032 to REQ-034) and the access holds its effect
    opt the phone screen comes to the front
        alt the phone has no lock, or the last unlock is younger than UNLOCK_VALID_TIME
            Note over ACC: the connection is approved with no prompt
        else
            ACC->>PAC: ask for the lock, through DeviceLock
            PAC-->>ACC: unlocked or failed (KF-10)
        end
    end
    AA->>CSC: the screen stopped
    CSC->>ACC: the car view is not visible
    ACC->>SES: the held effects, the voice off, then one stop with the reason
```

### KF-12 — The owner installs the app and puts the local configuration

- **Story, requirements or operations:** REQ-024

```mermaid
sequenceDiagram
    actor O as Owner at the PC
    participant APP as App
    participant CF as config.json
    O->>APP: install the debug build, adb install
    O->>CF: put the file into the folder of the app, adb
    Note over APP: the app starts, or comes onto the screen
    APP->>CF: read the local values
```

## 8. Data model

### 8.1 Configuration files

The default file `defaults.json` holds each key. The local file `config.json` holds only the keys that differ. Both are JSON objects with the same keys.

```json
{
  "service_url": "https://<host name of the login endpoint>",
  "username": "<username>",
  "password": "<password>"
}
```

| Key | Type | Default | Check |
| --- | --- | --- | --- |
| `service_url` | string | empty: SERVICE_URL | An `https://` address with a host and no path |
| `username` | string | empty | A username: 1 to 32 characters of `a-z`, `0-9`, `_` and `-` |
| `password` | string | empty | Not empty for a connect |
| `login_timeout_s` | number | 10: LOGIN_TIMEOUT | 1 to 60 |
| `rejoin_interval_s` | number | 5: REJOIN_INTERVAL | 1 to 300 |
| `chat_entries_max` | integer | 500: CHAT_ENTRIES_MAX | 50 to 5000 |
| `background` | string | `flames`: BACKGROUND | `flames` or `plain` |
| `guard_enabled` | string | `off`: APP_GUARD | `on` or `off` |
| `voice_idle_timeout_min` | integer | 15: VOICE_IDLE_TIMEOUT | 1 to 60 |
| `voice_off_timeout_min` | integer | 15: VOICE_OFF_TIMEOUT | 1 to 60 |
| `background_time_max_min` | integer | 60: BACKGROUND_TIME_MAX | 1 to 240 |
| `highlight_reach_letters` | integer | 8: HIGHLIGHT_REACH | 1 to 30 |

- The local file can exist and not be readable: no permission (e.g. a file that another user of the system put there), an input error, a text that is not UTF-8, or a folder with the name of the file. The config files then give the reason, with the path and the error of the system and nothing of the content. The configuration uses the default values and gives the problem "The local file cannot be read: " with the reason. The app starts; a Connect shows the missing values (REQ-026).
- A key of the local file that the defaults do not have has no effect. No view shows it, and a write keeps it.
- A local file with no content, or with only white space, is as no file: no problem shows, the default values apply, and the view Settings can write it. It has no value that a write can lose.
- While the app cannot read the local file, or the file is not a valid JSON object, it does not write it: a write would replace values that the app does not know, e.g. the password. The view Settings shows the reason at the value with "The value is not written". The user corrects or removes the file with adb. A write goes to a temporary file, which then replaces the local file in one step. If it fails, the temporary file is removed and the local file stays. The view Settings shows the reason at the value.
- `run.sh config FILE` first reads `adb get-state` and stops if no device is ready; the message of adb with the cause stays visible (no adb program, no device, more than one device). It writes the file as the user of the app (`run-as`) into a temporary file `config.json.new` in the folder of the target, compares its size, and moves it onto `config.json`: a transfer that fails leaves the file from before and no empty file, and the message names the folder. Then it reads the file as the app, and stops with an error if the app cannot read it. If `run-as` is not possible (the app is not installed, or it is not the debug build), the command says so, pushes the file as the shell user in the same two steps, and tells the user to look at the view Settings. Not tested on a device.
- The view Settings shows only if a password is set. No log gets the password or the token (REQ-027). The text form of each object with a password or a token leaves it out, also the action of the view Settings that sets a value.
- The password is plain text in `config.json`. The follow-up is [#1](https://github.com/npstash/gustav_voice_code_android/issues/1).
- The defaults file names no host and no user.

- The file `devices.json` in the same folder holds the output devices that the app saw: ID, name, kind, and if the app can use it. With a file that is not valid, the list starts empty.

### 8.2 View states

The states and the actions of the views are in section 6.2.2. The view logics keep outside them only the calls that have no result yet, the last request of a command, and CHAT_ENTRIES_MAX. A new connection starts each state again, except Settings and the navigation. The user settings stay in their state during a reconnect. The list of the devices stays while the voice is off, and starts again when the audio goes off for another reason: the choice of the user is lost then.

### 8.3 Content items as received

- The content items are JSON objects. The room protocol of gustav_voice_code gives their schemas. Each text stream holds one item.
- The model of `core` has one Kotlin type for each item type: `state`, `entry`, `speech_timing`, `history_end`, `delivery`, `catalog`, `command_output`, `settings` and `password`. An unknown field is ignored. A value of a field that the app does not know gives the value `unknown`. An item of an unknown type and an item that does not agree with its schema are dropped.
- Each item of the service has the field `load` (section 5.1.2). An item without it is not valid.
- The model reads the spoken text and the spoken words of an `entry`, and the item `speech_timing` with the words of one sentence of a reply, a notice or a replay. An `entry` without these fields is valid. Each word has its place in the spoken text and in the text of the entry, in Unicode code points, and its times: a word without one of these fields is not valid. The view Conversation highlights the words of `speech_timing` (REQ-042). No view uses the words of an `entry`.
- The session gives each change of the connection state to the view logics Conversation, Commands and User settings. A change is not a content item: it has no `seq`. It has these fields:

| Field | Type | Content |
| --- | --- | --- |
| `load` | integer | The load of the last `Welcome`; `0` without one, and again `0` when the connection is lost, the service leaves or the session ends |
| `connection` | string | `Disconnected`, `Connecting`, `Connected`, `Reconnecting`, `Replaced` or `Failed` |
| `message` | string? | The reason of `Failed`, `Replaced` or `Reconnecting`; in `Connected` the functions that are off without a permission |
| `username` | string? | From `Welcome`: the username |

## 9. Deployment

- The app runs on the target device: a phone of the user. The owner builds the debug build on a PC and installs it with adb.
- `run.sh` of the repository installs the build tools and uses them (DC-04).
- The phone is attached to a Windows PC. adb is `adb.exe` of Windows, also from WSL.

| Command | Use |
| --- | --- |
| `run.sh setup` | Downloads the JDK and the Android command-line tools into `.local_assets/toolchain/`, with a SHA-256 check. Installs the platform, the build tools and the platform tools with `sdkmanager`. It does not accept a licence: it copies the accepted licence files from the folder ANDROID_LICENSES_DIR. Each other command that builds runs it first. |
| `run.sh test` | The static analysis, the tests on the JVM, the checks of the module dependencies, the check of a second UI module, and the type check, the tests and the check of the design tool. It measures the line coverage of the tests and writes the reports into `.local_assets/coverage/`: the modules of the app in `html/` and `coverage.xml`, the design tool in `design/`, and the two runs together in `summary.txt`: the project, each folder and each file. CI runs it. |
| `run.sh lint` | The static analysis only. |
| `run.sh build` | Runs `run.sh design-import`, then the debug build with the Gradle wrapper: `.local_assets/build/app/outputs/apk/debug/app-debug.apk`. |
| `run.sh design-import` | Reads `figma/design.fig` and writes `theme/tokens.json` (section 9.3). A stop gives the list of all missing layers. It makes the Python runtime of the design tool in `.local_assets/design/`. |
| `run.sh design-seed SOURCE` | Writes a new `figma/design.fig` with the pages, the components and the screens of the app. SOURCE is an earlier Figma file of the app. |
| `run.sh release --vault NAME --system NAME` | Makes the APK of a release in `.local_assets/release/`, signed with the release key from the vault. It stops if the work tree has changes that are not in a commit, or if the library file of the Gustav Android Auto SDK is missing or is not the version of the commit: a release has the car view. On a branch that is not `main`, the version is `<x.y.z>-<branch>-<commit>`. It publishes nothing. |
| `run.sh install` | `adb install -r` of the debug build. |
| `run.sh grant` | Gives the app the permissions to record audio, to show notifications and to connect to Bluetooth devices, with adb. |
| `run.sh start`, `run.sh stop` | Starts the launcher activity. Stops the app. |
| `run.sh config FILE` | Puts FILE as `config.json` into the folder of the app with `run-as`, or with `adb push` if `run-as` is not possible (section 8.1). With `--internal`, it uses the internal folder `files/` and only `run-as`. |
| `run.sh config-show` | Prints `config.json` of the device, without the password. |
| `run.sh logcat [SECONDS]` | Prints the logcat lines of the process of the app: the lines until now; with SECONDS, these lines and then the new lines of the time. |
| `run.sh gradle ARGS` | Runs the Gradle wrapper with the toolchain of the project. |
| `run.sh screenshot NAME` | Saves a screenshot of the device as `.local_assets/device/NAME.png`. |
| `run.sh phone COMMAND` | Operates the app on the device for the manual tests: reads and taps its views, sets the buttons for the microphone and the voice, shows the recordings and the audio mode, and turns Wi-Fi or the network off for a time. `run.sh phone` prints the commands. |
| `run.sh roundtrip --vault NAME --system NAME ROOM URL [--clicks N] [--verbose]` | Runs the measuring program of the audio round trip, `tests/roundtrip/roundtrip.py` (QAS-001). It makes a Python runtime in `.local_assets/roundtrip/` from the pinned `tests/roundtrip/requirements.txt`. ROOM is the room of the test user, URL is the `wss://` address of the LiveKit server. The key and the secret of the LiveKit server come from the credential store of maya-creds: the system NAME of the vault NAME, secrets `api_key` and `api_secret`. Thus the program runs below the folder that holds the vault. |

- `run.sh` reads the variables ADB (the adb program), ANDROID_SERIAL (the device) and ANDROID_LICENSES_DIR from the environment, or from the file `.local_assets/local.env`.
- The build output, the Gradle home, the home of the Android tools and the temporary files are in `.local_assets/`.
- On a GitHub runner, `run.sh` uses the JDK 17 and the Android SDK of the runner.
- The car view is in the build only when the library file of the Gustav Android Auto SDK is at `.local_assets/aauto/gustav-aauto-sdk.aar`, and the UI module is `ui`. The repository does not have the file. Without it, the build has no module `car_projection`, and the app has no car view.
- A release of a branch is a pre-release on GitHub with the tag `gustav_voice_code_android-v<x.y.z>-<branch>-<commit>`. The workflow `remove-branch-releases.yml` can remove all of them, with their tags, when a new minor or major version is released. It is disabled.

Test phases of `run.sh test`:

| Phase | Gradle task | Folder |
| --- | --- | --- |
| Static analysis | `staticAnalysis` | each module. The checks of the sources (`SourceRulesTest` in `tests/core/`) run with the unit tests. `run.sh test` also runs mypy in strict mode on `tests/roundtrip/`, on `utils/sign_apk.py`, on `utils/coverage_summary.py`, on `design/src/` and on `tests/design/` |
| Unit tests and component tests | `unitTests` | `tests/core/`, `tests/transport/`, `tests/background/`, `tests/ui/`. `run.sh test` also runs the tests of the design tool in `tests/design/` with pytest |
| Functional tests | `unitTests` | `tests/core/`, class `FunctionalTest` |
| QAS tests | `moduleChecks`, `secondUiCheck` | `tests/ui_minimal/`, the root build file, the build file of `app` |

- Each phase runs, also after a failure.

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
| Jetpack Compose (BOM 2025.10.01), Material 3, Material icons core | App, `ui`, `theme`, `background` | The UI; the icons that the core set has not are vector paths in `ui` |
| AndroidX Activity Compose 1.11.0 | App, `ui` | The activity with Compose, the back button |
| Multiplatform Markdown Renderer `com.mikepenz:multiplatform-markdown-renderer-m3` 0.38.1, JetBrains Markdown `org.jetbrains:markdown` 0.7.3 | `ui` | The text of a reply and of a notice as Markdown; the text without the marks for Copy (REQ-017, REQ-028) |
| Gustav Android Auto SDK 0.2.0, as a library file (section 9) | App, `car_projection` | The interface to Android Auto: the car service, the car screen, the start of a car screen and the check of the signing certificate. The build uses no other library for this interface |
| kotlinx.coroutines 1.10.2 | App, `core` | Flows and coroutines |
| kotlinx.serialization 1.9.0 | App, `core` | JSON of the items and of the configuration |
| JUnit 4.13.2, kotlin-test, kotlinx-coroutines-test | `core`, `transport`, `ui` | Tests on the JVM |
| AndroidX Test JUnit 1.3.0 | `ui` | The runner of the tests that draw the views |
| Kover 0.9.11 | each module of the app | The line coverage of the tests on the JVM |
| Robolectric 4.16 with its Android runtime `android-all-instrumented`, Roborazzi 1.82.0, Compose UI test | `ui` | Tests that draw the views on the JVM. The build resolves the Android runtime as a dependency: a test opens no connection |

- The file `gradle/libs.versions.toml` pins each version.
- The manifest has the permissions `INTERNET`, `ACCESS_NETWORK_STATE`, `RECORD_AUDIO`, `MODIFY_AUDIO_SETTINGS`, `BLUETOOTH_CONNECT`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_PHONE_CALL`, `MANAGE_OWN_CALLS`, `POST_NOTIFICATIONS`, `WAKE_LOCK` and `USE_BIOMETRIC`.
- The manifest removes the permissions `CAMERA` and `FOREGROUND_SERVICE_MEDIA_PROJECTION` and the screen capture service that the LiveKit SDK merges in.
- The app allows only HTTPS and WSS. It has no cleartext traffic.
- The manifest turns off the backup of Android for the app, and its data extraction rules exclude each domain from the cloud backup and from the device transfer: the local file holds the password.
- The foreground service holds a partial wake lock while it runs: the connection continues with the screen off, on battery too (QAS-004). It holds it during the timed tries to join again too: without it the processor sleeps with the screen off, and the next try does not start. It releases it while the app makes no timed try (KF-03).
- The design tool reads and writes the design file with the Python package `zstandard` 0.26.0; mypy 1.20.2 and pytest 9.0.2 check and test it, and pytest-cov 7.0.0 measures the line coverage of its tests. It runs only at the build, not in the app.
- The measuring program of the audio round trip uses the LiveKit Python SDK `livekit` 1.3.0, `livekit-api` 2.0.1 and `numpy` 2.5.4; mypy 1.20.2 checks it.
- The Gradle task `manifestCheck` of `moduleChecks` checks these items in the merged manifest. Of the permissions it checks `RECORD_AUDIO`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_PHONE_CALL`, `MANAGE_OWN_CALLS` and `WAKE_LOCK` by name, and that `CAMERA` is not there.
- In a build with the car view, the manifest has the exported car service of `car_projection`, and the meta-data `com.google.android.gms.car.application` with a descriptor that names the uses `service` and `projection` (section 6.1). It has the package visibility entries that the Gustav Android Auto SDK merges in: the packages `com.google.android.projection.gearhead` and `com.google.android.projection.bumblebee`, and the intent with the action `android.intent.action.MAIN` and the category `android.intent.category.CAR_DOCK`. The car service asks the caller for no permission: the app verifies the signing certificate of the caller (section 6.1). `manifestCheck` does not check these items.
- In a build without the car view, the manifest has the meta-data with an empty descriptor, and no car service.
- `run.sh` checks the SHA-256 of `gradle/wrapper/gradle-wrapper.jar` before each call of Gradle, against the value that Gradle publishes for the version.
- The release key is an RSA key of 4096 bits. The owner keeps it in a vault. An update of the installed app needs the same key.

### 9.3 Design file

The Figma file `figma/design.fig` gives the look of the views: each colour, size, gap, padding, corner, outline and text style. The owner edits it in Figma and saves it with "Save local copy" under the same name. The build reads it. A layer that this list names and the file does not have stops the build with the name of the layer and its use. A layer that the app does not read gives a warning. The sizes are in dp, the text sizes in sp.

A path names a layer from its page. `>` separates two layers. `[name=value]` selects a variant of a component set.

| Page | Layer | The app reads |
| --- | --- | --- |
| Tokens | `color/primary`, `color/onPrimary`, `color/primaryContainer`, `color/onPrimaryContainer`, `color/background`, `color/onBackground`, `color/surface`, `color/onSurface`, `color/surfaceVariant`, `color/onSurfaceVariant`, `color/outline`, `color/error`, `color/onError`, `color/caution`, `color/agentIdle`, `color/agentWorking`, `color/agentStopped`, `color/agentOther` | The fill: the colours of the theme; the colour of the state of the agent: idle, working, stopped, and another state or no connection |
| Tokens | `spacing/xs`, `spacing/s`, `spacing/m`, `spacing/l`, `spacing/xl` | The width |
| Tokens | `radius/s`, `radius/m`, `radius/l` | The corner radius |
| Tokens | `text/titleLarge`, `text/titleMedium`, `text/bodyLarge`, `text/bodyMedium`, `text/bodySmall`, `text/labelLarge`, `text/labelMedium`, `text/labelSmall` | The text size and the font weight: the text styles of the theme |
| Tokens | `opacity/disabled`, `opacity/behindPopup` | The layer opacity of a part that the user cannot use now, and of the content behind an open popup |
| Tokens | `size/dot`, `size/popupMax` | The side of a dot of a circle or of a glow; the largest width of a popup and the largest height of the chats |
| Tokens | `text/carEntry` | The text size of a reply on the screen of a car. Each entry grows by the same factor |
| Tokens | `text/carBubble` | The text size of the text of a bubble on the screen of a car. Only this text grows by the factor of this size to `text/carEntry` |
| Tokens | `highlight/peak` | The fill: the colour of the spoken text at the peak of the highlight. The glow: the colour and the reach of the glow at the peak (REQ-042) |
| Components | `RoundButton[circle=white\|blue\|red\|green]` with `circle`; `circle=white` also with `icon` | A round button: the colour of each circle, from a radial gradient. From `circle=white` also the touch size, the size of the circle, the opaque part in its middle, and the size and the colour of the icon |
| Components | `Popup` | The popups of the chats and of the menu: fill, glow, corners, padding; the width of the menu |
| Components | `DevicePanel` with `title` | A device list: fill, glow, corners, gap, padding, the text style of the title |
| Components | `DeviceItem[chosen=true\|false, inUse=true\|false]` with `label`; `chosen=false, inUse=false` also with `note` | A device in a list: the fill per choice, the colour and the weight of the name per use; the glow of `chosen=true, inUse=false`; height, corners, side padding and text size of `chosen=false, inUse=false`; the text style of the note "no voice link" |
| Components | `ConversationPanel` | The frame of the conversation: fill, glow, corners, gap between entries, padding |
| Components | `Bubble[kind=spoken\|typed\|reply\|notice]` with `body > header` and `body > text` | An entry of each kind: fill, corners, padding, hug or fill width, max width (required for a hug width), the text styles of the header and of the text |
| Components | `EntryActions` with `copy > glyph` | The icons below an entry: direction, gap, colour, the touch size of `copy` and the size of `glyph` |
| Components | `CommandField[state=empty\|text]`; `state=empty` with `placeholder` | The command field: the fill per state; glow, corners, height and padding of `state=text`; the text style of the hint |
| Components | `StatusArea` with `connection` | The text style and the line height in px of the lines above the conversation |
| Components | `WorkStatus` with `work`, `background` and `error` | The lines below the entries: padding, the text style and the line height in px of each line |
| Components | `CloseBar` | The bar with the button Close: fill and padding |
| Components | `Background[tone=green\|lime\|red\|orange\|blue\|gray\|dark]` with `circle` | The fill and the fill of `circle`: the tone of each state and of its animated circle (REQ-029) |
| Components | `Flames` with `flame/edge`, `flame/middle`, `flame/core` and `flame/baseline` | The fill of the edge, the middle and the core of a flame; the line of the flames: the middle of `flame/baseline` as a part of the height of `Flames`, from the bottom, above the bottom and not above the middle |
| Screens | `screen/Conversation > Content`, `screen/ConversationLandscape > Content`, `screen/ConversationCar > Content`, each with `Main` | The view Conversation in portrait, in landscape and in a car: the padding of the view, the gap between `Main` and the buttons, the gap between the parts of `Main` |
| Screens | `screen/Conversation > Content > Main > CommandBar` with `Send` | The gap between the command field and the button Send, and the touch size of Send |
| Screens | `screen/ConversationCar` | The height of the car view on each car screen. A smaller height makes the text and the buttons larger |
| Screens | `screen/ConversationCar > Content > ButtonBar` | The gap between the buttons in a car |
| Screens | `screen/ConversationDevices > Popups` | The place of a popup and the gap between the device lists |

A glow is an outline outside of a layer: its colour is the strongest colour of the glow, and its width is the reach. The app draws a circle and a glow with dots. The screens `screen/ConversationChats` and `screen/ConversationMenu` and the layer `slot/background` show the look; the app reads no value from them. The layer opacity of a `circle` in a button gives the brightness of the dots only in Figma: the app does not read it.

An export of Figma can change the name of an instance to the name of its component, and drop its own size and opacity. Thus the app reads no value from an instance, and `design-seed` writes own layers where a size or an opacity differs from the component.

The layers above use auto layout where the app reads a gap, a padding or a direction. A colour that the app reads is a solid paint, except the circle of a button. The colours of the page Tokens, the tones and the colours of the flames must have one; another part without a fill is transparent. A component set is the Figma form of the states of a part: each state is one variant. The screens show instances of the components with sample texts.

## 10. Open issues

- **DESIGN-OI-01** — [#1](https://github.com/npstash/gustav_voice_code_android/issues/1): The password is plain text in `config.json`.
- **DESIGN-OI-47** — [#42](https://github.com/npstash/gustav_voice_code_android/issues/42): No part finds a connection that carries no data while the SDK gives no event. The app then stays in the state `Connected` and makes no new join (section 6.1, REQ-004).

## 11. Default values

Values are uppercase names. The values of the app are in [SRS.md](SRS.md#default-values), in [QAS.md](QAS.md#default-values) and in this table. The values of the service, e.g. LIVEKIT_IDENTITY (`voice_code.bot`) and TOKEN_TTL (60 s), are in the documents of the project gustav_voice_code.

| Name | Default | Unit | Configuration key | Meaning |
| --- | --- | --- | --- | --- |
| ITEM_ORDER_WAIT | 2 | s | — | Maximum wait for a content item that is missing in the order |
| QUEUE_MAX | 5000 | items | — | Maximum number of items in one queue of the app |
| HELLO_TRIES | 3 | tries | — | Tries of a Hello that gets `bad_request` or the RPC error 1400 |
| HELLO_RETRY_WAIT | 1 | s | — | Wait between two tries of Hello |
| LOAD_START_WAIT | 5 | s | — | Maximum wait for the first content item of a load |
| LOAD_TRIES | 3 | loads | — | Loads in sequence without a first content item, before the app joins again |
| SERVICE_RETURN_WAIT | 5 | s | — | Maximum wait in the room for a service that left it |
| SPEECH_TRACK_WAIT | 2 | s | — | Maximum wait for the track `speech` after the voice goes on, before the hold ends |
| MICROPHONE_RETURN_WAIT | 5 | s | — | Maximum wait in a connected room for the publication of the microphone |
| SEND_RETRY_WAIT | 200 | ms | — | Wait between two tries to send a request while the data channel is not open |
| SEND_WAIT_MAX | 10 | s | — | Maximum time in which the app tries to send a request |
| SDK_RECONNECT_MAX | 90 | s | — | Maximum time of a full reconnect of the SDK with no event after it, before the app joins again |
| LINK_OPEN_WAIT | 5 | s | — | Maximum wait for the voice link of a Bluetooth device after its selection; it starts again one time when the link is open |
| LINK_CLOSE_WAIT | 3 | s | — | Maximum wait for the end of an earlier voice link before a new ask |
| CALL_WINDOW | 3 | s | — | The settle time: the time in which an end of a voice link is not an action of the user (section 5.1.5). Also the maximum time between the end of a voice link and the start of a call in which the call is the cause |
| CALL_RESTORE_WAITS | 1, 3, 6 | s | — | Wait before each new try to open the voice link, after a call and after a time without a room; no try follows the last one |
| RECORDER_OFF_WAIT | 300 | ms | — | Wait before the app stops a recorder of the SDK that runs while the track is off |
