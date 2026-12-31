# Releases

## 0.9.1 — 2026-12-31 — 5c6326b3085e

### Functional changes
- When the voice goes on in the car and Android Auto shows its view of the call in place of the car view, the car view comes back to the front by itself (REQ-037).
- App, car projection, Android Auto: the app asks Android Auto to start the car screen again.
- App, core, `AppLog`: the app keeps the info lines and the warning lines of its log in the file `log.txt` in its folder on the phone.

## 0.9.0 — 2026-12-31 — 97b1ed2fb9f5

### Functional changes
- The app needs Voice Code 0.7.0: each spoken word has its place in the text of the reply (App: Voice Code, room protocol).
- The text of a reply, a notice or a replay gets a yellow highlight that follows the spoken words, on the phone and in the car (REQ-042, REQ-037).
- While a reply, a notice or a replay plays, the conversation follows the speech in a high bubble and goes to a replay far up. A new entry moves it only after the end of the speech, and your own scroll stops this until the next reply (REQ-043).
- The guard is on or off, and off by default. Each other stored value is not valid: the view Settings shows it as a problem, and the guard is off (REQ-030).
- The setting "Highlight reach (letters)" sets the width of the highlight and applies at once (REQ-025).
- The app finds the starts of the sound of the service in the audio that it plays (App, core, port SoundMeter).
- The car view gets the clock of the app for the highlight (App, car_projection, source of the car view).

### UI changes
- The button of the guard is red when the guard is on and white when it is off (UI-01).
- In the car view, the text of a bubble is larger than the rest of the entry (REQ-037).

### Bug fixes
- The newest entry stays fully visible when the car view gets another area while it is open (UI-01).

## 0.8.1 — 2026-12-30 — cbdb2217171b

### Functional changes
- If the voice is on and the audio of the service does not come, the app connects again by itself one time. If that does not help, it shows "No audio from the service" (REQ-011).

### Bug fixes
- The replies and the replays do not stay silent until the end of the connection when the audio connection to the service gets stuck (REQ-011).

## 0.8.0 — 2026-12-29 — 01b5bf7ed070

### Functional changes
- The menu has "Exit application": it ends the connection, the service and the app (REQ-041).
- The car view has the guard and the agent chats. It has no command field and no Copy (REQ-037).
- The car view has the same proportions on each car screen: the resolution and the density of the car do not change them (REQ-037).
- The user settings are in a view of their own (REQ-038).
- The password at the service changes in the view User settings (REQ-039).

### UI changes
- The view Conversation has one bar of round buttons with icons. The audio devices, the agent chats and the menu open as popups. The status is above the conversation, and the work is below it (UI-01).
- The list of the agent chats has "New chat" and "New chat in…" (UI-01).
- The view Commands has the button Close (UI-02).
- The view App settings has only the settings of the app on the phone (UI-04).
- The view User settings is new (UI-05).

## 0.7.0 — 2026-12-28 — 44f986333949

### Functional changes
- The app needs Voice Code 0.6.0. The login uses the username of the account at the service: enter it again in the view Settings after the update (REQ-001, REQ-024).
- The app shows and changes your settings at the service, e.g. the voice pair of each language and the guard phrase (REQ-038).
- The app changes your password at the service and stores the new one (REQ-039).
- The app logs in again at once when its session at the service ended (REQ-040).
- The guard phrase is not a setting of the app any more; the guard on or off stays one (REQ-030, REQ-025).
- The view Commands has no commands for the administration of the service (REQ-021).

### UI changes
- The view Settings has the section "Your settings at the service" with a card for the password (UI-04).
- The view Commands is only for the conversation (UI-02).

## 0.6.1 — 2026-12-25 — f743a913f3d6

### Functional changes
- The app has no content channel and no interface for a receiver of the content items outside the app (REQ-022, REQ-023).

### Quality attributes
- The scenario QAS-007 goes.

## 0.6.0 — 2026-12-25 — 15c1b9615875

