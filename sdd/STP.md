# Software Test Plan (STP) — Voice Code Android app

**SDD template version:** 2

## Terms

None.

## Test environment

Test doubles:

| Test double | Place | Stands for |
| --- | --- | --- |
| `FakeServiceLink` | `tests/core/`, `Fakes.kt` | The port `ServiceLink`: the login endpoint of the service and the LiveKit room. The test gives the answers of the login, of the join and of each RPC call, and the events of the room |
| `FakeAudioDevices` | `tests/core/`, `Fakes.kt` | The port `AudioDevices`: the audio devices of the phone and the audio mode for calls |
| `FakeNetwork` | `tests/core/`, `Fakes.kt` | The port `NetworkWatch`: the changes of the network of the phone |
| `FakeSoundMeter` | `tests/core/`, `Fakes.kt` | The port `SoundMeter` |
| `FakeGate` | `tests/core/`, `Fakes.kt` | The port `VoiceGate`: a call of the phone |
| `FakeConfigStore` | `tests/core/`, `Fakes.kt` | The port `ConfigStore`: the default values and the local file, in memory |
| `FakeForeground` | `tests/core/`, `Fakes.kt` | The port `ForegroundControl`: the foreground service and its notification |
| `FakePermissions` | `tests/core/`, `Fakes.kt` | The port `Permissions`: the answers of the user to the permissions dialog |
| `TestClock` | `tests/core/`, `Fakes.kt` | The port `Clock`: the clock of the test scheduler |
| `ListLog` | `tests/core/`, `Fakes.kt` | The port `AppLog`: it keeps the lines for the test |
| `FakeDeviceLock`, `FakeDisconnectAlert`, `FakeAppExit` | `tests/core/`, `Fakes.kt` | The ports `DeviceLock`, `DisconnectAlert` and `AppExit`: the lock of the phone, the disconnect sound and notification, and the close of the screen |
| `TestApp` | `tests/core/`, `Fakes.kt` | The logic of `core` with a fake of each port |
| `FakeRoom` | `tests/transport/`, `MicrophoneTest.kt` | The room of the LiveKit SDK 2.32.0 for the microphone track: the publications over a full reconnect, and the recorder in the order of the SDK on the target device |
| `FakeSystem` | `tests/transport/`, `CallRouteTest.kt` | The device switch of the SDK and the audio system of Android, as the log of the target device shows them: the route and the voice link of a Bluetooth device |
| Robolectric | `tests/ui/`, `tests/background/` | The Android runtime on the JVM: the tests draw the views without a device |

- The tests of `core` use only the fakes of the ports. No test uses the real service, a LiveKit server or the LiveKit SDK.

Test data:

| Data | Source | Licence |
| --- | --- | --- |
| The examples of the messages of the service, `Examples.kt` in `tests/core/` | Written by hand from the schemas of the room protocol of gustav_voice_code. No test reads the schemas of the service | The licence of this repository |
| The design file `figma/design.fig` and `theme/tokens.json` | Files of this repository: the tests of the design tool read them | The licence of this repository |
| The pictures of the views and of the background | The tests of `ui` and of `background` write them into `.local_assets/test-output/` | Not kept in the repository |

Isolation:

- The tests run on the JVM and in the Python runtime of the design tool, with no device, no emulator and no network. The build resolves the Android runtime of Robolectric as a dependency: a test opens no connection.
- The tests write only into `.local_assets/`: the temporary folder, the home folder of the user and the output folder of each test process are there.

## 1. Automatic tests

- **Framework:** JUnit 4 with Robolectric, through the Gradle tasks `unitTests`, `moduleChecks` and `secondUiCheck`; pytest for `tests/design`
- **Command:** `run.sh test`
- **Marks:** none
- **Needs:** none. CI runs the command on a GitHub runner, with no device and no emulator

