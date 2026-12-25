package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Safe JSON helpers used by the Claude gateway converters (never throw on malformed upstream data). */
public object ClaudeJson {
    /** Parses [raw] as a JSON object, or returns null when malformed or not an object. */
    public fun parseObject(raw: String): JsonObject? =
        try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    /** Parses [raw] as any JSON element, or returns null when malformed. */
    public fun parseElement(raw: String): JsonElement? =
        try {
            Json.parseToJsonElement(raw)
        } catch (_: IllegalArgumentException) {
            null
        }

    /** Reads a string field of [obj], or null when absent, null or not a string. */
    public fun string(obj: JsonObject?, field: String): String? =
        (obj?.get(field) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    /** Reads an int field of [obj], or null when absent or not numeric. */
    public fun int(obj: JsonObject?, field: String): Int? =
        (obj?.get(field) as? JsonPrimitive)?.intOrNull

    /** Reads a long field of [obj], or null when absent or not numeric. */
    public fun long(obj: JsonObject?, field: String): Long? =
        (obj?.get(field) as? JsonPrimitive)?.longOrNull

    /** Reads a boolean field of [obj], or null when absent or not boolean. */
    public fun bool(obj: JsonObject?, field: String): Boolean? =
        (obj?.get(field) as? JsonPrimitive)?.booleanOrNull
}

/** Extracts the pieces of an Anthropic `/v1/messages` request used by both upstream request builders. */
public object ClaudeRequestParts {
    private const val TEXT_SEPARATOR = "\n\n"
    private const val TOOL_TEXT_SEPARATOR = "\n"

    /** Joins a string or text-block-array `system` field into one string, or null when empty. */
    public fun systemText(request: JsonObject): String? {
        val system = request["system"]
        val text =
            when (system) {
                is JsonPrimitive -> if (system.isString) system.content.trim() else null
                is JsonArray -> system.mapNotNull(::textBlockText).joinToString(TEXT_SEPARATOR).trim()
                else -> null
            }
        return text?.takeIf { it.isNotEmpty() }
    }

    /** Returns the content blocks of a message (`content` string becomes one text block). */
    public fun blocks(content: JsonElement?): List<JsonObject> =
        when (content) {
            is JsonPrimitive ->
                if (content.isString) {
                    listOf(JsonObject(mapOf("type" to JsonPrimitive("text"), "text" to JsonPrimitive(content.content))))
                } else {
                    emptyList()
                }
            is JsonArray -> content.mapNotNull { it as? JsonObject }
            else -> emptyList()
        }

    /** Data URL of an Anthropic image block (`base64` source) or its URL (`url` source), or null. */
    public fun imageDataUrl(block: JsonObject): String? {
        val source = block["source"] as? JsonObject ?: return null
        return when (ClaudeJson.string(source, "type")) {
            "base64" -> {
                val mediaType = ClaudeJson.string(source, "media_type")
                val data = ClaudeJson.string(source, "data")
                if (mediaType != null && data != null) "data:$mediaType;base64,$data" else null
            }
            "url" -> ClaudeJson.string(source, "url")
            else -> null
        }
    }

    /** Text content of a `tool_result` block: joined text blocks, or the raw content JSON when non-text. */
    public fun toolResultText(block: JsonObject): String {
        val content = block["content"]
        return when (content) {
            is JsonPrimitive -> if (content.isString) content.content else content.toString()
            is JsonArray -> {
                val texts = content.mapNotNull(::textBlockText)
                if (texts.isNotEmpty()) texts.joinToString(TOOL_TEXT_SEPARATOR) else content.toString()
            }
            null, JsonNull -> ""
            else -> content.toString()
        }
    }

    /** Image data URLs nested inside a `tool_result` block's content array. */
    public fun toolResultImages(block: JsonObject): List<String> =
        (block["content"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.takeIf { b -> ClaudeJson.string(b, "type") == "image" } }
            ?.mapNotNull(::imageDataUrl)
            .orEmpty()

    /** Serialized `input` object of a `tool_use` block (`{}` when absent or not an object). */
    public fun toolInputJson(block: JsonObject): String {
        val input = block["input"]
        return if (input is JsonObject) input.toString() else "{}"
    }

    /** `stop_sequences` as a list of strings. */
    public fun stopSequences(request: JsonObject): List<String> =
        (request["stop_sequences"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
            .orEmpty()

    private fun textBlockText(element: JsonElement): String? {
        val block = element as? JsonObject ?: return null
        return if (ClaudeJson.string(block, "type") == "text") ClaudeJson.string(block, "text") else null
    }
}

/** Tool-choice mapping for Anthropic `tool_choice` objects. */
public object ClaudeToolChoice {
    /** Maps an Anthropic tool choice to the OpenAI Chat Completions form, or null when absent. */
    public fun toChat(choice: JsonElement?): JsonElement? {
        val obj = choice as? JsonObject ?: return null
        return when (ClaudeJson.string(obj, "type")) {
            "auto" -> JsonPrimitive("auto")
            "any" -> JsonPrimitive("required")
            "none" -> JsonPrimitive("none")
            "tool" ->
                ClaudeJson.string(obj, "name")?.let { name ->
                    JsonObject(
                        mapOf(
                            "type" to JsonPrimitive("function"),
                            "function" to JsonObject(mapOf("name" to JsonPrimitive(name))),
                        ),
                    )
                }
            else -> null
        }
    }

    /** Maps an Anthropic tool choice to the OpenAI Responses form, or null when absent. */
    public fun toResponses(choice: JsonElement?): JsonElement? {
        val obj = choice as? JsonObject ?: return null
        return when (ClaudeJson.string(obj, "type")) {
            "auto" -> JsonPrimitive("auto")
            "any" -> JsonPrimitive("required")
            "none" -> JsonPrimitive("none")
            "tool" ->
                ClaudeJson.string(obj, "name")?.let { name ->
                    JsonObject(
                        mapOf("type" to JsonPrimitive("function"), "name" to JsonPrimitive(name)),
                    )
                }
            else -> null
        }
    }
}

/** Model-id rules for OpenAI reasoning models (omit sampling parameters, use max_completion_tokens). */
public object ClaudeModelRules {
    private val REASONING = Regex("^(o[1-9]|gpt-5)")

    /** True for o-series and gpt-5 family models, which reject temperature/top_p on the OpenAI API. */
    public fun isReasoning(model: String): Boolean {
        val leaf = model.trim().lowercase().substringAfterLast('/')
        return REASONING.containsMatchIn(leaf)
    }

    /** True when the Chat request must use `max_completion_tokens` (api.openai.com or a reasoning model). */
    public fun useMaxCompletionTokens(model: String, host: String?): Boolean =
        host?.lowercase() == "api.openai.com" || isReasoning(model)
}
