package io.github.npstash.gustaw.voicecode.transport

/**
 * The recorders of the app that run. Each room has its own recorder. A report of a room that ended is not
 * counted: a late report of an old recorder does not change the state of a recorder that runs.
 */
internal class OwnRecorders<Room : Any> {
    private val rooms: MutableSet<Room> = mutableSetOf()
    private val recording: MutableSet<Room> = mutableSetOf()

    /** The number of the recorders that run. */
    val running: Int
        get() = recording.size

    fun roomStarted(room: Room) {
        rooms += room
    }

    /** The room ended: its recorder is gone with it. */
    fun roomEnded(room: Room) {
        rooms -= room
        recording -= room
    }

    /** The recorder of the room started or stopped. */
    fun report(room: Room, running: Boolean) {
        when {
            room !in rooms -> Unit
            running -> recording += room
            else -> recording -= room
        }
    }
}
