package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase

/** The colour of the background of the view Conversation. */
enum class Tone {
    /** The service takes speech as a command. */
    Green,

    /** The service transcribes an utterance, and speech is still a command. */
    Lime,

    /** Speech is no command now: the service or the agent works, or a reply is spoken. */
    Red,

    /** The agent works, and speech is a command. */
    Orange,

    /** The microphone is off. */
    Blue,

    /** The voice is off, or a call has the audio. */
    Gray,

    /** No connection. */
    Dark,
}

/** Which sound moves the background. */
enum class SoundSource {
    None,
    Microphone,
    Service,
}

internal fun tone(state: ConversationState): Tone {
    val phase: ConversationPhase? = state.conversationState
    val agentWorks: Boolean = phase == ConversationPhase.Working && state.agentState == AgentState.Working
    val agentReady: Boolean = state.agentState == AgentState.Idle || state.agentState == AgentState.Working
    return when {
        state.connection != ConnectionState.Connected || phase == null -> Tone.Dark
        !state.voiceActive -> Tone.Gray
        agentWorks || phase == ConversationPhase.Speaking -> Tone.Red
        !state.micOn -> Tone.Blue
        phase == ConversationPhase.Listening && agentReady -> Tone.Green
        phase == ConversationPhase.Transcribing && agentReady -> Tone.Lime
        else -> Tone.Red
    }
}

internal fun soundSource(state: ConversationState): SoundSource = when {
    !state.voiceActive -> SoundSource.None
    state.conversationState == ConversationPhase.Speaking -> SoundSource.Service
    state.micActive && (state.tone == Tone.Green || state.tone == Tone.Lime || state.tone == Tone.Orange) -> SoundSource.Microphone
    else -> SoundSource.None
}
