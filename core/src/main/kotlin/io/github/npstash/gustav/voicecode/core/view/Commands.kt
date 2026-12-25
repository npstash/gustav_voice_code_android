package io.github.npstash.gustav.voicecode.core.view

import io.github.npstash.gustav.voicecode.core.model.CatalogItem
import io.github.npstash.gustav.voicecode.core.model.ChoiceInput
import io.github.npstash.gustav.voicecode.core.model.CommandOutputItem
import io.github.npstash.gustav.voicecode.core.model.ConnectionChange
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.session.CallResult
import io.github.npstash.gustav.voicecode.core.session.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CommandView(
    val id: String,
    val number: Int,
    val title: String,
)

data class ChoiceView(
    val number: Int,
    val label: String,
    val current: String?,
    /** A text of the service about the choice, e.g. when its value applies. */
    val note: String? = null,
    /** The choice needs a value from a field. */
    val needsValue: Boolean,
)

data class CommandOutputView(
    val command: String,
    val lines: List<String>,
    val choices: List<ChoiceView>,
)

data class CommandsState(
    val available: Boolean = false,
    /** The user gets the global commands. */
    val administrator: Boolean = false,
    val commands: List<CommandView> = emptyList(),
    val output: CommandOutputView? = null,
    val running: String? = null,
    /** The message of the service for a call that it refused. */
    val error: String? = null,
    /** The load of the content: the load of the last change `Connected`. */
    val load: Int = 0,
)

sealed interface CommandsAction {
    data class Run(val commandId: String) : CommandsAction

    data class Choose(val number: Int, val value: String?) : CommandsAction

    data object Back : CommandsAction
}

/** The logic of the view Commands: turns the actions and the content items into states. */
class CommandsLogic(
    private val session: Session,
    private val scope: CoroutineScope,
) {
    private val mutableState: MutableStateFlow<CommandsState> = MutableStateFlow(CommandsState())
    private val calls: ViewCalls = ViewCalls(session = session)

    /** The request of the last command run. */
    private var lastRequest: String? = null

    val state: StateFlow<CommandsState> = mutableState.asStateFlow()

    fun onAction(action: CommandsAction) {
        when (action) {
            is CommandsAction.Run -> run(command = action.commandId, choice = null, value = null)
            is CommandsAction.Choose -> choose(number = action.number, value = action.value)
            is CommandsAction.Back -> choose(number = BACK_CHOICE, value = null)
        }
    }

    /** Gets one content item of the service. */
    fun receive(item: ContentItem) {
        mutableState.update { reduce(state = it, item = item) }
    }

    /** Gets one change of the connection state. */
    fun connectionChanged(change: ConnectionChange) {
        mutableState.update { onConnection(state = it, change = change) }
    }

    private fun choose(number: Int, value: String?) {
        val output: CommandOutputView = mutableState.value.output ?: return
        run(command = output.command, choice = number, value = value)
    }

    private fun run(command: String, choice: Int?, value: String?) {
        if (!mutableState.value.available) {
            return
        }
        val request: String = session.newRequest()
        lastRequest = request
        calls.start(request = request)
        mutableState.update { it.copy(running = request, error = null) }
        scope.launch {
            val result: CallResult =
                session.runCommand(request = request, command = command, choice = choice, value = value)
            calls.end(request = request, result = result)
            if (result is CallResult.Failed) {
                mutableState.update { state ->
                    if (state.running == request) state.copy(running = null, error = result.message) else state
                }
            }
        }
    }

    private fun onConnection(state: CommandsState, change: ConnectionChange): CommandsState {
        return when (change.connection) {
            // The answer Welcome starts a load: the view starts empty. Only a command without its result stays.
            ConnectionState.Connected -> if (change.load != state.load) {
                val kept: Boolean = lastRequest in calls.keptIn(load = change.load)
                CommandsState(
                    available = true,
                    administrator = change.administrator ?: false,
                    running = if (kept) state.running else null,
                    error = if (kept) state.error else null,
                    load = change.load,
                )
            } else {
                state.copy(available = true, administrator = change.administrator ?: false)
            }
            ConnectionState.Reconnecting -> state.copy(available = false, load = change.load)
            else -> CommandsState()
        }
    }

    private fun reduce(state: CommandsState, item: ContentItem): CommandsState {
        val start: CommandsState = state
        return when (item) {
            is CatalogItem -> start.copy(
                commands = item.commands
                    .filter { start.administrator || !it.global }
                    .map { CommandView(id = it.id, number = it.number, title = it.title) },
            )
            is CommandOutputItem -> start.copy(
                output = CommandOutputView(
                    command = item.command,
                    lines = item.lines,
                    choices = item.choices.map {
                        ChoiceView(
                            number = it.number,
                            label = it.label,
                            current = it.current,
                            note = it.note,
                            needsValue = it.input == ChoiceInput.Text,
                        )
                    },
                ),
                running = if (start.running == item.request) null else start.running,
                error = null,
            )
            else -> start
        }
    }

    private companion object {
        const val BACK_CHOICE: Int = 0
    }
}
