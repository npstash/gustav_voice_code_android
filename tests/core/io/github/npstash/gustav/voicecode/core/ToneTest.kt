package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.view.ConversationState
import io.github.npstash.gustav.voicecode.core.view.SoundSource
import io.github.npstash.gustav.voicecode.core.view.Tone
import kotlin.test.Test
import kotlin.test.assertEquals

class ToneTest {
    /** One activity with the colours for: all on, microphone off, voice off, call. */
    private class Line(val phase: ConversationPhase?, val agent: AgentState?, val tones: List<Tone>)

    private val lines: List<Line> = listOf(
        Line(ConversationPhase.Listening, AgentState.Idle, listOf(Tone.Green, Tone.Blue, Tone.Gray, Tone.Gray)),
        // The transcription runs, or the command is on its way.
        Line(ConversationPhase.Working, AgentState.Idle, listOf(Tone.Red, Tone.Blue, Tone.Gray, Tone.Gray)),
        Line(ConversationPhase.Working, AgentState.Working, listOf(Tone.Red, Tone.Red, Tone.Gray, Tone.Gray)),
        Line(ConversationPhase.Speaking, AgentState.Idle, listOf(Tone.Red, Tone.Red, Tone.Gray, Tone.Gray)),
        Line(ConversationPhase.Listening, AgentState.Stopped, listOf(Tone.Red, Tone.Blue, Tone.Gray, Tone.Gray)),
        Line(ConversationPhase.Listening, null, listOf(Tone.Red, Tone.Blue, Tone.Gray, Tone.Gray)),
        Line(null, null, listOf(Tone.Dark, Tone.Dark, Tone.Dark, Tone.Dark)),
        // The service transcribes an utterance and still records speech.
        Line(ConversationPhase.Transcribing, AgentState.Idle, listOf(Tone.Lime, Tone.Blue, Tone.Gray, Tone.Gray)),
        Line(ConversationPhase.Transcribing, AgentState.Stopped, listOf(Tone.Red, Tone.Blue, Tone.Gray, Tone.Gray)),
    )

    private fun states(line: Line): List<ConversationState> {
        val on = ConversationState(connection = ConnectionState.Connected, conversationState = line.phase, agentState = line.agent)
        return listOf(on, on.copy(micOn = false), on.copy(voiceOn = false), on.copy(callActive = true))
    }

    @Test
    fun eachCombinationHasItsColour() {
        for (line in lines) {
            assertEquals(expected = line.tones, actual = states(line = line).map { it.tone }, message = "${line.phase} ${line.agent}")
        }
        for (connection in ConnectionState.entries.filter { it != ConnectionState.Connected }) {
            for (state in states(line = lines[0])) {
                assertEquals(expected = Tone.Dark, actual = state.copy(connection = connection).tone)
            }
        }
    }

    @Test
    fun theMicrophoneMovesThePictureOnlyWhileSpeechIsACommand() {
        val sources: List<SoundSource> = lines.map { states(line = it)[0].soundSource }
        assertEquals(
            expected = listOf(
                SoundSource.Microphone, SoundSource.None, SoundSource.None, SoundSource.Service,
                SoundSource.None, SoundSource.None, SoundSource.None, SoundSource.Microphone, SoundSource.None,
            ),
            actual = sources,
        )
        // The service moves it with the microphone off too. With the voice off nothing does.
        assertEquals(
            expected = listOf(SoundSource.Service, SoundSource.Service, SoundSource.None, SoundSource.None),
            actual = states(line = lines[3]).map { it.soundSource },
        )
        assertEquals(expected = SoundSource.None, actual = states(line = lines[0])[1].soundSource)
    }
}
