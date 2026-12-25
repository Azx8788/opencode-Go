package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaudeGatewayConverterTest {
    private fun request(
        system: kotlinx.serialization.json.JsonElement? = null,
        messages: JsonArray,
        tools: JsonArray? = null,
        extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit = {},
    ): JsonObject =
        buildJsonObject {
            put("model", "claude-sonnet-4-5")
            put("max_tokens", 1024)
            if (system != null) put("system", system)
            put("messages", messages)
            if (tools != null) put("tools", tools)
            extra()
        }

    @Test
    fun `B-CLGW-101 chat request converts system multi-turn unicode images tools and sampling params`() {
        val req =
            request(
                system = JsonPrimitive("You are a helper."),
                messages = chatFixtureMessages(),
                tools = chatFixtureTools(),
            ) {
                put("temperature", 0.5)
                put("top_p", 0.9)
                putJsonArray("stop_sequences") { add(JsonPrimitive("STOP")) }
                putJsonObject("tool_choice") { put("type", "any") }
            }
        val chat = ClaudeToOpenAiChat.convert(req, model = "gpt-4o", stream = true, maxCompletionTokens = false)
        assertEquals("gpt-4o", chat["model"]!!.jsonPrimitive.content)
        assertTrue(chat["stream"]!!.jsonPrimitive.booleanOrNull!!)
        assertEquals(1024, chat["max_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals(0.5, chat["temperature"]!!.jsonPrimitive.content.toDouble())
        assertEquals(0.9, chat["top_p"]!!.jsonPrimitive.content.toDouble())
        assertEquals("STOP", chat["stop"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("required", chat["tool_choice"]!!.jsonPrimitive.content)

        val msgs = chat["messages"]!!.jsonArray
        assertEquals("system", msgs[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertEquals("You are a helper.", msgs[0].jsonObject["content"]!!.jsonPrimitive.content)
        val user = msgs[1].jsonObject
        val parts = user["content"]!!.jsonArray
        assertEquals("你好 🌍", parts[0].jsonObject["text"]!!.jsonPrimitive.content)
        val imageUrl = parts[1].jsonObject["image_url"]!!.jsonObject["url"]!!.jsonPrimitive.content
        assertEquals("data:image/png;base64,AAAA", imageUrl)
        val assistant = msgs[2].jsonObject
        assertEquals("calling tools", assistant["content"]!!.jsonPrimitive.content)
        val calls = assistant["tool_calls"]!!.jsonArray
        assertEquals("toolu_1", calls[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("read_file", calls[0].jsonObject["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val firstArgs = calls[0].jsonObject["function"]!!.jsonObject["arguments"]!!.jsonPrimitive.content
        assertEquals("""{"path":"/tmp/a"}""", firstArgs)
        assertEquals("toolu_2", calls[1].jsonObject["id"]!!.jsonPrimitive.content)
        val toolMsg1 = msgs[3].jsonObject
        assertEquals("tool", toolMsg1["role"]!!.jsonPrimitive.content)
        assertEquals("toolu_1", toolMsg1["tool_call_id"]!!.jsonPrimitive.content)
        assertEquals("file body", toolMsg1["content"]!!.jsonPrimitive.content)
        val toolMsg2 = msgs[4].jsonObject
        assertEquals("toolu_2", toolMsg2["tool_call_id"]!!.jsonPrimitive.content)
        assertEquals("dir body", toolMsg2["content"]!!.jsonPrimitive.content)
        val imageFollowUp = msgs[5].jsonObject
        assertEquals("user", imageFollowUp["role"]!!.jsonPrimitive.content)
        val followUrl =
            imageFollowUp["content"]!!.jsonArray.single().jsonObject["image_url"]!!.jsonObject["url"]!!
                .jsonPrimitive.content
        assertEquals("data:image/jpeg;base64,BBBB", followUrl)
        val chatTool = chat["tools"]!!.jsonArray.single().jsonObject
        assertEquals("function", chatTool["type"]!!.jsonPrimitive.content)
        assertEquals("read_file", chatTool["function"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val paramType = chatTool["function"]!!.jsonObject["parameters"]!!.jsonObject["type"]!!.jsonPrimitive.content
        assertEquals("object", paramType)
    }

    @Test
    fun `B-CLGW-101b chat request omits sampling for reasoning models and picks max_completion_tokens`() {
        val req = request(messages = JsonArray(listOf(buildJsonObject {
            put("role", "user")
            put("content", "hi")
        }))) {
            put("temperature", 0.7)
        }
        val reasoning = ClaudeToOpenAiChat.convert(req, model = "o3-mini", stream = false, maxCompletionTokens = true)
        assertFalse("temperature" in reasoning)
        assertTrue("max_completion_tokens" in reasoning)
        assertFalse("max_tokens" in reasoning)
        assertTrue(ClaudeModelRules.isReasoning("gpt-5"))
        assertTrue(ClaudeModelRules.useMaxCompletionTokens("gpt-4o", "api.openai.com"))
        assertFalse(ClaudeModelRules.isReasoning("gpt-4o"))
    }


    @Test
    fun `B-CLGW-102 responses request converts instructions input items tools and max output tokens`() {
        val req =
            request(
                system = JsonArray(listOf(buildJsonObject { put("type", "text"); put("text", "sys1") })),
                messages = responsesFixtureMessages(),
            ) {
                putJsonObject("tool_choice") { put("type", "tool"); put("name", "get_weather") }
                putJsonArray("tools") {
                    add(
                        buildJsonObject {
                            put("name", "get_weather")
                            putJsonObject("input_schema") { put("type", "object") }
                        },
                    )
                }
            }
        val responses = ClaudeToOpenAiResponses.convert(req, model = "gpt-4.1", stream = true)
        assertEquals("gpt-4.1", responses["model"]!!.jsonPrimitive.content)
        assertEquals("sys1", responses["instructions"]!!.jsonPrimitive.content)
        assertTrue(responses["stream"]!!.jsonPrimitive.booleanOrNull!!)
        assertFalse(responses["store"]!!.jsonPrimitive.booleanOrNull!!)
        assertEquals(1024, responses["max_output_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals("get_weather", responses["tool_choice"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        val tool = responses["tools"]!!.jsonArray.single().jsonObject
        assertEquals("function", tool["type"]!!.jsonPrimitive.content)
        assertEquals("get_weather", tool["name"]!!.jsonPrimitive.content)
        val input = responses["input"]!!.jsonArray
        val first = input[0].jsonObject
        assertEquals("message", first["type"]!!.jsonPrimitive.content)
        assertEquals("input_text", first["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
        val firstImage = first["content"]!!.jsonArray[1].jsonObject["image_url"]!!.jsonPrimitive.content
        assertEquals("data:image/webp;base64,CCCC", firstImage)
        val assistant = input[1].jsonObject
        assertEquals("assistant", assistant["role"]!!.jsonPrimitive.content)
        assertEquals("output_text", assistant["content"]!!.jsonArray[0].jsonObject["type"]!!.jsonPrimitive.content)
        val call = input[2].jsonObject
        assertEquals("function_call", call["type"]!!.jsonPrimitive.content)
        assertEquals("call_1", call["call_id"]!!.jsonPrimitive.content)
        assertEquals("get_weather", call["name"]!!.jsonPrimitive.content)
        assertEquals("""{"city":"SH"}""", call["arguments"]!!.jsonPrimitive.content)
        val output = input[3].jsonObject
        assertEquals("function_call_output", output["type"]!!.jsonPrimitive.content)
        assertEquals("call_1", output["call_id"]!!.jsonPrimitive.content)
        assertEquals("sunny", output["output"]!!.jsonPrimitive.content)
    }

    @Test
    fun `B-CLGW-103 chat response converts text tool calls stop reasons and usage`() {
        val body =
            Json.parseToJsonElement(
                """{"id":"chatcmpl-1","model":"gpt-4o","choices":[{"index":0,"finish_reason":"stop",
                "message":{"role":"assistant","content":"Hello 世界","tool_calls":[
                  {"id":"call_a","type":"function","function":{"name":"one","arguments":"{\"x\":1}"}},
                  {"id":"call_b","type":"function","function":{"name":"two","arguments":"not json"}}
                ]}}],"usage":{"prompt_tokens":11,"completion_tokens":7}}""",
            ).jsonObject
        val out = ChatToAnthropicResponse.convert(body, "gpt-4o")
        assertEquals("msg_chatcmpl-1", out["id"]!!.jsonPrimitive.content)
        assertEquals("message", out["type"]!!.jsonPrimitive.content)
        assertEquals("assistant", out["role"]!!.jsonPrimitive.content)
        assertEquals("gpt-4o", out["model"]!!.jsonPrimitive.content)
        assertEquals("tool_use", out["stop_reason"]!!.jsonPrimitive.content)
        assertEquals(11, out["usage"]!!.jsonObject["input_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals(7, out["usage"]!!.jsonObject["output_tokens"]!!.jsonPrimitive.content.toInt())
        val content = out["content"]!!.jsonArray
        assertEquals("text", content[0].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("Hello 世界", content[0].jsonObject["text"]!!.jsonPrimitive.content)
        val tool1 = content[1].jsonObject
        assertEquals("tool_use", tool1["type"]!!.jsonPrimitive.content)
        assertEquals("call_a", tool1["id"]!!.jsonPrimitive.content)
        assertEquals(1, tool1["input"]!!.jsonObject["x"]!!.jsonPrimitive.content.toInt())
        val tool2 = content[2].jsonObject
        assertEquals("not json", tool2["input"]!!.jsonObject["raw"]!!.jsonPrimitive.content)

        val textOnly =
            Json.parseToJsonElement("""{"id":"c2","choices":[{"message":{"content":"hi"},"finish_reason":"length"}]}""")
                .jsonObject
        val out2 = ChatToAnthropicResponse.convert(textOnly, "m")
        assertEquals("max_tokens", out2["stop_reason"]!!.jsonPrimitive.content)
        val out3Body = """{"id":"c3","choices":[{"message":{"content":"hi"},"finish_reason":"stop"}]}"""
        val out3 = ChatToAnthropicResponse.convert(Json.parseToJsonElement(out3Body).jsonObject, "m")
        assertEquals("end_turn", out3["stop_reason"]!!.jsonPrimitive.content)
    }

    @Test
    fun `B-CLGW-104 responses response converts message and function_call items and incomplete status`() {
        val body =
            Json.parseToJsonElement(
                """{"id":"resp_1","status":"completed","output":[
                  {"type":"message","role":"assistant","content":[{"type":"output_text","text":"done"}]},
                  {"type":"function_call","call_id":"call_9","name":"run","arguments":"{\"cmd\":\"ls\"}"}
                ],"usage":{"input_tokens":5,"output_tokens":3,"input_tokens_details":{"cached_tokens":2}}}""",
            ).jsonObject
        val out = ResponsesToAnthropicResponse.convert(body, "gpt-4.1")
        assertEquals("msg_resp_1", out["id"]!!.jsonPrimitive.content)
        assertEquals("tool_use", out["stop_reason"]!!.jsonPrimitive.content)
        assertEquals("done", out["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val call = out["content"]!!.jsonArray[1].jsonObject
        assertEquals("call_9", call["id"]!!.jsonPrimitive.content)
        assertEquals("run", call["name"]!!.jsonPrimitive.content)
        assertEquals("ls", call["input"]!!.jsonObject["cmd"]!!.jsonPrimitive.content)
        assertEquals(5, out["usage"]!!.jsonObject["input_tokens"]!!.jsonPrimitive.content.toInt())
        assertEquals(2, out["usage"]!!.jsonObject["cache_read_input_tokens"]!!.jsonPrimitive.content.toInt())

        val incomplete =
            Json.parseToJsonElement(
                """{"id":"resp_2","status":"incomplete","incomplete_details":{"reason":"max_output_tokens"},
                "output":[{"type":"message","content":[{"type":"output_text","text":"cut"}]}]}""",
            ).jsonObject
        assertEquals(
            "max_tokens",
            ResponsesToAnthropicResponse.convert(incomplete, "m")["stop_reason"]!!.jsonPrimitive.content,
        )
    }

    @Test
    fun `B-CLGW-105 path rules preserve prefixes and reject invalid addresses`() {
        assertEquals("https://api.example.com/v1", ClaudeGatewayPaths.normalizeBase("https://api.example.com/v1/"))
        assertEquals("https://api.example.com", ClaudeGatewayPaths.normalizeBase("api.example.com"))
        assertEquals(
            "https://api.example.com/v1",
            ClaudeGatewayPaths.normalizeBase("https://api.example.com/v1/chat/completions"),
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            ClaudeGatewayPaths.upstreamUrl("https://api.example.com/v1", ClaudeUpstreamProtocol.ChatCompletions),
        )
        assertEquals(
            "https://api.example.com/api/v1/chat/completions",
            ClaudeGatewayPaths.upstreamUrl("https://api.example.com/api/v1", ClaudeUpstreamProtocol.ChatCompletions),
        )
        assertEquals(
            "https://api.example.com/api/v1/responses",
            ClaudeGatewayPaths.upstreamUrl("https://api.example.com/api/v1", ClaudeUpstreamProtocol.Responses),
        )
        assertEquals(
            "https://api.example.com/chat/completions",
            ClaudeGatewayPaths.upstreamUrl("https://api.example.com", ClaudeUpstreamProtocol.ChatCompletions),
        )
        assertEquals(
            "https://api.example.com/anthropic",
            ClaudeGatewayPaths.anthropicDirectBase("https://api.example.com/anthropic/v1"),
        )
        val anthropicBase = "https://api.example.com/anthropic/v1"
        assertEquals(
            "https://api.example.com/anthropic/v1/messages",
            ClaudeGatewayPaths.upstreamUrl(anthropicBase, ClaudeUpstreamProtocol.AnthropicMessages),
        )
        assertNull(ClaudeGatewayPaths.normalizeBase("https://user:pass@api.example.com/v1"))
        assertNull(ClaudeGatewayPaths.normalizeBase("https://api.example.com/v1?key=1"))
        assertNull(ClaudeGatewayPaths.normalizeBase("https://api.example.com/v1#frag"))
        assertNull(ClaudeGatewayPaths.normalizeBase("ftp://api.example.com"))
        assertNull(ClaudeGatewayPaths.normalizeBase("https://api.example.com/ v1"))
    }

    @Test
    fun `B-CLGW-106 upstream headers set auth protocol and sanitize custom headers`() {
        val bearer =
            ClaudeGatewayPaths.upstreamHeaders(
                ClaudeUpstreamProtocol.AnthropicMessages,
                ClaudeGatewayAuth.Bearer,
                "sk-1",
                mapOf("Host" to "evil", ":method" to "POST", "X-Custom" to "yes", "x-custom" to "last"),
                stream = true,
            )
        assertEquals("Bearer sk-1", bearer["authorization"])
        assertEquals("2023-06-01", bearer["anthropic-version"])
        assertEquals("text/event-stream", bearer["accept"])
        assertEquals("last", bearer["x-custom"])
        assertFalse("Host" in bearer)
        assertFalse(":method" in bearer)
        assertFalse("authorization" in bearer.keys.filter { it != "authorization" })
        val apiKey =
            ClaudeGatewayPaths.upstreamHeaders(
                ClaudeUpstreamProtocol.AnthropicMessages,
                ClaudeGatewayAuth.ApiKey,
                "sk-2",
                emptyMap(),
                stream = false,
            )
        assertEquals("sk-2", apiKey["x-api-key"])
        assertNull(apiKey["authorization"])
        val chat =
            ClaudeGatewayPaths.upstreamHeaders(
                ClaudeUpstreamProtocol.ChatCompletions,
                ClaudeGatewayAuth.ApiKey,
                "sk-3",
                emptyMap(),
                stream = false,
            )
        assertEquals("Bearer sk-3", chat["authorization"])
        assertEquals("application/json", chat["accept"])
    }

    @Test
    fun `B-CLGW-107 errors map statuses and redact upstream keys from json and html`() {
        val key = "sk-test-SECRET-claude-123456"
        assertEquals("authentication_error", ClaudeGatewayErrors.typeForStatus(401))
        assertEquals("authentication_error", ClaudeGatewayErrors.typeForStatus(403))
        assertEquals("not_found_error", ClaudeGatewayErrors.typeForStatus(404))
        assertEquals("rate_limit_error", ClaudeGatewayErrors.typeForStatus(429))
        assertEquals("api_error", ClaudeGatewayErrors.typeForStatus(500))
        assertEquals("invalid_request_error", ClaudeGatewayErrors.typeForStatus(400))

        val jsonBody = """{"error":{"message":"Incorrect API key provided: $key (unsupported_feature)"}}"""
        val message = ClaudeGatewayErrors.messageForStatus(401, jsonBody, listOf(key), { it })
        assertFalse(message.contains(key))
        assertTrue(message.contains("[redacted]"))
        assertTrue(message.contains("unsupported_feature"))
        val htmlBody = "<html>bad gateway echo $key</html>"
        val htmlMessage = ClaudeGatewayErrors.messageForStatus(502, htmlBody, listOf(key), { it })
        assertFalse(htmlMessage.contains(key))
        assertFalse(htmlMessage.contains("bad gateway"))
        assertEquals("Upstream server error.", htmlMessage)
        val redacted = ClaudeGatewayErrors.messageForStatus(
            400,
            """{"message":"key $key rejected"}""",
            emptyList(),
            { it.replace(key, "***") },
        )
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("***"))
        val errorJson = ClaudeGatewayErrors.httpErrorJson("authentication_error", "no key")
        assertEquals("error", errorJson["type"]!!.jsonPrimitive.content)
        assertEquals("authentication_error", errorJson["error"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        val event = ClaudeGatewayErrors.streamErrorEvent("api_error", "boom")
        assertTrue(event.startsWith("event: error\ndata: "))
        assertTrue(event.endsWith("\n\n"))
    }

    @Test
    fun `B-CLGW-108 legacy preference parser accepts real schema and rejects malformed values`() {
        val valid =
            """{"v":1,"providerBaseUrl":"https://api.deepseek.com/v1","baseUrl":"https://api.deepseek.com/anthropic",
            "auth":"apiKey","model":"deepseek-chat","opus":"deepseek-chat","sonnet":"deepseek-chat",
            "haiku":"deepseek-chat","discovery":true,"disableAttribution":true,"nativeAnthropic":true}"""
        val parsed = assertNotNull(ClaudeGatewayPreferenceCodec.parse(valid))
        assertEquals("https://api.deepseek.com/v1", parsed.providerBaseUrl)
        assertEquals(ClaudeGatewayAuth.ApiKey, parsed.auth)
        assertEquals(true, parsed.modelDiscovery)
        assertEquals(true, parsed.useNativeAnthropic)
        assertNull(ClaudeGatewayPreferenceCodec.parse("not json"))
        assertNull(ClaudeGatewayPreferenceCodec.parse("""{"providerBaseUrl":"x"}"""))
        assertNull(ClaudeGatewayPreferenceCodec.parse(valid.replace("\"apiKey\"", "\"magic\"")))
        val v1Variant = valid.replace("api.deepseek.com/anthropic", "api.deepseek.com/v1")
        assertNull(ClaudeGatewayPreferenceCodec.parse(v1Variant))
    }

    private fun chatFixtureMessages(): JsonArray =
        JsonArray(listOf(chatUserImage(), chatAssistantTools(), chatToolResults()))

    private fun chatUserImage(): JsonObject =
        buildJsonObject {
            put("role", "user")
            putJsonArray("content") {
                add(buildJsonObject { put("type", "text"); put("text", "你好 🌍") })
                add(
                    buildJsonObject {
                        put("type", "image")
                        putJsonObject("source") {
                            put("type", "base64")
                            put("media_type", "image/png")
                            put("data", "AAAA")
                        }
                    },
                )
            }
        }

    private fun chatAssistantTools(): JsonObject =
        buildJsonObject {
            put("role", "assistant")
            putJsonArray("content") {
                add(buildJsonObject { put("type", "text"); put("text", "calling tools") })
                add(
                    buildJsonObject {
                        put("type", "tool_use")
                        put("id", "toolu_1")
                        put("name", "read_file")
                        putJsonObject("input") { put("path", "/tmp/a") }
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "tool_use")
                        put("id", "toolu_2")
                        put("name", "list_dir")
                        putJsonObject("input") { put("path", "/tmp") }
                    },
                )
            }
        }

    private fun chatToolResults(): JsonObject =
        buildJsonObject {
            put("role", "user")
            putJsonArray("content") {
                add(
                    buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", "toolu_1")
                        put("content", "file body")
                    },
                )
                add(
                    buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", "toolu_2")
                        putJsonArray("content") {
                            add(buildJsonObject { put("type", "text"); put("text", "dir body") })
                            add(
                                buildJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", "image/jpeg")
                                        put("data", "BBBB")
                                    }
                                },
                            )
                        }
                    },
                )
            }
        }

    private fun chatFixtureTools(): JsonArray =
        JsonArray(
                listOf(
                    buildJsonObject {
                        put("name", "read_file")
                        put("description", "read a file")
                        putJsonObject("input_schema") {
                            put("type", "object")
                            putJsonObject("properties") { putJsonObject("path") { put("type", "string") } }
                        }
                    },
                ),
            )

    private fun responsesFixtureMessages(): JsonArray =
        JsonArray(
                listOf(
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            add(buildJsonObject { put("type", "text"); put("text", "看图") })
                            add(
                                buildJsonObject {
                                    put("type", "image")
                                    putJsonObject("source") {
                                        put("type", "base64")
                                        put("media_type", "image/webp")
                                        put("data", "CCCC")
                                    }
                                },
                            )
                        }
                    },
                    buildJsonObject {
                        put("role", "assistant")
                        putJsonArray("content") {
                            add(buildJsonObject { put("type", "text"); put("text", "ok") })
                            add(
                                buildJsonObject {
                                    put("type", "tool_use")
                                    put("id", "call_1")
                                    put("name", "get_weather")
                                    putJsonObject("input") { put("city", "SH") }
                                },
                            )
                        }
                    },
                    buildJsonObject {
                        put("role", "user")
                        putJsonArray("content") {
                            add(
                                buildJsonObject {
                                    put("type", "tool_result")
                                    put("tool_use_id", "call_1")
                                    put("content", "sunny")
                                },
                            )
                        }
                    },
                ),
            )
}
