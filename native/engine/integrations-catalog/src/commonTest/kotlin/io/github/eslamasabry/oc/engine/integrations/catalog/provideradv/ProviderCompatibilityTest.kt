package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderCompatibilityTest {
    @Test
    fun `B-PROV-150 prompt_cache_key defaults off for chat and on for responses`() {
        assertFalse(PromptCacheKeyRules.defaultEnabled(ProviderWireProtocol.ChatCompletions))
        assertTrue(PromptCacheKeyRules.defaultEnabled(ProviderWireProtocol.Responses))
        assertFalse(PromptCacheKeyRules.defaultEnabled(ProviderWireProtocol.Anthropic))
        assertFalse(PromptCacheKeyRules.defaultEnabled(ProviderWireProtocol.Google))
    }

    @Test
    fun `B-PROV-151 compatibility write preserves other keys and reads back explicit switch`() {
        val config =
            buildJsonObject {
                put("name", "TokenRouter")
                putJsonObject("compatibility") {
                    put("supportsTools", true)
                    put("supportsPromptCacheKey", false)
                }
            }
        val chatOn = PromptCacheKeyRules.writeCompatibility(config, ProviderWireProtocol.ChatCompletions, true)
        val compatibility = chatOn.jsonObject["compatibility"]!!.jsonObject
        assertTrue(compatibility["supportsPromptCacheKey"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(compatibility["supportsTools"]!!.jsonPrimitive.content.toBoolean())
        assertTrue(PromptCacheKeyRules.readCompatibility(chatOn, ProviderWireProtocol.ChatCompletions))
        val responsesOff = PromptCacheKeyRules.writeCompatibility(config, ProviderWireProtocol.Responses, false)
        assertFalse(PromptCacheKeyRules.readCompatibility(responsesOff, ProviderWireProtocol.Responses))
        assertTrue(PromptCacheKeyRules.readCompatibility(JsonObject(emptyMap()), ProviderWireProtocol.Responses))
        assertFalse(PromptCacheKeyRules.readCompatibility(JsonObject(emptyMap()), ProviderWireProtocol.ChatCompletions))
        val anthropic = PromptCacheKeyRules.writeCompatibility(config, ProviderWireProtocol.Anthropic, true)
        assertEquals(config, anthropic, "non-openai protocols are not modified")
    }

    @Test
    fun `B-PROV-152 unsupported_feature prompt_cache_key detection and hint text`() {
        val body = """{"error":{"message":"unsupported_feature: prompt_cache_key is not supported"}}"""
        val issue = ProviderParameterIssues.read(body)
        assertEquals(ProviderParameterKind.PromptCacheKey, issue?.parameter)
        assertNotNull(ProviderParameterHints.hintFor(issue))
        assertTrue(ProviderParameterHints.hintFor(issue)!!.contains("Send prompt_cache_key"))
        assertTrue(ProviderParameterHints.PROMPT_CACHE_KEY_ZH.contains("prompt_cache_key"))
        val unknown = ProviderParameterIssues.read("unsupported_feature: unknown field foo")
        assertEquals(ProviderParameterKind.Unknown, unknown?.parameter)
        assertNull(ProviderParameterHints.hintFor(unknown))
        assertNull(ProviderParameterHints.hintFor(null))
    }

    @Test
    fun `B-PROV-153 non-refusal messages do not classify as parameter issues`() {
        assertNull(ProviderParameterIssues.read("prompt_cache_key"))
        assertNull(ProviderParameterIssues.read("model not found: gpt-5"))
        assertNull(ProviderParameterIssues.read("connection reset by peer"))
        assertNull(ProviderParameterIssues.read("   "))
    }

    @Test
    fun `B-PROV-154 advertised context reads all legacy keys and nested limit`() {
        fun entry(key: String, value: JsonPrimitive): JsonObject = JsonObject(mapOf(key to value))
        assertEquals(128_000, ModelContextRules.advertisedContext(entry("context_length", JsonPrimitive(128_000))))
        assertEquals(64_000, ModelContextRules.advertisedContext(entry("context_window", JsonPrimitive("64000"))))
        assertEquals(32_000, ModelContextRules.advertisedContext(entry("max_context_length", JsonPrimitive(32_000))))
        assertEquals(16_000, ModelContextRules.advertisedContext(entry("max_model_len", JsonPrimitive(16_000))))
        assertEquals(8_000, ModelContextRules.advertisedContext(entry("max_input_tokens", JsonPrimitive(8_000))))
        val nested = buildJsonObject { putJsonObject("limit") { put("context", 200_000); put("output", 16_000) } }
        assertEquals(200_000, ModelContextRules.advertisedContext(nested))
        assertEquals(16_000, ModelContextRules.advertisedOutput(nested))
        val topProvider = buildJsonObject { putJsonObject("top_provider") { put("context_length", 99_000) } }
        assertEquals(99_000, ModelContextRules.advertisedContext(topProvider))
        val meta = buildJsonObject { putJsonObject("meta") { put("context", 77_000) } }
        assertEquals(77_000, ModelContextRules.advertisedContext(meta))
        assertNull(ModelContextRules.advertisedContext(JsonObject(emptyMap())))
        assertNull(ModelContextRules.advertisedContext(JsonObject(mapOf("context_length" to JsonPrimitive(0)))))
        assertNull(ModelContextRules.advertisedContext(JsonObject(mapOf("context_length" to JsonPrimitive("abc")))))
    }

    @Test
    fun `B-PROV-155 context override validates rejects zero negative non-number overflow and output over context`() {
        assertEquals(ContextOverrideProblem.NotNumber, ModelContextRules.validate("abc"))
        assertEquals(ContextOverrideProblem.NotNumber, ModelContextRules.validate("-5"))
        assertEquals(ContextOverrideProblem.NotPositive, ModelContextRules.validate("0"))
        assertEquals(ContextOverrideProblem.TooLarge, ModelContextRules.validate("999999999999999999999999"))
        assertEquals(ContextOverrideProblem.TooLarge, ModelContextRules.validate("100000001"))
        assertEquals(ContextOverrideProblem.OutputNotNumber, ModelContextRules.validate("1000", "abc"))
        assertEquals(ContextOverrideProblem.OutputNotPositive, ModelContextRules.validate("1000", "0"))
        assertEquals(ContextOverrideProblem.OutputExceedsContext, ModelContextRules.validate("1000", "1001"))
        assertEquals(ContextOverrideProblem.TooLarge, ModelContextRules.validate("1000", "99999999999999999999"))
        assertNull(ModelContextRules.validate("128000", "8192"))
        assertNull(ModelContextRules.validate("128000"))
        assertNull(ModelContextRules.validate("   ", "bad"), "blank context clears the override")
    }

    @Test
    fun `B-PROV-156 context override save read clear and provider-model isolation`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ModelContextOverrideStore(prefs)
        assertNull(store.get("p1", "openai", "gpt-5"))
        val saved = store.save("p1", "openai", "gpt-5", "128000", "8192")
        assertEquals(ModelContextLimit(128_000, 8192), (saved as Outcome.Ok).value)
        assertEquals(ModelContextLimit(128_000, 8192), store.get("p1", "openai", "gpt-5"))
        assertNull(store.get("p1", "openai", "gpt-4"))
        assertNull(store.get("p1", "anthropic", "gpt-5"))
        assertNull(store.get("p2", "openai", "gpt-5"))

        val invalid = store.save("p1", "openai", "gpt-5", "0")
        assertIs<Outcome.Failed>(invalid)
        val kept = store.get("p1", "openai", "gpt-5")
        assertEquals(ModelContextLimit(128_000, 8192), kept, "invalid save keeps prior value")

        val cleared = store.save("p1", "openai", "gpt-5", "  ")
        assertNull((cleared as Outcome.Ok).value)
        assertNull(store.get("p1", "openai", "gpt-5"))
        assertNull(prefs.strings["oc.modelContextOverride.v1.p1"])
    }

    @Test
    fun `B-PROV-157 effective context prefers override then advertised then default and serializes limit json`() {
        val entry =
            buildJsonObject {
                put("context_length", 64_000)
                putJsonObject("limit") { put("output", 4_000) }
            }
        val advertised = ModelContextRules.effective(null, entry)
        assertEquals(ModelContextLimit(64_000, 4_000), advertised)
        val overridden = ModelContextRules.effective(ModelContextLimit(200_000, null), entry)
        assertEquals(ModelContextLimit(200_000, 4_000), overridden)
        val fallback = ModelContextRules.effective(null, null)
        assertEquals(ModelContextLimit(ModelContextRules.DEFAULT_CONTEXT, null), fallback)

        val json = ModelContextRules.limitJson(overridden)
        val limit = json.jsonObject["limit"]!!.jsonObject
        assertEquals(200_000, limit["context"]!!.jsonPrimitive.content.toInt())
        assertEquals(4_000, limit["output"]!!.jsonPrimitive.content.toInt())
        assertFalse("output" in ModelContextRules.limitJson(fallback).jsonObject["limit"]!!.jsonObject)

        val store = ModelContextOverrideStore(FakeProviderPrefs())
        assertEquals(ModelContextLimit(64_000, 4_000), store.resolve("p1", "openai", "gpt-5", entry))
    }

    @Test
    fun `B-PROV-158 other parameter refusals classify temperature tools max tokens and top_p`() {
        assertEquals(
            ProviderParameterKind.Temperature,
            ProviderParameterIssues.read("temperature must be between 0 and 2")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.TopP,
            ProviderParameterIssues.read("invalid value for top_p")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.MaxOutputTokens,
            ProviderParameterIssues.read("max_tokens is too large")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.Tools,
            ProviderParameterIssues.read("tools are not supported by this model")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.Images,
            ProviderParameterIssues.read("image input is not supported")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.ToolChoice,
            ProviderParameterIssues.read("unsupported tool_choice")?.parameter,
        )
        assertEquals(
            ProviderParameterKind.Reasoning,
            ProviderParameterIssues.read("reasoning_effort is not allowed")?.parameter,
        )
    }

    @Test
    fun `B-PROV-151b compatibility store persists switch and preserves other keys`() = runTest {
        val prefs = FakeProviderPrefs()
        prefs.strings["oc.providerCompatibility.v1.p1.tokenrouter"] =
            """{"name":"TokenRouter","compatibility":{"supportsTools":true}}"""
        val store = ProviderCompatibilityStore(prefs)
        assertFalse(store.promptCacheKey("p1", "tokenrouter", ProviderWireProtocol.ChatCompletions))
        store.savePromptCacheKey("p1", "tokenrouter", ProviderWireProtocol.ChatCompletions, true)
        assertTrue(store.promptCacheKey("p1", "tokenrouter", ProviderWireProtocol.ChatCompletions))
        val stored = prefs.strings.getValue("oc.providerCompatibility.v1.p1.tokenrouter")
        assertTrue(stored.contains("supportsTools"))
        assertTrue(stored.contains("TokenRouter"))
        assertTrue(store.promptCacheKey("p1", "openai", ProviderWireProtocol.Responses))
        assertFalse(store.promptCacheKey("p1", "openai", ProviderWireProtocol.ChatCompletions))
        assertTrue(store.promptCacheKey("p2", "tokenrouter", ProviderWireProtocol.Responses))
    }
}