### Functional changes
- Android Auto shows the view Conversation on the car screen. The car view works with the Gustav Android Auto SDK.
- The app shows the car view only if the app Android Auto on the phone has the signing certificate of its maker.
- A Connect in the car view needs no unlock of the phone. The time limits wait while the car shows the view.
- The app uses each Bluetooth headset and each car through a call in the call system (REQ-010). The button that ends the call switches the voice off.
- The release key signs the app. An installed build with another key must be uninstalled first.

### UI changes
- The app has the name HoViCo and a new icon.

## 0.5.1 — 2026-12-23 — c14e9e837157

### Functional changes
- The app accepts the spoken text and the word times of a reply, and the new item `speech_timing` of the service, and gives them to each receiver of the content channel (REQ-022). No view shows them.

## 0.5.0 — 2026-12-23 — 770eca238d6b

### Functional changes
- A key of a hardware keyboard in the view Conversation moves the focus into the command field. Enter sends the command, Shift+Enter starts a new line, the arrow keys move the cursor in the text, and Tab and Esc leave the field (REQ-036).
- Copy at a reply or a notice puts the text without the Markdown marks into the clipboard (REQ-028).

### UI changes
- A reply and a notice show their Markdown: headers, bold and italic text, lists, code, tables and links. A link opens in the browser (REQ-017).

## 0.4.2 — 2026-12-21 — 5e751832bf1e

### UI changes
- In a window that is wider than high, the view Conversation has columns: the bar of the views at the left side, then the status with the conversation and the command field, then the device lists, then the buttons Connection, Mic and Voice. The conversation stays visible (UI-01).
- In landscape, the views Commands and Settings also have the bar of the views at the left side.

## 0.4.1 — 2026-12-21 — 0f1597826ece

### UI changes
- The state of the agent in the status line has a bright colour: idle green, working amber, stopped red, another state gray (UI-01).

### Bug fixes
- The circle of the background moves also for a spoken status and a message of the service; it needs Voice Code 0.3.1 or later for it (REQ-029).

## 0.4.0 — 2026-12-20 — 6b38ef4c030b

### Functional changes
- The app asks for the lock of the phone at its start and at Connect. An unlock is valid for 30 min; a connected app asks again after 12 h. A failed unlock disconnects and closes the app (REQ-031).
- The voice goes off after 15 min without a new conversation entry (REQ-032).
- The app disconnects after 15 min with the voice off, and after 60 min in the background. The three times are settings (REQ-033, REQ-034, REQ-025).
- An end of the connection that the user did not select plays two falling tones, or shows a notification while the voice is off (REQ-035).
- The app shows the new state Transcribing of the service; it needs Voice Code 0.3.0 or later for it (REQ-019).
- Try now is removed. Only a change of the network ends a wait between two logins (REQ-004).

### UI changes
- The background has the new tone lime while the service transcribes (REQ-029).
- The status area shows "Voice off: no reply for N min" (UI-01).

## 0.3.6 — 2026-12-20 — e303a4c94165

### Functional changes
- The view Settings has the guard of the spoken commands: service, on or off, and the guard phrase. A change applies at once, from the next spoken command (REQ-030).
- The app gives the service its hold of the speech as a participant attribute. The hold call is removed: the app needs Voice Code 0.2.11 or later.

## 0.3.5 — 2026-12-19 — 4556174aabe6

### Functional changes
- Each Connect starts with the voice off. The microphone keeps its setting over Disconnect and Connect until the app ends (REQ-007).
- The entry "Not sent" is removed; the service does not send it any more.

### Bug fixes
- While the voice is off, the app receives no audio of the service, so the volume keys change the media volume and not the call volume (REQ-007).
- When the voice goes on, the service starts to speak only after the app gets its speech again, so the start of an output is not lost (REQ-007).

## 0.3.4 — 2026-12-19 — 36e660572583

### Functional changes
- The app has the new name gustav. Its application ID is `io.github.npstash.gustav.voicecode`: Android installs it as a new app beside the earlier one.

## 0.3.3 — 2026-12-18 — 545b50eff76a

### Functional changes
- The look of the views comes from the Figma file `figma/design.fig`. The build stops and names each part that the file lacks (UI section "Design file").

