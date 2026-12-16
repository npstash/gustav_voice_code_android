package io.github.npstash.gustaw.voicecode.transport

/** The identity of one room of the room link. Two keys are never equal. */
internal class RoomKey

/**
 * The recorders of the app that run. Each room has its own recorder. A report of a room that ended is not
 * counted: a late report of an old recorder does not change the state of a recorder that runs.
 */
internal class OwnRecorders {
    private val rooms: MutableSet<RoomKey> = mutableSetOf()
    private val recording: MutableSet<RoomKey> = mutableSetOf()
    private val ending: MutableSet<RoomKey> = mutableSetOf()

    /** The number of the recorders that run. */
    val running: Int
        get() = recording.size

    /**
     * The number of the recorders whose room ended while they ran, and whose stop did not come yet. Android can
     * still have such a recording in its list.
     */
    val stopping: Int
        get() = ending.size

    fun roomStarted(room: RoomKey) {
        rooms += room
    }

    /** The room ended: its recorder is gone with it. */
    fun roomEnded(room: RoomKey) {
        rooms -= room
        if (recording.remove(room)) {
            ending += room
        }
    }

    /** The recorder of the room started or stopped. */
    fun report(room: RoomKey, running: Boolean) {
        when {
            room !in rooms -> if (!running) ending -= room
            running -> recording += room
            else -> recording -= room
        }
    }
}
