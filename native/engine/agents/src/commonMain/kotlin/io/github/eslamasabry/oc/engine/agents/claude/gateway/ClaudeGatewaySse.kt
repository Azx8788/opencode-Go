package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** One decoded SSE event: optional `event:` name and joined `data:` payload. */
public data class SseEvent(
    /** Event name from the `event:` line, or null when absent. */
    public val event: String?,
    /** Data payload with multi-line `data:` lines joined by newlines. */
    public val data: String,
)

/**
 * Incremental SSE decoder that handles arbitrary chunk boundaries, `\r\n` / `\n` / `\r` line endings, comment lines
 * and multi-line `data:` fields. Feed decoded text chunks with [feed]; call [flush] at stream end.
 */
public class ClaudeSseEventDecoder {
    private val buffer = StringBuilder()
    private var pendingCr = false

    /** Appends [chunk] and returns every complete SSE event now available. */
    public fun feed(chunk: String): List<SseEvent> {
        val text = StringBuilder()
        if (pendingCr) {
            if (chunk.startsWith("\n")) text.append('\n').append(chunk, 1, chunk.length)
            else text.append('\n').append(chunk)
            pendingCr = false
        } else {
            text.append(chunk)
        }
        if (text.isNotEmpty() && text[text.length - 1] == '\r') {
            text.deleteCharAt(text.length - 1)
            pendingCr = true
        }
        buffer.append(text.toString().replace("\r\n", "\n").replace('\r', '\n'))
        return drain()
    }

    /** Flushes a trailing `\r` and any final event not terminated by a blank line. */
    public fun flush(): List<SseEvent> {
        if (pendingCr) {
            pendingCr = false
            buffer.append('\n')
        }
        val out = drain().toMutableList()
        if (buffer.isNotEmpty()) {
            val last = parseBlock(buffer.toString())
            buffer.clear()
            if (last != null) out += last
        }
        return out
    }

    private fun drain(): List<SseEvent> {
        val events = mutableListOf<SseEvent>()
        var index = buffer.indexOf("\n\n")
        while (index >= 0) {
            val block = buffer.substring(0, index)
            buffer.delete(0, index + 2)
            parseBlock(block)?.let { events += it }
            index = buffer.indexOf("\n\n")
        }
        return events
    }

    private fun parseBlock(block: String): SseEvent? {
        var event: String? = null
        val data = StringBuilder()
        var hasData = false
        for (line in block.split('\n')) {
            when {
                line.startsWith("event:") -> event = line.removePrefix("event:").trim()
                line.startsWith("data:") -> {
                    val raw = line.removePrefix("data:").removePrefix(" ")
                    if (hasData) data.append('\n')
                    data.append(raw)
                    hasData = true
                }
            }
        }
        return if (hasData) SseEvent(event, data.toString()) else null
    }
}

/** Anthropic SSE wire formatting. */
public object ClaudeSseFormat {
    private const val EVENT_PREFIX = "event: "
    private const val DATA_PREFIX = "data: "

    /** Formats one SSE event block with a trailing blank line. */
    public fun event(name: String, payload: JsonObject): String = "$EVENT_PREFIX$name\n$DATA_PREFIX$payload\n\n"

    /** `message_start` event with an empty content array. */
    public fun messageStart(id: String, model: String, inputTokens: Long?): String =
        event(
            "message_start",
            buildJsonObject {
                put("type", "message_start")
                putJsonObject("message") {
                    put("id", id)
                    put("type", "message")
                    put("role", "assistant")
                    put("model", model)
                    put("content", JsonArray(emptyList()))
                    put("stop_reason", kotlinx.serialization.json.JsonNull)
                    put("stop_sequence", kotlinx.serialization.json.JsonNull)
                    putJsonObject("usage") { put("input_tokens", inputTokens ?: 0L) }
                }
            },
        )

    /** `content_block_start` for a text block. */
    public fun textStart(index: Int): String =
        event(
            "content_block_start",
            buildJsonObject {
                put("type", "content_block_start")
                put("index", index)
                putJsonObject("content_block") {
                    put("type", "text")
                    put("text", "")
                }
            },
        )