| Item | Tests |
| --- | --- |
| REQ-001 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectCallsLoginJoinAndHelloInThisOrder`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aRefusedLoginAndABlockGiveFailedWithoutANewTry`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectNeedsTheConfigurationAndThePermissionToRecord`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aTryThatFailsBeforeTheWelcomeStartsNoAudio`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationOpensSettingsWhenAValueForTheConnectIsMissing`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::connectShowsTheStartItemsAndDisconnectClearsTheViews` |
| REQ-002 | `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::connectShowsTheStartItemsAndDisconnectClearsTheViews` |
| REQ-041 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theExitEndsTheConnectionAndTheServiceBeforeTheApp`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theExitWithoutAConnectionEndsTheApp`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theMenuOpensTheOtherViews`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theExitDoesNotWaitLongerThanTheLimitForTheEndOfTheConnection` |
| REQ-003 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectNeedsTheConfigurationAndThePermissionToRecord`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::theAppAsksForThePermissionsAndConnectsWithoutAFunctionThatTheUserRefused` |
| REQ-004 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aServiceThatIsNotAvailableGivesTriesWithGrowingWaits`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aLostConnectionGivesALoginAndAJoinWithGrowingWaitsUntilOneWorks`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aLostConnectionKeepsTheAudioForALimitedTime`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theWaitsBetweenTwoLoginsGrowAndStartAgainAfterAConnectionThatWorked`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aChangeOfTheNetworkGivesALoginAtOnceAndAConnectOfTheUserDoesNot`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theTimedTriesStopAfterFiveMinutesAndANetworkChangeStartsOneRound`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectAfterADisconnectDuringTheTriesHasTheFullTimeOfTheTimedTries`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomTheAppKeepsTheAudioModeAndTheHeadset`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomNoCallAndNoTryGivesTheHeadsetUp`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theAudioStaysForALimitedTimeWithoutARoomAndStartsAgainAfterIt`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::conversationWithoutTimedTriesSaysThatTheAppWaits`, `tests/transport/io/github/npstash/gustav/voicecode/transport/MicrophoneTest.kt::theMicrophoneWorksAgainAfterAFullReconnect`, `tests/transport/io/github/npstash/gustav/voicecode/transport/MicrophoneTest.kt::aRoomWithoutTheMicrophoneTrackEndsTheConnection`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallAudioMachineTest.kt::eachTimeOfTheMachineHasItsValue` |
| REQ-005 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aSecondDeviceGivesReplacedWithoutARejoin` |
| REQ-006 | `app/build.gradle.kts::manifestCheck` |
| REQ-007 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theHoldEndsOnlyWhenTheTrackSpeechIsBackOrAfterTheWait`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theVoiceOffDropsTheSpeechAndStaysOffAcrossACallAndARejoin`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theButtonsShowTheSettingAndTheFact`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theButtonOfTheCarThatEndsTheCallSwitchesOnlyTheVoiceOff`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aTapOnTheDeviceWithoutAVoiceLinkAsksAgainAndTheVoiceOffKeepsTheList`, `tests/transport/io/github/npstash/gustav/voicecode/transport/MicrophoneTest.kt::noRecorderRunsWhileTheMicrophoneIsOff`, `tests/transport/io/github/npstash/gustav/voicecode/transport/MicrophoneTest.kt::aMuteOfTheServerWithTheSwitchOnGetsNoStopOfTheAppAndTheSoundComesBack`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SilenceGateTest.kt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theVoiceOffFreesTheHeadsetAndTheVoiceOnTakesTheChoiceAgain`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theButtonsShowTheSettingAndTheFact`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theVoiceCannotGoOnDuringACall`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::withoutAConnectionTheButtonsAreDisabled`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::theMicrophoneSwitchMutesTheTrackAndKeepsTheConnection` |
| REQ-009 | `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::theMicrophoneSwitchMutesTheTrackAndKeepsTheConnection` |
| REQ-010 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theServiceDropsItsSpeechWhileTheVoiceGateIsClosed`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theDeviceListHasAFixedOrderAndNoEarpiece`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theButtonOfTheCarThatEndsTheCallSwitchesOnlyTheVoiceOff`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aTapOnTheDeviceWithoutAVoiceLinkAsksAgainAndTheVoiceOffKeepsTheList`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatTheUserMovesAwayIsLeftAloneUntilItConnectsAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatStaysConnectedWaitsForTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatReallyDisconnectsGivesTheNextDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCarKitWhoseVoiceLinkDoesNotOpenGivesTheSpeakerAndWaitsForTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCarThatReportsItsRouteLateIsUsed`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::anOpenLinkWithNoRouteEndsTheWaitOneTime`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::afterACallTheAppUsesTheHeadsetAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theTriesAfterACallAreLimited`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLinkThatClosesAMomentBeforeTheCallIsRestoredAfterIt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aDeviceThatIsGoneAtTheEndOfTheCallGivesTheNextDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCallOfAnotherAppThatTakesTheAudioFocusIsACall`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theUserCanSelectAnotherDeviceThanTheBluetoothDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theOrderOfTheLogOfTheVersion013AtARejoinKeepsTheHeadset`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLinkThatDoesNotOpenAtTheStartOfTheAudioGetsOneNewTry`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLateReportOfTheTryBeforeDoesNotEndTheAskOfTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatTheUserTakesAwayAfterACallIsLeftAlone`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCallThatClosesTheLinkWithNoReportOfTheRouteStillGivesTheHeadsetBack`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomTheAppKeepsTheAudioModeAndTheHeadset`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLossOfTheFocusWithNoEndIsACallOnlyWhileAnotherAppRecords`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aRecorderOfARoomThatEndedIsNoOtherAppAtTheNextStartOfTheAudio`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aRecordingOfAnotherAppClosesTheGateOneTimeAndTheOwnRecorderIsNoOtherApp`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomNoCallAndNoTryGivesTheHeadsetUp`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theAudioStaysForALimitedTimeWithoutARoomAndStartsAgainAfterIt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theVoiceOffFreesTheHeadsetAndTheVoiceOnTakesTheChoiceAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theOrderOfTheLogOfTheVersion013WithASelectionOfTheSpeakerKeepsTheSpeaker`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallAudioMachineTest.kt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/OwnRecordersTest.kt::eachRoomHasItsOwnRecorderAndARoomThatEndedCountsNoMore`, `tests/transport/io/github/npstash/gustav/voicecode/transport/OwnRecordersTest.kt::aRecorderWhoseStopNeverComesCountsOnlyWhileAndroidCanHaveItsRecording`, `tests/transport/io/github/npstash/gustav/voicecode/transport/OwnRecordersTest.kt::theReportsGiveTheOwnRecordersBeforeTheFirstNumberOfTheRecordings`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SystemCallTest.kt::onlyTheDeviceThatTheAppAskedForIsTheBluetoothRoute`, `tests/core/io/github/npstash/gustav/voicecode/core/DevicesTest.kt::theAppKeepsTheDevicesThatItSawAndTheUserSwitchesThemOffOrRemovesThem`, `tests/core/io/github/npstash/gustav/voicecode/core/DevicesTest.kt::aHeadsetInUseBringsItsOwnMicrophone`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theListScrollsToTheDeviceInUseAndMarksTheDeviceWithoutAVoiceLink`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aHeadsetInUseTakesTheChoiceOfTheMicrophoneAway`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::withTheSpeakerTheUserSelectsTheMicrophone`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::settingsSwitchADeviceOffAndASwipeRemovesADeviceThatIsNotConnected` |
| REQ-011 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aMissingTrackSpeechGivesOneRejoinAndThenANote`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::noRejoinFollowsWhileTheAppDoesNotNeedTheTrackSpeech`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theTrackSpeechOfTheRoomBeforeDoesNotCountInANewRoom`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theWaitForTheTrackSpeechStartsWhenTheServicePublishesIt`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theNoteOfTheMissingAudioStaysInANewLoadAndEndsWithTheVoice` |
| REQ-016 | `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::connectShowsTheStartItemsAndDisconnectClearsTheViews` |
| REQ-017 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationShowsTheHistoryThenEachNewEntry`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::anEntryOfTheHistoryLooksAsANewEntry`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aReplyAndANoticeShowMarkdownAndCopyGivesTheTextWithoutTheMarks`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::aTypedCommandGoesOutAndShowsItsDelivery` |
| REQ-018 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationShowsTheDeliveryResultAtItsEntry`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationSendsNothingWithoutAConnection`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aTypedCommandShowsOnlyTheCaptionsWaitsAndFailed`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::aTypedCommandGoesOutAndShowsItsDelivery` |
| REQ-019 | `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::eachStateOfTheConversationGivesItsPhase`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theStatusLineShowsThePhaseOfTheConversation` |
| REQ-021 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsRunACommandAndAChoiceWithAValue`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsStartEmptyAtEachConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::theViewCommandsRunsACommandOfTheServiceAndShowsItsOutput` |
| REQ-024 | `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::withoutALocalFileEachValueIsTheDefault`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::validLocalValuesWinAndOtherValuesGiveTheDefaultWithAReason` |
| REQ-025 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aChangeOfTheGuardInTheSettingsGoesToTheServiceAtOnceWithoutAConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::settingsWriteAValidValueAndKeepTheOldValueOtherwise`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theAppDisconnectsAfterTheTimeInTheBackgroundAndTheFrontStartsTheTimeAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt::aWriteThatFailsKeepsTheLocalFileFromBefore`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::settingsSendTheChoiceOfTheDialogAndTheReset`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::theReachOfTheHighlightIsAWholeNumberFrom1To30AndAppliesAtOnce` |
| REQ-026 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aLocalFileThatTheAppCannotReadOrWriteIsAProblemOfTheViewSettings`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::validLocalValuesWinAndOtherValuesGiveTheDefaultWithAReason`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::aLocalFileThatIsNotJsonGivesTheDefaultsAndAReason`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::aLocalFileWithNoContentIsAsNoFile`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::aWriteDoesNotReplaceALocalFileThatIsNotJson`, `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt::aLocalFileThatCannotBeReadIsAProblemAndTheDefaultValuesApply`, `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt::aWriteThatFailsKeepsTheLocalFileFromBefore`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::settingsDrawTheValuesAndSendAChange` |
| REQ-027 | `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::theLoginRequestHasTheUsernameAndThePasswordAndItsTextHasNoPassword`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::noLogLineHasThePasswordOrTheToken`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theTextFormOfASettingsActionDoesNotHaveItsValue` |
| REQ-028 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aReplyCanBeSpokenAgainAndStopped`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aTextOfTheAgentHasTheIconsCopyAndReplay`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::withTheVoiceOffTheReplayIsDisabledAndTheCopyIsNot`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aReplyAndANoticeShowMarkdownAndCopyGivesTheTextWithoutTheMarks`, `tests/ui/io/github/npstash/gustav/voicecode/ui/MarkdownPlainTextTest.kt::*` |
| REQ-042 | `tests/core/io/github/npstash/gustav/voicecode/core/HighlightTest.kt::*`, `tests/core/io/github/npstash/gustav/voicecode/core/SpeechHighlightTest.kt::*`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::theFirstSoundAndEachSoundAfterASilenceIsAStart`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::aShortPauseInTheSoundIsNoNewStart`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::theServiceGivesEachStartOfItsSoundWithItsTime`, `tests/ui/io/github/npstash/gustav/voicecode/ui/MarkdownShownTest.kt::*`, `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::thePeakOfTheHighlightHasItsColour`, `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::withoutAPeakTheTextHasNoHighlight` |
| REQ-043 | `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::aReplayShowsItsBubbleAlsoFarUpAndANewEntryWaitsForTheEndOfTheSpeech`, `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::aPauseAfterTheKnownWordsIsNoEndOfTheSpeech`, `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::aScrollOfTheUserStopsTheMoveToTheNewestEntryAfterTheSpeech`, `tests/ui/io/github/npstash/gustav/voicecode/ui/HighlightViewTest.kt::anEntryThatTheListDropsDoesNotMoveTheListBackToTheSpokenEntry` |
| REQ-029 | `tests/core/io/github/npstash/gustav/voicecode/core/ToneTest.kt::eachCombinationHasItsColour`, `tests/core/io/github/npstash/gustav/voicecode/core/ToneTest.kt::theMicrophoneMovesThePictureOnlyWhileSpeechIsACommand`, `tests/core/io/github/npstash/gustav/voicecode/core/FunctionalTest.kt::theSpeechOfTheServiceMovesOnlyTheCircleAndTheMicrophoneMovesOnlyTheFlames`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::aToneIsInItsBandFromLowToHigh`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::aLouderSoundHasHigherValuesAndEachRateAndChannelCountGivesTheSameBand`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::silenceAndAnOldSoundGiveNothing`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt::anUnsupportedRateGivesSilence`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::halfOfTheEnergyGivesAStrongGlowOnEachBaseColour`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::theGlowRisesWithEachStepOfTheEnergyAndStaysBelowItsLimit`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::whiteTextIsReadableOnTheBrightestPoint`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::aFlameIsRedAtItsEdgeAndYellowInItsCore`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::whiteTextIsReadableOnEachColourOfAFlame`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::theFlamesStayAroundTheirLineAndGrowWithTheEnergy`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::theFlamesAreTheSameAboveAndBelowTheirLine`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::eachBandHasItsOwnFlame`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::theCircleIsClearWithoutSpeechAndLargerAndBrighterWithSpeech`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::thePictureAboveTheFlamesHasOnlyTheHueOfTheBaseColour`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::theFlamesHaveTheirOwnColoursOnEachBaseColour`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameShaderTest.kt::whiteTextIsReadableOnEachPointOfTheLoudestPicture`, `tests/background/io/github/npstash/gustav/voicecode/background/VoiceBackgroundTest.kt::aMovingBackgroundReadsTheSoundAboutThirtyTimesInOneSecond`, `tests/background/io/github/npstash/gustav/voicecode/background/VoiceBackgroundTest.kt::aBackgroundThatDoesNotMoveIsPlainAndReadsNoSound`, `tests/background/io/github/npstash/gustav/voicecode/background/VoiceBackgroundTest.kt::thePowerSavingModeStopsThePictures`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameMotionTest.kt::theMotionFollowsTheBandsAndTheSpeech`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameMotionTest.kt::theCirclePulsesSlowlyWithoutSpeechAndFasterWithSpeech`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::noEnergyGivesTheBaseColour`, `tests/background/io/github/npstash/gustav/voicecode/background/FlameToneTest.kt::moreEnergyIsBrighterAndKeepsTheHue`, `tests/background/io/github/npstash/gustav/voicecode/background/VoiceBackgroundTest.kt::thePlainBackgroundReadsNoSound` |
| REQ-030 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aChangeOfTheGuardInTheSettingsGoesToTheServiceAtOnceWithoutAConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt::theGuardIsOnOrOffAndEachOtherStoredValueIsAProblemAndOff`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theGuardThatIsOffGoesOn`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theGuardThatIsOnGoesOff`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarGuardThatIsOnIsRedAndNotDimmed`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarGuardThatIsOffIsWhiteAndNotDimmed` |
| REQ-038 | `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::theSettingsOfTheServiceShowAndChangeOnlyDuringAConnection`, `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aRefusedChangeOfASettingGivesItsReasonAndKeepsTheValues`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theSettingsOfTheServiceShowTheirTitlesAndSendAChange` |
| REQ-039 | `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aNewPasswordGoesToTheServiceThenIntoTheLocalFile`, `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aPasswordThatTheAppCannotStoreAndALostResultGiveAReason`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theFieldsOfTheNewPasswordHideTheirTextsAndGiveAChange` |
| REQ-031 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::withoutALockOfThePhoneTheAppAsksForNothing`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theStartAndTheConnectAskForTheLockAndAnUnlockIsValidFor30Minutes`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aFailedUnlockAtConnectGivesNoLoginAndClosesTheApp`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aConnectedAppAsksAgainAfter12HoursOnlyInTheForeground`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aFailedRenewalDisconnectsWithTheSoundAndClosesTheApp`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aConnectOfTheCarViewAsksForNoLockAndGivesNoUnlock`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::thePhoneScreenAsksForTheLockDuringAConnectionOfTheCarView`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aFailedUnlockOfThePhoneScreenStopsTheConnectionOfTheCarView`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aValidUnlockApprovesTheConnectionOfTheCarViewWithoutAPrompt`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aConnectionOfThePhoneGivesNoPromptWhenThePhoneScreenComesBack`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theFirstStartDuringAConnectionOfTheCarViewAsksOneTime`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aHeldDisconnectDuringThePromptOfThePhoneScreenWins` |
| REQ-040 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aUserSessionThatEndedGivesANewLoginAndTheHelloHasItsSession`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aUserSessionThatEndedWithAChangedPasswordGivesFailed` |
| REQ-032 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theVoiceGoesOffWithoutANewEntryAndNotWhileTheAgentWorks`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aCallDoesNotChangeTheTimeOfTheVoiceOff`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceWithoutRepliesGoesOffOnlyWhenTheCarViewGoesAway`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aNewEntryRemovesTheHeldVoiceOffAndTheTimeStartsAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::afterAHeldVoiceOffTheTimeOfTheVoiceOffStartsWhenTheCarViewGoesAway`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceWithoutRepliesAndTheBackgroundGiveTheVoiceOffAndOneDisconnect`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theCarViewDoesNotStartTheTimersAgain` |
| REQ-033 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theAppDisconnectsAfterTheVoiceWasOffAlsoFromTheConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aCallDoesNotChangeTheTimeOfTheVoiceOff`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceOffDisconnectsOnlyWhenTheCarViewGoesAway`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::afterAHeldVoiceOffTheTimeOfTheVoiceOffStartsWhenTheCarViewGoesAway`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceOffAndTheBackgroundGiveOneDisconnectWithTheReasonOfTheLimitThatEndedFirst`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aHeldDisconnectDuringThePromptOfThePhoneScreenWins` |
| REQ-034 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theAppDisconnectsAfterTheTimeInTheBackgroundAndTheFrontStartsTheTimeAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theBackgroundDisconnectsOnlyWhenTheCarViewGoesAway`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceWithoutRepliesAndTheBackgroundGiveTheVoiceOffAndOneDisconnect`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceOffAndTheBackgroundGiveOneDisconnectWithTheReasonOfTheLimitThatEndedFirst` |
| REQ-035 | `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::aFailedRenewalDisconnectsWithTheSoundAndClosesTheApp`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theAppDisconnectsAfterTheVoiceWasOffAlsoFromTheConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::theAppDisconnectsAfterTheTimeInTheBackgroundAndTheFrontStartsTheTimeAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/AccessTest.kt::onlyAnEndWithoutTheDisconnectOfTheUserGivesTheAlert`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceWithoutRepliesAndTheBackgroundGiveTheVoiceOffAndOneDisconnect`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::theVoiceOffAndTheBackgroundGiveOneDisconnectWithTheReasonOfTheLimitThatEndedFirst`, `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt::aHeldDisconnectDuringThePromptOfThePhoneScreenWins` |
| REQ-036 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aKeyOfAHardwareKeyboardGoesIntoTheCommandFieldAndEnterSendsTheText`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::withoutAConnectionEnterKeepsTheText`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::inTheCommandFieldTheArrowsMoveTheCursorAndEscLeavesTheField`, `tests/ui/io/github/npstash/gustav/voicecode/ui/CommandInputTest.kt::*` |
| REQ-037 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarHasTheButtonsAtTheBottomAndNoCommandFieldNoCopyAndNoMenu`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarHasLargerEntriesThanTheTelephone`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarOffersNoWorkspaceThatNeedsAName`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarViewHasTheSameSizeAtEachResolutionAndDensity`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarViewOpensWithAllLinesOfTheNewestReply`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNewAreaOfTheCarKeepsAllLinesOfTheNewestReplyVisible`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNarrowCarAreaShowsAllButtons`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarGuardThatIsOnIsRedAndNotDimmed`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theCarGuardThatIsOffIsWhiteAndNotDimmed` |
| UI-01 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::conversationDrawsItsStateAndSendsItsActions`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::conversationWithoutAConnectionShowsTheReasonAndConnect`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aNewStatusLineDoesNotMoveTheOtherParts`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aLongErrorStaysOneLineInTheFrameOfTheConversation`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::aLongErrorStaysOneLineAlsoAtALargeFontScale`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theStatusLineShowsThePhaseOfTheConversation`, `tests/ui/io/github/npstash/gustav/voicecode/ui/AgentColorsTest.kt::eachAgentColourHasAContrastOfAtLeastThreeOnEachTone`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theBarHasTheButtonsInTheirOrder`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theStatusOfTheWorkIsBelowTheConversation`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNewErrorKeepsTheNewestEntryVisible`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::withoutAConnectionTheErrorIsBelowTheConversation`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theDeviceListsOpenAndCloseAsAPopup`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aPopupHidesTheContentButNotTheBackground`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theProgramOfTheGlowCompiles`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theChatListOpensAndClosesAfterTheChangeOfTheChat`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theButtonSendWaitsForAText`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theMenuOpensTheOtherViews`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theGuardThatIsOffGoesOn`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theGuardThatIsOnGoesOff`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::inLandscapeTheButtonsAreAtTheRightSide`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::inALowWindowEachButtonIsVisible`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNewChatClosesTheChatListAndARefusalStays`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNewChatInAWorkspaceTakesAWorkspaceOfTheList`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theLineOfTheBackgroundTasksIsBetweenTheWorkAndTheError`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aFailedCallDoesNotCloseTheChatListWithAnOlderAnswer`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theAreaBesideThePopupIsNoParentOfThePopup`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::aNarrowWindowShowsEachButtonInFull` |
| UI-02 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::commandsDrawTheListAndTheOutputAndSendTheChoices`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::anotherViewHasOnlyTheButtonClose`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::inLandscapeAnotherViewHasTheButtonCloseAtTheRightSide` |
| UI-04 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::settingsSwitchADeviceOffAndASwipeRemovesADeviceThatIsNotConnected`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::settingsSendTheChoiceOfTheDialogAndTheReset`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::withAMissingValueTheSettingsShowOnlyTheConnection`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::withAllValuesOfTheConnectionTheSettingsShowEachValue` |
| UI-05 | `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theSettingsOfTheServiceShowTheirTitlesAndSendAChange`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ScreensTest.kt::theFieldsOfTheNewPasswordHideTheirTextsAndGiveAChange`, `tests/ui/io/github/npstash/gustav/voicecode/ui/ConversationLayoutTest.kt::theUserSettingsAreAViewOfTheirOwn` |
| QAS-004 | `app/build.gradle.kts::manifestCheck` |
| QAS-006 | `build.gradle.kts::secondUiCheck`, `build.gradle.kts::moduleChecks` |
| QAS-008 | `build.gradle.kts::moduleChecks`, `.github/workflows/tests.yml` |
| DESIGN 6.1: App: Android | `app/build.gradle.kts::manifestCheck` |
| DESIGN 6.1: App: Voice Code | `tests/transport/io/github/npstash/gustav/voicecode/transport/LoginOutcomeTest.kt`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectCallsLoginJoinAndHelloInThisOrder`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aRefusedLoginAndABlockGiveFailedWithoutANewTry`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aServiceThatIsNotAvailableGivesTriesWithGrowingWaits`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aLostConnectionGivesALoginAndAJoinWithGrowingWaitsUntilOneWorks`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectionThatEndsAtOnceGivesLoginsWithGrowingWaits`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::disconnectStopsTheTries`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::afterAReconnectOfTheSdkTheAppSendsHelloAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aCallThatTheServiceRefusesForAMissingHelloComesAgainAfterAHello`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aSecondDeviceGivesReplacedWithoutARejoin`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::contentItemsThatComeOutOfOrderAreGivenInTheOrderOfSeq`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theStartItemsInAWrongOrderDoNotLoseAnItem`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aRealGapInSeqIsAcceptedAfterTheOrderWaitWithAWarning`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aRefusedHelloGivesFailedAndAnotherErrorGivesANewTry`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aHelloThatTheServiceDoesNotAcceptYetComesAgainThenTheAppJoinsAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::anAddressThatTheAppCannotUseGivesFailedWithoutANewTry`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aRejoinKeepsTheMicrophoneSwitchOfTheUser`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectNeedsTheConfigurationAndThePermissionToRecord`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::anItemOfTheLoadBeforeIsDroppedAndDoesNotBreakTheNewLoad`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theItemsOfTheNewLoadThatComeBeforeTheWelcomeAreKept`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aMuteAppliesAtOnceAndAnUnmuteWaitsForTheWelcome`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aLoadWithoutItsFirstItemGivesANewHelloThenARejoin`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aServiceThatLeavesAndJoinsAgainGetsAHelloInTheSameRoom`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aJoinOfTheServiceBeforeItsLeaveKeepsTheRoomIfTheServiceAnswers`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aServiceThatDoesNotComeBackGivesANewLogin`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aJoinOfTheServiceDuringAReconnectOfTheSdkWaitsForItsEnd`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aHelloOfACallThatEndsAfterTheConnectionChangesNothing`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aHelloOfACallDoesNotGiveConnectedDuringAReconnectOfTheSdk`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theItemsThatWaitForAHelloEndWithTheirConnection`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::anItemThatTheAppCannotUseCountsInTheOrder`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aHelloBeforeTheServiceRegisteredItsMethodsComesAgain`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theWaitForTheServiceDoesNotEndAReconnectOfTheSdk`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aReconnectOfTheSdkWithoutItsEndGivesANewJoin`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theStateConnectedShowsNoReasonOfTheStateBefore`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aTryThatFailsBeforeTheWelcomeStartsNoAudio`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aLostConnectionKeepsTheAudioForALimitedTime`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theWaitsBetweenTwoLoginsGrowAndStartAgainAfterAConnectionThatWorked`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aChangeOfTheNetworkGivesALoginAtOnceAndAConnectOfTheUserDoesNot`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aConnectAfterADisconnectDuringTheTriesHasTheFullTimeOfTheTimedTries`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theTimedTriesStopAfterFiveMinutesAndANetworkChangeStartsOneRound`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aChangeOfTheGuardInTheSettingsGoesToTheServiceAtOnceWithoutAConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theServiceDropsItsSpeechWhileTheVoiceGateIsClosed`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theVoiceOffDropsTheSpeechAndStaysOffAcrossACallAndARejoin`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::theHoldEndsOnlyWhenTheTrackSpeechIsBackOrAfterTheWait`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::helloHasTheProtocolAndTheVersionAndWelcomeNeedsItsLoad`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aUserSessionThatEndedGivesANewLoginAndTheHelloHasItsSession`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::theSettingsAndThePasswordOfTheServiceHaveTheirMessages` |
| DESIGN 6.1: App: configuration files | `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt::aWriteReplacesTheLocalFileInOneStepAndKeepsOnlyTheLocalKeys` |
| DESIGN 6.2.1 | `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::aForegroundServiceThatDoesNotStartGivesFailed` |
| DESIGN 6.2.1: ServiceLink | `tests/transport/io/github/npstash/gustav/voicecode/transport/LoginOutcomeTest.kt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/RoomChangesTest.kt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/MicrophoneTest.kt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/SendRetryTest.kt` |
| DESIGN 6.2.1: AudioDevices | `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatTheUserMovesAwayIsLeftAloneUntilItConnectsAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatStaysConnectedWaitsForTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatReallyDisconnectsGivesTheNextDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCarKitWhoseVoiceLinkDoesNotOpenGivesTheSpeakerAndWaitsForTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCarThatReportsItsRouteLateIsUsed`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::anOpenLinkWithNoRouteEndsTheWaitOneTime`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::afterACallTheAppUsesTheHeadsetAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theTriesAfterACallAreLimited`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLinkThatClosesAMomentBeforeTheCallIsRestoredAfterIt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aDeviceThatIsGoneAtTheEndOfTheCallGivesTheNextDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCallOfAnotherAppThatTakesTheAudioFocusIsACall`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theUserCanSelectAnotherDeviceThanTheBluetoothDevice`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theOrderOfTheLogOfTheVersion013AtARejoinKeepsTheHeadset`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLinkThatDoesNotOpenAtTheStartOfTheAudioGetsOneNewTry`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLateReportOfTheTryBeforeDoesNotEndTheAskOfTheUser`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aHeadsetThatTheUserTakesAwayAfterACallIsLeftAlone`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCallThatClosesTheLinkWithNoReportOfTheRouteStillGivesTheHeadsetBack`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomTheAppKeepsTheAudioModeAndTheHeadset`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::withoutARoomNoCallAndNoTryGivesTheHeadsetUp`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theAudioStaysForALimitedTimeWithoutARoomAndStartsAgainAfterIt`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theVoiceOffFreesTheHeadsetAndTheVoiceOnTakesTheChoiceAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theOrderOfTheLogOfTheVersion013WithASelectionOfTheSpeakerKeepsTheSpeaker` |
| DESIGN 6.2.1: SoundMeter | `tests/transport/io/github/npstash/gustav/voicecode/transport/SoundMetersTest.kt` |
| DESIGN 6.2.1: VoiceGate | `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::afterACallTheAppUsesTheHeadsetAgain`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aCallOfAnotherAppThatTakesTheAudioFocusIsACall`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aLossOfTheFocusWithNoEndIsACallOnlyWhileAnotherAppRecords`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aRecorderOfARoomThatEndedIsNoOtherAppAtTheNextStartOfTheAudio`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::aRecordingOfAnotherAppClosesTheGateOneTimeAndTheOwnRecorderIsNoOtherApp`, `tests/transport/io/github/npstash/gustav/voicecode/transport/CallRouteTest.kt::theVoiceOffFreesTheHeadsetAndTheVoiceOnTakesTheChoiceAgain` |
| DESIGN 6.2.1: NetworkWatch | STP-OI-02 |
| DESIGN 6.2.1: ConfigStore | `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt` |
| DESIGN 6.2.1: ForegroundControl | STP-OI-02 |
| DESIGN 6.2.1: Permissions | STP-OI-02 |
| DESIGN 6.2.1: Clock | STP-OI-02 |
| DESIGN 6.2.1: AppLog | STP-OI-02 |
| DESIGN 6.2.1: DeviceLock | STP-OI-02 |
| DESIGN 6.2.1: DisconnectAlert | STP-OI-02 |
| DESIGN 6.2.1: AppExit | STP-OI-02 |
| DESIGN 6.2.2: Audio devices | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::theDeviceListHasAFixedOrderAndNoEarpiece`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aTapOnTheDeviceWithoutAVoiceLinkAsksAgainAndTheVoiceOffKeepsTheList`, `tests/core/io/github/npstash/gustav/voicecode/core/DevicesTest.kt::theAppKeepsTheDevicesThatItSawAndTheUserSwitchesThemOffOrRemovesThem`, `tests/core/io/github/npstash/gustav/voicecode/core/DevicesTest.kt::aHeadsetInUseBringsItsOwnMicrophone` |
| DESIGN 6.2.2: Commands | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsRunACommandAndAChoiceWithAValue`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsShowTheMessageOfARefusedCall`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsStartEmptyAtEachConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsKeepARunningCommandWithoutItsResultInANewLoad` |
| DESIGN 6.2.2: Conversation | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationShowsTheHistoryThenEachNewEntry`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationReplacesItsContentAfterANewHello`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationShowsTheDeliveryResultAtItsEntry`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationRemovesItsOwnEntryWhenTheServiceChangedTheText`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationSendsNothingWithoutAConnection`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationKeepsATypedCommandWithoutItsResultInANewLoad`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationTakesTheMicrophoneSwitchOnlyFromTheSession`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationShowsATypedCommandOfTheHistoryOneTime`, `tests/core/io/github/npstash/gustav/voicecode/core/SpeechHighlightTest.kt::*` |
| DESIGN 6.2.2: Navigation | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::conversationOpensSettingsWhenAValueForTheConnectIsMissing` |
| DESIGN 6.2.2: Settings | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::settingsWriteAValidValueAndKeepTheOldValueOtherwise` |
| DESIGN 6.2.2: User settings | `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::theSettingsOfTheServiceShowAndChangeOnlyDuringAConnection`, `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aRefusedChangeOfASettingGivesItsReasonAndKeepsTheValues`, `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aNewPasswordGoesToTheServiceThenIntoTheLocalFile`, `tests/core/io/github/npstash/gustav/voicecode/core/ServiceSettingsTest.kt::aPasswordThatTheAppCannotStoreAndALostResultGiveAReason` |
| DESIGN 6.2.3 | `tests/core/io/github/npstash/gustav/voicecode/core/CarAccessTest.kt` |
| DESIGN 8.1 | `tests/core/io/github/npstash/gustav/voicecode/core/ConfigurationTest.kt`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::theLoginMessagesKeepTheSecretsOutOfTheirText`, `tests/core/io/github/npstash/gustav/voicecode/core/DevicesTest.kt::aStoredListThatIsNotValidStartsEmpty`, `tests/transport/io/github/npstash/gustav/voicecode/transport/ConfigFilesTest.kt::theDefaultFileOfTheApkIsValidAndNamesNoHostAndNoUser`, `tests/core/io/github/npstash/gustav/voicecode/core/SessionTest.kt::noLogLineHasThePasswordOrTheToken` |
| DESIGN 8.2 | `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::commandsStartEmptyAtEachConnect`, `tests/core/io/github/npstash/gustav/voicecode/core/ViewLogicTest.kt::aTapOnTheDeviceWithoutAVoiceLinkAsksAgainAndTheVoiceOffKeepsTheList` |
| DESIGN 8.3 | `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::eachContentItemGivesItsType`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::aContentItemWithoutARequiredFieldIsNotValid`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::aContentItemWithAWrongTypeOfAFieldIsNotValid`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::anUnknownFieldIsIgnoredAndAMissingOptionalFieldIsNull`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::anEntryWithTheSpokenTextAndTheWordsGivesThemAndAnEntryWithoutThemGivesNull`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::aSpeechTimingItemGivesItsEntryAndItsWords`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::anItemOfAnUnknownTypeIsDropped`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::aValueThatTheAppDoesNotKnowGivesTheUnknownValueAndAValidItem`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::theNoteOfAChoiceIsAnOptionalField`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::theSettingsAndThePasswordOfTheServiceHaveTheirMessages`, `tests/core/io/github/npstash/gustav/voicecode/core/WireTest.kt::aWordHasItsPlaceInTheTextOfTheEntryAndAWordWithoutItIsNotValid` |
| DESIGN 9 | `tests/design/test_design.py::test_the_tokens_file_agrees_with_the_design_file`, `tests/design/test_design.py::test_a_changed_gradient_in_the_design_changes_the_colour_and_the_core_of_a_circle` |
| DESIGN 9.2 | `app/build.gradle.kts::manifestCheck` |
| DESIGN 9.3 | `tests/design/test_design.py::test_the_content_of_a_file_is_the_same_after_a_decode_and_an_encode`, `tests/design/test_design.py::test_the_design_file_of_the_app_has_each_part_and_no_unknown_part`, `tests/design/test_design.py::test_the_tokens_file_agrees_with_the_design_file`, `tests/design/test_design.py::test_each_variant_of_each_component_set_is_in_the_design_file`, `tests/design/test_design.py::test_a_missing_layer_gives_an_error_that_names_it_and_its_use`, `tests/design/test_design.py::test_an_unknown_component_gives_a_warning_and_no_error`, `tests/design/test_design.py::test_a_changed_gradient_in_the_design_changes_the_colour_and_the_core_of_a_circle`, `tests/design/test_design.py::test_a_file_that_is_not_a_figma_file_gives_an_error`, `tests/design/test_design.py::test_a_hugging_row_without_its_default_sizing_still_hugs`, `tests/design/test_design.py::test_a_required_colour_without_a_solid_fill_gives_an_error`, `tests/design/test_design.py::test_a_screen_without_the_bar_of_buttons_gives_an_error`, `tests/design/test_design.py::test_a_status_line_without_a_line_height_in_px_gives_an_error`, `tests/design/test_design.py::test_a_flame_baseline_at_the_bottom_gives_an_error`, `tests/design/test_design.py::test_the_design_file_has_only_the_parts_that_the_app_reads`, `tests/design/test_design.py::test_the_outline_of_each_icon_becomes_closed_loops`, `tests/design/test_design.py::test_no_instance_has_an_own_size_or_opacity_that_figma_can_drop`, `tests/design/test_design.py::test_a_path_with_an_arc_gives_an_error`, `tests/design/test_design.py::test_a_smooth_curve_after_a_line_starts_without_a_bend`, `tests/design/test_design.py::test_a_circle_without_an_opaque_middle_and_a_soft_edge_gives_an_error`, `tests/design/test_design.py::test_a_car_screen_without_a_height_gives_an_error` |

## 2. Manual tests

- **Framework:** manual
- **Needs:** the target device with the debug build, the service and a LiveKit server

In each manual test, the step "Connect" means: select Connect, then switch the voice on, unless the test says that the voice stays off.

### M-01 — Connect, speak, type and disconnect

Preconditions: Voice Code runs with livekit_bot on; the debug build is on the target device; `config.json` has SERVICE_URL, the user and the password.

1. Open the app and select Connect. Expected: the permissions are asked the first time; the state goes to "connected"; the entries of the history show; the voice is off, and the volume keys show the media volume.
2. Switch the voice on. Expected: sound 1 plays; the volume keys show the call volume.
3. Switch the microphone off and wait 10 s. Expected: the volume keys still show the call volume; the next reply plays.
4. Switch the microphone on and say a short command, e.g. "what is the date today", and stop speaking. Expected: sound 2, then the spoken command shows as an entry; the state shows Working and a status.
5. Wait for the reply. Expected: the reply shows as an entry and is spoken; sound 1 plays; the state shows Listening.
6. Switch the microphone off and speak. Expected: no command goes out; the button is gray with a crossed icon.
7. Switch the microphone on, type a command and send it. Expected: the entry shows the caption "waits" or no caption, then the reply comes.
8. Switch the voice off. Expected: the volume keys show the media volume; the connection stays.
9. Select Disconnect. Expected: the state goes to "disconnected"; the views are empty; the notification is gone.

### M-02 — Echo in the car and with the speaker

Preconditions: as M-01; the phone is in the car, connected to the car over Bluetooth; the engine runs.

1. Connect. Expected: the list marks the car as the device in use within 5 s.
2. Give a command whose reply is long, e.g. "explain the design of this project". Expected: the reply is spoken through the car.
3. Stay silent for the length of 10 replies, with a new command after each reply. Expected: the service gets no utterance from the speech of the replies: no entry and no sound 2 between the commands.
4. Repeat steps 2 and 3 with the speaker of the phone in a quiet room. Expected: the same.

### M-03 — Change of the network and reconnect

Preconditions: as M-01; the phone is on Wi-Fi and has mobile data; the screen is off.

1. Connect and give a command. Expected: the reply is spoken.
2. Switch Wi-Fi off. Expected: the audio returns within RESUME_MAX (5 s); the state shows "reconnecting" and then "connected"; if the app logs in again, the login comes at once after the change of the network (the line "The next login starts at once" in `run.sh logcat`); the audio device and the voice link of a headset do not change.
3. Give a command. Expected: the reply comes in the same agent session: the status in the view Commands shows the same agent session ID as before.
4. Drive through an area with a cell change while connected. Expected: the audio returns within RESUME_MAX (5 s) after each change.
5. Force a full reconnect of the SDK: with the microphone on, turn on the flight mode for 20 s, then turn it off. Expected: the state shows "reconnecting", then "connected". Read `run.sh logcat`: the line "The SDK starts a full reconnect" and the line "The microphone track is in the room again after the reconnect of the SDK" are there, with no new line "Joined the room" between them. A new line "Joined the room" shows a new login: repeat the step with a shorter or a longer time.
6. Speak a command at once after "connected", and do not touch the button of the microphone. Expected: sound 2, and the command shows as an entry.
7. Switch the microphone off and repeat step 5. Expected: after "connected" the microphone is off, and a spoken command gives no entry. The logcat can have the line "The room has no microphone track" and a new line "Joined the room" in place of the line about the track: the app then joined again. Switch the microphone on and speak a command. Expected: the command shows as an entry.

### M-04 — Screen off

Preconditions: as M-01.

1. Connect and switch the screen off. Expected: the notification shows "connected".
2. Give a spoken command every 5 min for SCREEN_OFF_TIME (30 min). Expected: each command goes out and each reply is spoken; the audio has no interruption.
3. Switch the screen on. Expected: the app shows each command and reply of the time.

### M-05 — List of the audio devices

Preconditions: as M-01; a Bluetooth headset and a wired headset are available.

1. Connect and tap the button of the audio devices. Expected: the output list has Automatic, the connected devices and the speaker, and no earpiece; three items show.
2. Connect the Bluetooth headset. Expected: it is in the list before the wired headset; with Automatic, it is in use.
3. Select the speaker. Expected: the audio goes to the speaker at once.
4. Switch the Bluetooth headset off. Expected: it is removed; the app uses the automatic order and shows the new device.

### M-06 — Second device

Preconditions: as M-01; a second phone with the debug build and the same `config.json`.

1. Connect on phone 1 and give a long command.
2. Connect on phone 2 while the command runs. Expected: phone 1 shows "Replaced by another device" and does not connect again; phone 2 shows the history and gets the reply of the command.

### M-07 — Audio round trip

Preconditions: the target device is connected, the speaker on, in a quiet room; a vault of the PC has the key and the secret of the LiveKit server.

1. On Wi-Fi, run `run.sh roundtrip --vault NAME --system NAME ROOM URL --clicks 20`, with the room of the test user and the `wss://` address of the LiveKit server. Expected: the program finds clicks; the echo cancellation of the phone removes the first clicks, so ignore each click without a return; the median round trip of the clicks that it found is at most ROUND_TRIP_MAX (500 ms).
2. Repeat on the mobile network after a quiet time of 60 s: put `run.sh phone on-mobile 60` before the command. Expected: the same.

