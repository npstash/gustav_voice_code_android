package io.github.npstash.gustav.voicecode.core

/** Examples of the messages of the service, in its schemas. */
object Examples {
    const val TIME: String = "2026-12-14T20:15:30.123Z"

    fun state(
        seq: Int,
        state: String = "Listening",
        muted: Boolean = false,
        status: String? = null,
        load: Int = 1,
        replay: Int? = null,
    ): String =
        """{"type": "state", "seq": $seq, "time": "$TIME", "load": $load, "state": "$state", "muted": $muted, "agent": "claude",
            "agent_state": "idle", "chat": {"id": "c1", "title": "First chat", "workspace": "ws"},
            "status": ${quote(status)}, "status_language": null, "replay": $replay}"""

    fun entry(
        seq: Int,
        kind: String = "reply",
        text: String = "The text",
        history: Boolean = false,
        id: Int? = seq,
        load: Int = 1,
        original: String? = null,
        spokenText: String? = null,
        spokenWords: List<String>? = null,
    ): String =
        """{"type": "entry", "seq": $seq, "time": "$TIME", "load": $load, "id": $id, "kind": "$kind", "text": ${quote(text)},
            "original": ${quote(original)}, "language": "en", "notice_kind": null, "agent": "claude", "history": $history,
            "spoken_text": ${quote(spokenText)}, "spoken_words": ${list(spokenWords)}}"""

    /** One word of the spoken text of a reply, in the schema of the service. Without a text place, the place of the spoken text. */
    fun word(start: Int, end: Int, startMs: Int, endMs: Int, textStart: Int = start, textEnd: Int = end): String =
        """{"start": $start, "end": $end, "text_start": $textStart, "text_end": $textEnd, "start_ms": $startMs, "end_ms": $endMs}"""

    /** The words of the spoken text "The text": both words, with their times. */
    val WORDS: List<String> = listOf(
        word(start = 0, end = 3, startMs = 0, endMs = 180),
        word(start = 4, end = 8, startMs = 180, endMs = 520),
    )

    fun speechTiming(seq: Int, entry: Int, words: List<String> = WORDS, load: Int = 1): String =
        """{"type": "speech_timing", "seq": $seq, "time": "$TIME", "load": $load, "entry": $entry,
            "words": ${list(words)}}"""

    fun historyEnd(seq: Int, count: Int, load: Int = 1): String =
        """{"type": "history_end", "seq": $seq, "time": "$TIME", "load": $load, "count": $count}"""

    fun delivery(seq: Int, request: String, result: String, reason: String? = null, load: Int = 1): String =
        """{"type": "delivery", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request", "result": "$result",
            "reason": ${quote(reason)}}"""

    fun catalog(seq: Int, load: Int = 1): String =
        """{"type": "catalog", "seq": $seq, "time": "$TIME", "load": $load, "commands": [
            {"id": "status", "number": 1, "title": "Status"},
            {"id": "new_chat", "number": 3, "title": "New chat"},
            {"id": "agent", "number": 2, "title": "Agent"}]}"""

    fun commandOutput(seq: Int, request: String, command: String = "agent", load: Int = 1): String =
        """{"type": "command_output", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request", "command": "$command",
            "lines": ["Current agent: claude"], "choices": [
            {"number": 0, "label": "Back", "current": null, "note": null, "input": "none"},
            {"number": 1, "label": "codex", "current": null, "note": null, "input": "none"},
            {"number": 2, "label": "Model", "current": "default", "note": "Applies to a new chat", "input": "text"}]}"""

    fun settings(seq: Int, request: String, value: String = "en-1", error: String? = null, load: Int = 1): String =
        """{"type": "settings", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request",
            "error": ${quote(error)}, "settings": [
            {"name": "voice_pair_en", "title": "Voices for English", "kind": "choice", "value": "$value", "default": "en-1",
             "is_default": ${value == "en-1"}, "values": [{"value": "en-1", "title": "Ryan"}, {"value": "en-2", "title": "Amy"}]},
            {"name": "guard_phrase", "title": "Guard phrase", "kind": "text", "value": "^go", "default": "^go",
             "is_default": true, "values": []}]}"""

    fun settingsError(seq: Int, request: String, error: String, load: Int = 1): String =
        """{"type": "settings", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request",
            "error": ${quote(error)}, "settings": null}"""

    fun password(seq: Int, request: String, error: String? = null, load: Int = 1): String =
        """{"type": "password", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request",
            "error": ${quote(error)}}"""

    private fun list(items: List<String>?): String =
        items?.joinToString(separator = ", ", prefix = "[", postfix = "]") ?: "null"

    private fun quote(text: String?): String =
        if (text == null) "null" else "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
