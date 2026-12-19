package io.github.npstash.gustav.voicecode.transport

import io.github.npstash.gustav.voicecode.core.ports.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs the machine of the audio of the call: it gives each event to the transition function, keeps the state
 * and runs the effects. It has no logic of its own.
 *
 * All functions run on one thread. An event that comes while another event is handled waits for its turn.
 */
internal class CallRoute(
    private val scope: CoroutineScope,
    private val log: AppLog,
    private val switchOn: (audio: Int) -> Unit,
    private val watch: (audio: Int) -> Unit,
    private val switchOff: () -> Unit,
    private val select: (deviceId: String) -> Unit,
    private val keepMode: (on: Boolean) -> Unit,
    private val show: (AudioView) -> Unit,
) {
    private var state: AudioState = AudioState()
    private val timers: MutableMap<AudioTimer, Job> = mutableMapOf()
    private val waiting: ArrayDeque<AudioEvent> = ArrayDeque()
    private var running: Boolean = false

    fun send(event: AudioEvent) {
        waiting.addLast(event)
        if (running) {
            return
        }
        running = true
        try {
            while (true) {
                val next: AudioEvent = waiting.removeFirstOrNull() ?: break
                val step: Step = reduce(state = state, event = next)
                state = step.state
                step.effects.forEach { run(effect = it) }
            }
        } finally {
            running = false
        }
    }

    private fun run(effect: AudioEffect) {
        when (effect) {
            is AudioEffect.SwitchOn -> switchOn(effect.audio)
            is AudioEffect.Watch -> watch(effect.audio)
            is AudioEffect.SwitchOff -> switchOff()
            is AudioEffect.Select -> select(effect.deviceId)
            is AudioEffect.KeepMode -> keepMode(effect.on)
            is AudioEffect.Show -> show(effect.view)
            is AudioEffect.Log -> if (effect.warning) log.warning(message = effect.message) else log.info(message = effect.message)
            is AudioEffect.CancelTimer -> timers.remove(effect.timer)?.cancel()
            is AudioEffect.StartTimer -> timers[effect.timer] = scope.launch {
                delay(duration = effect.duration)
                timers.remove(effect.timer)
                send(event = AudioEvent.TimerEnded(timer = effect.timer))
            }
        }
    }
}
