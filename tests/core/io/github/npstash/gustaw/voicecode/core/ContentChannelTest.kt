package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.channel.ContentChannel
import io.github.npstash.gustaw.voicecode.core.channel.ContentReceiver
import io.github.npstash.gustaw.voicecode.core.channel.Registration
import io.github.npstash.gustaw.voicecode.core.channel.toJson
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.Wire
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class ContentChannelTest {
    private val log: ListLog = ListLog()

    private fun channel(scope: TestScope, replayMax: Int = 2000): ContentChannel =
        ContentChannel(scope = scope.backgroundScope, log = log, replayMax = replayMax)

    private fun item(json: String): ContentItem {
        val parsed: Parsed<ContentItem> = Wire.parseContent(text = json)
        assertIs<Parsed.Item<ContentItem>>(parsed)
        return parsed.item
    }

    private fun connection(state: ConnectionState): ConnectionItem =
        ConnectionItem(time = Examples.TIME, connection = state)

    /** Items of each type of the service, with `seq` from `first`. */
    private fun items(first: Int, count: Int): List<ContentItem> = (first until first + count).map { seq ->
        when (seq % 6) {
            0 -> item(json = Examples.state(seq = seq))
            1 -> item(json = Examples.entry(seq = seq, text = "Entry $seq"))
            2 -> item(json = Examples.historyEnd(seq = seq, count = 0))
            3 -> item(json = Examples.delivery(seq = seq, request = "r-$seq", result = "accepted"))
            4 -> item(json = Examples.catalog(seq = seq))
            else -> item(json = Examples.commandOutput(seq = seq, request = "r-$seq"))
        }
    }

    @Test
    fun twoReceiversGetEachItemInTheSameOrder() = runTest {
        val channel: ContentChannel = channel(scope = this)
        val screen = ListReceiver()
        val second = ListReceiver()
        channel.register(receiver = screen)
        channel.register(receiver = second)
        val published: List<ContentItem> =
            listOf(connection(state = ConnectionState.Connected)) + items(first = 1, count = 1000)
        published.forEach { channel.publish(item = it) }
        runCurrent()
        assertEquals(expected = 1001, actual = screen.items.size)
        assertEquals(expected = published, actual = screen.items)
        assertEquals(expected = screen.items, actual = second.items)
        assertEquals(
            expected = published.map { Wire.content(item = it) },
            actual = second.items.map { it.toJson() },
        )
    }

    @Test
    fun aSlowAndAFailedReceiverDoNotStopTheOthers() = runTest {
        val channel: ContentChannel = channel(scope = this)
        val normal = ListReceiver()
        val slowItems: MutableList<ContentItem> = mutableListOf()
        val failedItems: MutableList<ContentItem> = mutableListOf()
        channel.register(receiver = normal)
        channel.register(
            receiver = ContentReceiver { item ->
                delay(duration = 1.seconds)
                slowItems += item
            },
        )
        channel.register(
            receiver = ContentReceiver { item ->
                failedItems += item
                throw IllegalStateException("The display is gone")
            },
        )
        val published: List<ContentItem> = items(first = 1, count = 10)
        published.forEach { channel.publish(item = it) }
        runCurrent()
        assertEquals(expected = published, actual = normal.items)
        assertEquals(expected = emptyList(), actual = slowItems)
        assertEquals(expected = 1, actual = failedItems.size)
        assertTrue(actual = log.warnings.single().contains("The display is gone"))

        advanceTimeBy(delayTime = 10.seconds)
        runCurrent()
        assertEquals(expected = published, actual = slowItems)
        channel.publish(item = item(json = Examples.state(seq = 11)))
        runCurrent()
        assertEquals(expected = 11, actual = normal.items.size)
        assertEquals(expected = 1, actual = failedItems.size)
    }

    @Test
    fun aNewReceiverGetsFirstTheItemsSinceTheLastHello() = runTest {
        val channel: ContentChannel = channel(scope = this, replayMax = 50)
        // The connection before: its items are not valid after the next Hello.
        channel.publish(item = connection(state = ConnectionState.Connected))
        items(first = 1, count = 20).forEach { channel.publish(item = it) }
        channel.publish(item = connection(state = ConnectionState.Reconnecting))
        val connected: ConnectionItem = connection(state = ConnectionState.Connected)
        channel.publish(item = connected)
        val current: List<ContentItem> = items(first = 1, count = 30)
        current.forEach { channel.publish(item = it) }
        runCurrent()

        val late = ListReceiver()
        channel.register(receiver = late)
        runCurrent()
        assertEquals(expected = listOf<ContentItem>(connected) + current, actual = late.items)

        // More items than the maximum: the receiver gets the last ones, then each new item.
        val more: List<ContentItem> = items(first = 31, count = 100)
        more.forEach { channel.publish(item = it) }
        val later = ListReceiver()
        val registration: Registration = channel.register(receiver = later)
        val next: ContentItem = item(json = Examples.state(seq = 131))
        channel.publish(item = next)
        runCurrent()
        assertEquals(expected = more.takeLast(50) + next, actual = later.items)

        // A resume of the same connection keeps the items. The end of the connection drops them.
        channel.publish(item = connection(state = ConnectionState.Reconnecting))
        channel.publish(item = connection(state = ConnectionState.Connected))
        val resumed = ListReceiver()
        channel.register(receiver = resumed)
        runCurrent()
        assertEquals(expected = 50, actual = resumed.items.size)
        registration.unregister()
        val disconnected: ConnectionItem = connection(state = ConnectionState.Disconnected)
        channel.publish(item = disconnected)
        val last = ListReceiver()
        channel.register(receiver = last)
        runCurrent()
        assertEquals(expected = listOf<ContentItem>(disconnected), actual = last.items)
        // The receiver without a registration got the two connection items, and not the last item.
        assertEquals(expected = 53, actual = later.items.size)
    }
}
