package io.github.eslamasabry.oc.engine.agents.claude.gateway

/** Upstream protocol a Claude gateway forwards to (decided by the selected provider). */
public enum class ClaudeUpstreamProtocol {
    /** OpenAI Chat Completions (`/chat/completions`). */
    ChatCompletions,

    /** OpenAI Responses (`/responses`). */
    Responses,

    /** Native Anthropic Messages (`/v1/messages`), forwarded without translation. */
    AnthropicMessages,
}

/** Credential header shape used for native Anthropic upstreams (legacy `ClaudeGatewayAuth`). */
public enum class ClaudeGatewayAuth {
    /** `Authorization: Bearer <key>`. */
    Bearer,

    /** `x-api-key: <key>`. */
    ApiKey,
}

/**
 * Base-address normalization and upstream URL construction, ported from legacy `ClaudeGatewayAddresses`.
 * Claude Code appends `/v1/messages` to `ANTHROPIC_BASE_URL`, so [anthropicDirectBase] strips a trailing `/v1`.
 */
public object ClaudeGatewayPaths {
    private const val SCHEME_SEPARATOR = "://"
    private const val DEFAULT_HTTPS = "https://"
    private const val MAX_URL_LENGTH = 2048
    private const val SLASH = '/'
    private val CONTROL_CHARS = Regex("[\\u0000-\\u0020\\u007f]")
    private val ENDPOINT_TAILS =
        listOf("/chat/completions", "/responses", "/messages", "/completions")
    private const val ANTHROPIC_VERSION = "2023-06-01"

    /**
     * Normalizes [raw] to `scheme://host[:port][/path]`: adds `https://` when no scheme is given, rejects user
     * info, query strings, fragments, whitespace and control characters, and strips copied endpoint tails and
     * trailing slashes. Returns null when the address is invalid.
     */
    public fun normalizeBase(raw: String): String? {
        val trimmed = raw.trim()
        val withScheme = if (SCHEME_SEPARATOR in trimmed) trimmed else DEFAULT_HTTPS + trimmed
        val schemeEnd = withScheme.indexOf(SCHEME_SEPARATOR)
        val scheme = withScheme.substring(0, schemeEnd).lowercase()
        val rest = withScheme.substring(schemeEnd + SCHEME_SEPARATOR.length)
        val authorityEnd = rest.indexOfAny(charArrayOf('/', '?', '#')).let { if (it < 0) rest.length else it }
        val authority = rest.substring(0, authorityEnd)
        val path = rest.substring(authorityEnd)
        val valid =
            (scheme == "http" || scheme == "https") && authority.isNotEmpty() && '@' !in authority &&
                withScheme.length <= MAX_URL_LENGTH && !CONTROL_CHARS.containsMatchIn(withScheme) &&
                '?' !in path && '#' !in path
        return if (valid) scheme + SCHEME_SEPARATOR + authority.lowercase() + cleanPath(path) else null
    }

    /** Base URL to hand to Claude Code for a native Anthropic provider: trailing `/v1` removed. */
    public fun anthropicDirectBase(baseUrl: String): String? =
        normalizeBase(baseUrl)?.removeSuffix("/v1")?.trimEnd(SLASH)

    /**
     * Upstream URL for [protocol] against [baseUrl], preserving any path prefix (`/api/v1` stays `/api/v1`).
     * Chat and Responses append their endpoint to the normalized base; Anthropic forwards to `/v1/messages`.
     */
    public fun upstreamUrl(baseUrl: String, protocol: ClaudeUpstreamProtocol): String? {
        val normalized = normalizeBase(baseUrl)
        return when {
            normalized == null -> null
            protocol == ClaudeUpstreamProtocol.AnthropicMessages ->
                anthropicDirectBase(normalized)?.let { "$it/v1/messages" }
            protocol == ClaudeUpstreamProtocol.Responses -> normalized + "/responses"
            else -> normalized + "/chat/completions"
        }
    }

    /**
     * Upstream headers for [protocol] and [auth], including sanitized custom headers
     * (last wins case-insensitively).
     */
    public fun upstreamHeaders(
        protocol: ClaudeUpstreamProtocol,
        auth: ClaudeGatewayAuth,
        apiKey: String,
        customHeaders: Map<String, String>,
        stream: Boolean,
    ): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        for ((name, value) in sanitizeHeaders(customHeaders)) headers[name] = value
        headers["content-type"] = "application/json"
        headers["accept"] = if (stream) "text/event-stream" else "application/json"
        if (protocol == ClaudeUpstreamProtocol.AnthropicMessages) {
            headers["anthropic-version"] = ANTHROPIC_VERSION
            if (auth == ClaudeGatewayAuth.Bearer) headers["authorization"] = "Bearer $apiKey"
            else headers["x-api-key"] = apiKey
        } else {
            headers["authorization"] = "Bearer $apiKey"
        }
        return headers
    }

    /** Drops restricted, pseudo and malformed custom headers before sending them upstream. */
    public fun sanitizeHeaders(configured: Map<String, String>): Map<String, String> {
        val out = linkedMapOf<String, String>()
        for ((rawName, rawValue) in configured) {
            val name = rawName.trim()
            val value = rawValue.trim()
            val safe =
                name.isNotEmpty() && !name.startsWith(":") && HEADER_NAME.matches(name) &&
                    HEADER_VALUE.matches(value) && name.lowercase() !in RESTRICTED
            if (safe) {
                val existing = out.keys.firstOrNull { it.equals(name, ignoreCase = true) }
                if (existing != null) out.remove(existing)
                out[name] = value
            }
        }
        return out
    }

    private fun cleanPath(path: String): String {
        var current = path
        var changed = true
        while (changed && current != "/") {
            changed = false
            while (current.endsWith(SLASH)) {
                current = current.dropLast(1)
                changed = true
            }
            val tail = ENDPOINT_TAILS.firstOrNull { current.lowercase().endsWith(it) }
            if (tail != null) {
                current = current.dropLast(tail.length)
                changed = true
            }
        }
        return current
    }

    private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")
    private val HEADER_VALUE = Regex("^[\\u0020-\\u007E\\u00A0-\\u00FF]*$")
    private val RESTRICTED =
        setOf(
            "host", "content-length", "connection", "transfer-encoding", "keep-alive",
            "upgrade", "proxy-connection", "te", "trailer", "http2-settings",
        )
}
