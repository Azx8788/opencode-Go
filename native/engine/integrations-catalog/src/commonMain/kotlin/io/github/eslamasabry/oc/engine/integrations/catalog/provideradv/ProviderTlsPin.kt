package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.failed
import io.github.eslamasabry.oc.core.common.ok
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlin.time.Clock

/** Canonical provider origins and certificate fingerprints (legacy `provider_tls.dart` / `server_trust.dart`). */
public object ProviderOrigins {
    private const val HEX_RADIX = 16
    private const val BYTE_MASK = 0xFF
    private const val SHA256_BYTES = 32
    private const val DEFAULT_HTTPS_PORT = 443
    private const val DEFAULT_HTTP_PORT = 80
    private const val MAX_PORT = 65_535
    private const val MAX_PORT_DIGITS = 5
    private const val SCHEME_SEPARATOR_LENGTH = 3
    private val FINGERPRINT_HEX = Regex("^[0-9a-f]{64}$")
    private val INVALID_HOST_CHARS = Regex("[\\s\\u0000-\\u001f\\u007f]")
    private val AUTHORITY_END_CHARS = charArrayOf('/', '?', '#')

    /**
     * The canonical `scheme://host:port` of an http(s) URL, or null when the URL is invalid, has user info or a
     * non-http(s) scheme. Host is lower-cased, default ports are explicit, IPv6 hosts stay bracketed.
     */
    public fun originOf(url: String): String? {
        val trimmed = url.trim()
        val schemeEnd = trimmed.indexOf("://")
        val scheme = if (schemeEnd > 0) trimmed.substring(0, schemeEnd).lowercase() else ""
        if (scheme != "http" && scheme != "https") return null
        val rest = trimmed.substring(schemeEnd + SCHEME_SEPARATOR_LENGTH)
        val authorityEnd = rest.indexOfAny(AUTHORITY_END_CHARS).let { if (it < 0) rest.length else it }
        val parts = parseAuthority(rest.substring(0, authorityEnd))
        val port = parts?.let { portOf(it.second, scheme) }
        return if (parts != null && port != null && validHost(parts.first)) {
            val lowerHost = parts.first.lowercase()
            val bracketed = if (':' in lowerHost) "[$lowerHost]" else lowerHost
            "$scheme://$bracketed:$port"
        } else {
            null
        }
    }

    /** Normalizes a SHA-256 fingerprint (colons/whitespace removed, lower-cased) or returns null when malformed. */
    public fun normalizeFingerprint(raw: String): String? {
        val normalized = raw.filterNot { it == ':' || it.isWhitespace() }.lowercase()
        return normalized.takeIf { FINGERPRINT_HEX.matches(it) }
    }

    /** Formats a normalized 64-hex fingerprint as upper-case colon-separated pairs for display, or "" when invalid. */
    public fun colonHex(hex: String): String {
        val normalized = normalizeFingerprint(hex) ?: return ""
        return normalized.chunked(2).joinToString(":") { it.uppercase() }
    }

    /** Decodes a normalized 64-hex SHA-256 fingerprint into 32 bytes, or null when malformed. */
    public fun hexToBytes(hex: String): ByteArray? {
        val normalized = normalizeFingerprint(hex) ?: return null
        return ByteArray(SHA256_BYTES) { index ->
            normalized.substring(index * 2, index * 2 + 2).toInt(HEX_RADIX).toByte()
        }
    }

    /** Encodes raw bytes as lower-case hex. */
    public fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { (it.toInt() and BYTE_MASK).toString(HEX_RADIX).padStart(2, '0') }

    /** Number of bytes in a SHA-256 fingerprint. */
    public const val FINGERPRINT_BYTES: Int = SHA256_BYTES

    private fun parseAuthority(authority: String): Pair<String, String?>? {
        if (authority.isEmpty() || '@' in authority) return null
        return if (authority.startsWith("[")) {
            val close = authority.indexOf(']')
            val after = if (close > 0) authority.substring(close + 1) else ""
            when {
                close <= 1 -> null
                after.isEmpty() -> authority.substring(1, close) to null
                after.startsWith(":") -> authority.substring(1, close) to after.substring(1)
                else -> null
            }
        } else {
            val colon = authority.lastIndexOf(':')
            val multipleColons = colon >= 0 && authority.indexOf(':') != colon
            when {
                multipleColons -> null
                colon >= 0 -> authority.substring(0, colon) to authority.substring(colon + 1)
                else -> authority to null
            }
        }
    }

