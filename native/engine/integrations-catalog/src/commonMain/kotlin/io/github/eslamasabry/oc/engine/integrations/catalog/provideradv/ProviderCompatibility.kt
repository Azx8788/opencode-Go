package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.failed
import io.github.eslamasabry.oc.core.common.ok
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** The wire protocol of a provider (legacy `ProviderProtocol` subset used by compatibility rules). */
public enum class ProviderWireProtocol {
    /** OpenAI Chat Completions. */
    ChatCompletions,

    /** OpenAI Responses. */
    Responses,

    /** Anthropic Messages. */
    Anthropic,

    /** Google Gemini. */
    Google,
}

/** `prompt_cache_key` rules: Chat defaults off, Responses defaults on; stored in `compatibility`. */
public object PromptCacheKeyRules {
    /** JSON field inside the provider compatibility object. */
    public const val FIELD: String = "supportsPromptCacheKey"

    /** Chat Completions defaults to false; Responses defaults to true (brief 2.1 item 4 / legacy behavior). */
    public fun defaultEnabled(protocol: ProviderWireProtocol): Boolean = protocol == ProviderWireProtocol.Responses

    /** Writes `compatibility.supportsPromptCacheKey` for Chat/Responses while preserving other compatibility keys. */
    public fun writeCompatibility(config: JsonObject, protocol: ProviderWireProtocol, enabled: Boolean): JsonObject {
        val openAi = protocol == ProviderWireProtocol.ChatCompletions || protocol == ProviderWireProtocol.Responses
        if (!openAi) return config
        val compatibility = config["compatibility"] as? JsonObject ?: JsonObject(emptyMap())
        val updated = JsonObject(compatibility.toMutableMap().apply { put(FIELD, JsonPrimitive(enabled)) })
        return JsonObject(config.toMutableMap().apply { put("compatibility", updated) })
    }

    /** Reads the configured switch, falling back to [defaultEnabled] when the field is absent or not boolean. */
    public fun readCompatibility(config: JsonObject, protocol: ProviderWireProtocol): Boolean {
        val compatibility = config["compatibility"] as? JsonObject ?: return defaultEnabled(protocol)
        return (compatibility[FIELD] as? JsonPrimitive)?.booleanOrNull ?: defaultEnabled(protocol)
    }
}

/** The request setting a provider refused (ported from legacy `provider_parameter.dart`). */
public enum class ProviderParameterKind {
    /** `temperature`. */
    Temperature,

    /** `top_p`. */
    TopP,

    /** Output token limit. */
    MaxOutputTokens,

    /** Reasoning / thinking budget. */
    Reasoning,

    /** Tool definitions. */
    Tools,

    /** `tool_choice`. */
    ToolChoice,

    /** Response format / JSON schema. */
    ResponseFormat,

    /** Image input. */
    Images,

    /** `prompt_cache_key`. */
    PromptCacheKey,

    /** A parameter this app does not model. */
    Unknown,
}

/** One recognized parameter refusal. */
public data class ProviderParameterIssue(
    /** The refused parameter kind. */
    public val parameter: ProviderParameterKind,
)

/** Reads provider error text for a parameter refusal (conservative: needs both a refusal word and a setting name). */
public object ProviderParameterIssues {
    private val REFUSAL = Regex(
        "unsupported|not supported|does not support|doesn.t support" +
            "|unknown|unrecognized|unrecognised|invalid|out of range" +
            "|must be|should be|exceeds?|too large|not allowed|rejected" +
            "|maximum allowed|greater than|less than|at least|at most",
        RegexOption.IGNORE_CASE,
    )
    private val UNNAMED = Regex(
        "unsupported (?:parameter|param|property|field)" +
            "|unsupported_feature" +
            "|unknown (?:parameter|field|argument)" +
            "|unrecognized (?:request )?(?:argument|parameter)" +
            "|invalid_request_error",
        RegexOption.IGNORE_CASE,
    )
    private val SETTINGS: List<Pair<Regex, ProviderParameterKind>> =
        listOf(
            Regex("prompt_cache_key|prompt cache key", RegexOption.IGNORE_CASE) to ProviderParameterKind.PromptCacheKey,
            Regex("\\bimages?\\b|image input|vision|modality", RegexOption.IGNORE_CASE) to ProviderParameterKind.Images,
            Regex("tool_choice", RegexOption.IGNORE_CASE) to ProviderParameterKind.ToolChoice,
            Regex("response_format|json_schema|response format", RegexOption.IGNORE_CASE) to
                ProviderParameterKind.ResponseFormat,
            Regex("reasoning_effort|reasoning\\b|thinking budget|budget_tokens", RegexOption.IGNORE_CASE) to
                ProviderParameterKind.Reasoning,
            Regex("max_tokens|max_completion_tokens|max output tokens|output token limit", RegexOption.IGNORE_CASE) to
                ProviderParameterKind.MaxOutputTokens,
            Regex("\\btop_p\\b|\\btopP\\b", RegexOption.IGNORE_CASE) to ProviderParameterKind.TopP,
            Regex("\\btemperature\\b", RegexOption.IGNORE_CASE) to ProviderParameterKind.Temperature,
            Regex("tool definition|tool schema|\\btools\\b|function calling", RegexOption.IGNORE_CASE) to
                ProviderParameterKind.Tools,
        )

