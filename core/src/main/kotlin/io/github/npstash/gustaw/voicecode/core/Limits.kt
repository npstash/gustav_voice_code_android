package io.github.npstash.gustaw.voicecode.core

import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** The maximum wait for an item that is missing in the order of the items, before the app accepts the gap. */
val ITEM_ORDER_WAIT: Duration = 2.seconds

/** The maximum number of items that wait in one queue of the app. */
const val QUEUE_MAX: Int = 5000

/** The maximum wait for the first content item of a load. After it, the app sends Hello again. */
val LOAD_START_WAIT: Duration = 5.seconds

/** The number of loads without a first content item, before the app joins again. */
const val LOAD_TRIES: Int = 3

/** The maximum wait in the room for a service that left it, before the app logs in again. */
val SERVICE_RETURN_WAIT: Duration = 5.seconds

/** The number of tries of a Hello that the service does not accept yet. */
const val HELLO_TRIES: Int = 3

/** The wait between two tries of Hello. */
val HELLO_RETRY_WAIT: Duration = 1.seconds

/** The maximum time of a full reconnect of the SDK with no event after it, before the app joins again. */
val SDK_RECONNECT_MAX: Duration = 90.seconds

/** The maximum wait between two logins. The waits grow from the rejoin interval up to this time. */
val REJOIN_WAIT_MAX: Duration = 30.seconds

/** The time that a connection must work so that the waits between two logins start again at the rejoin interval. */
val REJOIN_STABLE_TIME: Duration = 30.seconds

/** The languages for which the speech engine of the phone must have a voice. */
val SPEECH_LANGUAGES: List<String> = listOf("en", "pl")

/** The number of speech items in sequence that the speech engine does not speak, before the service speaks. */
const val SPEECH_FAILURES_MAX: Int = 3

/** The maximum time without a connection in which the app tries to join again with timed waits. */
val REJOIN_TIME_MAX: Duration = 5.minutes

/** The time of the tries after a change of the network or a request of the user, when the timed tries stopped. */
val REJOIN_ROUND_TIME: Duration = 1.minutes
