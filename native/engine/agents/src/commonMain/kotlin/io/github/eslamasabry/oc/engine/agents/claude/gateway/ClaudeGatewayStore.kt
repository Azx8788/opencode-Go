package io.github.eslamasabry.oc.engine.agents.claude.gateway

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.failed
import io.github.eslamasabry.oc.core.common.ok
import io.github.eslamasabry.oc.engine.agents.store.AgentPrefs
import io.github.eslamasabry.oc.engine.agents.store.AgentSecrets
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Parsed legacy `oc.claudeGateway.v1.<profileID>.<providerID>` preference (non-secret metadata only). */
public data class ClaudeGatewayPreference(
    /** Provider base URL the preference was derived from. */
    public val providerBaseUrl: String,
    /** Anthropic/derived base URL (never ending in `/v1`). */
    public val baseUrl: String,
    /** Credential header shape for a native Anthropic upstream. */
    public val auth: ClaudeGatewayAuth,
    /** Default model id. */
    public val model: String,
    /** Opus alias model id. */
    public val opusModel: String,
    /** Sonnet alias model id. */
    public val sonnetModel: String,
    /** Haiku alias model id. */
    public val haikuModel: String,
    /** Whether `/v1/models` discovery was enabled. */
    public val modelDiscovery: Boolean,
    /** Whether the attribution header is disabled. */
    public val disableAttributionHeader: Boolean,
    /** Null on old records that could not distinguish a derived URL from a native override. */
    public val useNativeAnthropic: Boolean?,
)

/** Strict parser for the legacy Claude gateway preference JSON (ported from `ClaudeGatewayPreference.fromJson`). */
public object ClaudeGatewayPreferenceCodec {
    private val BASE_URL_FIELDS = Regex("^https?://[^/\\s]+.*$")

    /** Parses [raw] or returns null when the value is absent or malformed. */
    public fun parse(raw: String?): ClaudeGatewayPreference? {
        val root = parseRoot(raw)
        val fields = root?.let(::readFields)
        val valid =
            root != null && fields != null && BASE_URL_FIELDS.matches(fields.baseUrl) && !fields.baseUrl.endsWith("/v1")
        return if (valid) {
            val native = if ("nativeAnthropic" in root) root.flag("nativeAnthropic") else null
            fields.toPreference(native)
        } else {
            null
        }
    }

