package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Shared building blocks of Anthropic Messages responses. */
public object AnthropicMessageParts {
    private const val MAX_ID_LENGTH = 48
    private val SAFE_ID = Regex("[^A-Za-z0-9_-]")

    /** Builds a `msg_...` id from an upstream id (sanitized) or a stable fallback. */
    public fun messageId(upstreamId: String?): String {
        val clean = upstreamId.orEmpty().replace(SAFE_ID, "").take(MAX_ID_LENGTH)
        return "msg_" + clean.ifEmpty { "claude" }
    }

    /** Parses tool-call arguments into an object; blank becomes `{}`, malformed or non-object input is wrapped. */
    public fun toolInput(arguments: String): JsonObject {
        val trimmed = arguments.trim()
        if (trimmed.isEmpty()) return JsonObject(emptyMap())
        val parsed = ClaudeJson.parseElement(trimmed)
        return parsed as? JsonObject ?: JsonObject(mapOf("raw" to JsonPrimitive(arguments)))
    }

    /** Maps an OpenAI finish reason (or tool presence) to an Anthropic stop reason; `tool_use` wins. */
    public fun stopReason(finishReason: String?, hasToolUse: Boolean): String =
        when {
            hasToolUse || finishReason == "tool_calls" || finishReason == "function_call" -> "tool_use"
            finishReason == "length" || finishReason == "max_output_tokens" -> "max_tokens"
            else -> "end_turn"
        }

    /** Builds the Anthropic usage object from upstream token counts. */
    public fun usage(inputTokens: Long?, outputTokens: Long?, cacheReadTokens: Long? = null): JsonObject =
        buildJsonObject {
            put("input_tokens", inputTokens ?: 0L)
            put("output_tokens", outputTokens ?: 0L)
            if (cacheReadTokens != null) put("cache_read_input_tokens", cacheReadTokens)
        }

    /** Assembles a complete Anthropic Messages response object. */
    public fun assemble(
        id: String,
        model: String,
        content: List<JsonObject>,
        stopReason: String,
        usage: JsonObject,
    ): JsonObject =
        buildJsonObject {
            put("id", id)
            put("type", "message")
            put("role", "assistant")
            put("model", model)
            put("content", JsonArray(content))
            put("stop_reason", stopReason)
            put("stop_sequence", kotlinx.serialization.json.JsonNull)
            put("usage", usage)
        }
}

/** Converts non-streaming OpenAI Chat Completions responses into Anthropic Messages responses. */
public object ChatToAnthropicResponse {
    /** Converts one Chat Completions JSON body; [requestedModel] is echoed as the response model. */
    public fun convert(json: JsonObject, requestedModel: String): JsonObject {
        val choice = (json["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
        val message = choice?.get("message") as? JsonObject
        val blocks = contentOf(message)
        val finish = ClaudeJson.string(choice, "finish_reason")
        val hasTools = blocks.any { ClaudeJson.string(it, "type") == "tool_use" }
        val usage = json["usage"] as? JsonObject
        return AnthropicMessageParts.assemble(
            id = AnthropicMessageParts.messageId(ClaudeJson.string(json, "id")),
            model = requestedModel,
            content = blocks,
            stopReason = AnthropicMessageParts.stopReason(finish, hasTools),
            usage =
                AnthropicMessageParts.usage(
                    inputTokens = ClaudeJson.long(usage, "prompt_tokens"),
                    outputTokens = ClaudeJson.long(usage, "completion_tokens"),
                ),
        )
    }

    private fun contentOf(message: JsonObject?): List<JsonObject> {
        if (message == null) return emptyList()
        val blocks = mutableListOf<JsonObject>()
        chatTextOf(message)?.takeIf { it.isNotEmpty() }?.let { text ->
            blocks += JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(text)))
        }
        addToolCalls(message, blocks)
        return blocks
    }

    private fun chatTextOf(message: JsonObject): String? =
        when (val content = message["content"]) {
            is JsonPrimitive -> if (content.isString) content.content else null
            is JsonArray ->
                content.mapNotNull { part ->
                    (part as? JsonObject)?.takeIf { ClaudeJson.string(it, "type") == "text" }
                        ?.let { ClaudeJson.string(it, "text") }
                }.joinToString("")
            else -> null
        }

