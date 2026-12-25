package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Converts Anthropic Messages requests into OpenAI Chat Completions requests. */
public object ClaudeToOpenAiChat {
    /** Builds the Chat Completions request JSON for [request] (model override, stream flag, max tokens field). */
    public fun convert(
        request: JsonObject,
        model: String?,
        stream: Boolean,
        maxCompletionTokens: Boolean,
    ): JsonObject {
        val targetModel = model?.trim()?.takeIf { it.isNotEmpty() } ?: ClaudeJson.string(request, "model").orEmpty()
        val messages = chatMessages(request)
        return buildJsonObject {
            put("model", targetModel)
            put("messages", messages)
            put("stream", stream)
            putMaxTokens(request, maxCompletionTokens)
            addSamplingParams(request, targetModel)
            val stops = ClaudeRequestParts.stopSequences(request)
            if (stops.isNotEmpty()) {
                put("stop", JsonArray(stops.map { JsonPrimitive(it) }))
            }
            val tools = (request["tools"] as? JsonArray)
            if (tools != null && tools.isNotEmpty()) put("tools", toolsJson(tools))
            ClaudeToolChoice.toChat(request["tool_choice"])?.let { put("tool_choice", it) }
        }
    }

    private fun chatMessages(request: JsonObject): JsonArray =
        buildJsonArray {
            ClaudeRequestParts.systemText(request)?.let { add(message("system", it)) }
            for (element in request["messages"] as? JsonArray ?: JsonArray(emptyList())) {
                val msg = element as? JsonObject ?: continue
                val built =
                    if (ClaudeJson.string(msg, "role") == "assistant") buildChatAssistant(msg)
                    else buildChatUser(msg)
                addAll(built)
            }
        }

    private fun message(role: String, text: String): JsonObject =
        JsonObject(mapOf("role" to JsonPrimitive(role), "content" to JsonPrimitive(text)))

    private fun buildChatAssistant(msg: JsonObject): List<JsonElement> {
        val blocks = ClaudeRequestParts.blocks(msg["content"])
        val text = textOf(blocks)
        val calls =
            blocks.filter { ClaudeJson.string(it, "type") == "tool_use" }.map { block ->
                buildJsonObject {
                    put("id", ClaudeJson.string(block, "id").orEmpty())
                    put("type", "function")
                    put(
                        "function",
                        buildJsonObject {
                            put("name", ClaudeJson.string(block, "name").orEmpty())
                            put("arguments", ClaudeRequestParts.toolInputJson(block))
                        },
                    )
                }
            }
        return if (text.isEmpty() && calls.isEmpty()) {
            emptyList()
        } else {
            listOf(
                buildJsonObject {
                    put("role", "assistant")
                    if (text.isNotEmpty() || calls.isEmpty()) put("content", text)
                    if (calls.isNotEmpty()) put("tool_calls", JsonArray(calls))
                },
            )
        }
    }

    private fun buildChatUser(msg: JsonObject): List<JsonElement> {
        val blocks = ClaudeRequestParts.blocks(msg["content"])
        val out = mutableListOf<JsonElement>()
        val pendingImages = mutableListOf<String>()
        for (block in blocks.filter { ClaudeJson.string(it, "type") == "tool_result" }) {
            out +=
                buildJsonObject {
                    put("role", "tool")
                    put("tool_call_id", ClaudeJson.string(block, "tool_use_id").orEmpty())
                    put("content", ClaudeRequestParts.toolResultText(block))
                }
            pendingImages += ClaudeRequestParts.toolResultImages(block)
        }
        val text = textOf(blocks)
        val images =
            blocks.filter { ClaudeJson.string(it, "type") == "image" }.mapNotNull(ClaudeRequestParts::imageDataUrl) +
                pendingImages
        if (text.isNotEmpty() || images.isNotEmpty()) {
            out +=
                if (images.isEmpty()) {
                    message("user", text)
                } else {
                    buildJsonObject {
                        put("role", "user")
                        put(
                            "content",
                            buildJsonArray {
                                if (text.isNotEmpty()) {
                                    add(
                                        buildJsonObject {
                                            put("type", "text")
                                            put("text", text)
                                        },
                                    )
                                }
                                for (url in images) {
                                    add(
                                        buildJsonObject {
                                            put("type", "image_url")
                                            put("image_url", buildJsonObject { put("url", url) })
                                        },
                                    )
                                }
                            },
                        )
                    }
                }
        }
        return out
    }

    private fun toolsJson(tools: JsonArray): JsonArray =
        buildJsonArray {
            for (element in tools) {
                val tool = element as? JsonObject ?: continue
                add(
                    buildJsonObject {
                        put("type", "function")
                        put(
                            "function",
                            buildJsonObject {
                                put("name", ClaudeJson.string(tool, "name").orEmpty())
                                ClaudeJson.string(tool, "description")?.let { put("description", it) }
                                put("parameters", tool["input_schema"] ?: buildJsonObject {})
                            },
                        )
                    },
                )
            }
        }
}