    /** `content_block_delta` carrying a text delta. */
    public fun textDelta(index: Int, text: String): String =
        event(
            "content_block_delta",
            buildJsonObject {
                put("type", "content_block_delta")
                put("index", index)
                putJsonObject("delta") {
                    put("type", "text_delta")
                    put("text", text)
                }
            },
        )

    /** `content_block_start` for a tool_use block. */
    public fun toolStart(index: Int, id: String, name: String): String =
        event(
            "content_block_start",
            buildJsonObject {
                put("type", "content_block_start")
                put("index", index)
                putJsonObject("content_block") {
                    put("type", "tool_use")
                    put("id", id)
                    put("name", name)
                    put("input", buildJsonObject {})
                }
            },
        )

    /** `content_block_delta` carrying an incremental tool JSON fragment. */
    public fun toolDelta(index: Int, partialJson: String): String =
        event(
            "content_block_delta",
            buildJsonObject {
                put("type", "content_block_delta")
                put("index", index)
                putJsonObject("delta") {
                    put("type", "input_json_delta")
                    put("partial_json", partialJson)
                }
            },
        )

    /** `message_delta` with the stop reason and output token count. */
    public fun messageDelta(stopReason: String, outputTokens: Long?): String =
        event(
            "message_delta",
            buildJsonObject {
                put("type", "message_delta")
                putJsonObject("delta") {
                    put("stop_reason", stopReason)
                    put("stop_sequence", kotlinx.serialization.json.JsonNull)
                }
                putJsonObject("usage") { put("output_tokens", outputTokens ?: 0L) }
            },
        )

    /** Final `message_stop` event. */
    public fun messageStop(): String = event("message_stop", buildJsonObject { put("type", "message_stop") })
}

/** Incremental Anthropic SSE event encoder shared by the Chat and Responses stream adapters. */
public class ClaudeStreamEncoder(private val requestedModel: String) {
    private val messageId = AnthropicMessageParts.messageId(null)
    private var started = false
    private var finished = false
    private var nextBlock = 0
    private var textBlock: Int? = null
    private val openBlocks = mutableListOf<Int>()
    private val toolBlocks = mutableMapOf<String, Int>()
    private var sawTool = false

    /** True once any tool_use block was opened. */
    public val hasToolUse: Boolean get() = sawTool

    /** Emits a text delta, opening a text block (and closing open tool blocks) when needed. */
    public fun onText(delta: String): List<String> {
        val out = mutableListOf<String>()
        if (!finished && delta.isNotEmpty()) {
            out += ensureStarted()
            val index = textBlock ?: openTextBlock(out)
            out += ClaudeSseFormat.textDelta(index, delta)
        }
        return out
    }

    /** Opens a tool_use block for [key] when not opened yet. */
    public fun onToolStart(key: String, id: String, name: String): List<String> {
        val out = mutableListOf<String>()
        if (!finished && key !in toolBlocks) {
            out += ensureStarted()
            if (textBlock != null) closeAll(out)
            val index = nextBlock++
            toolBlocks[key] = index
            openBlocks += index
            sawTool = true
            out += ClaudeSseFormat.toolStart(index, id, name)
        }
        return out
    }

    /** Emits a tool JSON fragment for an already opened tool block. */
    public fun onToolArgs(key: String, partialJson: String): List<String> {
        val index = toolBlocks[key]
        return if (!finished && index != null && partialJson.isNotEmpty()) {
            listOf(ClaudeSseFormat.toolDelta(index, partialJson))
        } else {
            emptyList()
        }
    }

    /** Closes every open block and emits `message_delta` + `message_stop`. */
    public fun finish(stopReason: String, inputTokens: Long?, outputTokens: Long?): List<String> {
        val out = mutableListOf<String>()
        if (!finished) {
            out += ensureStarted(inputTokens)
            closeAll(out)
            out += ClaudeSseFormat.messageDelta(stopReason, outputTokens)
            out += ClaudeSseFormat.messageStop()
            finished = true
        }
        return out
    }