### M-09 — Local file and the view Settings

Preconditions: the debug build is on the target device; a `config.json` with a SERVICE_URL that is not valid and one unknown key.

1. Put the file with `run.sh config`. Open the view Settings. Expected: the reason of the value that is not valid; the default is used; the unknown key does not show.
2. Change the value in the view to a valid address. Expected: "Applies at the next login, also at an automatic one"; the value is marked local.
3. Read `config.json` with adb. Expected: it holds only the keys that differ from the defaults.
4. Stop the app. Replace `config.json` with a file that the app cannot read, e.g. push a file as the shell user with `adb push` and remove its read rights, or make a folder with this name. Start the app. Expected: the app starts; the view Settings shows "The local file cannot be read: " with the reason, and each value is a default value.
5. Select Connect. Expected: the view Settings shows the missing values; no login.
6. Change a value in the view. Expected: the reason shows at the value with "The value is not written"; the file on the device is as before.
7. Put a file with a JSON syntax error and a password with `run.sh config`, open the view Settings and change a value. Expected: "The local file is not a valid JSON object", and at the value the same text with "The value is not written"; the file on the device is as before.
8. Put a valid file with `run.sh config`. Expected: the command ends with no error, and the view Settings shows the values of the file when the app comes onto the screen.

### M-10 — Wrong password and block

