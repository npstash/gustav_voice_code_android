package io.github.npstash.gustav.voicecode.core

import io.github.npstash.gustav.voicecode.core.channel.toJson
import io.github.npstash.gustav.voicecode.core.model.AgentState
import io.github.npstash.gustav.voicecode.core.model.CatalogItem
import io.github.npstash.gustav.voicecode.core.model.ChoiceInput
import io.github.npstash.gustav.voicecode.core.model.CommandOutputItem
import io.github.npstash.gustav.voicecode.core.model.ConnectionItem
import io.github.npstash.gustav.voicecode.core.model.ConnectionState
import io.github.npstash.gustav.voicecode.core.model.ContentItem
import io.github.npstash.gustav.voicecode.core.model.ConversationPhase
import io.github.npstash.gustav.voicecode.core.model.DeliveryItem
import io.github.npstash.gustav.voicecode.core.model.DeliveryResult
import io.github.npstash.gustav.voicecode.core.model.EntryItem
import io.github.npstash.gustav.voicecode.core.model.EntryKind
import io.github.npstash.gustav.voicecode.core.model.HistoryEndItem
import io.github.npstash.gustav.voicecode.core.model.Hello
import io.github.npstash.gustav.voicecode.core.model.LoginRequest
import io.github.npstash.gustav.voicecode.core.model.Parsed
import io.github.npstash.gustav.voicecode.core.model.SpeechTimingItem
import io.github.npstash.gustav.voicecode.core.model.SpokenWord
import io.github.npstash.gustav.voicecode.core.model.StateItem
import io.github.npstash.gustav.voicecode.core.model.Wire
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
        ContentCase(json = Examples.entry(seq = 2, kind = "spoken"), type = EntryItem::class, required = "kind"),
        ContentCase(json = Examples.historyEnd(seq = 3, count = 2), type = HistoryEndItem::class, required = "count"),
        ContentCase(
            json = Examples.speechTiming(seq = 8, entry = 2),
            type = SpeechTimingItem::class,
            required = "words",
        ),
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
            for (field in listOf(case.required, "seq", "time", "load")) {
                assertIs<Parsed.Invalid>(Wire.parseContent(text = without(json = case.json, field = field)), field)
            }
        }
    }

    @Test
    fun aContentItemWithAWrongTypeOfAFieldIsNotValid() {
        val wrong: String = with(json = Examples.state(seq = 1), extra = """{"muted": "no"}""")
        assertIs<Parsed.Invalid>(Wire.parseContent(text = wrong))
        val numberAsValue: String = with(json = Examples.state(seq = 1), extra = """{"state": 3}""")
        assertIs<Parsed.Invalid>(Wire.parseContent(text = numberAsValue))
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
        assertEquals(
            expected = parse(text = Examples.entry(seq = 7)),
            actual = parse(text = Wire.encodeContent(item = item)),
        )
        // A receiver of the content channel gets the text of the service, with the field that the app ignores.
        assertEquals(expected = json, actual = item.toJson())
    }

    @Test
    fun anEntryWithTheSpokenTextAndTheWordsGivesThemAndAnEntryWithoutThemGivesNull() {
        val words: List<SpokenWord> = listOf(
            SpokenWord(start = 0, end = 3, startMs = 0, endMs = 180),
            SpokenWord(start = 4, end = 8, startMs = 180, endMs = 520),
        )
        val full: Parsed<ContentItem> =
            Wire.parseContent(text = Examples.entry(seq = 2, spokenText = "The text", spokenWords = Examples.WORDS))
        assertIs<Parsed.Item<ContentItem>>(full)
        val fullItem: ContentItem = full.item
        assertIs<EntryItem>(fullItem)
        assertEquals(expected = "The text", actual = fullItem.spokenText)
        assertEquals(expected = words, actual = fullItem.spokenWords)

        // A live entry has the text and no words yet; an entry of an earlier service has none of the two fields.
        val textOnly: Parsed<ContentItem> =
            Wire.parseContent(text = Examples.entry(seq = 3, spokenText = "The text"))
        assertTrue(actual = textOnly is Parsed.Item && (textOnly.item as EntryItem).spokenWords == null)
        val old: String =
            without(json = without(json = Examples.entry(seq = 4), field = "spoken_text"), field = "spoken_words")
        val oldParsed: Parsed<ContentItem> = Wire.parseContent(text = old)
        assertIs<Parsed.Item<ContentItem>>(oldParsed)
        val oldItem: ContentItem = oldParsed.item
        assertIs<EntryItem>(oldItem)
        assertEquals(expected = null, actual = oldItem.spokenText)
        assertEquals(expected = null, actual = oldItem.spokenWords)
        // The app writes the two fields as null for such an entry.
        assertEquals(
            expected = parse(text = Examples.entry(seq = 4)),
            actual = parse(text = Wire.encodeContent(item = oldItem)),
        )
    }

    @Test
    fun aSpeechTimingItemGivesItsEntryAndItsWords() {
        val parsed: Parsed<ContentItem> = Wire.parseContent(text = Examples.speechTiming(seq = 5, entry = 2))
        assertIs<Parsed.Item<ContentItem>>(parsed)
        val item: ContentItem = parsed.item
        assertIs<SpeechTimingItem>(item)
        assertEquals(expected = 2L, actual = item.entry)
        assertEquals(
            expected = listOf(
                SpokenWord(start = 0, end = 3, startMs = 0, endMs = 180),
                SpokenWord(start = 4, end = 8, startMs = 180, endMs = 520),
            ),
            actual = item.words,
        )
        val empty: Parsed<ContentItem> =
            Wire.parseContent(text = Examples.speechTiming(seq = 6, entry = 2, words = emptyList()))
        assertTrue(actual = empty is Parsed.Item && (empty.item as SpeechTimingItem).words.isEmpty())
        val noEntry: String = without(json = Examples.speechTiming(seq = 7, entry = 2), field = "entry")
        assertIs<Parsed.Invalid>(Wire.parseContent(text = noEntry))
        val wrongWord: String = Examples.speechTiming(seq = 8, entry = 2, words = listOf("""{"start": 0, "end": 3}"""))
        assertIs<Parsed.Invalid>(Wire.parseContent(text = wrongWord))
    }

    @Test
    fun anItemOfAnUnknownTypeIsDropped() {
        val content: Parsed<ContentItem> =
            Wire.parseContent(text = """{"type": "later_type", "seq": 1, "time": "${Examples.TIME}"}""")
        assertEquals(expected = Parsed.UnknownType(type = "later_type"), actual = content)
    }

    @Test
    fun helloHasTheProtocolAndTheVersionAndWelcomeNeedsItsLoad() {
        assertEquals(
            expected = parse(text = """{"protocol": 1, "app_version": "1.2.3"}"""),
            actual = parse(text = Wire.hello(hello = Hello(protocol = 1, appVersion = "1.2.3"))),
        )
        val welcome = """{"protocol": 1, "conversation": "livekit/tester", "user": "tester", "administrator": true,
            "load": 7}"""
        assertEquals(expected = 7, actual = Wire.parseWelcome(text = welcome)?.load)
        assertEquals(expected = null, actual = Wire.parseWelcome(text = without(json = welcome, field = "load")))
    }

    @Test
    fun eachStateOfTheConversationGivesItsPhase() {
        for ((text: String, phase: ConversationPhase) in listOf(
            "Listening" to ConversationPhase.Listening,
            "Transcribing" to ConversationPhase.Transcribing,
            "Working" to ConversationPhase.Working,
            "Speaking" to ConversationPhase.Speaking,
        )) {
            val parsed: Parsed<ContentItem> =
                Wire.parseContent(text = with(json = Examples.state(seq = 1), extra = """{"state": "$text"}"""))
            assertIs<Parsed.Item<ContentItem>>(parsed)
            assertEquals(expected = phase, actual = (parsed.item as StateItem).state)
        }
    }

    @Test
    fun aValueThatTheAppDoesNotKnowGivesTheUnknownValueAndAValidItem() {
        val state: Parsed<ContentItem> = Wire.parseContent(
            text = with(json = Examples.state(seq = 1), extra = """{"state": "Sleeping", "agent_state": "starting"}"""),
        )
        assertIs<Parsed.Item<ContentItem>>(state)
        val stateItem: ContentItem = state.item
        assertIs<StateItem>(stateItem)
        assertEquals(expected = ConversationPhase.Unknown, actual = stateItem.state)
        assertEquals(expected = AgentState.Unknown, actual = stateItem.agentState)
        assertEquals(expected = "claude", actual = stateItem.agent)

        val entry: Parsed<ContentItem> =
            Wire.parseContent(text = with(json = Examples.entry(seq = 2), extra = """{"kind": "summary"}"""))
        assertTrue(actual = entry is Parsed.Item && (entry.item as EntryItem).kind == EntryKind.Unknown)
        val delivery: Parsed<ContentItem> = Wire.parseContent(
            text = Examples.delivery(seq = 3, request = "r-1", result = "queued", reason = "something_new"),
        )
        assertTrue(actual = delivery is Parsed.Item && (delivery.item as DeliveryItem).result == DeliveryResult.Unknown)
        val output: Parsed<ContentItem> = Wire.parseContent(
            text = Examples.commandOutput(seq = 4, request = "r-2").replace("\"input\": \"text\"", "\"input\": \"list\""),
        )
        assertTrue(
            actual = output is Parsed.Item &&
                (output.item as CommandOutputItem).choices.last().input == ChoiceInput.Unknown,
        )
        // A receiver of the content channel gets the value of the service, not a value of the app.
        assertEquals(expected = "\"Sleeping\"", actual = parse(text = stateItem.toJson()).getValue("state").toString())
        assertEquals(
            expected = "\"starting\"",
            actual = parse(text = stateItem.toJson()).getValue("agent_state").toString(),
        )
        // An item that the app changed has no text of the service: the app writes the value as "unknown".
        assertEquals(
            expected = "\"unknown\"",
            actual = parse(text = stateItem.copy(muted = true).toJson()).getValue("state").toString(),
        )
    }

    @Test
    fun theNoteOfAChoiceIsAnOptionalField() {
        val parsed: Parsed<ContentItem> = Wire.parseContent(text = Examples.commandOutput(seq = 1, request = "r-1"))
        assertIs<Parsed.Item<ContentItem>>(parsed)
        val item: ContentItem = parsed.item
        assertIs<CommandOutputItem>(item)
        assertEquals(expected = listOf(null, null, "Applies to a new chat"), actual = item.choices.map { it.note })
        val without: String = Examples.commandOutput(seq = 1, request = "r-1")
            .replace(", \"note\": null", "").replace(", \"note\": \"Applies to a new chat\"", "")
        assertIs<Parsed.Item<ContentItem>>(Wire.parseContent(text = without))
    }

    @Test
    fun theConnectionItemHasTheEnvelopeOfTheService() {
        val item = ConnectionItem(
            time = Examples.TIME,
            load = 4,
            connection = ConnectionState.Connected,
            user = "tester",
            administrator = true,
        )
        val json: JsonObject = parse(text = Wire.content(item = item))
        assertEquals(
            expected = parse(
                text = """{"type": "app.connection", "seq": 0, "time": "${Examples.TIME}", "load": 4,
                    "connection": "Connected",
                    "message": null, "user": "tester", "administrator": true}""",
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

    @Test
    fun theLoginRequestHasTheUserAndThePasswordAndItsTextHasNoPassword() {
        val request = LoginRequest(user = "tester", password = "example-password")
        assertEquals(
            expected = Json.parseToJsonElement("""{"user": "tester", "password": "example-password"}"""),
            actual = Json.parseToJsonElement(Wire.loginRequest(request = request)),
        )
        assertTrue(actual = "tester" in request.toString())
        assertTrue(actual = "example-password" !in request.toString())
    }
}