    private fun portOf(portText: String?, scheme: String): Int? {
        val default = if (scheme == "https") DEFAULT_HTTPS_PORT else DEFAULT_HTTP_PORT
        return when {
            portText.isNullOrEmpty() -> default
            portText.length <= MAX_PORT_DIGITS && portText.all { it.isDigit() } ->
                portText.toInt().takeIf { it in 1..MAX_PORT }
            else -> null
        }
    }

    private fun validHost(host: String): Boolean = host.isNotEmpty() && !INVALID_HOST_CHARS.containsMatchIn(host)
}

/** One user-confirmed certificate pin for a profile + canonical origin (leaf certificate DER SHA-256). */
public data class ProviderTlsPin(
    /** Profile that owns the pin. */
    public val profileId: String,
    /** Canonical `scheme://host:port`. */
    public val origin: String,
    /** Lower-case 64-hex SHA-256 of the leaf certificate DER bytes. */
    public val fingerprintSha256: String,
    /** Confirmation timestamp in epoch milliseconds. */
    public val confirmedAtMs: Long,
)

/** Why a pin could not be stored. */
public enum class TlsPinProblem {
    /** The address did not yield a canonical http(s) origin. */
    InvalidOrigin,

    /** The fingerprint was not 64 hex characters (colons allowed). */
    InvalidFingerprint,

    /** The person did not confirm the fingerprint, so nothing was stored. */
    NotConfirmed,
}

/** Result of evaluating a presented certificate against the stored pin for a profile + origin. */
public sealed interface TlsPinDecision {
    /** No pin is stored for this origin: normal PKI applies. */
    public data object AllowUnpinned : TlsPinDecision

    /** A pin is stored and the presented leaf matches it (and is inside its validity window). */
    public data class AllowPinned(public val pin: ProviderTlsPin) : TlsPinDecision

    /** A pin is stored and the presented leaf does not match or is invalid: fail closed, never auto-accept. */
    public data class RejectMismatch(
        /** Canonical origin the pin belongs to. */
        public val origin: String,
        /** Fingerprint the user confirmed earlier. */
        public val expected: String,
        /** Fingerprint presented now (normalized), or null when unreadable. */
        public val presented: String?,
    ) : TlsPinDecision
}

/**
 * Stores user-confirmed TLS pins per profile + origin in prefs (`oc.providerTlsPin.v1.<profileId>`), with the
 * fail-closed decision rule. Pins only change through [confirmPin] with `userConfirmed = true`; a changed
 * certificate is rejected and never silently replaces the stored pin.
 */
public class ProviderTlsPinStore(private val prefs: ProviderPrefs, private val clock: Clock) {

    /** Returns all stored pins of [profileId], keyed by canonical origin. */
    public fun pins(profileId: String): Map<String, ProviderTlsPin> {
        val root = prefs.string(key(profileId))?.let(::parseTlsPinRoot) ?: return emptyMap()
        return root.mapNotNull { (origin, value) -> parseTlsPinEntry(profileId, origin, value) }.toMap()
    }

    /** Returns the stored pin for [baseUrlOrOrigin], or null. */
    public fun pinFor(profileId: String, baseUrlOrOrigin: String): ProviderTlsPin? =
        ProviderOrigins.originOf(baseUrlOrOrigin)?.let { pins(profileId)[it] }

    /** Returns the stored pin hex to hand to the TLS client, or null when unpinned. */
    public fun pinnedLeafHexFor(profileId: String, baseUrlOrOrigin: String): String? =
        pinFor(profileId, baseUrlOrOrigin)?.fingerprintSha256