Preconditions: as M-01.

1. Set a wrong password in the view Settings and select Connect. Expected: "Login failed"; no new try.
2. Select Connect four more times. Expected: "Login failed" each time.
3. Set the right password and select Connect. Expected: "Blocked for" with the time until the end of the block, in seconds or in minutes.
4. Select Connect after the end of the block. Expected: a successful connect.

### M-11 — Headphones with two hosts

Preconditions: as M-01; headphones with two hosts are connected over Bluetooth to the target device and, with their dongle, to a PC; the device selection is Automatic; the microphone and the voice are on.

1. Connect with the headphones at the target device. Expected: the headphones are the device in use within 3 s; speech works in the two directions through them.
2. Push the button of the headphones that moves them to the PC. Expected: the headphones stay at the target device: Android holds the voice link.
3. Give a command with a long reply and switch the voice off during the reply. Expected: the speech stops at once; the two buttons are gray, the icon of the voice is crossed and the one of the microphone is not; the microphone sign of Android goes off; the state stays "connected" and the text of the reply shows.
4. Push the button of the headphones and use them at the PC for 5 min. Type a command in the app. Expected: the headphones go to the PC, and their sound has no interruption from the target device; the reply shows as a text and is not spoken.
5. Move the headphones back with their button and switch the voice on. Expected: the headphones are in use within 3 s; nothing from the time before is spoken; speech works in the two directions.
6. Lock the screen and repeat steps 3 to 5 with the actions "Voice off" and "Voice on" of the notification. Expected: the same, with no unlock.
7. With the voice on, switch the voice off, move the headphones to the PC and switch the voice on. Expected: after about 11 s the speaker is in use and the headphones have the mark "no voice link"; no other try follows.
8. Move the headphones back and tap them in the list. Expected: they are in use within 3 s, and the mark goes away.
9. Select the speaker, and then the headphones. Expected: the audio goes to each one.
10. With the speaker selected, switch the voice off and on. Expected: the speaker is the choice and in use.
11. Switch the headphones off. Expected: they are removed from the list.

