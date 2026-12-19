package io.github.npstash.gustav.voicecode.core.channel

import io.github.npstash.gustav.voicecode.core.QUEUE_MAX
import io.github.npstash.gustav.voicecode.core.model.ConnectionItem
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.Wire
import io.github.npstash.gustav.voicecode.core.ports.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** The number of items of the current connection that a new receiver gets first. */
const val CHANNEL_REPLAY_MAX: Int = 2000

/** The `seq` of the first content item of a load. */
const val FIRST_SEQ: Long = 1

/** A receiver of the content of the views, e.g. the screen or a sender to another display. */
fun interface ContentReceiver {
    /** Gets one item at a time, in the order of the channel. */
    suspend fun receive(item: ContentItem)
}

/** The registration of one receiver. */
interface Registration {
    /** Ends the registration. The receiver gets no more items. */
    fun unregister()
}

/** The JSON of the item, in the schema of the service. A receiver can send it to another device. */
fun ContentItem.toJson(): String = Wire.content(item = this)

/**
 * Gives each content item and each change of the connection state to each receiver, in order.
 * Each receiver has its own queue, so that a slow receiver does not stop the others.
 * A queue has a maximum: the channel removes a receiver whose queue is full.
 */
class ContentChannel(
    private val scope: CoroutineScope,
    private val log: AppLog,
    private val replayMax: Int = CHANNEL_REPLAY_MAX,
    private val queueMax: Int = QUEUE_MAX,
) {
    private sealed interface Request {
        class Publish(val item: ContentItem) : Request

        class Register(val entry: Entry) : Request

        class Unregister(val entry: Entry) : Request
    }

    private class Entry(val receiver: ContentReceiver, val essential: Boolean, queueMax: Int) {
        val queue: Channel<ContentItem> = Channel(capacity = queueMax)
        var job: Job? = null
    }

    private val requests: Channel<Request> = Channel(capacity = queueMax)
    private val entries: MutableList<Entry> = mutableListOf()
    private val replay: ArrayDeque<ContentItem> = ArrayDeque()

    /** The load of the items in the replay. */
    private var replayLoad: Int = 0

    init {
        scope.launch {
            for (request in requests) {
                when (request) {
                    is Request.Publish -> publishNow(item = request.item)
                    is Request.Register -> registerNow(entry = request.entry)
                    is Request.Unregister -> remove(entry = request.entry)
                }
            }
        }
    }

    fun publish(item: ContentItem) {
        if (requests.trySend(Request.Publish(item = item)).isFailure) {
            log.warning(message = "The content channel is full: an item is dropped")
        }
    }

    /**
     * Registers a receiver. It gets the items of the current load first, then each new item.
     * The channel never removes an essential receiver: the screen of the phone is one.
     */
    fun register(receiver: ContentReceiver, essential: Boolean = false): Registration {
        val entry = Entry(receiver = receiver, essential = essential, queueMax = queueMax)
        requests.trySend(Request.Register(entry = entry))
        return object : Registration {
            override fun unregister() {
                requests.trySend(Request.Unregister(entry = entry))
            }
        }
    }

    private fun publishNow(item: ContentItem) {
        if (item is ConnectionItem) {
            val keepsContent: Boolean =
                item.connection == ConnectionState.Reconnecting || item.connection == ConnectionState.Connected
            // The answer Welcome starts a load: the item Connected has a new load. The content before it is not valid.
            if (!keepsContent || item.load != replayLoad) {
                replay.clear()
            }
            replayLoad = item.load
        }
        replay.addLast(item)
        while (replay.size > replayMax) {
            replay.removeFirst()
        }
        // A receiver that does not take its items in time must not make the app keep them without a limit.
        val full: List<Entry> = entries.filter { it.queue.trySend(item).isFailure }
        for (entry in full) {
            if (entry.essential) {
                log.warning(message = "The queue of an essential receiver of the content channel is full: an item is dropped")
            } else {
                log.warning(message = "A receiver of the content channel is too slow and is removed: its queue is full")
                remove(entry = entry)
            }
        }
    }

    private fun registerNow(entry: Entry) {
        for (item in replay) {
            entry.queue.trySend(item)
        }
        entries += entry
        entry.job = scope.launch {
            for (item in entry.queue) {
                try {
                    entry.receiver.receive(item = item)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (entry.essential) {
                        log.warning(message = "An essential receiver of the content channel failed on an item: $error")
                    } else {
                        log.warning(message = "A receiver of the content channel failed and is removed: $error")
                        requests.trySend(Request.Unregister(entry = entry))
                        break
                    }
                }
            }
        }
    }

    private fun remove(entry: Entry) {
        entries -= entry
        entry.queue.close()
        entry.job?.cancel()
    }
}
