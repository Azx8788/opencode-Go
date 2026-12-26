package io.github.eslamasabry.oc.android.claudegateway

import io.github.eslamasabry.oc.core.security.AddressRules
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

private const val HTTP_OK = 200
private const val HTTP_BAD_REQUEST = 400
private const val HTTP_UNAUTHORIZED = 401
private const val HTTP_FORBIDDEN = 403
private const val HTTP_NOT_FOUND = 404
private const val HTTP_METHOD_NOT_ALLOWED = 405
private const val HTTP_PAYLOAD_TOO_LARGE = 413
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val HTTP_INTERNAL_ERROR = 500
private const val HTTP_BAD_GATEWAY = 502
private const val HTTP_SERVICE_UNAVAILABLE = 503
private const val HTTP_GATEWAY_TIMEOUT = 504
private const val BEARER_PREFIX = "Bearer "
private const val HEX_RADIX = 16

internal fun writeHttpResponse(
    out: OutputStream,
    status: Int,
    body: ByteArray,
    contentType: String = "application/json; charset=utf-8",
) {
    val head = buildString {
        append("HTTP/1.1 $status ${httpReason(status)}\r\n")
        append("Content-Type: $contentType\r\n")
        append("Content-Length: ${body.size}\r\n")
        append("Cache-Control: no-store\r\n")
        append("Connection: close\r\n\r\n")
    }
    out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
    out.write(body)
    out.flush()
}

internal fun writeSseHeader(out: OutputStream) {
    val head = buildString {
        append("HTTP/1.1 $HTTP_OK OK\r\n")
        append("Content-Type: text/event-stream; charset=utf-8\r\n")
        append("Cache-Control: no-cache\r\n")
        append("Connection: close\r\n")
        append("Transfer-Encoding: chunked\r\n\r\n")
    }
    out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
    out.flush()
}

internal fun writeSseChunk(out: OutputStream, chunk: String) {
    val bytes = chunk.toByteArray(StandardCharsets.UTF_8)
    if (bytes.isNotEmpty()) {
        out.write("${bytes.size.toString(HEX_RADIX)}\r\n".toByteArray(StandardCharsets.ISO_8859_1))
        out.write(bytes)
        out.write("\r\n".toByteArray(StandardCharsets.ISO_8859_1))
    }
}

internal fun finishSse(out: OutputStream) {
    out.write("0\r\n\r\n".toByteArray(StandardCharsets.ISO_8859_1))
    out.flush()
}

internal fun isAuthorizedRequest(headers: Map<String, String>, expectedToken: String): Boolean {
    val authorization = headers["authorization"]
    val bearer = authorization
        ?.takeIf { it.length > BEARER_PREFIX.length && it.startsWith(BEARER_PREFIX, ignoreCase = true) }
        ?.substring(BEARER_PREFIX.length)
    val candidate = if (expectedToken.isNotEmpty()) bearer ?: headers["x-api-key"] else null
    return candidate != null &&
        MessageDigest.isEqual(
            expectedToken.toByteArray(StandardCharsets.UTF_8),
            candidate.toByteArray(StandardCharsets.UTF_8),
        )
}

internal fun isLoopbackHostHeader(header: String?): Boolean {
    val host = header?.trim()?.lowercase()
    val bare = host?.let {
        if (it.startsWith("[")) it.substringAfter('[').substringBefore(']') else it.substringBefore(':')
    }.orEmpty()
    return bare.isNotEmpty() && AddressRules.isLoopback(bare)
}

private fun httpReason(status: Int): String =
    when (status) {
        HTTP_OK -> "OK"
        HTTP_BAD_REQUEST -> "Bad Request"
        HTTP_UNAUTHORIZED -> "Unauthorized"
        HTTP_FORBIDDEN -> "Forbidden"
        HTTP_NOT_FOUND -> "Not Found"
        HTTP_METHOD_NOT_ALLOWED -> "Method Not Allowed"
        HTTP_PAYLOAD_TOO_LARGE -> "Payload Too Large"
        HTTP_TOO_MANY_REQUESTS -> "Too Many Requests"
        HTTP_INTERNAL_ERROR -> "Internal Server Error"
        HTTP_BAD_GATEWAY -> "Bad Gateway"
        HTTP_SERVICE_UNAVAILABLE -> "Service Unavailable"
        HTTP_GATEWAY_TIMEOUT -> "Gateway Timeout"
        else -> "Status"
    }