### M-12 — Microphone switch

Preconditions: as M-01.

1. Connect and switch the microphone off. Expected: its button changes from the active look to the inactive look and its icon is crossed; the state line does not say "Listening"; a spoken command gives no entry.
2. Switch the microphone on. Expected: the button is red with the normal icon; a spoken command gives an entry.
3. Say a word of less than 1 s that the models of the service can write in two ways. Expected: no entry and no sound. Then: with the microphone off, turn on the flight mode for 20 s and turn it off, so that the app joins again; in a second run start the service again; in a third run select Disconnect and Connect and switch the microphone off at once. Expected each time: 2 s after "connected" the microphone sign of Android is off, and `adb shell dumpsys audio` shows no recording of the app; the sign can show for less than 1 s after "connected". Switch the microphone on and off. Expected: the sign shows and goes off.

### M-13 — Phone call

Preconditions: as M-01; the headphones of M-11 are in use; a second phone can call the target device; the target device has an app for calls over the network, e.g. a messenger; the microphone and the voice are on.

1. Call the target device and let it ring for 10 s. Expected: the service gets no utterance from the ringtone or from the room: no entry and no sound 2; no reply is heard in the headphones.
2. Give a command with a long reply, take a call with the headphones while the reply is spoken, speak for 30 s, and end the call. Expected: the reply stops at the start of the call; during the call no entry comes and no reply is heard in the call; during the call the two buttons are gray; after the call the service speaks nothing of the time of the call, and the texts are in the view; the two buttons have their colours again; within 20 s after the end the headphones are "in use" for the app with no action, and a spoken command gives an entry and a spoken reply.
3. Take a call on the phone itself, move it to the headphones in the call screen, and end it. Expected: as step 2.
4. Take a call with the headphones, switch the headphones off during the call, and end the call. Expected: after the end the speaker is in use; no mark "no voice link".
5. Switch the microphone off, take a call and end it. Expected: the microphone is off after the call, and no command goes out.
6. Move the headphones to the PC (the list shows "no voice link"), wait 1 min, take a call on the phone and end it. Expected: the app does not take the headphones after the call; the mark stays.
7. Make a call with the app for calls over the network, with the headphones, and end it. Expected: as step 2.
8. Repeat steps 2 and 3 in a car with a hands-free profile. Expected: as step 2, with the car as the device.
9. Switch the voice off, take a call on the phone, and try to switch the voice on during the call. End the call. Expected: the voice cannot go on during the call; after it the voice is off and can go on.

