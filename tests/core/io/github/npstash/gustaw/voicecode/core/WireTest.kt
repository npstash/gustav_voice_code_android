package io.github.npstash.gustaw.voicecode.core

import io.github.npstash.gustaw.voicecode.core.model.CatalogItem
import io.github.npstash.gustaw.voicecode.core.model.CommandOutputItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionItem
import io.github.npstash.gustaw.voicecode.core.model.ConnectionState
import io.github.npstash.gustaw.voicecode.core.model.ContentItem
import io.github.npstash.gustaw.voicecode.core.model.DeliveryItem
import io.github.npstash.gustaw.voicecode.core.model.EntryItem
import io.github.npstash.gustaw.voicecode.core.model.HistoryEndItem
import io.github.npstash.gustaw.voicecode.core.model.Parsed
import io.github.npstash.gustaw.voicecode.core.model.SoundsItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechItem
import io.github.npstash.gustaw.voicecode.core.model.SpeechSide
import io.github.npstash.gustaw.voicecode.core.model.SpeechTopicItem
import io.github.npstash.gustaw.voicecode.core.model.StateItem
import io.github.npstash.gustaw.voicecode.core.model.Wire
import kotlin.reflect.KClass
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

class WireTest {
    private class ContentCase(val json: String, val type: KClass<out ContentItem>, val required: String)

    private val contentCases: List<ContentCase> = listOf(
        ContentCase(json = Examples.state(seq = 1, status = "Reads files"), type = StateItem::class, required = "muted"),
        ContentCase(json = Examples.entry(seq = 2, kind = "not_sent"), type = EntryItem::class, required = "kind"),
        ContentCase(json = Examples.historyEnd(seq = 3, count = 2), type = HistoryEndItem::class, required = "count"),
        ContentCase(
            json = Examples.delivery(seq = 4, request = "r-1", result = "failed", reason = "busy"),
            type = DeliveryItem::class,
            required = "request",
        ),
        ContentCase(json = Examples.catalog(seq = 5), type = CatalogItem::class, required = "commands"),
        ContentCase(
            json = Examples.commandOutput(seq = 6, request = "r-2"),
            type = CommandOutputItem::class,
            required = "choices",
        ),
    )

    private fun parse(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun without(json: String, field: String): String = JsonObject(parse(text = json) - field).toString()

    private fun with(json: String, extra: String): String =
        JsonObject(parse(text = json) + parse(text = extra)).toString()

    @Test
    fun eachContentItemGivesItsTypeAndTheSameJson() {
        for (case in contentCases) {
            val parsed: Parsed<ContentItem> = Wire.parseContent(text = case.json)
            assertIs<Parsed.Item<ContentItem>>(parsed, case.json)
            assertEquals(expected = case.type, actual = parsed.item::class)
            assertEquals(expected = parse(text = case.json), actual = parse(text = Wire.content(item = parsed.item)))
        }
    }

    @Test
    fun aContentItemWithoutARequiredFieldIsNotValid() {
        for (case in contentCases) {
            for (field in listOf(case.required, "seq", "time")) {
                assertIs<Parsed.Invalid>(Wire.parseContent(text = without(json = case.json, field = field)), field)
            }
        }
    }

    @Test
    fun aContentItemWithAWrongTypeOfAFieldIsNotValid() {
        val wrong: String = with(json = Examples.state(seq = 1), extra = """{"muted": "no"}""")
        assertIs<Parsed.Invalid>(Wire.parseContent(text = wrong))
        val unknownValue: String = with(json = Examples.state(seq = 1), extra = """{"state": "Sleeping"}""")
        assertIs<Parsed.Invalid>(Wire.parseContent(text = unknownValue))
        assertIs<Parsed.Invalid>(Wire.parseContent(text = "not JSON"))
        assertIs<Parsed.Invalid>(Wire.parseContent(text = "[1]"))
    }

    @Test
    fun anUnknownFieldIsIgnoredAndAMissingOptionalFieldIsNull() {
        val json: String = without(
            json = with(json = Examples.entry(seq = 7), extra = """{"later_field": {"a": 1}}"""),
            field = "original",
        )
        val parsed: Parsed<ContentItem> = Wire.parseContent(text = json)
        assertIs<Parsed.Item<ContentItem>>(parsed)
        val item: ContentItem = parsed.item
        assertIs<EntryItem>(item)
        assertEquals(expected = null, actual = item.original)
        assertEquals(expected = parse(text = Examples.entry(seq = 7)), actual = parse(text = Wire.content(item = item)))
    }

    @Test
    fun anItemOfAnUnknownTypeIsDropped() {
        val content: Parsed<ContentItem> =
            Wire.parseContent(text = """{"type": "later_type", "seq": 1, "time": "${Examples.TIME}"}""")
        assertEquals(expected = Parsed.UnknownType(type = "later_type"), actual = content)
        val speech: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = Examples.state(seq = 1))
        assertEquals(expected = Parsed.UnknownType(type = "state"), actual = speech)
    }

