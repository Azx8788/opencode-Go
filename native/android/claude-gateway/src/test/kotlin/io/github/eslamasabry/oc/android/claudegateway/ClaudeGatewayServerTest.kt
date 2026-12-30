package io.github.eslamasabry.oc.android.claudegateway

import com.sun.net.httpserver.HttpServer
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.net.HttpClientFactory
import io.github.eslamasabry.oc.core.net.okhttp.OkHttpEngineFactory
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayAuth
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayEndpoint
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayRouting
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ClaudeGatewayServerTest {
    private val upstreamKey = "sk-test-SECRET-upstream-1234567890"
    private val localToken = "local-gateway-token-ABCDEFGHIJKLMNOPQRSTUVWXYZ012345"
    private val servers = mutableListOf<ClaudeGatewayServer>()
    private val fakeServers = mutableListOf<FakeUpstream>()

    private val dispatchers = object : AppDispatchers {
        override val main: CoroutineDispatcher = Dispatchers.Default
        override val default: CoroutineDispatcher = Dispatchers.Default
        override val io: CoroutineDispatcher = Dispatchers.IO
        override fun serial(name: String): CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1)
    }

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        fakeServers.forEach { it.stop() }
    }

    private class FakeReply(
        val status: Int = 200,
        val contentType: String = "application/json",
        val body: String = "{}",
        val extraHeaders: Map<String, String> = emptyMap(),
        val chunkDelayMs: Long = 0,
    )

    private class FakeUpstream {
        val calls = AtomicInteger(0)
        val paths = ConcurrentLinkedQueue<String>()
        val authHeaders = ConcurrentLinkedQueue<String?>()
        val bodies = ConcurrentLinkedQueue<String>()
        private val replies = ConcurrentLinkedQueue<FakeReply>()
        private val server: HttpServer
        private val executor: java.util.concurrent.ExecutorService =
            java.util.concurrent.Executors.newCachedThreadPool { runnable ->
                Thread(runnable).apply { isDaemon = true }
            }

        init {
            val socketAddress = java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0)
            server = HttpServer.create(socketAddress, 0)
            server.createContext("/") { exchange ->
                calls.incrementAndGet()
                paths += exchange.requestURI.path
                authHeaders += exchange.requestHeaders.getFirst("Authorization")
                    ?: exchange.requestHeaders.getFirst("x-api-key")
                val requestBody = String(exchange.requestBody.readBytes(), StandardCharsets.UTF_8)
                bodies += requestBody
                val reply = replies.poll() ?: FakeReply(500, body = "{\"error\":{\"message\":\"no scripted reply\"}}")
                val bytes = reply.body.toByteArray(StandardCharsets.UTF_8)
                exchange.responseHeaders.set("Content-Type", reply.contentType)
                for ((k, v) in reply.extraHeaders) exchange.responseHeaders.set(k, v)
                exchange.sendResponseHeaders(reply.status, if (reply.chunkDelayMs > 0) 0 else bytes.size.toLong())
                exchange.responseBody.use { out ->
                    if (reply.chunkDelayMs > 0) {
                        // send in small SSE frames with a pause so chunk boundaries split arbitrarily
                        var index = 0
                        val step = 23
                        while (index < bytes.size) {
                            val end = minOf(bytes.size, index + step)
                            out.write(bytes, index, end - index)
                            out.flush()
                            Thread.sleep(reply.chunkDelayMs)
                            index = end
                        }
                    } else {
                        out.write(bytes)
                    }
                }
                exchange.close()
            }
            server.executor = executor
            server.start()
        }

        val port: Int get() = server.address.port
        val baseUrl: String get() = "http://127.0.0.1:$port/v1"

        fun enqueue(reply: FakeReply) {
            replies += reply
        }

        fun stop() {
            server.stop(0)
            executor.shutdownNow()
        }
    }

    private data class RawReply(val status: Int, val body: String, val contentType: String)

    private fun rawHttp(port: Int, requestText: String): RawReply {
        Socket(InetAddress.getByName("127.0.0.1"), port).use { socket ->
            socket.soTimeout = 15_000
            socket.getOutputStream().write(requestText.toByteArray(StandardCharsets.ISO_8859_1))
            socket.getOutputStream().flush()
            val input = socket.getInputStream()
            val headBytes = readHeadBytes(input)
            val lines = String(headBytes, StandardCharsets.ISO_8859_1).split("\r\n", "\n")
            val status = lines.first().split(' ')[1].toInt()
            val headers = mutableMapOf<String, String>()
            for (line in lines.drop(1)) {
                val colon = line.indexOf(':')
                if (colon > 0) headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
            }
            val contentType = headers["content-type"].orEmpty()
            val bodyBytes =
                if (headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true) {
                    readChunkedBytes(input)
                } else {
                    val length = headers["content-length"]?.toIntOrNull() ?: 0
                    readExactBytes(input, length)
                }
            return RawReply(status, bodyBytes.toString(StandardCharsets.UTF_8), contentType)
        }
    }

    private fun readHeadBytes(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        var done = false
        while (out.size() < 32_768 && !done) {
            val b = input.read()
            if (b < 0) {
                done = true
            } else {
                out.write(b)
                val arr = out.toByteArray()
                val n = arr.size
                done = n >= 4 && arr[n - 4] == 13.toByte() && arr[n - 3] == 10.toByte() &&
                    arr[n - 2] == 13.toByte() && arr[n - 1] == 10.toByte()
            }
        }
        return out.toByteArray()
    }

    private fun readLineBytes(input: java.io.InputStream): String {
        val out = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0 || b == 10) break
            out.write(b)
        }
        return String(out.toByteArray(), StandardCharsets.ISO_8859_1).trimEnd('\r')
    }

    private fun readChunkedBytes(input: java.io.InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        while (true) {
            val line = readLineBytes(input)
            val size = line.substringBefore(';').trim().toInt(16)
            if (size == 0) {
                while (readLineBytes(input).isNotEmpty()) { /* trailers */ }
                break
            }
            out.write(readExactBytes(input, size))
            readLineBytes(input)
        }
        return out.toByteArray()
    }

    private fun readExactBytes(input: java.io.InputStream, length: Int): ByteArray {
        val bytes = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(bytes, offset, length - offset)
            if (n < 0) break
            offset += n
        }
        return bytes.copyOf(offset)
    }

    private fun messagesRequest(token: String? = localToken, host: String? = null, body: String): String {
        val length = body.toByteArray(StandardCharsets.UTF_8).size
        val hostLine = host?.let { "Host: $it\r\n" } ?: "Host: 127.0.0.1\r\n"
        val authLine = token?.let { "Authorization: Bearer $it\r\n" }.orEmpty()
        return "POST /v1/messages HTTP/1.1\r\n$hostLine" +
            "Content-Type: application/json\r\n$authLine" +
            "Content-Length: $length\r\nConnection: close\r\n\r\n$body"
    }

    private fun startGateway(
        upstream: FakeUpstream,
        protocol: ClaudeUpstreamProtocol = ClaudeUpstreamProtocol.ChatCompletions,
        auth: ClaudeGatewayAuth = ClaudeGatewayAuth.Bearer,
        baseUrl: String = upstream.baseUrl,
        preferredPort: Int = 0,
    ): ClaudeGatewayServer {
        val config = ClaudeGatewayConfig(baseUrl, protocol, auth, upstreamKey, model = "upstream-model")
        val server = ClaudeGatewayServer(
            config,
            localToken,
            HttpClientFactory(OkHttpEngineFactory()),
            dispatchers,
            preferredPort = preferredPort,
        )
        servers += server
        val started = server.start()
        assertTrue(started is Outcome.Ok, "gateway failed to start: $started")
        return server
    }

    private fun upstreamTextBody(text: String, finish: String = "stop"): String =
        """{"id":"chatcmpl-1","model":"m","choices":[{"index":0,"finish_reason":"$finish",""" +
            """"message":{"role":"assistant","content":"$text"}}],"usage":{"prompt_tokens":5,"completion_tokens":4}}"""

    @Test
    fun `B-CLGW-160 missing or wrong token returns 401 and never calls upstream`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val server = startGateway(upstream)
        val body = """{"model":"claude-sonnet-4-5","max_tokens":32,"messages":[{"role":"user","content":"hi"}]}"""
        val noToken = rawHttp(server.port!!, messagesRequest(token = null, body = body))
        val badToken = rawHttp(server.port!!, messagesRequest(token = "wrong-token", body = body))
        assertEquals(401, noToken.status)
        assertEquals(401, badToken.status)
        assertEquals(0, upstream.calls.get(), "unauthenticated requests never reach the upstream")
        val parsed = Json.parseToJsonElement(badToken.body).jsonObject
        assertEquals("error", parsed["type"]!!.jsonPrimitive.content)
        assertFalse(badToken.body.contains(upstreamKey))
    }

    @Test
    fun `B-CLGW-161 binds only loopback and rejects non loopback Host header`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val server = startGateway(upstream)
        assertEquals("127.0.0.1", server.boundAddress)
        assertTrue(InetAddress.getByName(server.boundAddress).isLoopbackAddress)
        val body = """{"model":"m","max_tokens":16,"messages":[{"role":"user","content":"hi"}]}"""
        val rebinding = rawHttp(server.port!!, messagesRequest(host = "evil.example", body = body))
        assertEquals(403, rebinding.status)
        assertEquals(0, upstream.calls.get())
    }

    @Test
    fun `B-CLGW-162 correct token injects upstream key only upstream and not in response or settings`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        upstream.enqueue(FakeReply(body = upstreamTextBody("你好 🌍")))
        val server = startGateway(upstream)
        val body = """{"model":"claude-sonnet-4-5","max_tokens":32,"messages":[{"role":"user","content":"hi"}]}"""
        val reply = rawHttp(server.port!!, messagesRequest(body = body))
        assertEquals(200, reply.status, reply.body)
        assertEquals(1, upstream.calls.get())
        assertEquals("Bearer $upstreamKey", upstream.authHeaders.first())
        val json = Json.parseToJsonElement(reply.body).jsonObject
        assertEquals("assistant", json["role"]!!.jsonPrimitive.content)
        assertEquals("end_turn", json["stop_reason"]!!.jsonPrimitive.content)
        assertEquals("你好 🌍", json["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertFalse(reply.body.contains(upstreamKey), "upstream key never reaches Claude Code")

        val route = ClaudeGatewayRouting.route(
            protocol = ClaudeUpstreamProtocol.ChatCompletions,
            providerBaseUrl = upstream.baseUrl,
            model = "gpt-4o",
            apiKey = upstreamKey,
            endpoint = ClaudeGatewayEndpoint(server.port!!, localToken),
        )
        val settings = ClaudeGatewayRouting.settingsPayload(route)!!
        assertFalse(settings.contains(upstreamKey), "settings.json never contains the real upstream key")
        assertTrue(settings.contains("http://127.0.0.1:${server.port}"), "settings.json uses actual gateway port")
    }

    @Test
    fun `B-CLGW-163 chat tool round trip completes through simulated upstream end to end`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        upstream.enqueue(
            FakeReply(
                body = """
                    {"id":"c1","choices":[{"index":0,"finish_reason":"tool_calls",
                    "message":{"role":"assistant","content":null,"tool_calls":[
                    {"id":"call_1","type":"function","function":{"name":"read_file",
                    "arguments":"{\"path\":\"/tmp/a\"}"}}]}}],
                    "usage":{"prompt_tokens":9,"completion_tokens":6}}
                """,
            ),
        )
        val server = startGateway(upstream)
        val firstBody = """
            {"model":"claude-sonnet-4-5","max_tokens":64,
            "tools":[{"name":"read_file","input_schema":{"type":"object"}}],
            "messages":[{"role":"user","content":"read it"}]}
        """
        val first = rawHttp(server.port!!, messagesRequest(body = firstBody))
        assertEquals(200, first.status, first.body)
        val firstJson = Json.parseToJsonElement(first.body).jsonObject
        assertEquals("tool_use", firstJson["stop_reason"]!!.jsonPrimitive.content)
        val toolUse = firstJson["content"]!!.jsonArray
            .first { it.jsonObject["type"]!!.jsonPrimitive.content == "tool_use" }.jsonObject
        assertEquals("call_1", toolUse["id"]!!.jsonPrimitive.content)
        assertEquals("read_file", toolUse["name"]!!.jsonPrimitive.content)

        val toolId = toolUse["id"]!!.jsonPrimitive.content
        val secondBody = buildString {
            append("""{"model":"claude-sonnet-4-5","max_tokens":64,"messages":[""")
            append("""{"role":"user","content":"read it"},""")
            append("""{"role":"assistant","content":[{"type":"tool_use","id":"$toolId",""")
            append(""""name":"read_file","input":{"path":"/tmp/a"}}]},""")
            append("""{"role":"user","content":[{"type":"tool_result","tool_use_id":"$toolId",""")
            append(""""content":"file body"}]}""")
            append("]}")
        }
        upstream.enqueue(FakeReply(body = upstreamTextBody("the body is file body")))
        val second = rawHttp(server.port!!, messagesRequest(body = secondBody))
        assertEquals(200, second.status, second.body)
        val secondJson = Json.parseToJsonElement(second.body).jsonObject
        assertEquals("end_turn", secondJson["stop_reason"]!!.jsonPrimitive.content)
        val upstreamRequest = Json.parseToJsonElement(upstream.bodies.last()).jsonObject
        val roles = upstreamRequest["messages"]!!.jsonArray.map { it.jsonObject["role"]!!.jsonPrimitive.content }
        assertEquals(listOf("user", "assistant", "tool"), roles)
        val toolMessage = upstreamRequest["messages"]!!.jsonArray.last().jsonObject
        assertEquals(toolId, toolMessage["tool_call_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `B-CLGW-164 responses tool round trip and path prefix preserved`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val prefixedBase = "http://127.0.0.1:${upstream.port}/api/v1"
        upstream.enqueue(
            FakeReply(
                body = """
                    {"id":"resp_1","status":"completed","output":[{"type":"function_call",
                    "id":"fc_1","call_id":"call_r1","name":"lookup",
                    "arguments":"{\"q\":\"x\"}"}],
                    "usage":{"input_tokens":7,"output_tokens":5}}
                """,
            ),
        )
        val server = startGateway(upstream, protocol = ClaudeUpstreamProtocol.Responses, baseUrl = prefixedBase)
        val firstBody = """
            {"model":"claude-sonnet-4-5","max_tokens":64,
            "messages":[{"role":"user","content":"lookup x"}]}
        """
        val first = rawHttp(server.port!!, messagesRequest(body = firstBody))
        assertEquals(200, first.status, first.body)
        assertEquals("/api/v1/responses", upstream.paths.first(), "path prefix is preserved, no double /v1")
        val firstJson = Json.parseToJsonElement(first.body).jsonObject
        assertEquals("tool_use", firstJson["stop_reason"]!!.jsonPrimitive.content)

        val toolUse = firstJson["content"]!!.jsonArray
            .first { it.jsonObject["type"]!!.jsonPrimitive.content == "tool_use" }.jsonObject
        val id = toolUse["id"]!!.jsonPrimitive.content
        val secondBody = buildString {
            append("""{"model":"claude-sonnet-4-5","max_tokens":64,"messages":[""")
            append("""{"role":"assistant","content":[{"type":"tool_use","id":"$id",""")
            append(""""name":"lookup","input":{"q":"x"}}]},""")
            append("""{"role":"user","content":[{"type":"tool_result","tool_use_id":"$id","content":"42"}]}]}""")
        }
        upstream.enqueue(
            FakeReply(
                body = """
                    {"id":"resp_2","status":"completed","output":[{"type":"message",
                    "role":"assistant","content":[{"type":"output_text","text":"found 42"}]}],
                    "usage":{"input_tokens":10,"output_tokens":3}}
                """,
            ),
        )
        val second = rawHttp(server.port!!, messagesRequest(body = secondBody))
        assertEquals(200, second.status, second.body)
        val secondJson = Json.parseToJsonElement(second.body).jsonObject
        assertEquals("found 42", secondJson["content"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        val upstreamRequest = Json.parseToJsonElement(upstream.bodies.last()).jsonObject
        assertEquals(true, upstreamRequest.containsKey("input"))
        val types = upstreamRequest["input"]!!.jsonArray.map { it.jsonObject["type"]!!.jsonPrimitive.content }
        assertTrue("function_call" in types && "function_call_output" in types, types.toString())
    }

    @Test
    fun `B-CLGW-165 streaming chat and responses produce valid anthropic sse`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val chatSse = buildString {
            append("data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"finish_reason\":null,")
            append("\"delta\":{\"role\":\"assistant\",\"content\":\"你\"}}]}\n\n")
            append("data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"finish_reason\":null,")
            append("\"delta\":{\"content\":\"好\"}}]}\n\n")
            append("data: {\"id\":\"chatcmpl-1\",\"choices\":[{\"index\":0,\"delta\":{},")
            append("\"finish_reason\":\"stop\"}],\"usage\":{\"prompt_tokens\":2,\"completion_tokens\":2}}\n\n")
            append("data: [DONE]\n\n")
        }
        upstream.enqueue(FakeReply(contentType = "text/event-stream", body = chatSse, chunkDelayMs = 1))
        val chatServer = startGateway(upstream, protocol = ClaudeUpstreamProtocol.ChatCompletions)
        val body = """{"model":"claude-sonnet-4-5","max_tokens":32,"stream":true,""" +
            """"messages":[{"role":"user","content":"hi"}]}"""
        val chatReply = rawHttp(chatServer.port!!, messagesRequest(body = body))
        assertEquals(200, chatReply.status)
        assertTrue(chatReply.contentType.contains("text/event-stream"), chatReply.contentType)
        assertTrue(chatReply.body.contains("event: message_start"), chatReply.body)
        assertTrue(chatReply.body.contains("event: content_block_delta"), chatReply.body)
        assertTrue(chatReply.body.contains("event: message_stop"), chatReply.body)
        assertFalse(chatReply.body.contains(upstreamKey))
        chatServer.stop()

        val responsesSse = buildString {
            append("event: response.created\n")
            append("data: {\"type\":\"response.created\",\"response\":{\"id\":\"r1\"}}\n\n")
            append("event: response.output_text.delta\n")
            append("data: {\"type\":\"response.output_text.delta\",\"delta\":\"Hi\"}\n\n")
            append("event: response.completed\n")
            append("data: {\"type\":\"response.completed\",\"response\":{\"usage\":")
            append("{\"input_tokens\":3,\"output_tokens\":1}}}\n\n")
        }
        upstream.enqueue(FakeReply(contentType = "text/event-stream", body = responsesSse, chunkDelayMs = 1))
        val responsesServer = startGateway(upstream, protocol = ClaudeUpstreamProtocol.Responses)
        val responsesReply = rawHttp(responsesServer.port!!, messagesRequest(body = body))
        assertEquals(200, responsesReply.status, responsesReply.body)
        assertTrue(responsesReply.body.contains("Hi"), responsesReply.body)
        assertTrue(responsesReply.body.contains("event: message_stop"), responsesReply.body)
    }

    @Test
    fun `B-CLGW-166 upstream 302 is never followed and Location origin never receives a request`() = runTest {
        val evil = FakeUpstream().also { fakeServers += it }
        val upstream = FakeUpstream().also { fakeServers += it }
        upstream.enqueue(
            FakeReply(
                302,
                body = "redirecting",
                extraHeaders = mapOf("Location" to "http://127.0.0.1:${evil.port}/stolen"),
            ),
        )
        val server = startGateway(upstream)
        val body = """{"model":"m","max_tokens":16,"messages":[{"role":"user","content":"hi"}]}"""
        val reply = rawHttp(server.port!!, messagesRequest(body = body))
        assertEquals(502, reply.status)
        assertEquals(0, evil.calls.get(), "redirect target must never be contacted")
        assertFalse(reply.body.contains(upstreamKey))
    }

    @Test
    fun `B-CLGW-167 upstream error bodies are redacted and never echo upstream key`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        upstream.enqueue(FakeReply(401, body = "{\"error\":{\"message\":\"bad key $upstreamKey rejected\"}}"))
        val server = startGateway(upstream)
        val body = """{"model":"m","max_tokens":16,"messages":[{"role":"user","content":"hi"}]}"""
        val reply = rawHttp(server.port!!, messagesRequest(body = body))
        assertEquals(401, reply.status)
        assertFalse(reply.body.contains(upstreamKey), reply.body)
        assertTrue(reply.body.contains("authentication_error"))

        upstream.enqueue(FakeReply(500, contentType = "text/html", body = "<html>error $upstreamKey</html>"))
        val html = rawHttp(server.port!!, messagesRequest(body = body))
        assertEquals(500, html.status)
        assertFalse(html.body.contains(upstreamKey), html.body)
        assertFalse(html.body.contains("<html>"), html.body)
    }

    @Test
    fun `B-CLGW-168 stop releases port and repeated start stop never throws`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val probe = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val fixedPort = probe.localPort
        probe.close()
        val server = startGateway(upstream, preferredPort = fixedPort)
        assertEquals(fixedPort, server.port)
        server.stop()
        assertFalse(server.isRunning)
        // A connection made to the gateway while it started can leave the port in TIME_WAIT; the gateway itself
        // binds with SO_REUSEADDR, so this released-port check must too or the test races the OS for the port.
        ServerSocket().use { rebound ->
            rebound.reuseAddress = true
            rebound.bind(InetSocketAddress(InetAddress.getByName("127.0.0.1"), fixedPort))
            assertEquals(fixedPort, rebound.localPort)
        }
        repeat(3) {
            val again = startGateway(upstream, preferredPort = fixedPort)
            again.stop()
            again.stop()
            assertFalse(again.isRunning)
        }
    }

    @Test
    fun `B-CLGW-169 preferred port conflict falls back to an ephemeral port`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { occupied ->
            val server = startGateway(upstream, preferredPort = occupied.localPort)
            assertNotNull(server.port)
            assertTrue(server.port != occupied.localPort)
            assertTrue(server.isRunning)
        }
    }

    @Test
    fun `B-CLGW-170 count_tokens and unknown endpoints return explicit anthropic errors without crash`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        val server = startGateway(upstream)
        val port = server.port!!
        val count = rawHttp(
            port,
            messagesRequest(body = """{"model":"m","messages":[{"role":"user","content":"hi"}]}""")
                .replace("POST /v1/messages", "POST /v1/messages/count_tokens"),
        )
        assertEquals(501, count.status)
        assertTrue(count.body.contains("count_tokens is not supported"), count.body)
        val unknown = rawHttp(port, messagesRequest(body = "{}").replace("POST /v1/messages", "GET /v1/models"))
        assertEquals(404, unknown.status)
        assertEquals(0, upstream.calls.get())
    }

    @Test
    fun `B-CLGW-171 x-api-key header is accepted and upstream key only in configured auth header`() = runTest {
        val upstream = FakeUpstream().also { fakeServers += it }
        upstream.enqueue(FakeReply(body = upstreamTextBody("ok")))
        val server = startGateway(upstream, auth = ClaudeGatewayAuth.ApiKey)
        val body = """{"model":"m","max_tokens":16,"messages":[{"role":"user","content":"hi"}]}"""
        val req = "POST /v1/messages HTTP/1.1\r\nHost: 127.0.0.1:${server.port}\r\nx-api-key: $localToken\r\n" +
            "Content-Type: application/json\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
        val reply = rawHttp(server.port!!, req)
        assertEquals(200, reply.status, reply.body)
        assertEquals("Bearer $upstreamKey", upstream.authHeaders.first())
    }
}
