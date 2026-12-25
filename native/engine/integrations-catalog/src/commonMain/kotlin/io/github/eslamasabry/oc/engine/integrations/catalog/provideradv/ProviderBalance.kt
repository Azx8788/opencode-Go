package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Balance query configuration of one provider (ported from legacy `provider_balance.dart`). */
public data class ProviderBalanceConfig(
    /** Whether the provider shows a balance query. */
    public val enabled: Boolean = false,
    /** URL template; may contain `{{baseUrl}}` and `{{apiKey}}`. */
    public val url: String = "",
    /** Dotted JSON path of the balance value, for example `balance_infos[0].total_balance`. */
    public val resultPath: String = "",
) {
    /** True when both a URL and a JSON path are configured. */
    public val isConfigured: Boolean get() = url.trim().isNotEmpty() && resultPath.trim().isNotEmpty()

    /** Parses a stored JSON value (`{"enabled","url","resultPath"}`); malformed or missing values stay unconfigured. */
    public companion object {
        /** Parses [raw] as the legacy JSON object shape; returns a disabled config on any malformed input. */
        public fun fromJson(raw: String?): ProviderBalanceConfig {
            val root =
                try {
                    raw?.let { Json.parseToJsonElement(it) as? JsonObject }
                } catch (_: IllegalArgumentException) {
                    null
                }
            val enabled = (root?.get("enabled") as? JsonPrimitive)?.content == "true"
            val url = (root?.get("url") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val path = (root?.get("resultPath") as? JsonPrimitive)?.contentOrNull.orEmpty()
            return ProviderBalanceConfig(enabled, url, path)
        }
    }
}

/** Optional request settings of a balance query. */
public data class ProviderBalanceOptions(
    /** Custom headers configured on the provider (sanitized before sending). */
    public val customHeaders: Map<String, String> = emptyMap(),
    /** Explicitly allow sending the key to a balance URL on another origin; default false. */
    public val allowCrossOrigin: Boolean = false,
)

/** Why a balance query has no known value (mapped to a plain "unknown / retry" sentence in the UI). */
public enum class BalanceFailureReason {
    /** No URL or JSON path configured. */
    NotConfigured,

    /** The address is not a valid absolute http(s) URL. */
    InvalidUrl,

    /** The balance URL is on another origin and would carry the API key; refused by default. */
    CrossOriginBlocked,

    /** The endpoint did not answer in time. */
    Timeout,

    /** The endpoint could not be reached. */
    Network,

    /** The TLS handshake or certificate pin failed. */
    Tls,

    /** Non-2xx status code. */
    HttpStatus,

    /** The body was not JSON. */
    NonJson,

    /** The body was empty. */
    EmptyBody,

    /** The JSON path matched nothing. */
    PathMissing,
}

/** Result of a balance query: either a known value or an unknown reason with optional status code. */
public sealed interface ProviderBalanceResult {
    /** A balance value read from the endpoint. */
    public data class Known(
        /** Rendered balance text (for example `12.50`). */
        public val displayValue: String,
        /** Numeric value when the rendered text is a number. */
        public val numericValue: Double?,
        /** Currency code when the response carried one. */
        public val currency: String?,
        /** HTTP status code. */
        public val statusCode: Int,
    ) : ProviderBalanceResult

    /** Unknown/failed reading; carries no raw body, headers or exception text. */
    public data class Unknown(
        /** Why the query is unknown. */
        public val reason: BalanceFailureReason,
        /** HTTP status when one was received. */
        public val statusCode: Int? = null,
    ) : ProviderBalanceResult
}

/** Pure balance rules: URL-token encoding and legacy JSON-path walking. */
public object ProviderBalanceRules {
    /** Placeholder for the provider base URL. */
    public const val BASE_URL_TOKEN: String = "{{baseUrl}}"

    /** Placeholder for the provider API key. */
    public const val API_KEY_TOKEN: String = "{{apiKey}}"

    private const val BYTE_MASK = 0xFF
    private const val ASCII_LIMIT = 0x80
    private const val HEX_SHIFT = 4
    private const val HEX_LOW_MASK = 0x0F
    private const val UNRESERVED =
        "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
    private const val HEX = "0123456789ABCDEF"
    private val PATH_TOKEN = Regex("""([^.\[\]]+)|\[(\d+)]""")

    /** Walks a dotted path like `data.balance` or `balance_infos[0].total_balance`; null when the shape differs. */
    public fun walkJson(root: JsonElement, path: String): JsonElement? {
        var current: JsonElement? = root
        for (token in PATH_TOKEN.findAll(path.trim().trimStart('.')).toList()) {
            val name = token.groups[1]?.value
            val index = token.groups[2]?.value?.toIntOrNull()
            current =
                when {
                    current == null -> null
                    index != null -> (current as? JsonArray)?.getOrNull(index)
                    name != null -> (current as? JsonObject)?.get(name)
                    else -> null
                }
        }
        return current
    }

    /** Renders a JSON value the way the legacy balance card does (strings trimmed, `100.0` shown as `100`). */
    public fun renderBalanceValue(value: JsonElement): String =
        when (value) {
            is JsonNull -> "null"
            is JsonPrimitive ->
                when {
                    value.isString -> value.content.trim()
                    value.content.endsWith(".0") && value.content.dropLast(2).toLongOrNull() != null ->
                        value.content.dropLast(2)
                    else -> value.content
                }
            is JsonArray, is JsonObject -> value.toString()
        }

    /** Percent-encodes [raw] for a URL query/path segment (RFC 3986 unreserved characters stay as-is). */
    public fun encodeUrlComponent(raw: String): String =
        buildString {
            for (byte in raw.encodeToByteArray()) {
                val value = byte.toInt() and BYTE_MASK
                val char = value.toChar()
                if (value < ASCII_LIMIT && char in UNRESERVED) {
                    append(char)
                } else {
                    append('%')
                    append(HEX[value shr HEX_SHIFT])
                    append(HEX[value and HEX_LOW_MASK])
                }
            }
        }
}

/** Why a balance URL plan cannot be requested. */
private sealed interface BalanceUrlPlan {
    /** The URL or base URL is invalid. */
    data object Invalid : BalanceUrlPlan

    /** The request was refused before sending anything. */
    data class Blocked(val reason: BalanceFailureReason) : BalanceUrlPlan

    /** A ready request URL and whether the key may be sent to its origin. */
    data class Ready(val url: String, val sendKey: Boolean) : BalanceUrlPlan
}

private const val HTTP_OK_MIN = 200
private const val HTTP_OK_MAX = 299

/**
 * Read-only balance client: sends one GET to the configured balance URL (only GET, never mutating), expands
 * `{{baseUrl}}` and `{{apiKey}}`, applies custom headers through the send-time sanitizer, refuses to send the key
 * to another origin by default, and maps every failure to a value-only [ProviderBalanceResult.Unknown].
 */
public class ProviderBalanceClient(
    private val transport: ProviderHttpTransport,
    private val timeoutMs: Long = ProviderHttpRequest.DEFAULT_TIMEOUT_MS,
) {
    /**
     * Queries the balance of [config] against [baseUrl] with [apiKey]. [allowCrossOrigin] defaults to false: a
     * cross-origin URL that needs the key is blocked without any request, and a cross-origin URL without the key
     * token is requested without the `Authorization` header. [pinnedLeafSha256] is enforced by the TLS client.
     */
    public suspend fun fetch(
        config: ProviderBalanceConfig,
        baseUrl: String,
        apiKey: String = "",
        options: ProviderBalanceOptions = ProviderBalanceOptions(),
        pinnedLeafSha256: String? = null,
    ): ProviderBalanceResult {
        val plan =
            if (config.isConfigured) {
                urlPlan(config, baseUrl, apiKey, options.allowCrossOrigin)
            } else {
                BalanceUrlPlan.Blocked(BalanceFailureReason.NotConfigured)
            }
        return when (plan) {
            is BalanceUrlPlan.Invalid -> ProviderBalanceResult.Unknown(BalanceFailureReason.InvalidUrl)
            is BalanceUrlPlan.Blocked -> ProviderBalanceResult.Unknown(plan.reason)
            is BalanceUrlPlan.Ready ->
                execute(plan, options, normalizeProviderKey(apiKey), config.resultPath, pinnedLeafSha256)
        }
    }

    private suspend fun execute(
        plan: BalanceUrlPlan.Ready,
        options: ProviderBalanceOptions,
        key: String,
        resultPath: String,
        pinnedLeafSha256: String?,
    ): ProviderBalanceResult {
        val request =
            ProviderHttpRequest(
                method = "GET",
                url = plan.url,
                headers = buildHeaders(options.customHeaders, key, plan.sendKey),
                timeoutMs = timeoutMs,
                pinnedLeafSha256 = pinnedLeafSha256,
            )
        val response = providerAttempt(timeoutMs) { transport.execute(request) }
        return when (response) {
            is Outcome.Failed -> ProviderBalanceResult.Unknown(reasonForFailure(response.failure))
            is Outcome.Ok -> parseResponse(response.value, resultPath)
        }
    }

    private fun urlPlan(
        config: ProviderBalanceConfig,
        baseUrl: String,
        apiKey: String,
        allowCrossOrigin: Boolean,
    ): BalanceUrlPlan {
        val base = baseUrl.trim().trimEnd('/')
        val withBase = config.url.trim().replace(ProviderBalanceRules.BASE_URL_TOKEN, base)
        val key = normalizeProviderKey(apiKey)
        val hasKeyToken = ProviderBalanceRules.API_KEY_TOKEN in withBase
        val baseOrigin = ProviderOrigins.originOf(base)
        val targetOrigin = ProviderOrigins.originOf(withBase.replace(ProviderBalanceRules.API_KEY_TOKEN, "x"))
        val sameOrigin = baseOrigin != null && baseOrigin == targetOrigin
        val sendKey = key.isNotEmpty() && (sameOrigin || allowCrossOrigin)
        return when {
            baseOrigin == null || targetOrigin == null -> BalanceUrlPlan.Invalid
            !sameOrigin && !allowCrossOrigin && hasKeyToken && key.isNotEmpty() ->
                BalanceUrlPlan.Blocked(BalanceFailureReason.CrossOriginBlocked)
            else -> {
                val url =
                    if (sameOrigin || allowCrossOrigin) {
                        val encoded = ProviderBalanceRules.encodeUrlComponent(key)
                        withBase.replace(ProviderBalanceRules.API_KEY_TOKEN, encoded)
                    } else {
                        withBase.replace(ProviderBalanceRules.API_KEY_TOKEN, "")
                    }
                BalanceUrlPlan.Ready(url, sendKey)
            }
        }
    }

    private fun buildHeaders(customHeaders: Map<String, String>, key: String, sendKey: Boolean): Map<String, String> {
        val sanitized = ProviderHeaderRules.sanitizeForSend(customHeaders).headers
        val headers = linkedMapOf<String, String>()
        for ((name, value) in sanitized) {
            val managedAccept = name.equals("accept", ignoreCase = true)
            val managedAuth = sendKey && name.equals("authorization", ignoreCase = true)
            if (!managedAccept && !managedAuth) headers[name] = value
        }
        headers["accept"] = "application/json"
        if (sendKey) headers["authorization"] = "Bearer $key"
        return headers
    }

    private fun parseResponse(response: ProviderHttpResponse, resultPath: String): ProviderBalanceResult {
        val okStatus = response.status in HTTP_OK_MIN..HTTP_OK_MAX
        val root = if (okStatus) decodeJson(response.body.trim()) else null
        val value = root?.let { ProviderBalanceRules.walkJson(it, resultPath) }
        return when {
            !okStatus -> ProviderBalanceResult.Unknown(BalanceFailureReason.HttpStatus, response.status)
            response.body.isBlank() -> ProviderBalanceResult.Unknown(BalanceFailureReason.EmptyBody)
            root == null -> ProviderBalanceResult.Unknown(BalanceFailureReason.NonJson)
            value == null -> ProviderBalanceResult.Unknown(BalanceFailureReason.PathMissing)
            else -> ProviderBalanceResult.Known(
                displayValue = ProviderBalanceRules.renderBalanceValue(value),
                numericValue = numericOf(value),
                currency = currencyOf(root, resultPath),
                statusCode = response.status,
            )
        }
    }

    private fun decodeJson(body: String): JsonElement? {
        val jsonStart = body.startsWith("{") || body.startsWith("[")
        return if (!jsonStart) {
            null
        } else {
            try {
                Json.parseToJsonElement(body)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    private fun numericOf(value: JsonElement): Double? = (value as? JsonPrimitive)?.content?.toDoubleOrNull()

    private fun currencyOf(root: JsonElement, resultPath: String): String? {
        val parentPath = resultPath.trim().trimStart('.').substringBeforeLast('.', "")
        val parent = if (parentPath.isEmpty()) null else ProviderBalanceRules.walkJson(root, parentPath) as? JsonObject
        val fromParent = parent?.get("currency")?.let(::stringValue)
        val fromRoot = (root as? JsonObject)?.get("currency")?.let(::stringValue)
        return fromParent ?: fromRoot
    }

    private fun stringValue(value: JsonElement): String? =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.trim()?.takeIf { it.isNotEmpty() }

    private fun reasonForFailure(failure: Failure): BalanceFailureReason =
        when (failure) {
            is Failure.TimedOut -> BalanceFailureReason.Timeout
            is Failure.Certificate -> BalanceFailureReason.Tls
            else -> BalanceFailureReason.Network
        }
}

/** Stores the balance configuration of one profile + provider (`oc.providerBalance.v1.<profileId>.<providerId>`). */
public class ProviderBalanceConfigStore(private val prefs: ProviderPrefs) {
    /** Loads the saved config, or an unconfigured default when absent or malformed. */
    public fun load(profileId: String, providerId: String): ProviderBalanceConfig =
        ProviderBalanceConfig.fromJson(prefs.string(key(profileId, providerId)))

    /** Saves the config as the legacy JSON shape `{enabled, url, resultPath}`. */
    public suspend fun save(profileId: String, providerId: String, config: ProviderBalanceConfig): Outcome<Unit> =
        prefs.commit {
            putString(
                key(profileId, providerId),
                buildJsonObject {
                    put("enabled", config.enabled)
                    put("url", config.url.trim())
                    put("resultPath", config.resultPath.trim())
                }.toString(),
            )
        }

    private fun key(profileId: String, providerId: String): String = "$PREFIX$profileId.$providerId"

    /** Pref key prefix. */
    public companion object {
        /** Pref key prefix `oc.providerBalance.v1.<profileId>.<providerId>`. */
        public const val PREFIX: String = "oc.providerBalance.v1."
    }
}