### M-14 — Tries without the service

Preconditions: as M-01; a Bluetooth headset is connected and plays music of another app; the microphone sign of Android is visible in the status bar when an app records.

1. Stop the service, or set a SERVICE_URL that does not answer, and select Connect. Wait for six tries. Expected: the state shows "reconnecting" with the reason; at no try the microphone sign shows, the music stops or changes its sound, or the headset changes to the voice link; `run.sh logcat` has no line "The audio of the call is on"; the tries come about 5 s, 10 s, 20 s and then 30 s after the try before.
2. Switch Wi-Fi off and on during a wait. Expected: a try comes at once.
3. Start the service and wait. Expected: the state goes to "connected"; only then the microphone sign shows and the headset goes to the voice link; speech works in the two directions.
4. Turn on the flight mode for 40 s, so that the connection ends for good (the line "Left the room" in the logcat), then turn it off. Expected: during this time the headset stays on the voice link and the list shows the same device in use; the microphone sign is off; a login comes at once when the network is back; after "connected" the microphone sign is on and speech works with no new selection of the device.
5. Turn on the flight mode for 2 min. Expected: about 60 s after the line "Left the room", the line "the audio of the call goes off" comes; the headset leaves the voice link and plays music again; the state stays "reconnecting".
6. Turn the flight mode off. Expected: the app connects; the audio is on again and the headset is in use.
7. Connect, speak for 1 min, then stop the service for 10 s and start it. Expected: the first login after the loss comes at once, and the next waits start at 5 s.
8. Stop the service for 7 min with the screen off. Expected: the tries stop about 5 min after the loss; the view Conversation shows "No connection. The app waits for the network."; the notification shows "No connection. Waits for the network"; `run.sh logcat` has the line "The timed tries to connect end" and no login after it; the foreground service runs.
9. Start the service and switch Wi-Fi off and on. Expected: the app connects with no touch.