    /** Reads [raw] as a refused request setting, or null when it is not a parameter refusal. */
    public fun read(raw: String): ProviderParameterIssue? {
        val text = raw.trim().lowercase()
        if (text.isEmpty() || !REFUSAL.containsMatchIn(text)) return null
        val setting = SETTINGS.firstOrNull { (pattern, _) -> pattern.containsMatchIn(text) }?.second
        return when {
            setting != null -> ProviderParameterIssue(setting)
            UNNAMED.containsMatchIn(text) -> ProviderParameterIssue(ProviderParameterKind.Unknown)
            else -> null
        }
    }
}

/** User-facing hint keys/strings for a refused parameter (no automatic silent setting change). */
public object ProviderParameterHints {
    /** English hint for a rejected `prompt_cache_key` (legacy `agentErrorPromptCacheKeyHint`). */
    public const val PROMPT_CACHE_KEY_EN: String =
        "Turn off \u201cSend prompt_cache_key\u201d in this provider's Advanced settings, " +
            "or switch the provider to Chat Completions, then send again."

    /** Chinese hint for a rejected `prompt_cache_key`. */
    public const val PROMPT_CACHE_KEY_ZH: String =
        "\u5728\u8fd9\u4e2a\u4f9b\u5e94\u5546\u7684\u9ad8\u7ea7\u8bbe\u7f6e\u91cc\u5173\u95ed\u201c\u53d1\u9001 " +
            "prompt_cache_key\u201d\uff0c\u6216\u6539\u7528 Chat Completions\uff0c" +
            "\u7136\u540e\u91cd\u65b0\u53d1\u9001\u3002"

    /** The actionable hint for [issue], or null when no hint applies. */
    public fun hintFor(issue: ProviderParameterIssue?): String? =
        if (issue?.parameter == ProviderParameterKind.PromptCacheKey) PROMPT_CACHE_KEY_EN else null
}

/** Effective per-model context window: `limit {context, output}`. */
public data class ModelContextLimit(
    /** Context window in tokens (positive). */
    public val context: Int,
    /** Output token limit when known (positive, at most [context]), or null. */
    public val output: Int? = null,
)

/** Why a user-entered context override was refused. */
public enum class ContextOverrideProblem {
    /** Context text is not a non-negative decimal integer. */
    NotNumber,

    /** Context is zero or negative. */
    NotPositive,

    /** Context is too large or overflows a 64-bit integer. */
    TooLarge,

    /** Output text is not a decimal integer. */
    OutputNotNumber,

    /** Output is zero or negative. */
    OutputNotPositive,

    /** Output is greater than the context window. */
    OutputExceedsContext,
}

/** Context-window rules ported from legacy `provider_model_source.dart` (`advertisedContext`). */
public object ModelContextRules {
    /** Fallback context when neither override nor endpoint states one (legacy 200K). */
    public const val DEFAULT_CONTEXT: Int = 200_000

    private const val MAX_CONTEXT_LONG = 100_000_000L
    private const val MIN_POSITIVE = 1L
    private val DIGITS = Regex("^[0-9]+$")
    private val TOP_KEYS =
        listOf("context_length", "context_window", "max_context_length", "max_model_len", "max_input_tokens")
    private val NESTED_KEYS = listOf("limit", "top_provider", "meta")
    private val OUTPUT_KEYS = listOf("max_output_tokens", "max_completion_tokens", "output_tokens")

    /** Reads the context window advertised by an endpoint model entry, or null when none is stated. */
    public fun advertisedContext(modelEntry: JsonObject): Int? {
        val top = TOP_KEYS.firstNotNullOfOrNull { positiveInt(modelEntry[it]) }
        val nested =
            NESTED_KEYS.firstNotNullOfOrNull { key ->
                val obj = modelEntry[key] as? JsonObject
                positiveInt(obj?.get("context")) ?: positiveInt(obj?.get("context_length"))
            }
        return top ?: nested
    }

