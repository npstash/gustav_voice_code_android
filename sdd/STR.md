# System Test Report (STR) — Voice Code Android app

**SDD template version:** 2

## 1. Test run

| Item | Value |
| --- | --- |
| Commit | 5c6326b3085e + changes |
| Version of the app | 0.9.1 |
| Date of the test run | 2026-12-31 |
| Build | With the module `car_projection`: the library file of the Gustav Android Auto SDK 0.2.0 was present |

## 2. Results

| Test framework | Tests passed |
| --- | --- |
| JUnit (the modules `core`, `transport`, `background` and `ui`) | 350 |
| pytest (the design tool) | 37 |

Checks passed: 7

### 2.1 Failed tests

None.

### 2.2 Expected failures

None.

### 2.3 Skipped tests

| Test | Reason |
| --- | --- |
| `tests/roundtrip/roundtrip.py` | It needs the target device and a LiveKit server. |
| `.github/workflows/tests.yml` | It runs only in GitHub Actions. |

## 3. Line coverage

The values are the union of the two test runs: the tests on the JVM and the tests of the design tool. The folder `generated/` holds a file that the build makes.

| Scope | Line coverage |
| --- | --- |
| Project | 77 % |
| `app/` | 0 % |
| `background/` | 100 % |
| `car_projection/` | 0 % |
| `core/` | 98 % |
| `design/` | 72 % |
| `generated/` | 100 % |
| `theme/` | 99 % |
| `transport/` | 57 % |
| `ui/` | 92 % |
| `app/src/*/kotlin/io/github/npstash/gustav/voicecode/Projection.kt` | 0 % |
| `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppAccess.kt` | 0 % |
| `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppGraph.kt` | 0 % |
| `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppPermissions.kt` | 0 % |
| `app/src/main/kotlin/io/github/npstash/gustav/voicecode/MainActivity.kt` | 0 % |
| `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` | 0 % |
| `background/src/main/kotlin/io/github/npstash/gustav/voicecode/background/FlameMotion.kt` | 100 % |
| `background/src/main/kotlin/io/github/npstash/gustav/voicecode/background/FlameShader.kt` | 100 % |
| `background/src/main/kotlin/io/github/npstash/gustav/voicecode/background/FlameTone.kt` | 100 % |
| `background/src/main/kotlin/io/github/npstash/gustav/voicecode/background/Flames.kt` | 100 % |
| `background/src/main/kotlin/io/github/npstash/gustav/voicecode/background/VoiceBackground.kt` | 100 % |
| `car_projection/src/main/kotlin/io/github/npstash/gustav/voicecode/carprojection/ProjectionCarScreen.kt` | 0 % |
| `car_projection/src/main/kotlin/io/github/npstash/gustav/voicecode/carprojection/ProjectionCarService.kt` | 0 % |
| `car_projection/src/main/kotlin/io/github/npstash/gustav/voicecode/carprojection/ProjectionSource.kt` | 0 % |
| `car_projection/src/main/kotlin/io/github/npstash/gustav/voicecode/carprojection/ScreenReturn.kt` | 0 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/AppCore.kt` | 98 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/Limits.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/Access.kt` | 99 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/DisconnectAlerts.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/SessionLimits.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` | 97 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/Calls.kt` | 89 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/ContentItems.kt` | 94 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/FallbackEnum.kt` | 83 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/Wire.kt` | 96 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/ports/Ports.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/ports/ServiceLink.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` | 98 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Commands.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` | 99 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/DeviceMemory.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Devices.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Highlight.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Navigation.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/ServiceSettings.kt` | 97 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Settings.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Tone.kt` | 100 % |
| `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/ViewCalls.kt` | 100 % |
| `design/src/figma_design/__init__.py` | no lines |
| `design/src/figma_design/__main__.py` | 57 % |
| `design/src/figma_design/contract.py` | 100 % |
| `design/src/figma_design/fig_file.py` | 96 % |
| `design/src/figma_design/icons.py` | 100 % |
| `design/src/figma_design/importer.py` | 90 % |
| `design/src/figma_design/kiwi.py` | 93 % |
| `design/src/figma_design/seed.py` | 29 % |
| `design/src/figma_design/tree.py` | 90 % |
| `generated/io/github/npstash/gustav/voicecode/theme/Tokens.kt` | 100 % |
| `theme/src/main/kotlin/io/github/npstash/gustav/voicecode/theme/Design.kt` | 99 % |
| `theme/src/main/kotlin/io/github/npstash/gustav/voicecode/theme/Theme.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` | 0 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudioMachine.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallRoute.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/ConfigFiles.kt` | 78 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/LoginClient.kt` | 42 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Microphone.kt` | 97 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Network.kt` | 0 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/OwnRecorders.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomChanges.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` | 0 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SdkLog.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SendRetry.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SilenceGate.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SoundMeters.kt` | 100 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Sounds.kt` | 67 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SystemCall.kt` | 7 % |
| `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Transport.kt` | 0 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` | 97 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AudioIcons.kt` | 100 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandInput.kt` | 88 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandsScreen.kt` | 92 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` | 94 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` | 95 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceLists.kt` | 99 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceSettings.kt` | 95 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DottedGlow.kt` | 100 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/MarkdownText.kt` | 86 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/PopupHoles.kt` | 100 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/RoundButton.kt` | 100 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ServiceSettings.kt` | 84 % |
| `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/SettingsScreen.kt` | 84 % |
