package io.github.npstash.gustaw.voicecode.core.channel

import io.github.npstash.gustaw.voicecode.core.QUEUE_MAX
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.Wire
import io.github.npstash.gustaw.voicecode.core.ports.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** The number of items of the current connection that a new receiver gets first. */
const val CHANNEL_REPLAY_MAX: Int = 2000

/** The `seq` of the first content item after a Hello. A receiver replaces its content at this item. */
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

    private class Entry(val receiver: ContentReceiver, queueMax: Int) {
        val queue: Channel<ContentItem> = Channel(capacity = queueMax)
        var job: Job? = null
    }

    private val requests: Channel<Request> = Channel(capacity = queueMax)
    private val entries: MutableList<Entry> = mutableListOf()
    private val replay: ArrayDeque<ContentItem> = ArrayDeque()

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

    /** Registers a receiver. It gets the items of the current connection first, then each new item. */
    fun register(receiver: ContentReceiver): Registration {
        val entry = Entry(receiver = receiver, queueMax = queueMax)
        requests.trySend(Request.Register(entry = entry))
        return object : Registration {
            override fun unregister() {
                requests.trySend(Request.Unregister(entry = entry))
            }
        }
    }

    private fun publishNow(item: ContentItem) {
        if (item is ConnectionItem) {
            if (item.connection != ConnectionState.Reconnecting && item.connection != ConnectionState.Connected) {
                replay.clear()
            }
        } else if (item.seq == FIRST_SEQ) {
            // The first item after a Hello starts the content again. The replay starts at the item Connected before it.
            val start: Int = replay.indexOfLast { it is ConnectionItem && it.connection == ConnectionState.Connected }
            repeat(times = if (start < 0) replay.size else start) { replay.removeFirst() }
        }
        replay.addLast(item)
        while (replay.size > replayMax) {
            replay.removeFirst()
        }
        // A receiver that does not take its items in time must not make the app keep them without a limit.
        val full: List<Entry> = entries.filter { it.queue.trySend(item).isFailure }
        for (entry in full) {
            log.warning(message = "A receiver of the content channel is too slow and is removed: its queue is full")
            remove(entry = entry)
        }
    }

    private fun registerNow(entry: Entry) {
        for (item in replay) {
            entry.queue.trySend(item)
        }
        entries += entry
        entry.job = scope.launch {
            try {
                for (item in entry.queue) {
                    entry.receiver.receive(item = item)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                log.warning(message = "A receiver of the content channel failed and is removed: $error")
                requests.trySend(Request.Unregister(entry = entry))
            }
        }
    }

    private fun remove(entry: Entry) {
        entries -= entry
        entry.queue.close()
        entry.job?.cancel()
    }
}
