package io.github.npstash.gustaw.voicecode.core

import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** The maximum wait for an item that is missing in the order of the items, before the app accepts the gap. */
val ITEM_ORDER_WAIT: Duration = 2.seconds

/** The maximum number of items that wait in one queue of the app. */
const val QUEUE_MAX: Int = 5000

/** The number of tries of a Hello that the service does not accept yet. */
const val HELLO_TRIES: Int = 3

/** The wait between two tries of Hello. */
val HELLO_RETRY_WAIT: Duration = 1.seconds