    /** Reads an advertised output limit from the endpoint entry (`limit.output` or top-level output keys), or null. */
    public fun advertisedOutput(modelEntry: JsonObject): Int? {
        val limitOutput = positiveInt((modelEntry["limit"] as? JsonObject)?.get("output"))
        val top = OUTPUT_KEYS.firstNotNullOfOrNull { positiveInt(modelEntry[it]) }
        return limitOutput ?: top
    }

    /** Validates user-typed override text; null when valid or when context is blank (clearing the override). */
    public fun validate(contextText: String, outputText: String? = null): ContextOverrideProblem? {
        val contextRaw = contextText.trim()
        if (contextRaw.isEmpty()) return null
        val context = contextRaw.toLongOrNull()
        val outputRaw = outputText?.trim().orEmpty()
        val output = outputRaw.toLongOrNull()
        return when {
            !DIGITS.matches(contextRaw) -> ContextOverrideProblem.NotNumber
            context == null || context > MAX_CONTEXT_LONG -> ContextOverrideProblem.TooLarge
            context < MIN_POSITIVE -> ContextOverrideProblem.NotPositive
            outputRaw.isEmpty() -> null
            !DIGITS.matches(outputRaw) -> ContextOverrideProblem.OutputNotNumber
            output == null || output > MAX_CONTEXT_LONG -> ContextOverrideProblem.TooLarge
            output < MIN_POSITIVE -> ContextOverrideProblem.OutputNotPositive
            output > context -> ContextOverrideProblem.OutputExceedsContext
            else -> null
        }
    }

    /** Builds the effective limit: user override wins over the endpoint value, which wins over [fallbackContext]. */
    public fun effective(
        override: ModelContextLimit?,
        modelEntry: JsonObject?,
        fallbackContext: Int = DEFAULT_CONTEXT,
    ): ModelContextLimit {
        val advertised = modelEntry?.let { advertisedContext(it) to advertisedOutput(it) }
        val advertisedContext = advertised?.first
        val advertisedOutput = advertised?.second
        return when {
            override != null -> ModelContextLimit(override.context, override.output ?: advertisedOutput)
            advertisedContext != null -> ModelContextLimit(advertisedContext, advertisedOutput)
            else -> ModelContextLimit(fallbackContext, advertisedOutput)
        }
    }

    /** Serializes a limit as the OpenCode model `limit {context, output}` object. */
    public fun limitJson(limit: ModelContextLimit): JsonObject =
        buildJsonObject {
            putJsonObject("limit") {
                put("context", limit.context)
                limit.output?.let { put("output", it) }
            }
        }

    private fun positiveInt(value: JsonElement?): Int? =
        (value as? JsonPrimitive)?.content?.trim()?.toLongOrNull()?.takeIf { it in 1..MAX_CONTEXT_LONG }?.toInt()
}

/** JSON codec for stored per-profile context overrides (`oc.modelContextOverride.v1.<profileId>`). */
public object ModelContextCodec {
    private const val FIELD_CONTEXT = "context"
    private const val FIELD_OUTPUT = "output"

    /** Decodes the whole per-profile override document (`providerId -> modelId -> limit`). */
    public fun decode(raw: String?): Map<String, Map<String, ModelContextLimit>> {
        val root = parseObject(raw) ?: return emptyMap()
        return buildMap {
            for ((providerId, modelsValue) in root) {
                val models = modelsValue as? JsonObject ?: continue
                val perModel =
                    models.mapNotNull { (modelId, limitValue) ->
                        val obj = limitValue as? JsonObject ?: return@mapNotNull null
                        val context = (obj[FIELD_CONTEXT] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                        if (context == null || context <= 0) return@mapNotNull null
                        val output = (obj[FIELD_OUTPUT] as? JsonPrimitive)?.content?.toIntOrNull()?.takeIf { it > 0 }
                        modelId to ModelContextLimit(context, output)
                    }.toMap()
                if (perModel.isNotEmpty()) put(providerId, perModel)
            }
        }
    }

    /** Encodes the whole override document, sorting keys for deterministic output. */
    public fun encode(all: Map<String, Map<String, ModelContextLimit>>): String =
        buildJsonObject {
            for ((providerId, models) in all.toSortedMap()) {
                putJsonObject(providerId) {
                    for ((modelId, limit) in models.toSortedMap()) {
                        putJsonObject(modelId) {
                            put(FIELD_CONTEXT, limit.context)
                            limit.output?.let { put(FIELD_OUTPUT, it) }
                        }
                    }
                }
            }
        }.toString()

    private fun parseObject(raw: String?): JsonObject? =
        try {
            raw?.let { Json.parseToJsonElement(it) as? JsonObject }
        } catch (_: IllegalArgumentException) {
            null
        }
}

/**
 * Stores per-model context overrides for one profile (`oc.modelContextOverride.v1.<profileId>`), keyed by provider
 * and model so switching providers/models never leaks a value. Saving validates, persists, and can be read back;
 * clearing removes the override so the endpoint value or default applies again.
 */
public class ModelContextOverrideStore(private val prefs: ProviderPrefs) {

