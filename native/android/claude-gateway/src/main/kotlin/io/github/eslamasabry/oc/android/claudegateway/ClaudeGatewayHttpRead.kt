package io.github.eslamasabry.oc.android.claudegateway

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets

internal const val MAX_HEADER_BYTES = 32 * 1024
internal const val MAX_REQUEST_BODY_BYTES = 16 * 1024 * 1024
private const val MAX_CHUNK_LINE = 128
private const val MAX_TRAILER_LINES = 64
private const val CRLF_BLOCK_TAIL = 4
private const val LF_BLOCK_TAIL = 2
private const val HEX_RADIX = 16
private const val ASCII_CR = 13
private const val ASCII_LF = 10

internal fun readHttpRequest(input: InputStream): ParsedHttpRequest? {
    val rawHeaders = readHeaderBlock(input)
    val lines = rawHeaders?.split("\r\n", "\n")
    val requestLine = lines?.firstOrNull()?.trim()?.split(' ')
    val headers = if (lines != null) parseHeaderLines(lines.drop(1)) else null
    val method = requestLine?.getOrNull(0)
    val target = requestLine?.getOrNull(1)
    val body = if (headers != null && requestLine != null && requestLine.size >= LF_BLOCK_TAIL) {
        readRequestBody(input, headers)
    } else {
        null
    }
    return when {
        method == null || target == null -> null
        headers == null || body == null -> null
        else -> ParsedHttpRequest(method.uppercase(), target.substringBefore('?'), headers, body)
    }
}

private fun readHeaderBlock(input: InputStream): String? {
    val buffer = ByteArrayOutputStream()
    var complete = false
    while (buffer.size() <= MAX_HEADER_BYTES && !complete) {
        val b = input.read()
        if (b < 0) {
            complete = false
            buffer.reset()
            break
        }
        buffer.write(b)
        complete = isHeaderEnd(buffer.toByteArray())
    }
    val bytes = if (buffer.size() <= MAX_HEADER_BYTES) buffer.toByteArray() else ByteArray(0)
    return if (complete && bytes.isNotEmpty()) String(bytes, StandardCharsets.ISO_8859_1) else null
}

private fun isHeaderEnd(bytes: ByteArray): Boolean {
    val tail = String(
        bytes.copyOfRange(maxOf(0, bytes.size - CRLF_BLOCK_TAIL), bytes.size),
        StandardCharsets.ISO_8859_1,
    )
    return tail.endsWith("\r\n\r\n") || tail.endsWith("\n\n")
}

private fun parseHeaderLines(lines: List<String>): Map<String, String> {
    val headers = linkedMapOf<String, String>()
    for (line in lines) {
        val colon = line.indexOf(':')
        if (colon > 0) {
            val name = line.substring(0, colon).trim().lowercase()
            val value = line.substring(colon + 1).trim()
            headers[name] = if (headers.containsKey(name)) "${headers[name]}, $value" else value
        }
    }
    return headers
}

private fun readRequestBody(input: InputStream, headers: Map<String, String>): ByteArray? {
    val transferEncoding = headers["transfer-encoding"]?.lowercase().orEmpty()
    val contentLength = headers["content-length"]?.toLongOrNull() ?: 0L
    return when {
        "chunked" in transferEncoding -> readChunkedBody(input)
        contentLength in 0L..MAX_REQUEST_BODY_BYTES.toLong() -> readExact(input, contentLength.toInt())
        else -> null
    }
}

private fun readChunkedBody(input: InputStream): ByteArray? {
    val out = ByteArrayOutputStream()
    var failed = false
    var done = false
    while (!done && !failed) {
        val size = readLineAscii(input)?.substringBefore(';')?.trim()?.toLongOrNull(HEX_RADIX)
        when {
            size == null || size < 0L -> failed = true
            size == 0L -> {
                done = skipTrailers(input)
                failed = !done
            }
            out.size() + size > MAX_REQUEST_BODY_BYTES -> failed = true
            else -> {
                val chunk = readExact(input, size.toInt())
                val cr = chunk?.let { input.read() }
                val lf = cr?.let { input.read() }
                if (chunk != null && cr == ASCII_CR && lf == ASCII_LF) out.write(chunk) else failed = true
            }
        }
    }
    return if (failed) null else out.toByteArray()
}

private fun skipTrailers(input: InputStream): Boolean {
    var line: String? = ""
    var count = 0
    while (line != "" && line != null && count < MAX_TRAILER_LINES) {
        line = readLineAscii(input)
        count++
    }
    return line == ""
}

private fun readLineAscii(input: InputStream): String? {
    val out = ByteArrayOutputStream()
    var result: String? = null
    var done = false
    while (!done) {
        val b = input.read()
        when {
            b < 0 || out.size() > MAX_CHUNK_LINE -> done = true
            b == ASCII_LF -> {
                result = String(out.toByteArray(), StandardCharsets.ISO_8859_1).trimEnd('\r')
                done = true
            }
            else -> out.write(b)
        }
    }
    return result
}

private fun readExact(input: InputStream, length: Int): ByteArray? {
    val bytes = ByteArray(length)
    var offset = 0
    var ok = true
    while (offset < length && ok) {
        val n = input.read(bytes, offset, length - offset)
        if (n < 0) ok = false else offset += n
    }
    return if (ok) bytes else null
}

