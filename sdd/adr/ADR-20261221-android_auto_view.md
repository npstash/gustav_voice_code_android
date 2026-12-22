# ADR-20261221-android_auto_view: A view of the app on Android Auto

- ADL entry: n/a
- Name: Fable-5.2
- Commit: 558b7480278b
- Status: Proposed

## Context

The owner uses the app in a car. The phone is in a holder, and the car audio uses Bluetooth. The owner wants a view of the app on the car screen, through Android Auto.

Android Auto is a projection. The phone runs the app, and the car screen shows what the phone gives to the Android Auto host. An app cannot show an activity of its own on the car screen during a drive.

The state of Android Auto in December 2026, from the documents of Android for Cars:

| Way | During a drive | Own pixels | Install without Google Play |
| --- | --- | --- | --- |
| Car App Library with templates only (categories IoT, messaging, calling) | Yes | No | Only on the Desktop Head Unit |
| Car App Library with a `Surface` (categories navigation, point of interest, weather) | Yes | Yes, below the template | Only on the Desktop Head Unit |
| Media app (`MediaBrowserService`, `MediaSession`) | Yes | No: the host draws the title, the picture and the buttons | Yes, with the developer setting "Unknown sources" |
| Notifications of the style messaging | Yes | No: the host reads the text | Yes, with "Unknown sources" |
| Parked app of the category games (an activity of the app) | No, only parked | Yes | Yes, with "Unknown sources" |

- Android Auto has no category for a voice assistant or for a conversation with an agent.
- The Car App Library 1.8.0 is the stable version (2026-12-16). Car API level 8 is stable on Android Auto.
- An app of the categories navigation, point of interest and weather gets a `Surface` with the permission `androidx.car.app.ACCESS_SURFACE`. The app draws on it with a `VirtualDisplay` and a `Presentation`. The `Presentation` can hold a `ComposeView`.
- `NavigationTemplate` gives the full screen to the `Surface`. It needs the category navigation: Android Auto then handles the app as the navigation app of the drive.
- `MapWithContentTemplate` (Car API level 7) needs the permission `androidx.car.app.MAP_TEMPLATES` and a content template: a list, a pane, a grid or a message. The content covers a part of the `Surface`. The host tells the app the area that stays visible.
- The `Surface` gives no raw touch events. The app gets a scroll, a fling and a scale (Car API level 2) and a click with its position (Car API level 5). Some car screens give none of them.
- The host limits the changes of a template. A change of only a toggle, or of the second text of a row, is a refresh and has no limit.
- The quality rules of Google Play allow only a map on the `Surface`, and no animation. These rules apply to a release on Google Play. The app is a private debug build (ADL 20261214-19).
- The developer setting "Unknown sources" of Android Auto does not apply to an app of the Car App Library. On a real car screen, Android Auto shows such an app only if a trusted source installed it, e.g. an internal test track of Google Play.
- The Desktop Head Unit (DHU) of the Android SDK shows each debug build.

The app already has what a second view needs:

- `core` holds the state and the actions of each view, and no Android UI (ADL 20261214-11). A new UI draws the same states.
- The module `background` draws the flames from a state and the sound.
- The audio of the app does not use Android Auto: the call mode of the phone and the hands-free profile of the car stay (ADL 20261214-16).

