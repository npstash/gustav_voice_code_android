# Software Requirements Specification (SRS) — Voice Code Android app

**SDD template version:** 2

**Requirement format:** Structured

## Terms

- **App, system:** the Android app of Voice Code.
- **Service:** Voice Code: its front end livekit_bot and its voice client. The requirements of the project gustav_voice_code give the behaviour of the service.
- **Owner:** the person who builds the app, installs it with adb and puts the local configuration file onto the phone.
- **User:** as in the requirements of the project gustav_voice_code.
- **Agent session, agent chat:** as in the requirements of the project gustav_voice_code.
- **Guard:** the guard of the spoken commands of the service, as in the requirements of the project gustav_voice_code.
- **Conversation:** the conversation of the user at the service. The service keeps it when the connection ends.
- **Connection:** only the network link: the app in the LiveKit room of its user.
- **Conversation entry:** a spoken command, a typed command, a reply or a notice of the conversation.
- **View:** a screen of the app with one purpose: Conversation, Commands or Settings.
- **Car view:** the view Conversation on the car screen of Android Auto.
- **Hello:** the first call of the app to the service after each join of the room.
- **Replay:** the service speaks a reply or a notice again.
- **Voice:** the audio in both directions: the audio of the microphone to the service and the speech of the service. The user switches it on or off.
- **Call:** a phone call, a call of another app that takes the audio focus for a time, or another app that records for voice communication.
- **Voice link:** the link of a Bluetooth device for the audio of a call (SCO). It can close while the device stays connected.
- **Voice gate:** decides if the audio of the microphone goes out. It is closed during a call.
- **Rejoin:** a new login and a new join of the room after the connection ended without a request of the user.
- **Local file:** the configuration file `config.json` in the folder of the app on the phone. It holds the values that differ from the default values.
- **Design file:** the Figma file `figma/design.fig`. It gives the look of the views.
- **Tone:** the colour of the background of the view Conversation for a state.

---

## 1. Connection

### 1.1 Connect and disconnect

#### REQ-001 — Connect

- **Trigger:** The user selects Connect (UI-01).
- **Basic Flow:**
  1. The app shall send a login with the user ID and the password of the configuration to SERVICE_URL (empty) (gustav_voice_code:REQ-169).
  2. The app shall join the LiveKit room of the answer with its token.
  3. The app shall send Hello.
  4. After the answer of the service to Hello, the app shall switch the audio on: the audio mode for calls (REQ-008), the audio device (REQ-010) and the recording of the microphone. It shall publish the audio of the microphone.
  5. The app shall show the state "connected" and the content of the start (REQ-017, REQ-019, REQ-021).
  6. A try that fails before the answer to Hello shall switch no audio on: no audio mode for calls, no audio device, no voice link of a Bluetooth device, no recording and no microphone sign of Android.
- **Alternative Flow:** The configuration has no SERVICE_URL, user or password → the app does not connect. It shows the view Settings with the missing value (UI-04).
- **Exception Flow:**
  - The login failed → the app shows "login failed" and does not try again.
  - The user is blocked → the app shows "blocked" and the time until the end of the block. It does not try again.
  - The service is not available, or no answer comes in LOGIN_TIMEOUT (10 s) → the app shows the reason. It tries again as REQ-004 says.

#### REQ-002 — Disconnect

- **Trigger:** The user selects Disconnect (UI-01), or Disconnect in the notification (REQ-006).
- **Basic Flow:** The app shall leave the room, stop the microphone and end the foreground service. It shall clear the content of the views and show the state "disconnected".

#### REQ-003 — Permissions

- **Trigger:** The user selects Connect, and the app does not have a permission that it needs.
- **Basic Flow:** The app shall ask for these permissions: record audio, show notifications, and connect to Bluetooth devices. It connects after the answer.
- **Exception Flow:** The user refuses the permission to record audio → the app does not connect and shows the reason. A refusal of another permission → the app connects without that function and shows it.

#### REQ-031 — Unlock

- **Trigger:** The phone screen shows the app for the first time after the start of the app, or the user selects Connect on the phone screen.
- **Basic Flow:** The app shall ask for the lock of the phone: a biometric, the PIN, the pattern or the password. A successful unlock is valid for UNLOCK_VALID_TIME (30 min). While it is valid, the app asks for no unlock. The app shall not keep the unlock over a restart.
- **Alternative Flow:**
  - The phone has no lock → the app asks for nothing.
  - UNLOCK_RENEW_TIME (12 h) passed since the last unlock, and the app is connected → the app asks for the lock when it is in the foreground or comes to the foreground. Only the phone screen counts as the foreground: the car view does not.
  - Android Auto shows the car view (REQ-037) → the app shall ask for no lock.
  - The user selects Connect or another action in the car view → the app shall ask for no lock. An action of the car view is no unlock.
  - The app comes to the front on the phone screen during a connection that started from the car view, and no unlock of the last UNLOCK_VALID_TIME (30 min) is valid → the app shall ask for the lock. After a successful unlock, the connection is as a connection that started on the phone screen.