### UI changes
- The view Conversation has the layout of the design v02: three buttons of the same width, outlined device lists, the conversation in an outlined frame, the icons Copy and Replay beside a reply, and a rounded command field (UI-01).
- The buttons Connection and Voice are dark blue when active, the button Mic is dark red (UI-01).

## 0.3.2 — 2026-12-18 — 04082fd141db

### Functional changes
- The app ignores a key of the local file that it does not know, and does not show it (REQ-026).

### UI changes
- The flames show only the sound of the microphone (REQ-029).
- The circle shows only the speech of the service (REQ-029).
- The flames are 20 % less bright. The circle is 50 % brighter with speech and 2 times brighter without speech (REQ-029).
- The six background colours are 20 % brighter (REQ-029).

### Bug fixes
- At a large font size, the status area shows all three lines (UI-01).

## 0.3.1 — 2026-12-18 — 0ece659c4873

### UI changes
- The entries and the device lists have a background at 30 % opacity (UI-01).
- The status area has a fixed height of three lines. A new status line does not move the buttons, the lists or the chat (UI-01).
- A long error scrolls in its status line (UI-01).
- Try now uses the full height of the status area as its touch area (UI-01).
- The six background colours are much deeper (REQ-029).
- The flames are symmetrical, yellow to red, and a quiet flame is smaller (REQ-029).
- The loudness circle is larger and brighter (REQ-029).

## 0.3.0 — 2026-12-17 — 0558ceddf3c6

### Functional changes
- The input device and the output device are two lists (REQ-010).
- Hearing aids are an output device. While they are connected, the app opens the voice link of a headset or a car itself (REQ-010).
- The settings list each output device that the app saw. A device that is not connected can be swiped away (REQ-025).

### UI changes
- The view Conversation has a new layout: status lines, one row with Connection, Mic and Voice, and the two device lists (UI-01).
- The background shows the colour of the state (REQ-029).
- The background Flames shows the bands of the microphone as flames and a circle for the speech. Plain shows only the colour (REQ-029).

## 0.2.1 — 2026-12-17 — 259c0a59fbc9

### Bug fixes
- The chat stays above the keyboard (UI-01).
- Voice on ends the hold one time only.

## 0.2.0 — 2026-12-17 — 22e76992ec9d

### Functional changes
- The button Voice switches the audio in both directions off and on. The connection and the chat continue (REQ-007).
- Speech during a call or with the voice off is not spoken later.
- Each reply and each notice has Copy and Replay, also in the history. No replay with the voice off or during a call (REQ-028).
- The app waits 5 s for the voice link of a Bluetooth device, e.g. of a car (REQ-010).
- A tap on a device with no voice link asks for the link again (REQ-010).
- The app uses a released Bluetooth device again when Android reports its voice link open (REQ-010).

### UI changes
- The device list is in the row of the buttons. The view Devices is removed (UI-01).
- The microphone button is red while it is open. The voice button is blue while it is on (UI-01).
- The notification has only Disconnect, the microphone and the voice.

## 0.1.10 — 2026-12-16 — 595b6f617b3b

### Functional changes
- Another app that records at the start of the audio is a call at once (REQ-008).
- A released Bluetooth device stays released until Use, a selection or a new connection of the device (REQ-010).

### Bug fixes
- An empty local file is as no file. The view Settings can write it (REQ-026).

## 0.1.9 — 2026-12-16 — 220d585155b4

### Bug fixes
- The app stops the recorder only when the user switched the microphone off (REQ-007).

## 0.1.8 — 2026-12-16 — db0182042b64

### Bug fixes
- The app stops a recorder that runs while the microphone is off (REQ-007).
- The app counts its own recorders for each room, so its own recording is not a call (REQ-008).
- A write of the local file cannot leave a damaged file (REQ-024).

## 0.1.7 — 2026-12-16 — 2f95d335c218

### Bug fixes
- Only a recording of another app is a call (REQ-008).
- The headset stays in each case while the app has no room (REQ-010).
- The app makes no request for the audio focus itself.
- The app does not write over a local file that is not valid JSON (REQ-026).

## 0.1.6 — 2026-12-16 — c215dac93f9d