### M-15 — Restart of the service

Preconditions: as M-01; a way to start the container of the service again on the target host.

1. Connect, give a spoken command and wait for the reply. Expected: the reply is spoken.
2. Start the service again while the app is connected, and do not touch the phone. Expected: the state shows "reconnecting", then "connected" by itself within 60 s after the service runs; the notification follows.
3. Read the view Conversation. Expected: the entries of the history show one time: no entry is there two times, and the command and the reply of step 1 are there.
4. Give a spoken command. Expected: sound 2, the command shows as an entry, and the reply is spoken on the same audio device as before, with no new selection of the device.
5. Send a typed command. Expected: the reply comes.

### M-16 — Replay and copy

Preconditions: as M-01; the history has replies.

1. Select Replay at a reply of the history. Expected: the icon changes to Stop, the reply is spoken, the state shows Speaking, and then the icon is Replay again.
2. Select Replay at a long reply, then Stop. Expected: the speech stops within 1 s.
3. Select Replay at a long reply and, while it plays, Replay at another one. Expected: the first one stops and the second one is spoken.
4. Send a typed command and at once select Replay at a long reply. Expected: the new reply is spoken after the replay, with a pause.
5. Switch the voice off. Expected: each icon Replay is disabled and Copy is not.
6. Select Copy at a reply and paste it into another app. Expected: the whole text of the reply.

### M-17 — Hearing aids

Preconditions: as M-01; hearing aids are connected to the target device.

1. Connect and look at the list. Expected: the hearing aids are in the list with their name.
2. Select them and give a spoken command. Expected: the reply is heard in the hearing aids, and the command shows as an entry.

### M-18 — Hearing aids with headphones, and the background

Preconditions: as M-01; hearing aids and headphones are connected to the target device.

1. Connect and tap the button of the audio devices. Expected: the output list shows the headphones, the hearing aids and the speaker; Automatic takes the headphones, and the input list shows Automatic with their name.
2. Tap the hearing aids and give a command. Expected: the reply is heard in the hearing aids, and the phone microphone takes the command.
3. Tap the headphones. Expected: the headphones are in use within 3 s, with their microphone.
4. Speak, and wait for a reply. Expected: the background is green while the service listens, light red while it works and speaks; the circle grows with the speech, and the flames move.
5. Switch the microphone off, then the voice. Expected: blue, then gray; the picture stands still with the voice off.
6. In Settings, switch the headphones off. Expected: they are not in the list of the view Conversation. Switch Background to Plain. Expected: only the colour.

### M-19 — Unlock

Preconditions: as M-01; the phone has a lock with a fingerprint and a PIN.

1. Close the app from the recent apps and open it. Expected: the prompt of the lock shows.
2. Unlock with the fingerprint and select Connect. Expected: no second prompt; the app connects.
3. Disconnect, wait 31 min, and select Connect. Expected: the prompt shows before the login.
4. Select Cancel in the prompt. Expected: no login; the screen closes; the app is in the recent apps.
5. Remove the lock of the phone, close the app and open it, and select Connect. Expected: no prompt; the app connects.

### M-20 — Time limits

Preconditions: as M-01; VOICE_IDLE_TIMEOUT, VOICE_OFF_TIMEOUT and BACKGROUND_TIME_MAX are 1 min; the phone is connected to a Bluetooth headset.

1. Connect, switch the voice on, and say nothing. Expected: after 1 min the voice goes off and the status area shows "Voice off: no reply for 1 min".
2. Wait 1 min. Expected: the app disconnects and a notification "Disconnected" with the reason shows, with the notification sound.
3. Connect, switch the voice on, and open another app; speak a command each 30 s. Expected: after 1 min the app disconnects, and two falling tones play in the headset.
4. Connect, switch the voice on, and switch the screen off for 2 min while speaking a command each 30 s. Expected: the connection stays.

### M-21 — Markdown and hardware keyboard

Preconditions: as M-01; a Bluetooth keyboard is paired with the phone; the agent can give a reply with Markdown.

