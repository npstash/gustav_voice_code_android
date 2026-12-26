# ADR-20261221-android_auto_view: A view of the app on Android Auto

- SDD template version: 2
- ADL entry: `20261225-05` in [ADL.md](../ADL.md)
- Name: Fable-5.2
- Commit: 558b7480278b
- Status: Accepted

## Context

The owner uses the app in a car. The phone is in a holder, and the car audio uses Bluetooth. The owner wants a view of the app on the car screen, through Android Auto.

Android Auto is a projection. The phone runs the app, and the car screen shows what the phone gives to the Android Auto host. An app cannot show an activity of its own on the car screen during a drive.

The app already has what a second view needs:

- `core` holds the state and the actions of each view, and no Android UI (ADL 20261214-11). A new UI draws the same states.
- The module `background` draws the flames from a state and the sound.
- The audio of the app does not use Android Auto: the call mode of the phone and the hands-free profile of the car stay (ADL 20261214-16).

The content channel (ADL 20261214-13) was made for a receiver outside the app, e.g. a wireless display. Android Auto needs no such receiver: the app draws the car screen in its own process, from the view states. The issue [#24](https://github.com/npstash/gustav_voice_code_android/issues/24) reviews if the channel is still needed.

## Decision

1. The app gets a view on the car screen of Android Auto. The view runs in the app process.
2. The car view is a second UI on the view state of the conversation of `core`. It sends the actions of that view. It is no receiver of the content channel. `transport` does not change. `core` changes only for the rules of the unlock and of the time limits (items 5 and 6).
3. A module of its own holds the car view. The module `app` gives it the states, the action functions and the sound, as it does for the phone view.
4. The car view shows the conversation with the look of the phone view: the background that the user selected, the state lines, the entries, and the controls of the connection, the microphone, the voice and the audio devices.
5. The car view needs no unlock and gives no unlock:
   - Android Auto can start the app and show the car view without the lock of the phone. The app does not come to the front on the phone.
   - Each action of the car view, also Connect, asks for no lock.
   - The phone screen asks for the lock when it shows for the first time in the process, as before.
   - The phone screen also asks for the lock when it comes to the front during a connection that started from the car view, if no unlock of the last UNLOCK_VALID_TIME is valid. After this unlock, the connection is as one that started on the phone.
   - The unlock after UNLOCK_RENEW_TIME does not change: only the phone screen counts for it.
6. The time limits of REQ-032, REQ-033 and REQ-034 run as before, from the real settings, but have no effect while the car view is visible:
   - A limit whose time ended while the car view is visible takes effect when the car view is no longer visible, also at once.
   - A limit whose condition ended in the meantime has no effect, e.g. after a new conversation entry.
   - REQ-033 counts only while the setting of the voice is really off. After a held REQ-032, the voice goes off when the car view goes away, and the time of REQ-033 starts then.
   - Effects that are due in the same moment come in one order: the voice goes off, then one disconnect with one disconnect alert. Its reason is the reason of the limit whose time ended first.
   - The car view is visible while it is on the car screen. For REQ-034, the phone screen alone still tells if the app is in the background.
7. The test target is the Desktop Head Unit.

## Consequences

- The car screen shows the look of the phone app, during a drive too.
- The car view needs no change of `transport` and no change of the view logics of `core` (QAS-006).
- The app gets an exported service that Android Auto binds to.
- Each person in the car can connect to the agent and see the conversation on the car screen without the lock of the phone.
- A connection can stay for the full time of a drive with the car view on the screen. When the car view goes away, held limits can end the voice and the connection at once.
- `core` gets the car rules of the unlock and of the time limits. REQ-031 to REQ-034 change with the acceptance of this ADR.
- The setting Background of the phone applies to the car view too: with Flames, the car screen shows a moving picture during a drive.
- Not verified: a real car screen.