    private fun addToolCalls(message: JsonObject, blocks: MutableList<JsonObject>) {
        for (element in message["tool_calls"] as? JsonArray ?: JsonArray(emptyList())) {
            val call = element as? JsonObject
            val function = call?.get("function") as? JsonObject
            if (call != null && function != null) {
                val fallbackId = "toolu_${blocks.size}"
                val arguments = ClaudeJson.string(function, "arguments").orEmpty()
                blocks +=
                    buildJsonObject {
                        put("type", "tool_use")
                        put("id", ClaudeJson.string(call, "id") ?: fallbackId)
                        put("name", ClaudeJson.string(function, "name").orEmpty())
                        put("input", AnthropicMessageParts.toolInput(arguments))
                    }
            }
        }
    }
}

/** Converts non-streaming OpenAI Responses responses into Anthropic Messages responses. */
public object ResponsesToAnthropicResponse {
    /** Converts one Responses JSON body; [requestedModel] is echoed as the response model. */
    public fun convert(json: JsonObject, requestedModel: String): JsonObject {
        val output = json["output"] as? JsonArray ?: JsonArray(emptyList())
        val blocks = contentOf(output)
        val hasTools = blocks.any { ClaudeJson.string(it, "type") == "tool_use" }
        val incomplete = (json["incomplete_details"] as? JsonObject)?.let { ClaudeJson.string(it, "reason") }
        val finish =
            when {
                incomplete == "max_output_tokens" -> "max_output_tokens"
                ClaudeJson.string(json, "status") == "incomplete" -> "length"
                else -> null
            }
        val usage = json["usage"] as? JsonObject
        val cached = ((usage?.get("input_tokens_details") as? JsonObject)?.let { ClaudeJson.long(it, "cached_tokens") })
        return AnthropicMessageParts.assemble(
            id = AnthropicMessageParts.messageId(ClaudeJson.string(json, "id")),
            model = requestedModel,
            content = blocks,
            stopReason = AnthropicMessageParts.stopReason(finish, hasTools),
            usage =
                AnthropicMessageParts.usage(
                    inputTokens = ClaudeJson.long(usage, "input_tokens"),
                    outputTokens = ClaudeJson.long(usage, "output_tokens"),
                    cacheReadTokens = cached,
                ),
        )
    }

    private fun contentOf(output: JsonArray): List<JsonObject> {
        val blocks = mutableListOf<JsonObject>()
        for (element in output) {
            val item = element as? JsonObject ?: continue
            when (ClaudeJson.string(item, "type")) {
                "message" -> addMessageText(item, blocks)
                "function_call" -> addFunctionCall(item, blocks)
            }
        }
        return blocks
    }

    private fun addMessageText(item: JsonObject, blocks: MutableList<JsonObject>) {
        val text =
            (item["content"] as? JsonArray).orEmpty().mapNotNull { part ->
                val obj = part as? JsonObject ?: return@mapNotNull null
                if (ClaudeJson.string(obj, "type") == "output_text" || ClaudeJson.string(obj, "type") == "text") {
                    ClaudeJson.string(obj, "text")
                } else {
                    null
                }
            }.joinToString("")
        if (text.isNotEmpty()) {
            blocks += JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(text)))
        }
    }

    private fun addFunctionCall(item: JsonObject, blocks: MutableList<JsonObject>) {
        val id = ClaudeJson.string(item, "call_id") ?: ClaudeJson.string(item, "id") ?: "toolu_${blocks.size}"
        blocks +=
            buildJsonObject {
                put("type", "tool_use")
                put("id", id)
                put("name", ClaudeJson.string(item, "name").orEmpty())
                put("input", AnthropicMessageParts.toolInput(ClaudeJson.string(item, "arguments").orEmpty()))
            }
    }
}

private fun JsonElement?.orEmpty(): List<JsonElement> = (this as? JsonArray)?.toList().orEmpty()