1. Connect and ask for a reply with a header, a list, a code block and a link. Expected: the reply shows the Markdown without its marks; a tap on the link opens the browser.
2. Select Copy at the reply and paste it into another app. Expected: the text without the marks.
3. Open the view Settings, close it, then press a letter on the keyboard. Expected: the command field gets the focus and the letter.
4. Type a second line with Shift+Enter, then move the cursor with the four arrow keys. Expected: the cursor moves in the text, and the focus stays in the field.
5. Press Enter. Expected: the command goes out with its two lines, and the field is empty.
6. Type a letter and press Tab. Expected: the focus moves out of the field to the next control.
7. Press a letter, then Esc. Expected: the field gets the focus and the letter, then loses the focus.

### M-22 — Car view

Preconditions: as M-01; the library file of the projection view is in `.local_assets/aauto/` at the build; this debug build is on the phone; "Unknown sources" is on in the developer settings of Android Auto; the phone is connected to a car.

1. Open "Customize launcher" in the settings of Android Auto on the phone. Expected: HoViCo is in the list.
2. Open the launcher of the car and select HoViCo. Expected: the view Conversation of the phone shows on the whole area of the app, with the buttons at the bottom and larger entries; no command field, no Copy and no menu show.
3. Tap the Connection button. Expected: no prompt of the lock on the phone; the button is blue, the status shows "Connected", and the entries of the history show.
4. Tap the Voice button and the Mic button. Expected: the buttons, the colour of the background and the phone app agree.
5. Tap the button of the audio devices, then the speaker, then the car in the output list. Expected: the audio goes to each one, and the list marks it.
6. Drag the entries down and up. Expected: the older entries show, then the newest entry again.
7. Tap the button of the chats and select another chat. Expected: the list closes, and the status shows the chat. Tap the button of the guard two times. Expected: the button is red while the guard is on and white while it is off, never dimmed, and the value in Settings on the phone agrees.
8. Tap Replay at a reply. Expected: the reply is spoken again.
9. Open another app on the car screen, then HoViCo. Expected: the view shows the current state, and the connection stays.
10. Open HoViCo on the phone. Expected: the prompt of the lock shows; after the unlock the connection stays.
11. Repeat step 2 in the Desktop Head Unit with 800x480, 1280x720 and 1920x1080, each at 160 dpi. Expected: the text and the buttons take the same part of the height.
12. In the car, with the car as the output device and HoViCo on the car screen, switch the voice off and on. Expected: Android Auto shows its view of the call for a few seconds; then the car view shows again by itself.

### M-23 — Car view with a locked phone

Preconditions: as M-22; hearing aids and a car or a headset are connected to the phone; the phone is locked and does not show the app.

1. Connect in the car view and switch the voice on. Expected: the app connects; the car or the headset is in use within 5 s; a spoken command shows as an entry, and its reply is heard there.
2. Show another app on the whole screen of the car, then the car view again, and speak a command. Expected: the command shows as an entry.
3. Take a phone call and end it. Expected: no speech and no entry of the call; at most 20 s after the call, the car or the headset is in use again.
4. End the call of the app with the button of the car or of the headset. Expected: the voice is off and the state is "connected".
5. Switch the voice on. Expected: as step 1.
6. Look at the call log of the phone. Expected: no entry of the app.

### M-24 — User settings and password

Preconditions: as M-01.

1. Open the view User settings without a connection. Expected: it tells that the settings need a connection.
2. Connect and open the view User settings. Expected: each user setting with its title, its value and the mark default or own value.
3. Change the voice pair of a language and send a command in this language. Expected: the view shows the new value; the reply has the new voice.
4. Reset the voice pair. Expected: the default value and the mark default.
5. Set a guard phrase that is not a valid regular expression. Expected: the reason of the service at the setting; the value stays.
6. Select "Change password" and enter two different new passwords. Expected: the reason; the password stays.
7. Enter the current password and a valid new password two times. Expected: "The password is changed". Disconnect and connect. Expected: a successful connect.

### M-25 — Chats and exit

Preconditions: as M-01; the app is connected.

1. Tap the button of the chats, then New chat. Expected: the popup closes, and the status shows the new chat in the same workspace.
2. Tap the button of the chats, then New chat in…, then New workspace, and give a name. Expected: the popup closes, and the status shows the new workspace.
3. Open the menu and select Exit application. Expected: the app disconnects without the disconnect sound; the notification goes away; the app is not in the recent apps, and `adb shell pidof io.github.npstash.gustav.voicecode` gives nothing.

### M-26 — Highlight of the spoken words and the scroll

Preconditions: as M-01; the voice is on; the history has a reply that is higher than the frame of the conversation.

1. Speak a command whose reply has some sentences, a list and a code block. Expected: a yellow highlight with a glow moves through the letters of the reply with the speech, smoothly and not from word to word. Between two words it crosses the space. The code block gets the highlight while the speech says that the code is omitted.
2. Open App settings and set "Highlight reach (letters)" to 3, then to 20. Expected: at the next reply the highlight is narrower, then wider; no new connect is necessary.
3. Select Replay at the high reply of the history. Expected: the conversation goes up to its bubble and shows its top. The line of the highlight goes down to about a third of the frame and stays there while the text scrolls.
4. During a replay, type a command. Expected: the conversation does not move. After the end of the speech it goes to the newest entry.
5. Select Replay at the high reply, then drag the conversation. Expected: the conversation does not scroll by itself any more until the next reply or replay.
6. Select Stop during a replay. Expected: the state leaves Speaking, and the highlight goes away at once.
7. Do steps 1 and 3 in the car view. Expected: the same highlight and scroll.

| Item | Tests |
| --- | --- |
| REQ-001 | M-01, M-10, M-14 |
| REQ-002 | M-01 |
| REQ-041 | M-25 |
| REQ-004 | M-03, M-14, M-15 |
| REQ-005 | M-06 |
| REQ-006 | M-04, M-11, M-23 |
| REQ-007 | M-01, M-03, M-11, M-12, M-13, M-23 |
| REQ-008 | M-02, M-14 |
| REQ-010 | M-02, M-05, M-11, M-13, M-17, M-18, M-23 |
| REQ-011 | M-01 |
| REQ-016 | M-15 |
| REQ-017 | M-01, M-12, M-15, M-21 |
| REQ-018 | M-01 |
| REQ-019 | M-01, M-12 |
| REQ-024 | M-09 |
| REQ-025 | M-09 |
| REQ-026 | M-09 |
| REQ-027 | M-09 |
| REQ-028 | M-16, M-21 |
| REQ-042 | M-26 |
| REQ-043 | M-26 |
| REQ-029 | M-18 |
| REQ-031 | M-19, M-22 |
| REQ-032 | M-20 |
| REQ-033 | M-20 |
| REQ-034 | M-20 |
| REQ-035 | M-20 |
| REQ-036 | M-21 |
| REQ-030 | M-22 |
| REQ-037 | M-22, M-26 |
| REQ-038 | M-24 |
| REQ-039 | M-24 |
| UI-01 | M-05, M-11, M-12, M-18, M-25 |
| UI-04 | M-09, M-18 |
| UI-05 | M-24 |
| QAS-001 | M-07, `tests/roundtrip/roundtrip.py` |
| QAS-003 | M-03 |
| QAS-004 | M-04 |
| QAS-005 | M-02 |
| DESIGN 6.1: App: LiveKit server | M-01, M-07 |
| DESIGN 6.1: App: Android Auto | M-22 |

## 3. Tests with the service on the target device

- **Framework:** STP-OI-01
- **Command:** STP-OI-01
- **Marks:** none
- **Needs:** the target device, a test user, the service and a LiveKit server

| Item | Tests |
| --- | --- |
| REQ-001 | STP-OI-01 |
| REQ-017 | STP-OI-01 |
| REQ-018 | STP-OI-01 |
| REQ-021 | STP-OI-01 |

## Open issues

- **STP-OI-01** — [#38](https://github.com/npstash/gustav_voice_code_android/issues/38): An automatic test of the module `transport` on the target device with the service: the login, the join, Hello and the start items; then a typed command with its reply, and a command run with its output.
- **STP-OI-02** — [#46](https://github.com/npstash/gustav_voice_code_android/issues/46): An automatic test of the implementations of eight ports of `core`: the network watch of `transport`, and the ports that the module `app` implements. The module `app` has no tests.
