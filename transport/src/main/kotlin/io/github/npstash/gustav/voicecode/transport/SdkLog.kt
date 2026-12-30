package io.github.npstash.gustav.voicecode.transport

/** The start of the only message of the SDK whose data goes to the log: why an answer of the server was refused. */
private const val ANSWER_REFUSED: String = "error setting remote description for answer"
private const val SDK_LOG_MAX: Int = 300

/**
 * The text of a warning of the SDK for the log of the app. A message of the SDK can hold a request or an answer
 * with a token: only its text before the data stays, and of an error only its type.
 */
internal fun sdkLogText(message: String, error: Throwable?): String {
    val line: String = message.lineSequence().first()
    val text: String = if (line.startsWith(prefix = ANSWER_REFUSED)) {
        line.take(n = SDK_LOG_MAX)
    } else {
        line.takeWhile { it !in ".:{\"" }
    }.trim()
    return if (error == null) text else "$text (${error.javaClass.simpleName})"
}
