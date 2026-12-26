package io.github.eslamasabry.oc.android.claudegateway

import io.github.eslamasabry.oc.engine.agents.claude.gateway.ChatToAnthropicResponse
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayErrors
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeJson
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ResponsesToAnthropicResponse
import java.io.OutputStream

internal class ClaudeGatewayAnswerWriter(
    private val config: ClaudeGatewayConfig,
    private val redact: (String) -> String,
) {
    fun write(
        output: OutputStream,
        modelName: String,
        answer: UpstreamAnswer,
        sseStarted: Boolean,
    ) {
        when (answer) {
            is UpstreamAnswer.Http -> writeHttp(output, answer, modelName)
            UpstreamAnswer.Streamed -> writeFinishedStream(output, sseStarted)
            is UpstreamAnswer.TransportError -> writeTransportError(output, answer, sseStarted)
        }
    }

    private fun writeFinishedStream(output: OutputStream, sseStarted: Boolean) {
        if (!sseStarted) writeSseHeader(output)
        finishSse(output)
    }

    private fun writeTransportError(
        output: OutputStream,
        error: UpstreamAnswer.TransportError,
        sseStarted: Boolean,
    ) {
        val message = if (error.timedOut) "Upstream request timed out." else "Upstream request failed."
        if (sseStarted) {
            writeSseChunk(output, ClaudeGatewayErrors.streamErrorEvent("api_error", message))
            finishSse(output)
        } else {
            val status = if (error.timedOut) STATUS_GATEWAY_TIMEOUT else STATUS_BAD_GATEWAY
            writeError(output, status, "api_error", message)
        }
    }

    private fun writeHttp(output: OutputStream, answer: UpstreamAnswer.Http, modelName: String) {
        val status = answer.status
        when {
            status in REDIRECT_MIN..REDIRECT_MAX ->
                writeError(output, STATUS_BAD_GATEWAY, "api_error", "Upstream redirect refused.")
            status !in HTTP_SUCCESS_MIN..HTTP_SUCCESS_MAX -> {
                val message = ClaudeGatewayErrors.messageForStatus(status, answer.body, listOf(config.apiKey), redact)
                val type = ClaudeGatewayErrors.typeForStatus(status)
                val body = ClaudeGatewayErrors.httpErrorJson(type, message).toString()
                writeHttpResponse(output, status, body.toByteArray(Charsets.UTF_8))
            }
            else -> writeConvertedBody(output, answer.body, modelName)
        }
    }

    private fun writeConvertedBody(output: OutputStream, upstreamBody: String, modelName: String) {
        val parsed = ClaudeJson.parseObject(upstreamBody)
        val converted = when {
            parsed == null -> null
            config.protocol == ClaudeUpstreamProtocol.Responses ->
                ResponsesToAnthropicResponse.convert(parsed, modelName)
            else -> ChatToAnthropicResponse.convert(parsed, modelName)
        }
        if (converted == null) {
            writeError(output, STATUS_BAD_GATEWAY, "api_error", "Upstream returned a non-JSON response.")
        } else {
            writeHttpResponse(output, HTTP_SUCCESS_MIN, converted.toString().toByteArray(Charsets.UTF_8))
        }
    }

    private fun writeError(output: OutputStream, status: Int, type: String, message: String) {
        val body = ClaudeGatewayErrors.httpErrorJson(type, message).toString()
        writeHttpResponse(output, status, body.toByteArray(Charsets.UTF_8))
    }

    private companion object {
        const val STATUS_GATEWAY_TIMEOUT = 504
        const val STATUS_BAD_GATEWAY = 502
        const val REDIRECT_MIN = 300
        const val REDIRECT_MAX = 399
    }
}
