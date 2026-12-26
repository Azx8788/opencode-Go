package io.github.eslamasabry.oc.android.claudegateway

internal data class ParsedHttpRequest(
    val method: String,
    val path: String,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    override fun equals(other: Any?): Boolean =
        other is ParsedHttpRequest && method == other.method && path == other.path &&
            headers == other.headers && body.contentEquals(other.body)

    override fun hashCode(): Int {
        var result = method.hashCode()
        result = 31 * result + path.hashCode()
        result = 31 * result + headers.hashCode()
        result = 31 * result + body.contentHashCode()
        return result
    }
}