- **Exception Flow:** The unlock fails → the app disconnects as REQ-002 says, plays the disconnect sound (REQ-035), and closes.

### 1.2 Loss of the connection

#### REQ-004 — Reconnect

- **Trigger:** The connection ends without a request of the user, e.g. after a change of the network.
- **Basic Flow:**
  1. The app shall show the state "reconnecting". The LiveKit SDK tries to resume the connection.
  2. The connection ends for good → the app shall log in and join again. The wait between two logins starts at REJOIN_INTERVAL (5 s) and doubles after each try that fails, up to REJOIN_WAIT_MAX (30 s). The timed tries end at a connect, at Disconnect, or as step 7 says.
  3. A connection that worked for REJOIN_STABLE_TIME (30 s) or more → the next login comes at once, and the waits start again at REJOIN_INTERVAL (5 s).
  4. The network of the phone returns or changes → the next login comes at once.
  5. While the app joins again, the audio mode for calls, the audio device and the voice link of a Bluetooth device shall stay as they are. In this time the app shall not give a Bluetooth device up by itself: if the voice link closes, if a call ends, or if a try does not open the link, it shall ask for the link again at the next connect, as after a call (REQ-010). The app sends no audio of the microphone, and the recording and the microphone sign of Android are off until the next connect. No connection comes back in AUDIO_KEEP_MAX (60 s) → the app switches the audio off; the next connect switches it on as REQ-001 says.
  6. After each join, the app shall send Hello. It shall replace the content of the views with the content of the start.
  7. No connection comes in REJOIN_TIME_MAX (5 min) after the Connect of the user or after the end of the last connection → the app shall make no more timed try, and shall let the processor sleep. It shall say in the view Conversation and in the notification that it waits for the network. When the network of the phone returns or changes, the app shall try again for REJOIN_ROUND_TIME (1 min).
- **Alternative Flow:** A login fails or the user is blocked → the app stops the tries and shows the reason (REQ-001).

#### REQ-005 — Replaced by a second device

- **Trigger:** The service ends the connection because a second device of the same user joined (gustav_voice_code:REQ-172).
- **Basic Flow:** The app shall show "replaced by another device" and end the connection as REQ-002 says. It shall not try to connect again.

### 1.3 Background

#### REQ-006 — Background operation

- **Pre-condition:** The app is connected or reconnecting.
- **Basic Flow:** The app shall keep the connection and the audio in a foreground service. The connection shall continue with the screen off and with another app in the foreground. The notification of the service shows the state of the connection and the actions Disconnect, "Mute" or "Unmute" for the microphone, and "Voice off" or "Voice on" (REQ-007). It shows no action "Voice on" during a call.
- **Alternative Flow:** The user connects from the car view, and the phone does not show the app → the app shall connect. Android then gives the microphone only while the car shows the app. After the phone showed the app one time during the connection, the microphone works also without the car view.

#### REQ-032 — Voice off without replies

- **Pre-condition:** The app is connected, and the voice is on.
- **Basic Flow:** No new conversation entry comes for VOICE_IDLE_TIMEOUT (15 min) (REQ-017) → the app shall switch the voice off as REQ-007 says. The status area shall show "Voice off: no reply for 15 min", with the current value.
- **Alternative Flow:**
  - The agent works, a reply or a replay is spoken or waits, or a call is active (REQ-010) → the time stops. At the end, it starts again from zero.
  - The user switches the voice on → the time starts from zero.
  - The time ends while the car view is visible (REQ-037) → the voice stays on. The app shall switch the voice off when the car view is no longer visible.
  - The time starts again from zero before the car view goes away, e.g. after a new conversation entry → the ended time has no effect.
  - The car view does not stop the time and does not start it again.

#### REQ-033 — Disconnect after the voice is off

- **Pre-condition:** The app is connected or reconnecting.
- **Basic Flow:** The setting of the voice is off for VOICE_OFF_TIMEOUT (15 min) → the app shall disconnect as REQ-002 says and play the disconnect sound (REQ-035). The time starts at the Connect of the user and at each switch of the voice to off, by the user or by REQ-032.
- **Alternative Flow:**
  - A call does not change the time. Only the setting of the voice counts.
  - The time ends while the car view is visible (REQ-037) → the app stays connected. The app shall disconnect when the car view is no longer visible.
  - The voice goes on before the car view goes away → the ended time has no effect.
  - REQ-032 keeps the voice on while the car view is visible → the time does not run. It starts when the voice goes off.
  - More than one ended time of REQ-032, REQ-033 and REQ-034 takes effect in the same moment → the voice shall go off first. Then the app shall disconnect one time, with one disconnect sound or one notification (REQ-035). The reason is the reason of the time that ended first.

#### REQ-034 — Time in the background

