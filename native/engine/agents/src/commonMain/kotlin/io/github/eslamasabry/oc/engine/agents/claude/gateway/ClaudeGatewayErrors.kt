package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/** Anthropic-shaped error mapping with secret redaction (upstream keys never appear in messages). */
public object ClaudeGatewayErrors {
    private const val MAX_MESSAGE_LENGTH = 300
    private const val HTTP_UNAUTHORIZED = 401
    private const val HTTP_FORBIDDEN = 403
    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_TOO_MANY_REQUESTS = 429
    private const val HTTP_SERVER_ERROR_MIN = 500
    private const val HTTP_SERVER_ERROR_MAX = 599

    /** Anthropic error type for an upstream HTTP status. */
    public fun typeForStatus(status: Int): String =
        when (status) {
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> "authentication_error"
            HTTP_NOT_FOUND -> "not_found_error"
            HTTP_TOO_MANY_REQUESTS -> "rate_limit_error"
            in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> "api_error"
            else -> "invalid_request_error"
        }

    /**
     * Builds a secret-free error message for an upstream [status] and [body]. JSON error bodies contribute their
     * `error.message` / `message` / `detail` field after [redact] and literal secret replacement; non-JSON bodies
     * (for example HTML error pages) contribute nothing but the status-based sentence.
     */
    public fun messageForStatus(
        status: Int,
        body: String,
        secrets: List<String>,
        redact: (String) -> String,
    ): String {
        val base =
            when (status) {
                HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> "Upstream rejected the credential."
                HTTP_NOT_FOUND -> "Upstream endpoint not found."
                HTTP_TOO_MANY_REQUESTS -> "Upstream rate limit reached."
                in HTTP_SERVER_ERROR_MIN..HTTP_SERVER_ERROR_MAX -> "Upstream server error."
                else -> "Upstream rejected the request."
            }
        val detail = extractDetail(body)?.let { redactAndTrim(it, secrets, redact) }
        return if (detail.isNullOrEmpty()) base else "$base $detail"
    }

    /** Anthropic error body `{"type":"error","error":{"type":...,"message":...}}`. */
    public fun httpErrorJson(type: String, message: String): JsonObject =
        buildJsonObject {
            put("type", "error")
            putJsonObject("error") {
                put("type", type)
                put("message", message)
            }
        }

    /** Anthropic SSE error event string. */
    public fun streamErrorEvent(type: String, message: String): String =
        "event: error\ndata: ${httpErrorJson(type, message)}\n\n"

    /** Applies literal secret replacement, [redact], whitespace collapse and a length cap. */
    public fun redactAndTrim(text: String, secrets: List<String>, redact: (String) -> String): String {
        var out = text
        for (secret in secrets) {
            if (secret.isNotEmpty()) out = out.replace(secret, "[redacted]")
        }
        out = redact(out).replace(Regex("\\s+"), " ").trim()
        return if (out.length <= MAX_MESSAGE_LENGTH) out else out.take(MAX_MESSAGE_LENGTH) + "…"
    }

    private fun extractDetail(body: String): String? {
        val trimmed = body.trim()
        val root = if (trimmed.startsWith("{")) ClaudeJson.parseObject(trimmed) else null
        val error = root?.get("error") as? JsonObject
        val candidates =
            listOf(
                ClaudeJson.string(error, "message"),
                ClaudeJson.string(root, "message"),
                ClaudeJson.string(root, "detail"),
            )
        return candidates.firstOrNull { !it.isNullOrBlank() }
    }
}
