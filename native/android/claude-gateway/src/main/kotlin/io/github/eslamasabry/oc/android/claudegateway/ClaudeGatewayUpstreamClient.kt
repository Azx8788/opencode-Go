package io.github.eslamasabry.oc.android.claudegateway

import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.model.ServerOrigin
import io.github.eslamasabry.oc.core.net.HttpClientFactory
import io.github.eslamasabry.oc.core.net.TransportSpec
import io.github.eslamasabry.oc.core.security.AddressRules
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayPaths
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayStream
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharsetDecoder
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.withContext

internal const val HTTP_SUCCESS_MIN = 200
internal const val HTTP_SUCCESS_MAX = 299
private const val MAX_UPSTREAM_BODY_BYTES = 8 * 1024 * 1024
private const val READ_CHUNK_BYTES = 16 * 1024
private const val DEFAULT_HTTPS_PORT = 443
private const val DEFAULT_HTTP_PORT = 80
private const val MAX_PORT = 65535
private const val MIN_PORT = 1
private const val CONNECT_TIMEOUT_MS = 8_000L
private const val READ_TIMEOUT_MS = 120_000L
private const val MIN_CHAR_BUFFER = 32
private const val CHAR_BUFFER_PADDING = 8

internal sealed interface UpstreamAnswer {
    /** An upstream HTTP response body (non-stream 2xx, or any non-2xx status that is sent as an error JSON). */
    data class Http(val status: Int, val body: String) : UpstreamAnswer

    /** A 2xx stream that was already translated and emitted through the callback. */
    data object Streamed : UpstreamAnswer

    /** The upstream could not be reached or timed out (never carries the upstream key or URL). */
    data class TransportError(val timedOut: Boolean) : UpstreamAnswer
}

internal class ClaudeGatewayUpstreamClient(
    private val http: HttpClientFactory,
    private val dispatchers: AppDispatchers,
    private val redact: (String) -> String,
    private val emit: suspend (String) -> Unit,
) {
    suspend fun send(
        config: ClaudeGatewayConfig,
        upstreamUrl: String,
        requestBody: String,
        modelName: String,
        stream: Boolean,
    ): UpstreamAnswer {
        val origin = originOf(upstreamUrl)
        if (origin == null) return UpstreamAnswer.TransportError(false)
        val spec = TransportSpec(
            origin = origin,
            hostClass = AddressRules.classify(origin.host),
            cleartextPermitted = origin.scheme == "http",
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS,
        )
        val client = http.create(spec)
        val headers = ClaudeGatewayPaths.upstreamHeaders(
            config.protocol,
            config.auth,
            config.apiKey,
            config.customHeaders,
            stream,
        )
        val redactText: (String) -> String = { text ->
            val cleaned = redact(text)
            if (config.apiKey.isEmpty()) cleaned else cleaned.replace(config.apiKey, "[redacted]")
        }
        val machine = if (stream) ClaudeGatewayStream(config.protocol, modelName, redactText) else null
        try {
            val outcome = client.exchangeAnswer(
                build = {
                    method = HttpMethod.Post
                    url(upstreamUrl)
                    for ((name, value) in headers) header(name, value)
                    setBody(requestBody)
                },
                read = { response ->
                    val status = response.status.value
                    if (status !in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX || machine == null) {
                        UpstreamAnswer.Http(status, readLimited(response))
                    } else {
                        pumpStream(response, machine)
                        UpstreamAnswer.Streamed
                    }
                },
            )
            return when (outcome) {
                is Outcome.Failed -> UpstreamAnswer.TransportError(outcome.failure is Failure.TimedOut)
                is Outcome.Ok -> outcome.value
            }
        } finally {
            client.close()
        }
    }

    private suspend fun pumpStream(response: HttpResponse, machine: ClaudeGatewayStream) {
        val channel = response.bodyAsChannel()
        val decoder = Utf8StreamDecoder()
        val buffer = ByteArray(READ_CHUNK_BYTES)
        withContext(dispatchers.io) {
            var done = false
            while (!done) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                when {
                    read < 0 -> {
                        emitAll(machine.feed(decoder.feed(ByteArray(0), 0, end = true)))
                        done = true
                    }
                    read > 0 -> emitAll(machine.feed(decoder.feed(buffer, read)))
                }
            }
            emitAll(machine.finish())
        }
    }

    private suspend fun emitAll(events: List<String>) {
        for (event in events) emit(event)
    }

    private suspend fun readLimited(response: HttpResponse): String = withContext(dispatchers.io) {
        val channel = response.bodyAsChannel()
        val buffer = ByteArray(READ_CHUNK_BYTES)
        val out = ByteArrayOutputStream()
        var total = 0
        while (total < MAX_UPSTREAM_BODY_BYTES) {
            val read = channel.readAvailable(buffer, 0, minOf(buffer.size, MAX_UPSTREAM_BODY_BYTES - total))
            if (read <= 0) break
            out.write(buffer, 0, read)
            total += read
        }
        out.toString(StandardCharsets.UTF_8.name())
    }

    private fun originOf(url: String): ServerOrigin? {
        val uri = try {
            URI(url)
        } catch (_: IllegalArgumentException) {
            null
        }
        val scheme = uri?.scheme?.lowercase()
        val host = uri?.host
        val port = when {
            uri == null -> null
            uri.port >= 0 -> uri.port
            scheme == "https" -> DEFAULT_HTTPS_PORT
            scheme == "http" -> DEFAULT_HTTP_PORT
            else -> -1
        }
        return when {
            scheme == null || host == null -> null
            port == null || port !in MIN_PORT..MAX_PORT -> null
            else -> ServerOrigin(scheme, host, port)
        }
    }
}

internal class Utf8StreamDecoder {
    private val decoder: CharsetDecoder =
        StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPLACE)
            .onUnmappableCharacter(CodingErrorAction.REPLACE)

    private var leftover = ByteArray(0)

    fun feed(bytes: ByteArray, length: Int, end: Boolean = false): String {
        val combined = leftover + bytes.copyOf(length)
        val input = ByteBuffer.wrap(combined)
        val estimated = (combined.size * decoder.maxCharsPerByte()).toInt() + CHAR_BUFFER_PADDING
        val out = CharBuffer.allocate(maxOf(MIN_CHAR_BUFFER, estimated))
        decoder.decode(input, out, end)
        leftover = if (end) ByteArray(0) else combined.copyOfRange(input.position(), combined.size)
        out.flip()
        return out.toString()
    }
}