    private fun parseRoot(raw: String?): JsonObject? =
        try {
            raw?.let { Json.parseToJsonElement(it) as? JsonObject }
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun readFields(root: JsonObject): Fields? {
        val providerBaseUrl = root.text("providerBaseUrl")
        val baseUrl = root.text("baseUrl")
        val auth = authOf(root.text("auth"))
        val model = root.text("model")
        val opus = root.text("opus")
        val sonnet = root.text("sonnet")
        val haiku = root.text("haiku")
        val discovery = root.flag("discovery")
        val attribution = root.flag("disableAttribution")
        val values = listOf(providerBaseUrl, baseUrl, auth, model, opus, sonnet, haiku, discovery, attribution)
        return if (values.all { it != null }) {
            Fields(
                providerBaseUrl = providerBaseUrl.orEmpty(),
                baseUrl = baseUrl.orEmpty(),
                auth = auth ?: ClaudeGatewayAuth.Bearer,
                model = model.orEmpty(),
                opus = opus.orEmpty(),
                sonnet = sonnet.orEmpty(),
                haiku = haiku.orEmpty(),
                discovery = discovery ?: false,
                attribution = attribution ?: false,
            )
        } else {
            null
        }
    }

    private data class Fields(
        val providerBaseUrl: String,
        val baseUrl: String,
        val auth: ClaudeGatewayAuth,
        val model: String,
        val opus: String,
        val sonnet: String,
        val haiku: String,
        val discovery: Boolean,
        val attribution: Boolean,
    ) {
        fun toPreference(native: Boolean?): ClaudeGatewayPreference =
            ClaudeGatewayPreference(
                providerBaseUrl = providerBaseUrl,
                baseUrl = baseUrl,
                auth = auth,
                model = model,
                opusModel = opus,
                sonnetModel = sonnet,
                haikuModel = haiku,
                modelDiscovery = discovery,
                disableAttributionHeader = attribution,
                useNativeAnthropic = native,
            )
    }

    private fun authOf(raw: String?): ClaudeGatewayAuth? =
        when (raw) {
            "bearer" -> ClaudeGatewayAuth.Bearer
            "apiKey" -> ClaudeGatewayAuth.ApiKey
            else -> null
        }

    private fun JsonObject.text(field: String): String? =
        (this[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.flag(field: String): Boolean? =
        (this[field] as? JsonPrimitive)?.booleanOrNull
}

/** Native gateway binding for one profile + provider (never holds the upstream API key). */
public data class ClaudeGatewayBinding(
    /** Upstream protocol chosen for the provider. */
    public val protocol: ClaudeUpstreamProtocol,
    /** Provider base URL (path prefix preserved). */
    public val baseUrl: String,
    /** Model id forwarded upstream. */
    public val model: String,
    /** Credential header shape for native Anthropic upstreams. */
    public val auth: ClaudeGatewayAuth,
    /** Optional native Anthropic base URL override; null keeps automatic translation. */
    public val nativeAnthropicBase: String? = null,
    /** Custom headers (raw) sent upstream; never logged. */
    public val customHeaders: Map<String, String> = emptyMap(),
)

/**
 * Stores the legacy Claude gateway preference parser, the Native binding metadata
 * (`oc.claudeGateway.v2.<profileId>.<providerId>`) and the per-profile random local gateway token in the secure store
 * (`oc.claudeGatewayToken.<profileId>`). The upstream provider key is never stored here.
 */
public class ClaudeGatewayStore(
    private val prefs: AgentPrefs,
    private val secrets: AgentSecrets,
    private val newToken: () -> String,
    private val registerSecret: (String) -> Unit,
) {
    /**
     * Reads the legacy `oc.claudeGateway.v1.<profileId>.<providerId>` value, falling back to
     * [fallbackProfileId]'s record when the primary profile has none (legacy behavior).
     */
    public fun legacy(
        profileId: String,
        providerId: String,
        fallbackProfileId: String? = null,
    ): ClaudeGatewayPreference? {
        val ids = listOfNotNull(profileId, fallbackProfileId?.takeIf { it != profileId })
        return ids.firstNotNullOfOrNull { id ->
            ClaudeGatewayPreferenceCodec.parse(prefs.string(legacyKey(id, providerId)))
        }
    }

    /** Reads the Native binding of one profile + provider, or null when none was saved. */
    public fun binding(profileId: String, providerId: String): ClaudeGatewayBinding? {
        val raw = prefs.string(bindingKey(profileId, providerId)) ?: return null
        val root =
            try {
                Json.parseToJsonElement(raw) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }
        val protocol = protocolOf((root?.get("protocol") as? JsonPrimitive)?.contentOrNull)
        val baseUrl = (root?.get("baseUrl") as? JsonPrimitive)?.contentOrNull
        val model = (root?.get("model") as? JsonPrimitive)?.contentOrNull
        val auth = authOf((root?.get("auth") as? JsonPrimitive)?.contentOrNull)
        val nativeBase = (root?.get("nativeAnthropicBase") as? JsonPrimitive)?.contentOrNull
        return when {
            protocol == null || baseUrl == null -> null
            model == null || auth == null -> null
            else -> ClaudeGatewayBinding(protocol, baseUrl, model, auth, nativeBase)
        }
    }

    /** Saves the Native binding of one profile + provider. */
    public suspend fun saveBinding(
        profileId: String,
        providerId: String,
        binding: ClaudeGatewayBinding,
    ): Outcome<Unit> {
        val encoded =
            buildJsonObject {
                put("protocol", wireOf(binding.protocol))
                put("baseUrl", binding.baseUrl)
                put("model", binding.model)
                put("auth", if (binding.auth == ClaudeGatewayAuth.ApiKey) "apiKey" else "bearer")
                binding.nativeAnthropicBase?.let { put("nativeAnthropicBase", it) }
            }.toString()
        return prefs.commit { putString(bindingKey(profileId, providerId), encoded) }
    }

    /** Removes the Native binding of one profile + provider. */
    public suspend fun deleteBinding(profileId: String, providerId: String): Outcome<Unit> =
        prefs.commit { remove(bindingKey(profileId, providerId)) }

    /**
     * Returns the random local gateway token of [profileId], creating and storing one in the secure store on first
     * use. The token is registered with the redactor before it is returned.
     */
    public suspend fun gatewayToken(profileId: String): Outcome<String> {
        val name = tokenSecret(profileId)
        return when (val existing = secrets.read(name)) {
            is Outcome.Failed -> existing
            is Outcome.Ok -> {
                val current = existing.value
                if (!current.isNullOrEmpty()) {
                    registerSecret(current)
                    current.ok()
                } else {
                    issueToken(name)
                }
            }
        }
    }

    /** Replaces the local gateway token of [profileId] (explicit user action or profile cleanup). */
    public suspend fun rotateToken(profileId: String): Outcome<String> = issueToken(tokenSecret(profileId))

    private suspend fun issueToken(name: String): Outcome<String> {
        val fresh = newToken()
        return if (fresh.length < MIN_TOKEN_LENGTH) {
            Failure.StorageRefused().failed()
        } else {
            registerSecret(fresh)
            when (val written = secrets.write(name, fresh)) {
                is Outcome.Failed -> written
                is Outcome.Ok -> fresh.ok()
            }
        }
    }

    /** Deletes the local gateway token of [profileId]. */
    public suspend fun deleteToken(profileId: String): Outcome<Unit> = secrets.delete(tokenSecret(profileId))

    /** Storage key names and prefixes. */
    public companion object {
        /** Legacy Flutter preference prefix `oc.claudeGateway.v1.<profileID>.<providerID>`. */
        public const val LEGACY_PREFIX: String = "oc.claudeGateway.v1."

        /** Native binding preference prefix `oc.claudeGateway.v2.<profileId>.<providerId>`. */
        public const val BINDING_PREFIX: String = "oc.claudeGateway.v2."

        /** Secure-store name of the random local gateway token: `oc.claudeGatewayToken.<profileId>`. */
        public const val TOKEN_PREFIX: String = "oc.claudeGatewayToken."

        private const val MIN_TOKEN_LENGTH = 32
    }
}

private fun protocolOf(raw: String?): ClaudeUpstreamProtocol? =
    when (raw) {
        "chatCompletions" -> ClaudeUpstreamProtocol.ChatCompletions
        "responses" -> ClaudeUpstreamProtocol.Responses
        "anthropic" -> ClaudeUpstreamProtocol.AnthropicMessages
        else -> null
    }

private fun wireOf(protocol: ClaudeUpstreamProtocol): String =
    when (protocol) {
        ClaudeUpstreamProtocol.ChatCompletions -> "chatCompletions"
        ClaudeUpstreamProtocol.Responses -> "responses"
        ClaudeUpstreamProtocol.AnthropicMessages -> "anthropic"
    }

private fun authOf(raw: String?): ClaudeGatewayAuth? =
    when (raw) {
        "bearer" -> ClaudeGatewayAuth.Bearer
        "apiKey" -> ClaudeGatewayAuth.ApiKey
        else -> null
    }

private fun legacyKey(profileId: String, providerId: String): String =
    "${ClaudeGatewayStore.LEGACY_PREFIX}$profileId.$providerId"

private fun bindingKey(profileId: String, providerId: String): String =
    "${ClaudeGatewayStore.BINDING_PREFIX}$profileId.$providerId"

private fun tokenSecret(profileId: String): String = "${ClaudeGatewayStore.TOKEN_PREFIX}$profileId"