- **Pre-condition:** The app is connected or reconnecting.
- **Basic Flow:** The app is in the background for BACKGROUND_TIME_MAX (60 min) → the app shall disconnect as REQ-002 says and play the disconnect sound (REQ-035). The app is in the background while another app or the Home screen is in front of it. The screen off or locked with the app in front is not the background.
- **Alternative Flow:**
  - The app comes to the front → the time stops. It starts again from zero at the next move to the background.
  - Only the phone screen tells if the app is in the background. The car view is not the front.
  - The time ends while the car view is visible (REQ-037) → the app stays connected. The app shall disconnect when the car view is no longer visible. REQ-033 gives the order of more than one ended time.
  - The app comes to the front on the phone screen before the car view goes away → the ended time has no effect.

#### REQ-035 — Disconnect sound

- **Trigger:** The connection ends without a Disconnect of the user: REQ-001 (login failed or blocked), REQ-005, REQ-031, REQ-033 or REQ-034.
- **Basic Flow:** The voice is on, and no call is active → the app shall play the disconnect sound on the phone: two falling tones of about 0.5 s, with the media volume, on the current media output.
- **Alternative Flow:** The voice is off, or a call is active (REQ-010) → the app shall show a notification "Disconnected" with the reason, with the notification sound of the phone. A tap on it opens the app. The notification stays after the app closes (REQ-031).

## 2. Audio

#### REQ-007 — Microphone and voice

- **Trigger:** The user switches the microphone or the voice on or off (UI-01, REQ-006).
- **Basic Flow:**
  1. Microphone off or on → the app shall mute or unmute its audio track. The connection and the speech of the replies continue.
  2. Voice off → the app shall stop the audio in both directions: no audio of the microphone, no speech, no audio of the service, no audio mode for calls, no audio focus and no voice link of a Bluetooth device. The volume keys of the device then change the media volume. The connection, the content of the views and typed commands shall continue. The app shall tell the service to drop the speech of this time (gustav_voice_code:REQ-191).
  3. Voice on → the app shall start the audio again with the earlier audio device (REQ-010). The microphone shall follow its setting. The app shall speak nothing of the time with the voice off.
- **Alternative Flow:**
  - The voice is off, or a call is active → the user can change the setting of the microphone. It applies when the voice is on again and the call ended.
  - A call is active (REQ-010) → the voice cannot go on. It can go off.
  - A reconnect (REQ-004) or a call → the settings of the microphone and of the voice stay.
  - Each Connect of the user starts with the voice off. The microphone keeps its setting over Disconnect and Connect. At the start of the app it is on.
  - Without a connection the voice shows on.
- Each setting shall show as an icon, normal or crossed. The fact shall show as the state of its button: active while the audio of the microphone goes to the service, or while the app can play speech; else inactive.
- While the microphone or the voice is off, the app shall run no recording of the microphone, also after a reconnect (REQ-004) and after a call (REQ-010). A recording that the SDK starts in this state shall end in 1 s, and no audio of the microphone shall go out in this time.

#### REQ-008 — Call mode

- **Basic Flow:** The app shall use the audio mode for calls from the answer of the service to Hello until the end of the connection (REQ-001, REQ-004): the echo cancellation and the noise suppression of the device. A car with Bluetooth then uses the hands-free profile.

#### REQ-009 — Continuous stream

- **Basic Flow:** The app shall send the audio of the microphone as one continuous stream while the microphone is on. It shall not detect speech for the service: the service finds the utterances. The app detects speech only for the picture of the background (REQ-029). Silence goes out as DTX of the codec.

#### REQ-010 — Audio device