    /** Emits an Anthropic error event and stops accepting further events. */
    public fun fail(type: String, message: String): List<String> {
        val out = if (!finished) listOf(ClaudeGatewayErrors.streamErrorEvent(type, message)) else emptyList()
        finished = true
        return out
    }

    private fun ensureStarted(inputTokens: Long? = null): List<String> {
        val out = mutableListOf<String>()
        if (!started) {
            started = true
            out += ClaudeSseFormat.messageStart(messageId, requestedModel, inputTokens)
        }
        return out
    }

    private fun openTextBlock(out: MutableList<String>): Int {
        closeAll(out)
        val index = nextBlock++
        textBlock = index
        openBlocks += index
        out += ClaudeSseFormat.textStart(index)
        return index
    }

    private fun closeAll(out: MutableList<String>) {
        for (index in openBlocks) {
            out += ClaudeSseFormat.event("content_block_stop", buildJsonObject {
                put("type", "content_block_stop")
                put("index", index)
            })
        }
        openBlocks.clear()
        textBlock = null
    }
}

/** Translates OpenAI Chat Completions SSE events into Anthropic SSE events. */
internal class ChatSseStream(private val encoder: ClaudeStreamEncoder) {
    private val names = mutableMapOf<Int, StringBuilder>()
    private val ids = mutableMapOf<Int, String>()
    private val started = mutableSetOf<Int>()
    private val pendingArgs = mutableMapOf<Int, StringBuilder>()
    private var finishReason: String? = null
    private var inputTokens: Long? = null
    private var outputTokens: Long? = null
    private var done = false

    fun onEvent(event: SseEvent): List<String> {
        val out = mutableListOf<String>()
        if (!done) {
            val data = event.data.trim()
            if (data == "[DONE]") {
                out += finishUpstream()
            } else {
                val json = ClaudeJson.parseObject(data)
                if (json == null) {
                    done = true
                    out += encoder.fail("api_error", "Upstream stream sent an unreadable event.")
                } else {
                    out += handleJson(json)
                }
            }
        }
        return out
    }

    fun finishUpstream(): List<String> {
        val out =
            if (!done) {
                val stopReason = AnthropicMessageParts.stopReason(finishReason, encoder.hasToolUse)
                encoder.finish(stopReason, inputTokens, outputTokens)
            } else {
                emptyList()
            }
        done = true
        return out
    }

    private fun handleJson(json: JsonObject): List<String> {
        updateUsage(json)
        val out = mutableListOf<String>()
        for (element in json["choices"] as? JsonArray ?: JsonArray(emptyList())) {
            val choice = element as? JsonObject ?: continue
            ClaudeJson.string(choice, "finish_reason")?.let { finishReason = it }
            choice["delta"]?.let { delta -> if (delta is JsonObject) out += handleDelta(delta) }
        }
        return out
    }

    private fun updateUsage(json: JsonObject) {
        (json["usage"] as? JsonObject)?.let { usage ->
            inputTokens = ClaudeJson.long(usage, "prompt_tokens") ?: inputTokens
            outputTokens = ClaudeJson.long(usage, "completion_tokens") ?: outputTokens
        }
    }

    private fun handleDelta(delta: JsonObject): List<String> {
        val out = mutableListOf<String>()
        ClaudeJson.string(delta, "content")?.let { out += encoder.onText(it) }
        for (callElement in delta["tool_calls"] as? JsonArray ?: JsonArray(emptyList())) {
            val call = callElement as? JsonObject ?: continue
            out += handleToolDelta(call)
        }
        return out
    }

