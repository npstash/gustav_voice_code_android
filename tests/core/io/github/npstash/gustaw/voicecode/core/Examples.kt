package io.github.npstash.gustaw.voicecode.core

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
    ): String =
        """{"type": "entry", "seq": $seq, "time": "$TIME", "load": $load, "id": $id, "kind": "$kind", "text": ${quote(text)},
            "original": ${quote(original)}, "language": "en", "notice_kind": null, "agent": "claude", "history": $history}"""

    fun historyEnd(seq: Int, count: Int, load: Int = 1): String =
        """{"type": "history_end", "seq": $seq, "time": "$TIME", "load": $load, "count": $count}"""

    fun delivery(seq: Int, request: String, result: String, reason: String? = null, load: Int = 1): String =
        """{"type": "delivery", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request", "result": "$result",
            "reason": ${quote(reason)}}"""

    fun catalog(seq: Int, load: Int = 1): String =
        """{"type": "catalog", "seq": $seq, "time": "$TIME", "load": $load, "commands": [
            {"id": "status", "number": 1, "title": "Status", "global": false},
            {"id": "restart_bot", "number": 5, "title": "Restart bot", "global": true},
            {"id": "agent", "number": 6, "title": "Agent", "global": false}]}"""

    fun commandOutput(seq: Int, request: String, command: String = "agent", load: Int = 1): String =
        """{"type": "command_output", "seq": $seq, "time": "$TIME", "load": $load, "request": "$request", "command": "$command",
            "lines": ["Current agent: claude"], "choices": [
            {"number": 0, "label": "Back", "current": null, "note": null, "input": "none"},
            {"number": 1, "label": "codex", "current": null, "note": null, "input": "none"},
            {"number": 2, "label": "Model", "current": "default", "note": "Applies to a new chat", "input": "text"}]}"""

    fun speech(
        output: String,
        index: Int,
        last: Boolean,
        text: String,
        language: String = "en",
        parts: String = """[{"text": ${quote(text)}, "language": "$language"}]""",
        load: Int = 1,
        replay: Int? = null,
    ): String =
        """{"type": "speech", "load": $load, "output": "$output", "index": $index, "last": $last, "kind": "reply",
            "text": ${quote(text)}, "language": "$language", "parts": $parts, "sound": null, "replay": $replay}"""

    fun sound(output: String, number: Int, load: Int = 1): String =
        """{"type": "speech", "load": $load, "output": "$output", "index": 0, "last": true, "kind": "sound", "text": "",
            "language": "en", "parts": [], "sound": $number, "replay": null}"""

    /** The item `sounds` with three sounds. Each one is the base64 of a short byte sequence. */
    const val SOUNDS: String =
        """{"type": "sounds", "load": 1, "sounds": [{"number": 1, "wav": "UklGRg=="}, {"number": 2, "wav": "UklGRgA="},
            {"number": 3, "wav": "UklGRgAA"}]}"""

    private fun quote(text: String?): String =
        if (text == null) "null" else "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