- **Trigger:** The user selects an output device or a microphone in the lists of the view Conversation (UI-01).
- **Basic Flow:** The app shall use the selected output device. The output list shall have this order: Automatic, each connected Bluetooth device, hearing aids, a wired headset, the speaker of the phone. It shall not have the earpiece. The input list shall have Automatic and the microphone of the phone.
- A headset, a car and a wired headset shall always use their own microphone with their sound: the input list then shows Automatic with the name of the device, and the microphone of the phone cannot be selected. With hearing aids and with the speaker, the app shall use the microphone of the phone.
- While hearing aids are connected, Android offers no other Bluetooth device to an app. Then the app shall still show each connected headset and car, and use it.
- The app shall use each headset and each car through a call in the call system of Android. The car or the headset then shows a call with the name of the app. The app shall write no entry into the call log of the phone.
- In the view Settings, the user can switch each output device off, except the speaker of the phone: the app does not show it and does not use it. The app shall keep each output device that it saw, also when it is not connected. The user can remove a device that is not connected; it comes back when it connects again.
- **Alternative Flow:** The user selects no device → the app uses the automatic order: Bluetooth, then hearing aids, then a wired headset, then the speaker.
- **Exception Flow:**
  - The selected device disconnects → the app uses the automatic order and shows the new device.
  - A Bluetooth device stays connected and loses its voice link while no call is active, e.g. the user moved a headset to another host → the app shall use the next device of the automatic order and show the device that it uses, and mark the Bluetooth device with "no voice link". It shall make no try to open the link by itself.
  - The app shall use the Bluetooth device again when: the device connects again; Android reports the voice link open; or the user selects the device, or Automatic if it is the first device of the order.
  - The user wants to move the Bluetooth device in use to another host → the user switches the voice off (REQ-007), or selects another device: the voice link closes at once.
  - The user ends the call with the button of the car or of the headset → the app shall switch the voice off as REQ-007 says. The connection stays. The user can switch the voice on again.
  - An end of a voice link that belongs to an earlier link, or that comes before the new link was open, is not a loss of the link. A voice link that does not open when the audio starts → the app shall ask one more time by itself after START_RESTORE_WAITS (1 s), then leave the device alone and mark it with "no voice link".
  - A call has the audio of the phone: a phone call (the audio modes ringtone, in call and call screening), a call of another app that takes the audio focus for a time, or another app that records for voice communication → the app shall send no audio of the microphone to the service, play no speech of the service, and select no device until the end of the call. The settings of the user do not change. The app shall tell the service the start and the end of the call (gustav_voice_code:REQ-191): the service drops the speech of this time. The texts show in the view, and the app does not speak them after the call.
  - Another app takes the audio focus with no end, e.g. a music player → this is no call: the microphone stays on. The app shall not take the focus back at a rejoin or at the end of a call: the music of the user goes on. The app asks for the audio focus only when it switches the audio on (REQ-001).
  - Another app records for voice communication → this is a call, also while the microphone of the app is off. The recording of the app itself shall not count: a start or a stop of the own recording, e.g. at a mute, shall not close or open the voice gate. The app takes a recording of another app, and its end, as a fact after OTHER_RECORDING_WAIT (500 ms). If another app already records when the app switches the audio on, the app shall take this as a call at once, with no wait: no audio of the microphone shall go out before this first check.
  - A call ends, and a Bluetooth device was in use at its start, or its voice link closed because of the call → the app shall use the Bluetooth device again by itself, with a maximum of three tries. The device is gone → the app uses the automatic order.

#### REQ-011 — Speech of the service

- **Basic Flow:** The app shall play the audio track of the service on the audio device.

## 3. Content

#### REQ-016 — Live content only

- **Basic Flow:** The app shall show only content of the current connection. It shall store no content of the conversation on the phone. The service gives the history at each connect (gustav_voice_code:REQ-184).
- **Alternative Flow:** No connection → the views show no live content. In the state "reconnecting", the views keep the content of the last connection until the next connect replaces it. The view Settings stays available. The list of the audio devices has the devices only during a connection; with the voice off, the user cannot select one.

#### REQ-017 — Conversation entries

- **Basic Flow:** The app shall show each conversation entry in the view Conversation, in its order: the spoken commands as transcriptions, the typed commands, the replies and the notices. It shall keep the last CHAT_ENTRIES_MAX (500) entries. An entry of the history looks as a new entry. The app shall show the text of a reply and of a notice as Markdown, e.g. headers, lists, code and tables. A link in it opens in the browser. The text of a spoken and of a typed command shows as written.
- **Alternative Flow:** The entries of the history come after a connect → the app replaces the entries of the view with them, then adds each new entry.

#### REQ-018 — Typed command

- **Trigger:** The user sends a text in the view Conversation (UI-01).
- **Basic Flow:** The app shall send the text as a typed command (gustav_voice_code:REQ-177). It shall show the result of the delivery at the entry only for a command that waits, and for a command that failed, with the reason. A command that the service accepted has no caption.
- **Alternative Flow:** No connection → the app does not send the text and keeps it in the field.

#### REQ-036 — Hardware keyboard

- **Trigger:** The user presses a key of a hardware keyboard in the view Conversation (UI-01).
- **Basic Flow:**
  1. A key that types text, Enter or Backspace, while the command field has no focus → the app shall move the focus into the command field. The field shall get the key.
  2. Enter in the command field → the app shall send the text (REQ-018). Shift+Enter shall start a new line.
  3. An arrow key in the command field shall move the cursor in the text, not the focus. Up in the first line moves it to the start of the text. Down in the last line moves it to the end. Shift extends the selection; Ctrl moves by words.
  4. Tab and Esc shall move the focus out of the command field.
- **Alternative Flow:**
  - No connection, or no text → Enter does nothing, and the text stays in the field.
  - A key of the keyboard on the screen → the field keeps its usual behaviour: Enter starts a new line.
  - Another key while the command field has no focus, e.g. an arrow key → the key keeps its usual behaviour.
  - The views Commands and Settings → the keys keep their usual behaviour.

#### REQ-028 — Copy and replay

- **Trigger:** The user selects the icon Copy or the icon Replay at a reply or a notice, also at one of the history (UI-01).
- **Basic Flow:**
  1. Copy → the app shall put the text of the entry into the clipboard of the phone, without the marks of Markdown (REQ-017). A list item starts with a bullet or its number.
  2. Replay → the app shall tell the service to speak the entry again (gustav_voice_code:REQ-193). The replay takes its turn in the queue of the speech. While it plays or waits, the app shall show the icon Stop at the entry.