    /**
     * Stores a pin only after explicit user confirmation (`userConfirmed == true`). Refuses invalid origins,
     * invalid fingerprints and unconfirmed calls without writing anything.
     */
    public suspend fun confirmPin(
        profileId: String,
        baseUrlOrOrigin: String,
        rawFingerprint: String,
        userConfirmed: Boolean,
    ): Outcome<ProviderTlsPin> {
        val origin = ProviderOrigins.originOf(baseUrlOrOrigin)
        val fingerprint = ProviderOrigins.normalizeFingerprint(rawFingerprint)
        val problem =
            when {
                !userConfirmed -> TlsPinProblem.NotConfirmed
                origin == null -> TlsPinProblem.InvalidOrigin
                fingerprint == null -> TlsPinProblem.InvalidFingerprint
                else -> null
            }
        if (problem != null || origin == null || fingerprint == null) {
            return Failure.StorageRefused().failed()
        }
        val now = clock.now().toEpochMilliseconds()
        val current = pins(profileId).toMutableMap()
        current[origin] = ProviderTlsPin(profileId, origin, fingerprint, now)
        val encoded = encode(current)
        return when (val commit = prefs.commit { putString(key(profileId), encoded) }) {
            is Outcome.Failed -> commit
            is Outcome.Ok -> current.getValue(origin).ok()
        }
    }

    /** Removes the pin for [baseUrlOrOrigin] (explicit user action to trust normal PKI again). */
    public suspend fun removePin(profileId: String, baseUrlOrOrigin: String): Outcome<Unit> {
        val origin = ProviderOrigins.originOf(baseUrlOrOrigin) ?: return Failure.StorageRefused().failed()
        val current = pins(profileId).toMutableMap()
        val removed = current.remove(origin) != null
        return when {
            !removed -> Unit.ok()
            current.isEmpty() -> prefs.commit { remove(key(profileId)) }
            else -> prefs.commit { putString(key(profileId), encode(current)) }
        }
    }

    /** Deletes every pin of [profileId] (profile deletion cleanup). */
    public suspend fun clearProfile(profileId: String): Outcome<Unit> = prefs.commit { remove(key(profileId)) }

    /**
     * Evaluates a presented leaf certificate for [baseUrlOrOrigin]. Unpinned origins allow normal PKI; a stored
     * pin allows only the exact fingerprint on a valid certificate and fails closed on any mismatch.
     */
    public fun evaluate(
        profileId: String,
        baseUrlOrOrigin: String,
        presentedDerSha256Hex: String?,
        validityOk: Boolean = true,
    ): TlsPinDecision {
        val origin = ProviderOrigins.originOf(baseUrlOrOrigin)
        val pin = origin?.let { pins(profileId)[it] }
        val presented = presentedDerSha256Hex?.let(ProviderOrigins::normalizeFingerprint)
        return when {
            origin == null || pin == null -> TlsPinDecision.AllowUnpinned
            validityOk && presented == pin.fingerprintSha256 -> TlsPinDecision.AllowPinned(pin)
            else -> TlsPinDecision.RejectMismatch(origin, pin.fingerprintSha256, presented)
        }
    }

    private fun encode(pins: Map<String, ProviderTlsPin>): String =
        buildJsonObject {
            for ((origin, pin) in pins.toSortedMap()) {
                putJsonObject(origin) {
                    put(FIELD_FINGERPRINT, pin.fingerprintSha256)
                    put(FIELD_CONFIRMED_AT, pin.confirmedAtMs)
                }
            }
        }.toString()

    private fun key(profileId: String): String = PREFIX + profileId

    /** Storage key prefix and field names. */
    public companion object {
        /** Pref key prefix `oc.providerTlsPin.v1.<profileId>`. */
        public const val PREFIX: String = "oc.providerTlsPin.v1."
        internal const val FIELD_FINGERPRINT: String = "fingerprint"
        internal const val FIELD_CONFIRMED_AT: String = "confirmedAt"
    }
}

private fun parseTlsPinRoot(raw: String): JsonObject? =
    try {
        Json.parseToJsonElement(raw) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    }

private fun parseTlsPinEntry(profileId: String, origin: String, value: JsonElement): Pair<String, ProviderTlsPin>? {
    val obj = value as? JsonObject
    val fingerprint =
        obj?.get(ProviderTlsPinStore.FIELD_FINGERPRINT)
            ?.let { (it as? JsonPrimitive)?.contentOrNull }
            ?.let(ProviderOrigins::normalizeFingerprint)
    return if (obj != null && fingerprint != null && ProviderOrigins.originOf(origin) == origin) {
        val confirmedAt =
            (obj[ProviderTlsPinStore.FIELD_CONFIRMED_AT] as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: 0L
        origin to ProviderTlsPin(profileId, origin, fingerprint, confirmedAt)
    } else {
        null
    }
}