The content channel (ADL 20261214-13) was made for a receiver outside the app, e.g. a wireless display. Android Auto needs no such receiver: the app draws the car screen in its own process, from the view states. The issue [#24](https://github.com/npstash/gustav_voice_code_android/issues/24) reviews if the channel is still needed.

## Decision

1. The app gets a view on Android Auto with the Car App Library: a `CarAppService` in the app process.
2. The car view is a second UI on the view state of the conversation of `core`. It sends the actions of that view. It is no receiver of the content channel. `transport` does not change. `core` changes only for the rules of the unlock and of the time limits (items 9 and 10).
3. A new module `car` holds the car view. It depends on `core`, `theme` and `background`, and not on `ui`, `transport` or `app`. The module `app` holds the service class and gives the state, the action function and the sound to the module `car`, as it does for `AppUi`.
4. The app declares the category point of interest, with the permissions `androidx.car.app.MAP_TEMPLATES` and `androidx.car.app.ACCESS_SURFACE`, and the minimum Car API level 7.
5. The car view has one screen with a `MapWithContentTemplate`:
   - The `Surface` shows the conversation, drawn with Compose: the background that the user selected for the phone, with the tone, the state lines with the chat of the agent, and the newest entries in a large type. It draws only in the visible area that the host gives.
   - The content template is a list with four rows: the connection with the actions Connect and Disconnect, a toggle for the microphone, a toggle for the voice, and the audio devices with the device in use. The titles of the rows never change, so that each change is a refresh.
   - The row of the audio devices opens a second screen of Android Auto with the input and the output devices. A select of a device there does the same as in the list of the phone. The host draws this screen, so it needs no touch on the `Surface`.
6. A scroll on the `Surface` moves the entries. The car view needs no other touch on the `Surface`: each action is in the template, which works with each input of a car.
7. The car view has no text input, no view Commands and no view Settings.
8. The service accepts only the known hosts of Android Auto: the allow list of the Car App Library. It accepts no other host, also in the debug build.
9. The car view needs no unlock and gives no unlock:
   - Android Auto can start the app and show the car view without the lock of the phone. The app does not come to the front on the phone.
   - Each action of the car view, also Connect, asks for no lock.
   - The phone screen asks for the lock when it shows for the first time in the process, as before.
   - The phone screen also asks for the lock when it comes to the front during a connection that started from the car view, if no unlock of the last UNLOCK_VALID_TIME is valid. After this unlock, the connection is as one that started on the phone.
   - The unlock after UNLOCK_RENEW_TIME does not change: only the phone screen counts for it.
10. The time limits of REQ-032, REQ-033 and REQ-034 run as before, from the real settings, but have no effect while the car view is visible:
    - A limit whose time ended while the car view is visible takes effect when the car view is no longer visible, also at once.
    - A limit whose condition ended in the meantime has no effect, e.g. after a new conversation entry.
    - REQ-033 counts only while the setting of the voice is really off. After a held REQ-032, the voice goes off when the car view goes away, and the time of REQ-033 starts then.
    - Effects that are due in the same moment come in one order: the voice goes off, then one disconnect with one disconnect alert. Its reason is the reason of the limit whose time ended first.
    - The car view is visible while it is on the car screen. For REQ-034, the phone screen alone still tells if the app is in the background.
11. The test target of the prototype is the Desktop Head Unit.

Ways that were not selected:

- `NavigationTemplate` with the category navigation: the full screen, but the app would take the place of the navigation app of the drive.
- Templates only, with the category IoT or messaging: no own pixels, so the look of the app and the flames are lost. The host can also shorten the text during a drive.
- A media app: it installs without Google Play, but the host draws all, and a media session takes the audio focus of the music of the owner.
- A parked app: it shows the real activity, but never during a drive.

## Consequences

- The car screen shows the look of the phone app, during a drive too.
- The car view needs no change of `transport` and no change of the view logics of `core` (QAS-006).
- The app gets the dependency `androidx.car.app:app` 1.8.0 and an exported service with the intent filter of the Car App Library.
- The debug build does not show on a real car screen without one more step. The owner selects it later: an internal test track of Google Play, which needs a signing key and a developer account, or an install that names Google Play as the installer (`adb install -i com.android.vending`; **not verified**). A media app is the way without this step.
- A release on Google Play is not possible with this view: text and an animation on the `Surface` are against the quality rules.
- A car screen without touch cannot scroll the entries. It shows the newest ones.
- Each person in the car can connect to the agent and see the conversation on the car screen without the lock of the phone.
- A connection can stay for the full time of a drive with the car view on the screen. When the car view goes away, held limits can end the voice and the connection at once.
- `core` gets the car rules of the unlock and of the time limits. REQ-031 to REQ-034 change with the acceptance of this ADR.
- The setting Background of the phone applies to the car view too: with Flames, the car screen shows a moving picture during a drive.
- Not verified: a real car screen, the AGSL shader of the flames in a `VirtualDisplay`, and the visible area on a wide or a portrait car screen.
