package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClaudeGatewaySseTest {
    private fun chatLine(delta: String, finish: String? = null): String {
        val finishPart = if (finish == null) "null" else "\"$finish\""
        return "data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":$delta," +
            "\"finish_reason\":$finishPart}]}\n\n"
    }

    private fun responsesEvent(type: String, json: String): String =
        "event: $type\ndata: {\"type\":\"$type\",$json}\n\n"

    private fun parseEvents(raw: List<String>): List<Pair<String, JsonObject>> =
        raw.map { block ->
            val lines = block.trim().split("\n")
            val name = lines.first().removePrefix("event: ")
            val data = lines[1].removePrefix("data: ")
            name to Json.parseToJsonElement(data).jsonObject
        }

    private fun feedSliced(protocol: ClaudeUpstreamProtocol, raw: String, size: Int): List<String> {
        val stream = ClaudeGatewayStream(protocol, "m")
        val out = mutableListOf<String>()
        var index = 0
        while (index < raw.length) {
            val end = minOf(raw.length, index + size)
            out += stream.feed(raw.substring(index, end))
            index = end
        }
        out += stream.finish()
        return out
    }

    @Test
    fun `B-CLGW-120 chat stream emits full anthropic event sequence for text`() {
        val raw =
            chatLine("{\"role\":\"assistant\",\"content\":\"Hel\"}") +
                chatLine("{\"content\":\"lo\"}") +
                chatLine("{}", "stop") +
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":9,\"completion_tokens\":4}}\n\n" +
                "data: [DONE]\n\n"
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "gpt-4o")
        val out = stream.feed(raw) + stream.finish()
        val events = parseEvents(out)
        assertEquals(
            listOf("message_start", "content_block_start", "content_block_delta", "content_block_delta",
                "content_block_stop", "message_delta", "message_stop"),
            events.map { it.first },
        )
        assertEquals("text", events[1].second["content_block"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals(0, events[1].second["index"]!!.jsonPrimitive.content.toInt())
        assertEquals("text_delta", events[2].second["delta"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("Hel", events[2].second["delta"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("lo", events[3].second["delta"]!!.jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals("end_turn", events[5].second["delta"]!!.jsonObject["stop_reason"]!!.jsonPrimitive.content)
        assertEquals(4, events[5].second["usage"]!!.jsonObject["output_tokens"]!!.jsonPrimitive.content.toInt())
    }

    @Test
    fun `B-CLGW-121 responses stream emits anthropic events for text and usage`() {
        val raw =
            responsesEvent("response.created", "\"response\":{\"id\":\"resp_1\"}") +
                responsesEvent("response.output_text.delta", "\"delta\":\"Hi \"") +
                responsesEvent("response.output_text.delta", "\"delta\":\"there\"") +
                responsesEvent(
                    "response.completed",
                    "\"response\":{\"usage\":{\"input_tokens\":8,\"output_tokens\":3}}",
                )
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.Responses, "gpt-4.1")
        val events = parseEvents(stream.feed(raw) + stream.finish())
        assertEquals("message_start", events.first().first)
        assertEquals("message_stop", events.last().first)
        val text = events.filter { it.first == "content_block_delta" }
            .joinToString("") { it.second["delta"]!!.jsonObject["text"]!!.jsonPrimitive.content }
        assertEquals("Hi there", text)
        val stopReason = events[events.size - 2].second["delta"]!!.jsonObject["stop_reason"]!!.jsonPrimitive.content
        assertEquals("end_turn", stopReason)
    }

    @Test
    fun `B-CLGW-122 chunk slicing at 1 7 13 and random boundaries yields identical events`() {
        val chatRaw =
            ": keep-alive\r\n\r\n" +
                chatLine("{\"role\":\"assistant\",\"content\":\"你好\"}\r\n") +
                chatLine("{\"content\":\" 🌍\"}") +
                chatLine("{}", "stop") +
                "data: {\"choices\":[],\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2}}\r\n\r\n" +
                "data: [DONE]\r\n\r\n"
        val chatWhole =
            feedSliced(ClaudeUpstreamProtocol.ChatCompletions, chatRaw.replace("\r\n", "\n"), chatRaw.length)
        val chatNorm = chatRaw.replace("\r\n", "\n")
        for (size in listOf(1, 7, 13, 29, 101)) {
            assertEquals(
                chatWhole,
                feedSliced(ClaudeUpstreamProtocol.ChatCompletions, chatNorm, size),
                "chat slice $size",
            )
        }
        var seed = 42L
        fun nextStep(): Int {
            seed = (seed * 1_103_515_245L + 12_345L) and 0x7fffffffL
            return 1 + (seed % 17L).toInt()
        }
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m")
        val out = mutableListOf<String>()
        var index = 0
        while (index < chatRaw.length) {
            val step = nextStep()
            val end = minOf(chatRaw.length, index + step)
            out += stream.feed(chatRaw.substring(index, end))
            index = end
        }
        out += stream.finish()
        assertEquals(chatWhole, out)

        val responsesRaw =
            responsesEvent("response.output_text.delta", "\"delta\":\"A\"").replace("\n", "\r\n") +
                responsesEvent("response.output_text.delta", "\"delta\":\"B\"") +
                responsesEvent(
                    "response.completed",
                    "\"response\":{\"usage\":{\"input_tokens\":1,\"output_tokens\":2}}",
                ) +
                "data: [DONE]\n\n"
        val responsesWhole = feedSliced(ClaudeUpstreamProtocol.Responses, responsesRaw, responsesRaw.length)
        for (size in listOf(1, 7, 13, 41)) {
            assertEquals(
                responsesWhole,
                feedSliced(ClaudeUpstreamProtocol.Responses, responsesRaw, size),
                "responses slice $size",
            )
        }
    }

    @Test
    fun `B-CLGW-123 parallel interleaved tool calls map to distinct anthropic block indices`() {
        val raw =
            chatLine(
                "{\"role\":\"assistant\",\"tool_calls\":[" +
                    "{\"index\":0,\"id\":\"call_a\",\"type\":\"function\"," +
                    "\"function\":{\"name\":\"read_file\",\"arguments\":\"{\\\"path\\\":\"}}," +
                    "{\"index\":1,\"id\":\"call_b\",\"type\":\"function\"," +
                    "\"function\":{\"name\":\"list_dir\",\"arguments\":\"{\\\"path\\\":\"}}" +
                    "]}",
            ) +
                chatLine("{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"\\\"/a\\\"}\"}}]}") +
                chatLine("{\"tool_calls\":[{\"index\":1,\"function\":{\"arguments\":\"\\\"/tmp\\\"}\"}}]}") +
                chatLine("{}", "tool_calls") +
                "data: [DONE]\n\n"
        val events = parseEvents(ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m").feed(raw))
        val starts = events.filter { it.first == "content_block_start" }.map { it.second }
        assertEquals(2, starts.size)
        assertEquals("tool_use", starts[0]["content_block"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("call_a", starts[0]["content_block"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("read_file", starts[0]["content_block"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("call_b", starts[1]["content_block"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("list_dir", starts[1]["content_block"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val firstIndex = starts[0]["index"]!!.jsonPrimitive.content.toInt()
        val secondIndex = starts[1]["index"]!!.jsonPrimitive.content.toInt()
        assertTrue(firstIndex != secondIndex)
        val deltas = events.filter { it.first == "content_block_delta" }.map { it.second }
        val byIndex = deltas.groupBy { it["index"]!!.jsonPrimitive.content.toInt() }
            .mapValues { entry ->
                entry.value.joinToString("") {
                    it["delta"]!!.jsonObject["partial_json"]!!.jsonPrimitive.content
                }
            }
        assertEquals(setOf("{\"path\":\"/a\"}", "{\"path\":\"/tmp\"}"), byIndex.values.toSet())
        val messageDelta = events.last { it.first == "message_delta" }.second
        assertEquals("tool_use", messageDelta["delta"]!!.jsonObject["stop_reason"]!!.jsonPrimitive.content)
        assertEquals("message_stop", events.last().first)
    }

    @Test
    fun `B-CLGW-123b responses parallel tool calls with long split arguments`() {
        val longValue = "x".repeat(300)
        val raw =
            responsesEvent(
                "response.output_item.added",
                "\"output_index\":0,\"item\":{\"type\":\"function_call\",\"id\":\"fc_1\"," +
                    "\"call_id\":\"call_1\",\"name\":\"write_file\"}",
            ) +
                responsesEvent(
                    "response.output_item.added",
                    "\"output_index\":1,\"item\":{\"type\":\"function_call\",\"id\":\"fc_2\"," +
                        "\"call_id\":\"call_2\",\"name\":\"read_file\"}",
                ) +
                responsesEvent(
                    "response.function_call_arguments.delta",
                    "\"item_id\":\"fc_1\",\"delta\":\"{\\\"content\\\":\\\"${longValue.substring(0, 150)}\"",
                ) +
                responsesEvent(
                    "response.function_call_arguments.delta",
                    "\"item_id\":\"fc_2\",\"delta\":\"{\\\"path\\\":\\\"/b\\\"}\"",
                ) +
                responsesEvent(
                    "response.function_call_arguments.delta",
                    "\"item_id\":\"fc_1\",\"delta\":\"${longValue.substring(150)}\\\"}\"",
                ) +
                responsesEvent(
                    "response.completed",
                    "\"response\":{\"usage\":{\"input_tokens\":2,\"output_tokens\":5}}",
                )
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.Responses, "m")
        val events = parseEvents(stream.feed(raw) + stream.finish())
        val starts = events.filter { it.first == "content_block_start" }.map { it.second }
        assertEquals(2, starts.size)
        assertEquals("call_1", starts[0]["content_block"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("call_2", starts[1]["content_block"]!!.jsonObject["id"]!!.jsonPrimitive.content)
        val deltas = events.filter { it.first == "content_block_delta" }.map { it.second }
        val byIndex = deltas.groupBy { it["index"]!!.jsonPrimitive.content.toInt() }
            .mapValues { entry ->
                entry.value.joinToString("") {
                    it["delta"]!!.jsonObject["partial_json"]!!.jsonPrimitive.content
                }
            }
        val parsed = byIndex.values.map { Json.parseToJsonElement(it).jsonObject }
        assertTrue(parsed.any { it["path"]?.jsonPrimitive?.content == "/b" })
        assertTrue(parsed.any { it["content"]?.jsonPrimitive?.content == longValue })
        assertEquals(
            "tool_use",
            events.last { it.first == "message_delta" }.second["delta"]!!.jsonObject["stop_reason"]!!
                .jsonPrimitive.content,
        )
    }

    @Test
    fun `B-CLGW-124 stream errors length stop and block switching`() {
        val key = "sk-test-SECRET-stream"
        val errorRaw =
            "data: {\"choices\":[{\"delta\":{\"content\":\"partial\"}}]}\n\n" +
                "data: {not json}\n\n"
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m") { it.replace(key, "***") }
        val errorEvents = parseEvents(stream.feed(errorRaw))
        assertEquals("content_block_start", errorEvents[1].first)
        assertEquals("error", errorEvents.last().first)
        assertFalse(errorEvents.last().second.toString().contains(key))

        val failedRaw =
            responsesEvent("response.output_text.delta", "\"delta\":\"hi\"") +
                responsesEvent("response.failed", "\"response\":{\"error\":{\"message\":\"bad key $key\"}}")
        val failedStream = ClaudeGatewayStream(ClaudeUpstreamProtocol.Responses, "m") { it.replace(key, "***") }
        val failedEvents = parseEvents(failedStream.feed(failedRaw))
        assertEquals("error", failedEvents.last().first)
        val failedMessage = failedEvents.last().second["error"]!!.jsonObject["message"]!!.jsonPrimitive.content
        assertFalse(failedMessage.contains(key))
        assertTrue(failedMessage.contains("***"))

        val lengthRaw = chatLine("{\"content\":\"x\"}") + chatLine("{}", "length") + "data: [DONE]\n\n"
        val lengthEvents = parseEvents(ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m").feed(lengthRaw))
        assertEquals(
            "max_tokens",
            lengthEvents.last { it.first == "message_delta" }.second["delta"]!!.jsonObject["stop_reason"]!!
                .jsonPrimitive.content,
        )

        val switchRaw =
            chatLine("{\"content\":\"a\"}") +
                chatLine(
                    "{\"tool_calls\":[{\"index\":0,\"id\":\"c1\"," +
                        "\"function\":{\"name\":\"f\",\"arguments\":\"{}\"}}]}",
                ) +
                chatLine("{\"content\":\"after\"}") +
                chatLine("{}", "stop") +
                "data: [DONE]\n\n"
        val switchEvents = parseEvents(ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m").feed(switchRaw))
        val startIndices = switchEvents.filter { it.first == "content_block_start" }
            .map { it.second["index"]!!.jsonPrimitive.content.toInt() }
        assertEquals(listOf(0, 1, 2), startIndices)
        val stopIndices = switchEvents.filter { it.first == "content_block_stop" }
            .map { it.second["index"]!!.jsonPrimitive.content.toInt() }
        assertEquals(listOf(0, 1, 2), stopIndices)
    }

    @Test
    fun `B-CLGW-125 empty upstream stream still closes a valid anthropic message`() {
        val stream = ClaudeGatewayStream(ClaudeUpstreamProtocol.ChatCompletions, "m")
        val events = parseEvents(stream.feed("data: [DONE]\n\n") + stream.finish())
        assertEquals(listOf("message_start", "message_delta", "message_stop"), events.map { it.first })
        assertEquals("end_turn", events[1].second["delta"]!!.jsonObject["stop_reason"]!!.jsonPrimitive.content)
        assertTrue(events[0].second["message"]!!.jsonObject["content"]!!.jsonArray.isEmpty())
    }
}
