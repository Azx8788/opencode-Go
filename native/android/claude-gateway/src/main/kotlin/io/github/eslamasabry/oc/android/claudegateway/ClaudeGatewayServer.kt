package io.github.eslamasabry.oc.android.claudegateway

import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.FeatureId
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.net.HttpClientFactory
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayAuth
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayEndpoint
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayErrors
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayPaths
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeJson
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeModelRules
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeToOpenAiChat
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeToOpenAiResponses
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.net.BindException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.CopyOnWriteArraySet
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject

/** Upstream OpenAI provider settings for one running loopback Claude gateway. */
public data class ClaudeGatewayConfig(
    /** Provider base URL (may carry a path prefix such as `/v1` or `/api/v1`). */
    public val baseUrl: String,
    /** Upstream wire protocol (`ChatCompletions` or `Responses`). */
    public val protocol: ClaudeUpstreamProtocol,
    /** Header shape for upstream credentials (`Bearer` or `x-api-key`). */
    public val auth: ClaudeGatewayAuth = ClaudeGatewayAuth.Bearer,
    /** Real upstream API key; only ever sent to the upstream origin and never returned locally. */
    public val apiKey: String,
    /** Optional model override for the upstream. */
    public val model: String? = null,
    /** Optional custom upstream headers (sanitized before sending). */
    public val customHeaders: Map<String, String> = emptyMap(),
)

/**
 * Loopback-only HTTP server (`127.0.0.1`) translating Claude Code's Anthropic `/v1/messages` calls to OpenAI Chat
 * Completions or Responses. Requires the per-profile random local gateway token (`Authorization: Bearer` or
 * `x-api-key`) and a loopback `Host` header, never follows upstream redirects and redacts upstream credentials from
 * every error body before returning to Claude Code.
 */
