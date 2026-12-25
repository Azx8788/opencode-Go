package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** One custom provider header exactly as the person typed it; [toString] masks the value. */
public data class ProviderHeader(
    /** Raw header name (kept as typed, including restricted names such as `Host`). */
    public val name: String,
    /** Raw header value (kept as typed; never printed by [toString]). */
    public val value: String,
) {
    /** Prints the name only; values never reach logs or crash reports. */
    override fun toString(): String = "ProviderHeader(name=$name, value=***)"
}

/** Ordered list of custom headers with a masked [toString]. */
public data class ProviderHeaderSet(
    /** Entries in the order the person configured them. */
    public val entries: List<ProviderHeader>,
) {
    /** Prints header names only; every value is masked. */
    override fun toString(): String =
        entries.joinToString(prefix = "ProviderHeaderSet[", postfix = "]") { "${it.name}=***" }
}

/** Headers ready to send plus the names dropped by the send-time sanitizer. */
public data class SanitizedHeaders(
    /** Headers that may be sent on the wire. */
    public val headers: Map<String, String>,
    /** Names dropped before sending (never causes a config save failure). */
    public val dropped: List<String>,
)

/** Send-time header filtering and sensitivity rules. */
public object ProviderHeaderRules {
    private const val MAX_VALUE_LENGTH = 8192
    private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
    private val HEADER_VALUE = Regex("^[\\u0020-\\u007E\\u00A0-\\u00FF]*$")
    private val RESTRICTED =
        setOf(
            "host",
            "content-length",
            "connection",
            "transfer-encoding",
            "keep-alive",
            "upgrade",
            "proxy-connection",
            "te",
            "trailer",
            "http2-settings",
        )
    private val SENSITIVE_EXACT =
        setOf(
            "authorization",
            "proxy-authorization",
            "x-api-key",
            "api-key",
            "apikey",
            "cookie",
            "set-cookie",
            "x-goog-api-key",
        )

    /**
     * Drops HTTP/2 pseudo-headers (`:method`, `:authority`, ...), hop-by-hop/framing headers (`Host`,
     * `Content-Length`, `Connection`, `Transfer-Encoding`, ...), invalid names and values with control characters.
     * Case-insensitive duplicate names keep the later entry (last one wins).
     */
    public fun sanitizeForSend(configured: Map<String, String>): SanitizedHeaders {
        val out = linkedMapOf<String, String>()
        val dropped = mutableListOf<String>()
        for ((rawName, rawValue) in configured) {
            val name = rawName.trim()
            val value = rawValue.trim()
            val invalidName = name.isEmpty() || name.startsWith(":") || !HEADER_NAME.matches(name)
            val invalidValue = !HEADER_VALUE.matches(value) || value.length > MAX_VALUE_LENGTH
            val restricted = name.lowercase() in RESTRICTED
            if (invalidName || invalidValue || restricted) {
                dropped += rawName
            } else {
                val existing = out.keys.firstOrNull { it.equals(name, ignoreCase = true) }
                if (existing != null) out.remove(existing)
                out[name] = value
            }
        }
        return SanitizedHeaders(out, dropped)
    }

    /** True when a header value should be masked in lists and logs (auth, cookies, API keys, tokens, secrets). */
    public fun isSensitiveName(name: String): Boolean {
        val lower = name.trim().lowercase()
        val patterns = listOf("token", "secret", "key", "password")
        return lower in SENSITIVE_EXACT || patterns.any { it in lower }
    }
}

/** JSON codec for stored provider headers (preserves raw name/value text exactly). */
public object ProviderHeaderCodec {
    private const val FIELD_NAME = "name"
    private const val FIELD_VALUE = "value"

    /** Encodes headers as a JSON array, keeping every raw string unchanged. */
    public fun encode(headers: List<ProviderHeader>): String =
        buildJsonArray {
            for (header in headers) {
                add(
                    buildJsonObject {
                        put(FIELD_NAME, header.name)
                        put(FIELD_VALUE, header.value)
                    },
                )
            }
        }.toString()

    /** Decodes a stored JSON array into raw headers; malformed input yields an empty list. */
    public fun decode(raw: String?): List<ProviderHeader> {
        val array =
            try {
                raw?.let { Json.parseToJsonElement(it) as? JsonArray }
            } catch (_: IllegalArgumentException) {
                null
            }
        return array?.mapNotNull(::parseHeader).orEmpty()
    }

    private fun parseHeader(element: JsonElement): ProviderHeader? {
        val obj = element as? JsonObject ?: return null
        val name = obj.stringField(FIELD_NAME)
        val value = obj.stringField(FIELD_VALUE)
        return if (name != null && value != null) ProviderHeader(name, value) else null
    }

    private fun JsonObject.stringField(field: String): String? =
        (this[field] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}

/**
 * Stores custom provider headers per profile + provider (`oc.providerHeaders.v1.<profileId>.<providerId>`), keeping
 * the raw text for editing; restricted headers are filtered only when sending, so saving them never fails.
 */
public class ProviderHeaderStore(private val prefs: ProviderPrefs) {

    /** Returns the stored raw headers for [profileId] + [providerId]. */
    public fun load(profileId: String, providerId: String): List<ProviderHeader> =
        ProviderHeaderCodec.decode(prefs.string(key(profileId, providerId)))

    /** Saves raw headers (empty names are ignored; restricted names such as `Host` or `:method` are kept). */
    public suspend fun save(profileId: String, providerId: String, headers: List<ProviderHeader>): Outcome<Unit> {
        val kept = headers.filter { it.name.isNotEmpty() }
        val target = key(profileId, providerId)
        return if (kept.isEmpty()) {
            prefs.commit { remove(target) }
        } else {
            prefs.commit { putString(target, ProviderHeaderCodec.encode(kept)) }
        }
    }

    /** Returns the sanitized headers to send for [profileId] + [providerId], dropping restricted headers. */
    public fun sanitizedForSend(profileId: String, providerId: String): SanitizedHeaders {
        val raw = linkedMapOf<String, String>()
        for (header in load(profileId, providerId)) raw[header.name] = header.value
        return ProviderHeaderRules.sanitizeForSend(raw)
    }

    private fun key(profileId: String, providerId: String): String = "$PREFIX$profileId.$providerId"

    /** Pref key prefix. */
    public companion object {
        /** Pref key prefix `oc.providerHeaders.v1.<profileId>.<providerId>`. */
        public const val PREFIX: String = "oc.providerHeaders.v1."
    }
}