### Functional changes
- The audio mode and the headset stay while the app has no room (REQ-008, REQ-010).
- A call of another app is found by its recording (REQ-008).

### Bug fixes
- An error of the local file is a problem of Settings. The app starts with the default values (REQ-026).

## 0.1.5 — 2026-12-15 — de98877d229b

### Functional changes
- The action Release closes the voice link of a Bluetooth device and uses the next device (REQ-010).
- Speech during a call is spoken after the call. The app holds the speech at the service.
- The timed tries to join again stop after 5 minutes. A network change, Try now or Connect gives one more round (REQ-004).
- A change of a setting applies at the next login (REQ-025).

### UI changes
- The view Settings says that a change applies at the next login (UI-04).
- A typed command shows only the captions "waits" and "failed" with the reason (REQ-018).
- The notification has Try now while the app makes no timed try.

### Quality attributes
- The audio of a call, the voice link and the calls are state machines with tests on the JVM (QAS-008).

## 0.1.4 — 2026-12-15 — 2cb0761ebd83

### Functional changes
- The app switches the audio on only after the Welcome of the service (REQ-008).
- The audio mode, the device and the voice link stay during a rejoin (REQ-004).
- The waits between logins grow up to 30 s. A network change gives a try at once (REQ-004, QAS-003).

### UI changes
- While the app waits for the next login, the view Conversation shows Try now (UI-01).

## 0.1.3 — 2026-12-15 — 2dbbc7512969

### Bug fixes
- The app repeats a request that fails because the data channel of the room is not open yet.

## 0.1.2 — 2026-12-15 — 948466dd6341

### Functional changes
- A Bluetooth device whose voice link closes without a call is left alone (REQ-010).
- After a call, the app uses the Bluetooth device again (REQ-010).
- The action Use, in the view Conversation and in the notification, uses the Bluetooth device again (REQ-010).
- During a call the app sends no microphone audio and plays no speech (REQ-008).

### UI changes
- The line "No voice link to" names a Bluetooth device without a voice link (UI-01).

## 0.1.1 — 2026-12-15 — 9de7ecaefca6

### Functional changes
- The app selects the audio device from the real route of the system (REQ-010).
- A Bluetooth device with a closed voice link gives the next device. The app tries to open the link again (REQ-010).

### UI changes
- With the microphone off, the state line shows "Microphone off" and the switch has the caution colour (UI-01).
- An entry that was not sent shows "Not sent: too short to be sure" and the texts that the service heard (REQ-017).

### Bug fixes
- The app shows the content items in their order (REQ-017).
- The app sends Hello again after a reconnect, after lost start items and when the service joins again (REQ-004).
- The app waits for a service that left the room, then logs in again (REQ-004).
- The app drops the items of an earlier load of the content.
- The microphone stays after a full reconnect of the SDK (REQ-007).
- A typed command stays in the view when a new load clears the content (REQ-018).

## 0.1.0 — 2026-12-15 — a6c597ac1df0

### Functional changes
- The app logs in with a user ID and a password and joins the room of its user (REQ-001).
- The app connects again after a loss of the connection (REQ-004).
- A second device of the same user replaces the first (REQ-005).
- A foreground service keeps the connection with the screen off (REQ-006).
- The app sends a continuous microphone stream in call mode (REQ-007, REQ-008, REQ-009).
- The user selects the audio device. Without a selection the order is Bluetooth, wired headset, speaker (REQ-010).
- The service speaks the replies (REQ-011).
- The app loads the history of the service at each connect and stores no conversation (REQ-016, REQ-017).
- The user can type a command (REQ-018).
- The settings are a default file and a local file (REQ-024, REQ-025, REQ-026, REQ-027).

### UI changes
- The app has the views Conversation, Commands, Devices and Settings (UI-01, UI-02, UI-04).
- The view Commands shows the command catalog of the service as buttons (REQ-021, UI-02).

### Quality attributes
- A second UI module can replace the UI with one Gradle dependency (QAS-006).
- More receivers can read the content channel (REQ-023, QAS-007).
- The logic has tests on the JVM (QAS-008).