    @Test
    fun eachSpeechItemGivesItsTypeAndTheSameJson() {
        val parts = """[{"text": "Open ", "language": "en"}, {"text": "plik", "language": "pl"}]"""
        val speech: String = Examples.speech(output = "o1", index = 0, last = false, text = "Open plik", parts = parts)
        val cases: Map<String, KClass<out SpeechTopicItem>> = mapOf(
            speech to SpeechItem::class,
            Examples.sound(output = "o2", number = 2) to SpeechItem::class,
            Examples.SOUNDS to SoundsItem::class,
        )
        for ((json, type) in cases) {
            val parsed: Parsed<SpeechTopicItem> = Wire.parseSpeech(text = json)
            assertIs<Parsed.Item<SpeechTopicItem>>(parsed, json)
            assertEquals(expected = type, actual = parsed.item::class)
            assertEquals(expected = parse(text = json), actual = parse(text = Wire.speech(item = parsed.item)))
        }
        assertIs<Parsed.Invalid>(Wire.parseSpeech(text = without(json = speech, field = "parts")))
        assertIs<Parsed.Invalid>(Wire.parseSpeech(text = without(json = Examples.SOUNDS, field = "sounds")))
    }

    @Test
    fun theConnectionItemHasTheEnvelopeOfTheService() {
        val item = ConnectionItem(
            time = Examples.TIME,
            connection = ConnectionState.Connected,
            user = "tester",
            administrator = true,
            speechSide = SpeechSide.App,
        )
        val json: JsonObject = parse(text = Wire.content(item = item))
        assertEquals(
            expected = parse(
                text = """{"type": "app.connection", "seq": 0, "time": "${Examples.TIME}", "connection": "Connected",
                    "message": null, "user": "tester", "administrator": true, "speech_side": "app"}""",
            ),
            actual = json,
        )
        val back: Parsed<ContentItem> = Wire.parseContent(text = json.toString())
        assertTrue(actual = back is Parsed.Item && back.item == item)
    }

    @Test
    fun theLoginMessagesKeepTheSecretsOutOfTheirText() {
        val result = Wire.parseLoginResult(
            text = """{"url": "wss://livekit.example.org", "room": "voice_code.tester", "identity": "tester",
                "token": "example-token", "expires_in_s": 60}""",
        )
        assertEquals(expected = "example-token", actual = result?.token)
        assertTrue(actual = "example-token" !in result.toString())
        assertEquals(expected = null, actual = Wire.parseLoginResult(text = """{"url": "wss://livekit.example.org"}"""))
        val error = Wire.parseLoginError(text = """{"error": "blocked", "message": "Blocked", "retry_after_s": 1700}""")
        assertEquals(expected = 1700L, actual = error?.retryAfterS)
    }
}