    private fun handleToolDelta(call: JsonObject): List<String> {
        val index = ClaudeJson.int(call, "index") ?: 0
        ClaudeJson.string(call, "id")?.let { ids[index] = it }
        val function = call["function"] as? JsonObject
        val namePart = ClaudeJson.string(function, "name")
        val argPart = ClaudeJson.string(function, "arguments")
        if (namePart != null) names.getOrPut(index) { StringBuilder() }.append(namePart)
        val out = mutableListOf<String>()
        val name = names[index]?.toString().orEmpty()
        if (index !in started && name.isNotEmpty()) {
            started += index
            out += encoder.onToolStart("chat:$index", ids[index] ?: "toolu_$index", name)
            pendingArgs.remove(index)?.toString()?.let { buffered ->
                if (buffered.isNotEmpty()) out += encoder.onToolArgs("chat:$index", buffered)
            }
        }
        if (!argPart.isNullOrEmpty()) {
            if (index in started) {
                out += encoder.onToolArgs("chat:$index", argPart)
            } else {
                pendingArgs.getOrPut(index) { StringBuilder() }.append(argPart)
            }
        }
        return out
    }
}

/** Translates OpenAI Responses SSE events into Anthropic SSE events. */
internal class ResponsesSseStream(
    private val encoder: ClaudeStreamEncoder,
    private val redactMessage: (String) -> String,
) {
    private val started = mutableSetOf<String>()
    private val pendingNames = mutableMapOf<String, Pair<String, String>>()
    private val pendingArgs = mutableMapOf<String, StringBuilder>()
    private val argsSent = mutableSetOf<String>()
    private var inputTokens: Long? = null
    private var outputTokens: Long? = null
    private var incomplete = false
    private var done = false

    fun onEvent(event: SseEvent): List<String> {
        val out = mutableListOf<String>()
        if (!done) {
            val data = event.data.trim()
            if (data == "[DONE]") {
                out += finishUpstream()
            } else {
                val json = ClaudeJson.parseObject(data)
                if (json == null) {
                    done = true
                    out += encoder.fail("api_error", "Upstream stream sent an unreadable event.")
                } else {
                    out += handleEvent(ClaudeJson.string(json, "type") ?: event.event.orEmpty(), json)
                }
            }
        }
        return out
    }

    fun finishUpstream(): List<String> {
        val out =
            if (!done) {
                val finish = if (incomplete) "max_output_tokens" else null
                encoder.finish(AnthropicMessageParts.stopReason(finish, encoder.hasToolUse), inputTokens, outputTokens)
            } else {
                emptyList()
            }
        done = true
        return out
    }

    private fun handleEvent(type: String, json: JsonObject): List<String> =
        when (type) {
            "response.output_text.delta" -> encoder.onText(ClaudeJson.string(json, "delta").orEmpty())
            "response.output_item.added" -> handleItemAdded(json)
            "response.function_call_arguments.delta" -> handleArgumentsDelta(json)
            "response.output_item.done" -> handleItemDone(json)
            "response.completed", "response.incomplete" -> handleCompleted(json, type == "response.incomplete")
            "response.failed" -> handleFailed(json)
            "error" -> {
                done = true
                encoder.fail("api_error", redactMessage(ClaudeJson.string(json, "message") ?: "Upstream stream error."))
            }
            else -> emptyList()
        }

    private fun handleItemAdded(json: JsonObject): List<String> {
        val item = json["item"] as? JsonObject ?: return emptyList()
        val out = mutableListOf<String>()
        if (ClaudeJson.string(item, "type") == "function_call") {
            val key = keyOf(item, json)
            val callId = ClaudeJson.string(item, "call_id") ?: ClaudeJson.string(item, "id") ?: key
            val name = ClaudeJson.string(item, "name").orEmpty()
            pendingNames[key] = callId to name
            if (name.isNotEmpty()) startTool(key, callId, name, out)
        }
        return out
    }

    private fun handleArgumentsDelta(json: JsonObject): List<String> {
        val key = ClaudeJson.string(json, "item_id") ?: keyOf(null, json)
        val delta = ClaudeJson.string(json, "delta").orEmpty()
        val out = mutableListOf<String>()
        if (delta.isNotEmpty()) {
            if (key in started) {
                out += encoder.onToolArgs(key, delta)
                argsSent += key
            } else {
                pendingArgs.getOrPut(key) { StringBuilder() }.append(delta)
            }
        }
        return out
    }

    private fun handleItemDone(json: JsonObject): List<String> {
        val item = json["item"] as? JsonObject ?: return emptyList()
        val out = mutableListOf<String>()
        if (ClaudeJson.string(item, "type") == "function_call") {
            val key = keyOf(item, json)
            val known = pendingNames[key]
            val callId = ClaudeJson.string(item, "call_id") ?: ClaudeJson.string(item, "id") ?: known?.first ?: key
            val name = ClaudeJson.string(item, "name") ?: known?.second.orEmpty()
            startTool(key, callId, name, out)
            val arguments = ClaudeJson.string(item, "arguments").orEmpty()
            if (arguments.isNotEmpty() && key !in argsSent) {
                out += encoder.onToolArgs(key, arguments)
                argsSent += key
            }
        }
        return out
    }

    private fun handleCompleted(json: JsonObject, incompleteEvent: Boolean): List<String> {
        val response = json["response"] as? JsonObject ?: json
        val usage = response["usage"] as? JsonObject
        inputTokens = ClaudeJson.long(usage, "input_tokens") ?: inputTokens
        outputTokens = ClaudeJson.long(usage, "output_tokens") ?: outputTokens
        val reason = (response["incomplete_details"] as? JsonObject)?.let { ClaudeJson.string(it, "reason") }
        incomplete = incompleteEvent || reason == "max_output_tokens"
        return finishUpstream()
    }

    private fun handleFailed(json: JsonObject): List<String> {
        val response = json["response"] as? JsonObject
        val error = (response?.get("error") as? JsonObject) ?: (json["error"] as? JsonObject)
        val message = ClaudeJson.string(error, "message") ?: "Upstream response failed."
        done = true
        return encoder.fail("api_error", redactMessage(message))
    }

    private fun startTool(key: String, callId: String, name: String, out: MutableList<String>) {
        if (key !in started) {
            started += key
            out += encoder.onToolStart(key, callId, name)
            pendingArgs.remove(key)?.toString()?.let { buffered ->
                if (buffered.isNotEmpty()) {
                    out += encoder.onToolArgs(key, buffered)
                    argsSent += key
                }
            }
        }
    }

    private fun keyOf(item: JsonObject?, json: JsonObject): String {
        val index = ClaudeJson.int(json, "output_index") ?: 0
        return ClaudeJson.string(item, "id") ?: ClaudeJson.string(json, "item_id") ?: "idx:$index"
    }
}

