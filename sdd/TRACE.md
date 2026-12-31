# Requirement Trace (TRACE) — Voice Code Android app

**SDD template version:** 2

## Terms

None.

## 1. Requirements

| Requirement | Container | Component | Module |
| --- | --- | --- | --- |
| REQ-001 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-001 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` |
| REQ-001 | App | login client | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/LoginClient.kt` |
| REQ-001 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-002 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-002 | App | foreground service | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-002 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-041 | App | wiring | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/AppCore.kt` |
| REQ-041 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Navigation.kt` |
| REQ-041 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-041 | App | access of the phone | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppAccess.kt` |
| REQ-041 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-003 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-003 | App | permissions | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppPermissions.kt` |
| REQ-031 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/Access.kt` |
| REQ-031 | App | access of the phone | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppAccess.kt` |
| REQ-031 | App | activity | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/MainActivity.kt` |
| REQ-031 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-040 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-004 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-004 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` |
| REQ-004 | App | network watch | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Network.kt` |
| REQ-004 | App | call audio machine | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudioMachine.kt` |
| REQ-004 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-004 | App | foreground service | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-004 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-004 | App | notification | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-005 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-005 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomChanges.kt` |
| REQ-006 | App | foreground service | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-006 | App | notification | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-032 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/SessionLimits.kt` |
| REQ-032 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-033 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/SessionLimits.kt` |
| REQ-034 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/SessionLimits.kt` |
| REQ-034 | App | activity | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/MainActivity.kt` |
| REQ-035 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/DisconnectAlerts.kt` |
| REQ-035 | App | access of the phone | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/AppAccess.kt` |
| REQ-035 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-007 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-007 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-007 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Microphone.kt` |
| REQ-007 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SilenceGate.kt` |
| REQ-007 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-007 | App | call audio machine | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudioMachine.kt` |
| REQ-007 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-007 | App | notification | `app/src/main/kotlin/io/github/npstash/gustav/voicecode/VoiceService.kt` |
| REQ-007 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` |
| REQ-008 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-009 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` |
| REQ-009 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-010 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-010 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallRoute.kt` |
| REQ-010 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SystemCall.kt` |
| REQ-010 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/OwnRecorders.kt` |
| REQ-010 | App | call audio machine | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudioMachine.kt` |
| REQ-010 | App | call gate | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-010 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Devices.kt` |
| REQ-010 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/DeviceMemory.kt` |
| REQ-010 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-010 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceLists.kt` |
| REQ-010 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceSettings.kt` |
| REQ-011 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-011 | App | room link | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/RoomLink.kt` |
| REQ-016 | App | view logic | — |
| REQ-017 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-017 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| REQ-017 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/MarkdownText.kt` |
| REQ-018 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-018 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-018 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| REQ-036 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandInput.kt` |
| REQ-028 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-028 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-028 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| REQ-028 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/MarkdownText.kt` |
| REQ-042 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-042 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Highlight.kt` |
| REQ-042 | App | model | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/ContentItems.kt` |
| REQ-042 | App | sound meter | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SoundMeters.kt` |
| REQ-042 | App | sound meter | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/Sounds.kt` |
| REQ-042 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/MarkdownText.kt` |
| REQ-042 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| REQ-042 | App | design tokens | `theme/tokens.json` |
| REQ-042 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-043 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| REQ-029 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Tone.kt` |
| REQ-029 | App | sound meter | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/SoundMeters.kt` |
| REQ-029 | App | background | `background` |
| REQ-029 | App | design tokens | `theme/tokens.json` |
| REQ-029 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |
| REQ-019 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-019 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-021 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Commands.kt` |
| REQ-021 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandsScreen.kt` |
| REQ-021 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-037 | App | car service | `car_projection` |
| REQ-037 | App | car screen | `car_projection` |
| REQ-037 | App | wiring | `app/src/projection` |
| REQ-037 | App | audio devices | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/CallAudio.kt` |
| REQ-037 | App | entry | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |
| REQ-037 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-037 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Conversation.kt` |
| REQ-037 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/Access.kt` |
| REQ-037 | App | access | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/access/SessionLimits.kt` |
| REQ-024 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-024 | App | config files | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/ConfigFiles.kt` |
| REQ-025 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Settings.kt` |
| REQ-025 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-025 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/SettingsScreen.kt` |
| REQ-026 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-026 | App | config files | `transport/src/main/kotlin/io/github/npstash/gustav/voicecode/transport/ConfigFiles.kt` |
| REQ-026 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Settings.kt` |
| REQ-026 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/SettingsScreen.kt` |
| REQ-027 | App | model | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/Calls.kt` |
| REQ-027 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/Settings.kt` |
| REQ-027 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/SettingsScreen.kt` |
| REQ-030 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-030 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-030 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| REQ-038 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-038 | App | model | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/model/ContentItems.kt` |
| REQ-038 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/ServiceSettings.kt` |
| REQ-038 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ServiceSettings.kt` |
| REQ-039 | App | session | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/session/Session.kt` |
| REQ-039 | App | view logic | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/view/ServiceSettings.kt` |
| REQ-039 | App | configuration | `core/src/main/kotlin/io/github/npstash/gustav/voicecode/core/config/Configuration.kt` |
| REQ-039 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ServiceSettings.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationView.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ConversationParts.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceLists.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/RoundButton.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DottedGlow.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/PopupHoles.kt` |
| UI-01 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandInput.kt` |
| UI-01 | App | navigation | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |
| UI-01 | App | Compose theme | `theme` |
| UI-02 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/CommandsScreen.kt` |
| UI-02 | App | navigation | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |
| UI-04 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/SettingsScreen.kt` |
| UI-04 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/DeviceSettings.kt` |
| UI-04 | App | navigation | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |
| UI-05 | App | screens | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/ServiceSettings.kt` |
| UI-05 | App | navigation | `ui/src/main/kotlin/io/github/npstash/gustav/voicecode/ui/AppUi.kt` |

## 2. Open issues

None.