public class ClaudeGatewayServer(
    private val config: ClaudeGatewayConfig,
    private val token: String,
    private val http: HttpClientFactory,
    private val dispatchers: AppDispatchers,
    private val redact: (String) -> String = { it },
    private val preferredPort: Int = DEFAULT_PORT,
) {
    private val running = AtomicBoolean(false)
    private val activeSockets = CopyOnWriteArraySet<Socket>()
    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null

    /** True while the loopback socket is bound and accepting requests. */
    public val isRunning: Boolean get() = running.get()

    /** The actual listening port while running, or null when stopped. */
    public val port: Int? get() = serverSocket?.takeIf { isRunning }?.localPort

    /** The bound local address (`127.0.0.1`) while running, or null when stopped. */
    public val boundAddress: String? get() = serverSocket?.takeIf { isRunning }?.inetAddress?.hostAddress

    /** Binds on `127.0.0.1` (preferred port or a system-assigned free port) and starts accepting requests. */
    public fun start(): Outcome<ClaudeGatewayEndpoint> {
        if (isRunning) {
            val existing = port
            return if (existing != null) {
                Outcome.Ok(ClaudeGatewayEndpoint(existing, token))
            } else {
                Outcome.Failed(Failure.Unavailable(GATEWAY_FEATURE))
            }
        }
        return try {
            val socket = bindSocket()
            serverSocket = socket
            val loopScope = CoroutineScope(SupervisorJob() + dispatchers.io)
            scope = loopScope
            running.set(true)
            loopScope.launch { acceptLoop(socket, loopScope) }
            Outcome.Ok(ClaudeGatewayEndpoint(socket.localPort, token))
        } catch (_: IOException) {
            Outcome.Failed(Failure.Unavailable(GATEWAY_FEATURE))
        }
    }

    /** Stops accepting, closes active client sockets, cancels upstream calls and releases the port. */
    public fun stop() {
        running.set(false)
        val socket = serverSocket
        serverSocket = null
        try {
            socket?.close()
        } catch (_: IOException) {
            // already closed
        }
        for (client in activeSockets) {
            try {
                client.close()
            } catch (_: IOException) {
                // already closed
            }
        }
        activeSockets.clear()
        scope?.cancel()
        scope = null
    }

    private fun bindSocket(): ServerSocket {
        val loopback = InetAddress.getByName(LOOPBACK_ADDRESS)
        val fallback = { ServerSocket().apply { reuseAddress = true; bind(InetSocketAddress(loopback, 0)) } }
        if (preferredPort <= 0) return fallback()
        return try {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(loopback, preferredPort))
            }
        } catch (_: BindException) {
            fallback()
        }
    }

    private suspend fun acceptLoop(socket: ServerSocket, loopScope: CoroutineScope) {
        while (isRunning) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            activeSockets += client
            loopScope.launch { handleConnection(client) }
        }
    }

    private suspend fun handleConnection(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = REQUEST_READ_TIMEOUT_MS
                val output = BufferedOutputStream(s.getOutputStream())
                val request = try {
                    readHttpRequest(BufferedInputStream(s.getInputStream()))
                } catch (_: IOException) {
                    null
                }
                dispatchRequest(request, output)
            }
        } catch (_: IOException) {
            // Claude Code disconnected before the answer finished; nothing to report to it.
        } finally {
            activeSockets -= socket
        }
    }

    private suspend fun dispatchRequest(request: ParsedHttpRequest?, output: OutputStream) {
        when {
            request == null -> writeError(
                output,
                STATUS_BAD_REQUEST,
                "invalid_request_error",
                "Malformed local HTTP request.",
            )
            !isLoopbackHostHeader(request.headers["host"]) ->
                writeError(output, STATUS_FORBIDDEN, "permission_error", "Host header must point to loopback.")
            !isAuthorizedRequest(request.headers, token) ->
                writeError(output, STATUS_UNAUTHORIZED, "authentication_error", "Invalid local gateway token.")
            request.path != MESSAGES_PATH &&
                request.path != COUNT_TOKENS_PATH ->
                writeError(output, STATUS_NOT_FOUND, "not_found_error", "Unknown Claude gateway endpoint.")
            request.method != "POST" ->
                writeError(output, STATUS_METHOD_NOT_ALLOWED, "invalid_request_error", "Only POST is supported.")
            request.path == COUNT_TOKENS_PATH ->
                writeError(
                    output,
                    STATUS_NOT_IMPLEMENTED,
                    "api_error",
                    "count_tokens is not supported by the local Claude gateway.",
                )
            else -> handleMessages(request, output)
        }
    }

    private suspend fun handleMessages(request: ParsedHttpRequest, output: OutputStream) {
        val json = ClaudeJson.parseObject(request.body.toString(Charsets.UTF_8))
        val upstreamUrl = ClaudeGatewayPaths.upstreamUrl(config.baseUrl, config.protocol)
        val protocolOk =
            config.protocol == ClaudeUpstreamProtocol.ChatCompletions ||
                config.protocol == ClaudeUpstreamProtocol.Responses
        when {
            json == null -> writeError(
                output,
                STATUS_BAD_REQUEST,
                "invalid_request_error",
                "Request body must be JSON.",
            )
            upstreamUrl == null || !protocolOk ->
                writeError(
                    output,
                    STATUS_BAD_REQUEST,
                    "invalid_request_error",
                    "Provider cannot be translated.",
                )
            else -> forwardMessages(output, json, upstreamUrl)
        }
    }

    private suspend fun forwardMessages(output: OutputStream, json: JsonObject, upstreamUrl: String) {
        val stream = ClaudeJson.bool(json, "stream") == true
        val upstreamBody = buildUpstreamBody(json, stream, upstreamUrl).toString()
        val modelName = ClaudeJson.string(json, "model") ?: config.model.orEmpty()
        var sseStarted = false
        val emit: suspend (String) -> Unit = { event ->
            withContext(dispatchers.io) {
                if (!sseStarted) {
                    writeSseHeader(output)
                    sseStarted = true
                }
                writeSseChunk(output, event)
                output.flush()
            }
        }
        val upstream = ClaudeGatewayUpstreamClient(http, dispatchers, redact, emit)
        val answer = try {
            upstream.send(config, upstreamUrl, upstreamBody, modelName, stream)
        } catch (_: IOException) {
            UpstreamAnswer.TransportError(false)
        }
        ClaudeGatewayAnswerWriter(config, redact).write(output, modelName, answer, sseStarted)
    }

    private fun buildUpstreamBody(json: JsonObject, stream: Boolean, upstreamUrl: String): JsonObject {
        val host = try {
            URI(upstreamUrl).host
        } catch (_: IllegalArgumentException) {
            null
        }
        val targetModel = config.model ?: ClaudeJson.string(json, "model").orEmpty()
        return when (config.protocol) {
            ClaudeUpstreamProtocol.Responses -> ClaudeToOpenAiResponses.convert(json, config.model, stream)
            else -> ClaudeToOpenAiChat.convert(
                json,
                config.model,
                stream,
                ClaudeModelRules.useMaxCompletionTokens(targetModel, host),
            )
        }
    }

    private fun writeError(output: OutputStream, status: Int, type: String, message: String) {
        val body = ClaudeGatewayErrors.httpErrorJson(type, message).toString()
        writeHttpResponse(output, status, body.toByteArray(Charsets.UTF_8))
    }

    public companion object {
        /** Legacy default port tried first before falling back to a system-assigned port. */
        public const val DEFAULT_PORT: Int = 4102

        private const val LOOPBACK_ADDRESS = "127.0.0.1"
        private const val MESSAGES_PATH = "/v1/messages"
        private const val COUNT_TOKENS_PATH = "/v1/messages/count_tokens"
        private const val REQUEST_READ_TIMEOUT_MS = 15_000
        private const val STATUS_BAD_REQUEST = 400
        private const val STATUS_UNAUTHORIZED = 401
        private const val STATUS_FORBIDDEN = 403
        private const val STATUS_NOT_FOUND = 404
        private const val STATUS_METHOD_NOT_ALLOWED = 405
        private const val STATUS_NOT_IMPLEMENTED = 501
        val GATEWAY_FEATURE = FeatureId("claude-gateway")
    }
}
