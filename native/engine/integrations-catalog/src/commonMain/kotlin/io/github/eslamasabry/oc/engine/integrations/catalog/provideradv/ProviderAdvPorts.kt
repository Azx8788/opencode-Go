package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.CertificateWhy
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

/** Preference port used by the provider advanced stores (bound to the Native KeyValueStore in the app graph). */
public interface ProviderPrefs {
    /** Returns the string value at [key], or null. */
    public fun string(key: String): String?

    /** Returns the string-list value at [key], or null. */
    public fun stringList(key: String): List<String>?

    /** Logical keys starting with [prefix]. */
    public fun keys(prefix: String): Set<String>

    /** Atomically commits one edit batch. */
    public suspend fun commit(edit: ProviderPrefsEdit.() -> Unit): Outcome<Unit>
}

/** One edit batch applied by [ProviderPrefs.commit]. */
public interface ProviderPrefsEdit {
    /** Writes a string value. */
    public fun putString(key: String, value: String)

    /** Writes a string-list value. */
    public fun putStringList(key: String, value: List<String>)

    /** Removes a key. */
    public fun remove(key: String)
}

/** Secure-store port for provider API keys and tokens (values never go to prefs, logs or failures). */
public interface ProviderSecrets {
    /** Reads a secret, or null when absent. */
    public suspend fun read(name: String): Outcome<String?>

    /** Writes a secret. */
    public suspend fun write(name: String, value: String): Outcome<Unit>

    /** Deletes a secret. */
    public suspend fun delete(name: String): Outcome<Unit>

    /** Secret names starting with [prefix]. */
    public suspend fun names(prefix: String): Outcome<Set<String>>
}

/** Why a provider HTTP call failed at the transport layer (classified by the adapter, no raw text). */
public enum class ProviderTransportKind {
    /** The call timed out. */
    Timeout,

    /** DNS, connection refused, reset, offline or another network error. */
    Network,

    /** TLS handshake, pin mismatch or certificate error. */
    Tls,

    /** The upstream answered with a 3xx redirect that is never followed. */
    Redirect,

    /** Any other transport error. */
    Other,
}

/** Transport failure thrown by [ProviderHttpTransport] adapters; the message is never shown to a person. */
public class ProviderTransportFailure(public val kind: ProviderTransportKind) : Exception(kind.name)

/**
 * One outbound provider request. Adapters must never follow 3xx redirects, must not log headers/body, and must
 * enforce [pinnedLeafSha256] fail-closed at the TLS layer when non-null.
 */
public data class ProviderHttpRequest(
    /** HTTP method (GET or POST). */
    public val method: String,
    /** Absolute request URL. */
    public val url: String,
    /** Request headers (never logged). */
    public val headers: Map<String, String> = emptyMap(),
    /** Optional request body. */
    public val body: String? = null,
    /** Timeout in milliseconds. */
    public val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    /** Lowercase hex SHA-256 of the pinned leaf certificate, or null for normal PKI. */
    public val pinnedLeafSha256: String? = null,
) {
    /** Never prints header values, query strings or bodies. */
    override fun toString(): String =
        "ProviderHttpRequest(method=$method, url=${maskUrlForLog(url)}, headers=${headers.keys.sorted()}, " +
            "timeoutMs=$timeoutMs, pinned=${pinnedLeafSha256 != null})"

    /** Default request timeout (20 seconds). */
    public companion object {
        public const val DEFAULT_TIMEOUT_MS: Long = 20_000L
    }
}

/** One upstream HTTP response, already read into a bounded string by the adapter. */
public data class ProviderHttpResponse(
    /** HTTP status code. */
    public val status: Int,
    /** Response body text (never logged raw). */
    public val body: String,
    /** Response headers. */
    public val headers: Map<String, String> = emptyMap(),
) {
    /** Prints only status and body length. */
    override fun toString(): String = "ProviderHttpResponse(status=$status, bytes=${body.length})"
}

/** Narrow HTTP transport port implemented by the app layer; throws only [ProviderTransportFailure]. */
public interface ProviderHttpTransport {
    /** Executes [request]; adapters never follow redirects and classify errors as [ProviderTransportFailure]. */
    public suspend fun execute(request: ProviderHttpRequest): ProviderHttpResponse
}

/** Removes query and fragment from [url] so logs and failures never carry `{{apiKey}}` values. */
public fun maskUrlForLog(url: String): String {
    val query = url.indexOf('?')
    val fragment = url.indexOf('#')
    val cut = listOf(query, fragment).filter { it >= 0 }.minOrNull() ?: url.length
    val base = url.substring(0, cut)
    return if (query >= 0 && (fragment < 0 || query < fragment)) "$base?…" else base
}

/** Returns a display mask for a provider key: `sk-…1234` or `…1234`, never more than the last four characters. */
public fun maskProviderKey(raw: String): String {
    val key = raw.trim()
    return when {
        key.isEmpty() -> ""
        key.length <= MIN_MASK_TAIL -> "…"
        key.startsWith("sk-") -> "sk-…${key.takeLast(MIN_MASK_TAIL)}"
        else -> "…${key.takeLast(MIN_MASK_TAIL)}"
    }
}

/** Removes every whitespace character from a pasted key (legacy `normalizeProviderKey`). */
public fun normalizeProviderKey(raw: String): String = raw.filterNot { it.isWhitespace() }

/**
 * Runs [block] under an optional timeout. A timeout becomes [Outcome.Failed] with [Failure.TimedOut]; other
 * cancellations are rethrown; transport failures become [Failure.Network]/[Failure.Certificate]/[Failure.TimedOut].
 */
public suspend fun <T> providerAttempt(
    timeoutMs: Long?,
    block: suspend () -> T,
): Outcome<T> =
    try {
        Outcome.Ok(if (timeoutMs != null) withTimeout(timeoutMs) { block() } else block())
    } catch (_: TimeoutCancellationException) {
        Outcome.Failed(Failure.TimedOut())
    } catch (e: CancellationException) {
        throw e
    } catch (e: ProviderTransportFailure) {
        Outcome.Failed(failureForTransport(e.kind))
    }

/** Maps a transport failure kind to the core [Failure] type without carrying raw upstream text. */
public fun failureForTransport(kind: ProviderTransportKind): Failure =
    when (kind) {
        ProviderTransportKind.Timeout -> Failure.TimedOut()
        ProviderTransportKind.Tls -> Failure.Certificate(CertificateWhy.Untrusted)
        ProviderTransportKind.Network -> Failure.Network()
        ProviderTransportKind.Redirect -> Failure.Rejected(status = null)
        ProviderTransportKind.Other -> Failure.Network()
    }

private const val MIN_MASK_TAIL = 4