    /** Returns the stored override for [providerId] + [modelId], or null when none is set. */
    public fun get(profileId: String, providerId: String, modelId: String): ModelContextLimit? =
        ModelContextCodec.decode(prefs.string(key(profileId)))[providerId]?.get(modelId)

    /**
     * Saves the override for [providerId] + [modelId]. Blank context clears it (returns `Ok(null)`); invalid input
     * returns `Failed` and leaves any existing override untouched.
     */
    public suspend fun save(
        profileId: String,
        providerId: String,
        modelId: String,
        contextText: String,
        outputText: String? = null,
    ): Outcome<ModelContextLimit?> {
        if (ModelContextRules.validate(contextText, outputText) != null) return Failure.StorageRefused().failed()
        val decoded = ModelContextCodec.decode(prefs.string(key(profileId)))
        val all = decoded.mapValues { it.value.toMutableMap() }.toMutableMap()
        val contextRaw = contextText.trim()
        val limit =
            if (contextRaw.isEmpty()) {
                val models = all[providerId]
                models?.remove(modelId)
                if (models != null && models.isEmpty()) all.remove(providerId)
                null
            } else {
                val output = outputText?.trim()?.takeIf { it.isNotEmpty() }?.toInt()
                val parsed = ModelContextLimit(contextRaw.toInt(), output)
                all.getOrPut(providerId) { mutableMapOf() }[modelId] = parsed
                parsed
            }
        val committed =
            if (all.isEmpty()) prefs.commit { remove(key(profileId)) }
            else prefs.commit { putString(key(profileId), ModelContextCodec.encode(all)) }
        return when (committed) {
            is Outcome.Failed -> committed
            is Outcome.Ok -> limit.ok()
        }
    }

    /** Resolves the effective limit for [providerId] + [modelId]: override, then endpoint value, then fallback. */
    public fun resolve(
        profileId: String,
        providerId: String,
        modelId: String,
        endpointModelEntry: JsonObject?,
        fallbackContext: Int = ModelContextRules.DEFAULT_CONTEXT,
    ): ModelContextLimit =
        ModelContextRules.effective(get(profileId, providerId, modelId), endpointModelEntry, fallbackContext)

    private fun key(profileId: String): String = PREFIX + profileId

    /** Pref key prefix. */
    public companion object {
        /** Pref key prefix `oc.modelContextOverride.v1.<profileId>`. */
        public const val PREFIX: String = "oc.modelContextOverride.v1."
    }
}

/** Stores the prompt-cache compatibility switch of one profile + provider. */
public class ProviderCompatibilityStore(private val prefs: ProviderPrefs) {
    /** Loads the effective switch for [protocol] (saved value or the protocol default). */
    public fun promptCacheKey(profileId: String, providerId: String, protocol: ProviderWireProtocol): Boolean {
        val config = loadConfig(profileId, providerId)
        return PromptCacheKeyRules.readCompatibility(config, protocol)
    }

    /** Persists `compatibility.supportsPromptCacheKey` while preserving any other compatibility keys. */
    public suspend fun savePromptCacheKey(
        profileId: String,
        providerId: String,
        protocol: ProviderWireProtocol,
        enabled: Boolean,
    ): Outcome<Unit> {
        val updated = PromptCacheKeyRules.writeCompatibility(loadConfig(profileId, providerId), protocol, enabled)
        return prefs.commit { putString(key(profileId, providerId), updated.toString()) }
    }

    private fun loadConfig(profileId: String, providerId: String): JsonObject {
        val raw = prefs.string(key(profileId, providerId))
        return try {
            raw?.let { Json.parseToJsonElement(it) as? JsonObject } ?: JsonObject(emptyMap())
        } catch (_: IllegalArgumentException) {
            JsonObject(emptyMap())
        }
    }

    private fun key(profileId: String, providerId: String): String = "$PREFIX$profileId.$providerId"

    /** Pref key prefix. */
    public companion object {
        /** Pref key prefix `oc.providerCompatibility.v1.<profileId>.<providerId>`. */
        public const val PREFIX: String = "oc.providerCompatibility.v1."
    }
}