/** Converts Anthropic Messages requests into OpenAI Responses requests. */
public object ClaudeToOpenAiResponses {
    /** Builds the Responses request JSON for [request] (model override and stream flag). */
    public fun convert(request: JsonObject, model: String?, stream: Boolean): JsonObject {
        val targetModel = model?.trim()?.takeIf { it.isNotEmpty() } ?: ClaudeJson.string(request, "model").orEmpty()
        val input = responsesInput(request)
        return buildJsonObject {
            put("model", targetModel)
            ClaudeRequestParts.systemText(request)?.let { put("instructions", it) }
            put("input", input)
            put("stream", stream)
            put("store", false)
            ClaudeJson.int(request, "max_tokens")?.let { put("max_output_tokens", it) }
            addSamplingParams(request, targetModel)
            val tools = (request["tools"] as? JsonArray)
            if (tools != null && tools.isNotEmpty()) put("tools", toolsJson(tools))
            ClaudeToolChoice.toResponses(request["tool_choice"])?.let { put("tool_choice", it) }
        }
    }

    private fun responsesInput(request: JsonObject): JsonArray =
        buildJsonArray {
            for (element in request["messages"] as? JsonArray ?: JsonArray(emptyList())) {
                val msg = element as? JsonObject ?: continue
                val built =
                    if (ClaudeJson.string(msg, "role") == "assistant") buildResponsesAssistant(msg)
                    else buildResponsesUser(msg)
                addAll(built)
            }
        }

    private fun buildResponsesAssistant(msg: JsonObject): List<JsonElement> {
        val blocks = ClaudeRequestParts.blocks(msg["content"])
        val text = textOf(blocks)
        val out = mutableListOf<JsonElement>()
        if (text.isNotEmpty()) {
            out +=
                buildJsonObject {
                    put("type", "message")
                    put("role", "assistant")
                    put(
                        "content",
                        buildJsonArray {
                            add(
                                buildJsonObject {
                                    put("type", "output_text")
                                    put("text", text)
                                },
                            )
                        },
                    )
                }
        }
        for (block in blocks.filter { ClaudeJson.string(it, "type") == "tool_use" }) {
            out +=
                buildJsonObject {
                    put("type", "function_call")
                    put("call_id", ClaudeJson.string(block, "id").orEmpty())
                    put("name", ClaudeJson.string(block, "name").orEmpty())
                    put("arguments", ClaudeRequestParts.toolInputJson(block))
                }
        }
        return out
    }

    private fun buildResponsesUser(msg: JsonObject): List<JsonElement> {
        val blocks = ClaudeRequestParts.blocks(msg["content"])
        val out = mutableListOf<JsonElement>()
        val pendingImages = mutableListOf<String>()
        for (block in blocks.filter { ClaudeJson.string(it, "type") == "tool_result" }) {
            out +=
                buildJsonObject {
                    put("type", "function_call_output")
                    put("call_id", ClaudeJson.string(block, "tool_use_id").orEmpty())
                    put("output", ClaudeRequestParts.toolResultText(block))
                }
            pendingImages += ClaudeRequestParts.toolResultImages(block)
        }
        val text = textOf(blocks)
        val images =
            blocks.filter { ClaudeJson.string(it, "type") == "image" }.mapNotNull(ClaudeRequestParts::imageDataUrl) +
                pendingImages
        if (text.isNotEmpty() || images.isNotEmpty()) {
            out +=
                buildJsonObject {
                    put("type", "message")
                    put("role", "user")
                    put(
                        "content",
                        buildJsonArray {
                            if (text.isNotEmpty()) {
                                add(
                                    buildJsonObject {
                                        put("type", "input_text")
                                        put("text", text)
                                    },
                                )
                            }
                            for (url in images) {
                                add(
                                    buildJsonObject {
                                        put("type", "input_image")
                                        put("image_url", url)
                                    },
                                )
                            }
                        },
                    )
                }
        }
        return out
    }

    private fun toolsJson(tools: JsonArray): JsonArray =
        buildJsonArray {
            for (element in tools) {
                val tool = element as? JsonObject ?: continue
                add(
                    buildJsonObject {
                        put("type", "function")
                        put("name", ClaudeJson.string(tool, "name").orEmpty())
                        ClaudeJson.string(tool, "description")?.let { put("description", it) }
                        put("parameters", tool["input_schema"] ?: buildJsonObject {})
                    },
                )
            }
        }
}

private fun JsonObjectBuilder.putMaxTokens(request: JsonObject, maxCompletionTokens: Boolean) {
    ClaudeJson.int(request, "max_tokens")?.let {
        put(if (maxCompletionTokens) "max_completion_tokens" else "max_tokens", it)
    }
}

private fun JsonObjectBuilder.addSamplingParams(request: JsonObject, targetModel: String) {
    if (ClaudeModelRules.isReasoning(targetModel)) return
    (request["temperature"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.let {
        put("temperature", it)
    }
    (request["top_p"] as? JsonPrimitive)?.takeIf { !it.isString }?.content?.toDoubleOrNull()?.let {
        put("top_p", it)
    }
}

private fun textOf(blocks: List<JsonObject>): String =
    blocks.filter { ClaudeJson.string(it, "type") == "text" }
        .mapNotNull { ClaudeJson.string(it, "text") }
        .joinToString("\n")
