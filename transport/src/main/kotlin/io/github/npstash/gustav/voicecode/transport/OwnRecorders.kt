package io.github.npstash.gustav.voicecode.transport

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

    /**
     * Android reports this number of recordings. If the recorders that run explain each of them, no recorder
     * of a room that ended still records: the stop of such a recorder can stay away for ever. Tells if the
     * number of the stopping recorders changed.
     */
    fun recordingsSeen(voice: Int): Boolean {
        if (voice > recording.size || ending.isEmpty()) {
            return false
        }
        ending.clear()
        return true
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

/**
 * Gives the facts of the recordings to the call audio machine: the recorders of the app and the number of the
 * recordings of Android. The machine needs the recorders of the app before the first number of a start of the
 * audio. All functions run on one thread.
 */
internal class RecordingReports(private val send: (AudioEvent) -> Unit) {
    private val own: OwnRecorders = OwnRecorders()

    /** The number of the start of the audio that runs, or null. */
    private var audio: Int? = null

    /** The audio started from off, and Android has this number of recordings now. */
    fun audioStarted(audio: Int, voice: Int) {
        this.audio = audio
        sendOwn()
        recordings(voice = voice)
    }

    fun audioEnded() {
        audio = null
    }

    /** Android reports this number of recordings. */
    fun recordings(voice: Int) {
        val running: Int = audio ?: return
        send(AudioEvent.Recordings(audio = running, voice = voice))
        if (own.recordingsSeen(voice = voice)) {
            sendOwn()
        }
    }

    /** A room starts: its recorder can report from now. */
    fun roomStarted(room: RoomKey) {
        own.roomStarted(room = room)
    }

    /** A room ended: its recorder does not count as a running one any more. */
    fun roomEnded(room: RoomKey) {
        own.roomEnded(room = room)
        sendOwn()
    }

    /** The recorder of the room started or stopped. */
    fun ownRecording(room: RoomKey, running: Boolean) {
        own.report(room = room, running = running)
        sendOwn()
    }

    private fun sendOwn() {
        val running: Int = audio ?: return
        send(AudioEvent.OwnRecordings(audio = running, running = own.running, stopping = own.stopping))
    }
}