/**
 * Facade turning raw upstream SSE text chunks (Chat Completions or Responses) into Anthropic SSE event strings.
 * Works across arbitrary chunk boundaries and emits events as soon as they are complete.
 */
public class ClaudeGatewayStream(
    protocol: ClaudeUpstreamProtocol,
    requestedModel: String,
    redact: (String) -> String = { it },
) {
    private val decoder = ClaudeSseEventDecoder()
    private val encoder = ClaudeStreamEncoder(requestedModel)
    private val chat = if (protocol == ClaudeUpstreamProtocol.Responses) null else ChatSseStream(encoder)
    private val responses =
        if (protocol == ClaudeUpstreamProtocol.Responses) ResponsesSseStream(encoder, redact) else null

    /** Feeds one decoded text chunk and returns the Anthropic SSE event strings produced so far. */
    public fun feed(chunk: String): List<String> {
        val out = mutableListOf<String>()
        for (event in decoder.feed(chunk)) out += dispatch(event)
        return out
    }

    /** Flushes the decoder and closes the Anthropic message stream. */
    public fun finish(): List<String> {
        val out = mutableListOf<String>()
        for (event in decoder.flush()) out += dispatch(event)
        out += if (responses != null) responses.finishUpstream() else chat?.finishUpstream().orEmpty()
        return out
    }

    private fun dispatch(event: SseEvent): List<String> =
        if (responses != null) responses.onEvent(event) else chat?.onEvent(event).orEmpty()
}