- **Alternative Flow:**
  - The user selects Stop → the replay ends at once.
  - The user selects Replay at another entry → the earlier replay ends.
  - The voice is off, a call is active or the app is not connected → the icon Replay is disabled.
- **Exception Flow:** The service refuses the replay → the app shows the reason at the entry.

#### REQ-029 — Background of the view Conversation

- **Basic Flow:** The background of the view Conversation shall have the tone of the state. The entries and the device lists let it through:

  | State | Tone |
  | --- | --- |
  | Connected, Listening, the agent is ready, the microphone and the voice are on: speech is a command | green |
  | Transcribing: the service transcribes an utterance, the microphone and the voice are on: speech is a command | lime |
  | Speech is no command now: the transcription runs, the command is on its way, the agent works, a reply or a replay is spoken or waits, or the agent is not reachable | red |
  | The agent works and speech is a command (later, service issue #64) | orange |
  | The microphone is off; while the agent works or a reply is spoken, red applies | blue |
  | The voice is off, or a call is active | gray |
  | No connection, connecting or reconnecting | dark |

- The background "Flames" shall show the sound in 16 frequency bands as flames. The flames stand on a horizontal line. They grow up and down from the line by the same amount, and do not go below the bottom. It shall also show a soft circle in the middle that grows and gets brighter with speech. The circle is in the tone of the state. The flames have their own colours, not the tone. They cover the tone and the circle. The flames shall show only the sound of the microphone. They show it only while speech is a command (green, lime or orange). The circle shall show only the speech of the service while it is spoken, and not the sound of the microphone. Without sound, the circle breathes slowly while the voice is active.
- **Alternative Flow:** The background "Plain" (BACKGROUND) has only the tone. With the voice off, without a connection, and in the power saving mode of the phone, the picture stands still.

#### REQ-019 — State

- **Basic Flow:** The app shall show the state of the connection and the state of the conversation: Listening, Transcribing, Working or Speaking. It shall show the current agent, its state, the current agent chat, the latest status and the mute.

#### REQ-021 — Commands

- **Basic Flow:** The app shall show the commands of the conversation in the view Commands, as the service gives them (gustav_voice_code:REQ-178). The user runs a command with a touch. The app shows the output lines and the choices of the next step. A choice that needs a value gets a field.
- The commands include the agent commands and the agent chat commands: Agent, New chat, Chats and Delete chat (gustav_voice_code:REQ-141, gustav_voice_code:REQ-160, gustav_voice_code:REQ-188, gustav_voice_code:REQ-189, gustav_voice_code:REQ-196).
- The view starts empty at each connect.
- Only an administrator at the service gets the global commands (gustav_voice_code:REQ-167).

#### REQ-037 — Car view

- **Pre-condition:** The phone is connected to a car with Android Auto.
- **Trigger:** The user selects the app in the launcher of Android Auto on the car screen.
- **Basic Flow:**
  1. The app shall show the view Conversation (UI-01) on the car screen. This is the car view.
  2. The car view shall show the same content as the view Conversation of the phone: the state lines, the conversation entries, the device lists and the background that the user selected (REQ-017, REQ-019, REQ-029).
  3. The car view shall have the controls of the connection, the microphone, the voice and the audio devices. Each control shall work as on the phone screen (REQ-001, REQ-002, REQ-007, REQ-010).
  4. The car view shall fill the area that Android Auto gives the app. It shall have no bar of the views.
- **Alternative Flow:**
  - The app does not run → Android Auto starts it. The app does not come to the front on the phone screen.
  - The car view needs no unlock (REQ-031).
  - While the car view is visible, the time limits have no effect (REQ-032, REQ-033, REQ-034). The car view is visible while it is on the car screen.

## 4. Configuration

#### REQ-024 — Default and local values

- **Basic Flow:** The app shall have two configuration files: the default values inside the app, and the local file `config.json` in the folder of the app on the phone. A local value replaces the default value of the same key. The local file holds the values that differ, e.g. the address of the service, the user and the password.
- The owner puts the local file onto the phone with adb.
- The password is plain text in the local file.

#### REQ-025 — Settings

- **Trigger:** The user changes a value in the view Settings (UI-04).
- **Basic Flow:** The app shall check the value and write it into the local file. A change applies at the next login, also at a login of a reconnect (REQ-004); the view shows "Applies at the next login, also at an automatic one" until the next Connect of the user. A change of BACKGROUND, APP_GUARD, APP_GUARD_PHRASE, VOICE_IDLE_TIMEOUT, VOICE_OFF_TIMEOUT or BACKGROUND_TIME_MAX applies at once. A change of a time restarts its running time. The view shows for each value if it is a default value or a local value.
- **Exception Flow:** A value is not valid → the app shows the reason and keeps the old value.

#### REQ-026 — Configuration not valid

- **Trigger:** The app starts, and the local file is not valid JSON or has a value that is not valid.
- **Basic Flow:** The app shall use the default value for each value that is not valid. It shall show the reason in the view Settings. It shall ignore a local key that the defaults do not have, and not show it.
- **Exception Flow:**
  - The local file has no content, or only white space → the app shall treat it as no file: it shows no problem, uses the default values, and writes the file at a change in the view Settings.
  - The local file exists and the app cannot read it (no permission, an input error, a text that is not UTF-8, a folder with the name of the file) → the app shall start with the default values. The view Settings shall show "The local file cannot be read:" with the reason, and nothing of the content of the file. A Connect then shows the missing values (REQ-001).
  - The user changes a value while the app cannot read the local file, while the local file is not a valid JSON object, or the write fails → the app shall not change the file, so that no value of the file is lost, e.g. the password. The view Settings shall show the reason at the value.

#### REQ-027 — Secrets of the app

- **Basic Flow:** The app shall not show the password and the token, and shall not write them to a log. The view Settings shows only if a password is set.

#### REQ-030 — Guard of the spoken commands

- **Basic Flow:** The app shall give the service APP_GUARD (`service`) and APP_GUARD_PHRASE (empty) for its conversation. The service uses them in place of its own guard, from the next spoken command. A change applies at once, also during a connection.
- **Alternative Flow:** APP_GUARD is `service`, or APP_GUARD_PHRASE is empty → the service uses the value of its own configuration.
- **Exception Flow:** APP_GUARD_PHRASE is not a valid regular expression → the app shows the reason and keeps the old value (REQ-025).
- APP_GUARD_PHRASE uses the syntax of the regular expressions of Python, e.g. `(?P<command>...)` for the group of the command.

---

## User interface

The views follow the principles of the user interface of the requirements of the project gustav_voice_code. A spoken answer is enough for each spoken action; the views help when a screen is safe to use. Each view has one purpose. The app has three views. A bar gives the views Conversation, Commands and Settings: at the bottom, or at the left side when the window is wider than high. The content of Commands and Settings is the same in both layouts. The app has no view of the log of the service.

### UI-01 — Conversation

- **Purpose:** Connect, speak and type commands, and follow the conversation.
- **Shows:** The state of the connection and of the conversation (REQ-019). The conversation entries, the newest at the bottom; the replies and the notices as Markdown (REQ-017). The settings and the facts of the microphone and of the voice (REQ-007). The lists of the microphones and of the output devices with the choice of the user, the device in use, and the mark "no voice link" (REQ-010). The background in the tone of the state (REQ-029). That the app waits for the network, when it makes no timed try to connect (REQ-004). The note that the voice went off without replies (REQ-032).
- **Actions:**
  - Connection button: Connect → the unlock (REQ-031), login, join and the content of the start (REQ-001, REQ-003; gustav_voice_code:REQ-169, gustav_voice_code:REQ-184); Disconnect → the connection ends (REQ-002).
  - Microphone → mute or unmute (REQ-007; gustav_voice_code:REQ-175).
  - Voice → the audio in both directions goes off or on (REQ-007).
  - Send a typed command → a new entry with its delivery result (REQ-018; gustav_voice_code:REQ-177).
  - The keys of a hardware keyboard → the focus, the send, a new line and the cursor of the command field (REQ-036).
  - Select a device in the list → the audio uses it at once; for a device without a voice link, the app asks for the link again. Select Automatic → the automatic order. Select a microphone (REQ-010).
  - Copy, Replay and Stop at a reply or a notice (REQ-028).
- **Feedback:** The state of the connection, the sounds of the service (REQ-011), the delivery result of a typed command that waits or failed. An error tells its reason in one short sentence.
- **Realization:** The first screen of the app, in the look of the design file (see "Design file"). At the top a status area with the height of three status lines, also when it shows fewer lines. The first line shows the agent, its state, the phase, the chat and the workspace. The state of the agent has a bright colour for each state: idle, working, stopped, and another state or no connection. Each colour is readable on each tone of the background. The second line shows the latest action of the agent. The last line shows an error and the note of REQ-032. The error stays in one line: a long error scrolls in its line. A new line does not move the parts below the area. Below it one row with the buttons Connection, Mic and Voice, each with the icon beside the text. The button Connection shows a ring while the app connects. Below it the input list and the output list side by side. Each list shows three items, has no scrollbar and scrolls to the device in use. Below them the frame of the conversation, with the newest entry at the bottom. A reply and a notice have the icons Copy and Replay beside the text. At the bottom the command field and the button Send. The animated background fills the area of the slot of the background. When the window is wider than high, the view has columns, from left to right: the bar of the views, then the status area, the frame of the conversation and the command field one below the other, then the input list above the output list, then the buttons Connection, Mic and Voice one below the other. Each device list takes half of the height of its column and scrolls to the device in use. The frame of the conversation takes the remaining width. The sizes adapt to the size of the screen. Android Auto shows the same view on the car screen, without the bar of the views (REQ-037).

### UI-02 — Commands

- **Purpose:** Control the conversation and maintain the service.
- **Shows:** The commands of the conversation, the output of the last command and its choices (REQ-021; gustav_voice_code:REQ-178).
- **Actions:**
  - Select a command → the output and the choices (gustav_voice_code:REQ-057, gustav_voice_code:REQ-141, gustav_voice_code:REQ-153, gustav_voice_code:REQ-160, gustav_voice_code:REQ-188).
  - Select a choice, with a value if it needs one → the next output (gustav_voice_code:REQ-064 to gustav_voice_code:REQ-066, gustav_voice_code:REQ-189).
  - Back (`0`) → the step before.
- **Feedback:** The output lines of the service. An error line of the service.
- **Realization:** A screen of the app, with a button for each command and each choice, in the tokens of the design file.

### UI-04 — Settings

- **Purpose:** Show and change the local configuration.
- **Shows:** Each value of the configuration, with the mark default or local. The password only as set or not set (REQ-027). The reason of a value that is not valid, and of a local file that the app cannot read or write (REQ-026). The input devices and each output device that the app saw, with a check mark (REQ-010). The background (REQ-029).
- **Actions:** Change a value → the app writes it into the local file (REQ-025). Reset a local value → the app removes it from the local file, and the default applies. Switch a device on or off; swipe a device that is not connected to remove it (REQ-010).
- **Feedback:** "Applies at the next login, also at an automatic one" after a change. The reason of a value that is not valid.
- **Realization:** A screen of the app, in the tokens of the design file.

### Design file

The Figma file `figma/design.fig` gives the look of the views: each colour, size, gap, padding, corner, outline and text style. The owner edits it in Figma and saves it with "Save local copy" under the same name. The build reads it. A layer that this list names and the file does not have stops the build with the name of the layer and its use. A layer that the app does not read gives a warning. The sizes are in dp, the text sizes in sp.

A path names a layer from its page. `>` separates two layers. `[name=value]` selects a variant of a component set.

| Page | Layer | The app reads |
| --- | --- | --- |
| Tokens | `color/primary`, `color/onPrimary`, `color/primaryContainer`, `color/onPrimaryContainer`, `color/background`, `color/onBackground`, `color/surface`, `color/onSurface`, `color/surfaceVariant`, `color/onSurfaceVariant`, `color/outline`, `color/error`, `color/onError`, `color/positive`, `color/caution`, `color/active`, `color/onSignal`, `color/agentIdle`, `color/agentWorking`, `color/agentStopped`, `color/agentOther` | The fill: the colours of the theme; the colour of the state of the agent: idle, working, stopped, and another state or no connection |
| Tokens | `spacing/xs`, `spacing/s`, `spacing/m`, `spacing/l`, `spacing/xl` | The width |
| Tokens | `radius/s`, `radius/m`, `radius/l` | The corner radius |
| Tokens | `text/titleLarge`, `text/titleMedium`, `text/bodyLarge`, `text/bodyMedium`, `text/bodySmall`, `text/labelLarge`, `text/labelMedium`, `text/labelSmall` | The text size and the font weight: the text styles of the theme |
| Tokens | `opacity/disabled` | The layer opacity of a part that the user cannot use now |
| Components | `ControlButton[kind=connection, state=active\|inactive\|connecting]`, `ControlButton[kind=mic\|voice, state=active\|inactive]`, each with `label`; `mic` and `voice` with `icon` | The buttons Connection, Mic and Voice: fill, outline and the colour of `label` per state; height, corners, outline width, gap and side padding of `kind=connection, state=active`; size of `icon` of `kind=mic, state=active`; text style of `label` |
| Components | `DevicePanel` with `title` | A device list: fill, outline, corners, gap, padding, the text style of the title |
| Components | `DeviceItem[chosen=true\|false, inUse=true\|false]` with `label`; `chosen=false, inUse=false` also with `note` | A device in a list: the fill per choice, the colour and the weight of the name per use; height, corners, side padding and text size of `chosen=false, inUse=false`; the text style of the note "no voice link" |
| Components | `ConversationPanel` | The frame of the conversation: fill, outline, corners, gap between entries, padding |
| Components | `Bubble[kind=spoken\|typed\|reply\|notice]` with `body > header` and `body > text`; `kind=reply` also with `actions > copy > glyph` | An entry of each kind: fill, corners, padding, hug or fill width, max width (required for a hug width), the text styles of the header and of the text; the direction, the gap and the icon colour of `actions`, the touch size of `copy` and the size of `glyph` |
| Components | `CommandField` with `placeholder` | The command field: fill, outline, corners, height, padding, the text style of the hint |
| Components | `SendButton[state=enabled\|disabled]` with `icon` | The button Send: fill and icon colour per state; the width and the icon size of `state=enabled` |
| Components | `StatusArea` with `lines > agent`, `lines > action` and `lines > error` | The text style, the line height in px and the italic font of each status line; the largest line height is the height of one line of the status area |
| Components | `NavBar`; `NavItem[selected=true\|false]` with `indicator > icon` and `label` | The bar of the views: its fill; the mark, the icon colour and the text style of a selected and of another view |
| Components | `NavRail` | The bar of the views in landscape: its fill and its width. Its items have the look of `NavItem` |
| Components | `Background[tone=green\|lime\|red\|orange\|blue\|gray\|dark]` | The fill: the tone of each state (REQ-029) |
| Components | `Flames` with `flame/edge`, `flame/middle`, `flame/core` and `flame/baseline` | The fill of the edge, the middle and the core of a flame; the line of the flames: the middle of `flame/baseline` as a part of the height of `Flames`, from the bottom, above the bottom and not above the middle |
| Screens | `screen/Conversation > Content` with `StatusArea`, `ButtonRow`, `DeviceRow`, `ConversationPanel` and `CommandBar` | The padding of the view and the gap between its parts; the gaps in `ButtonRow`, `DeviceRow` and `CommandBar` |
| Screens | `screen/Conversation > slot/background`, `screen/Conversation > NavBar` | The area of the animated background: the distances of the slot from the left, top and right edges of the screen and from the top of `NavBar`. The slot lies inside the screen and above `NavBar` |
| Screens | `screen/ConversationLandscape > Content` with `MainColumn` (with `StatusArea`, `ConversationPanel` and `CommandBar`), `DeviceColumn` and `ButtonColumn`; `screen/ConversationLandscape > NavRail` | The view Conversation in landscape: the padding of the view and the gap between its columns; the gap in each column; the width of `DeviceColumn` and of `ButtonColumn` |
| Screens | `screen/ConversationLandscape > slot/background` | The area of the animated background in landscape: the distances of the slot from the four edges of the screen. The slot lies inside the screen |

The layers above use auto layout where the app reads a gap, a padding or a direction. A colour that the app reads is a solid paint. The colours of the page Tokens, the tones and the colours of the flames must have one; another part without a fill is transparent. A component set is the Figma form of the states of a part: each state is one variant. The screens show instances of the components with sample texts.

---

## Story map

| Story | Requirements |
| --- | --- |
| S-01 | REQ-001, REQ-002, REQ-003, REQ-004, REQ-005, REQ-006, REQ-007, REQ-008, REQ-009, REQ-010, REQ-011, REQ-016, REQ-017, REQ-018, REQ-028, REQ-029, REQ-019, REQ-021, REQ-037, UI-01, UI-02, UI-04 |
| no story | REQ-031, REQ-032, REQ-033, REQ-034, REQ-035, REQ-036, REQ-024, REQ-025, REQ-026, REQ-027, REQ-030 |

---

## Open issues

None.

---

## Default values

| Name | Default | Unit | Configuration key | Meaning |
| --- | --- | --- | --- | --- |
| SERVICE_URL | empty | — | `service_url` | The HTTPS address of the login endpoint of the service, without the path |
| LOGIN_TIMEOUT | 10 | s | `login_timeout_s` | Maximum wait for the answer to a login |
| REJOIN_INTERVAL | 5 | s | `rejoin_interval_s` | First wait between two tries to log in and join again |
| REJOIN_WAIT_MAX | 30 | s | — | Maximum wait between two tries to log in and join again; REJOIN_INTERVAL if it is longer |
| REJOIN_STABLE_TIME | 30 | s | — | Time that a connection must work so that the waits start again at REJOIN_INTERVAL |
| REJOIN_TIME_MAX | 5 | min | — | Maximum time without a connection in which the app makes timed tries to log in and join again |
| REJOIN_ROUND_TIME | 1 | min | — | Time of the tries after a change of the network or a request of the user, when the timed tries ended |
| AUDIO_KEEP_MAX | 60 | s | — | Maximum time without a connection in which the audio of the call stays on |
| CHAT_ENTRIES_MAX | 500 | entries | `chat_entries_max` | Conversation entries that the view Conversation keeps |
| BACKGROUND | `flames` | — | `background` | The background of the view Conversation: `flames` or `plain`. It applies at once |
| APP_GUARD | `service` | — | `guard_enabled` | The guard of the spoken commands: `service` (the configuration of the service), `on` or `off`. It applies at once |
| APP_GUARD_PHRASE | empty | — | `guard_phrase` | The guard phrase as a Python regular expression. Empty: the phrase of the service. It applies at once |
| VOICE_IDLE_TIMEOUT | 15 | min | `voice_idle_timeout_min` | Time without a new conversation entry until the voice goes off; 1 to 60. It applies at once |
| VOICE_OFF_TIMEOUT | 15 | min | `voice_off_timeout_min` | Time with the voice off until the app disconnects; 1 to 60. It applies at once |
| BACKGROUND_TIME_MAX | 60 | min | `background_time_max_min` | Time in the background until the app disconnects; 1 to 240. It applies at once |
| UNLOCK_VALID_TIME | 30 | min | — | Time in which a successful unlock approves each later request for the lock |
| UNLOCK_RENEW_TIME | 12 | h | — | Time after the last unlock at which a connected app asks for the lock again |
| START_RESTORE_WAITS | 1 | s | — | Wait before the one new try to open a voice link that did not open at the start of the audio; no try follows it |
| OTHER_RECORDING_WAIT | 500 | ms | — | Time that the reports must show a recording of another app, or its end, before the call machine takes it |
