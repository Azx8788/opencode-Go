package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProviderBalanceTest {
    private val secret = "sk-balance-SECRET-9876"
    private val deepseekBody =
        """{"is_available":true,"balance_infos":[{"currency":"CNY","total_balance":"12.50",""" +
            """"granted_balance":"0.00"}]}"""

    @Test
    fun `B-PROV-130 balance parses legacy paths and renders values and currency`() = runTest {
        val transport = FakeTransport { ProviderHttpResponse(200, deepseekBody) }
        val client = ProviderBalanceClient(transport)
        val config =
            ProviderBalanceConfig(
                enabled = true,
                url = "{{baseUrl}}/user/balance",
                resultPath = "balance_infos[0].total_balance",
            )
        val result = client.fetch(config, "https://api.deepseek.com/v1", "sk-balance-SECRET-9876")
        val known = assertIs<ProviderBalanceResult.Known>(result)
        assertEquals("12.50", known.displayValue)
        assertEquals(12.50, known.numericValue)
        assertEquals("CNY", known.currency)
        assertEquals(200, known.statusCode)
        assertEquals("https://api.deepseek.com/v1/user/balance", transport.requests.single().url)
        assertEquals("GET", transport.requests.single().method)
        assertEquals("Bearer $secret", transport.requests.single().headers["authorization"])

        val openrouter = FakeTransport { ProviderHttpResponse(200, """{"data":{"total_credits":42.0}}""") }
        val second = ProviderBalanceClient(openrouter).fetch(
            ProviderBalanceConfig(true, "{{baseUrl}}/credits", "data.total_credits"),
            "https://openrouter.ai/api/v1",
            "sk-balance-SECRET-9876",
        )
        assertEquals("42", (second as ProviderBalanceResult.Known).displayValue)
    }

    @Test
    fun `B-PROV-131 balance maps non-200 non-json empty body and missing path to unknown reasons`() = runTest {
        val config = ProviderBalanceConfig(true, "{{baseUrl}}/balance", "data.balance")
        val cases = listOf(
            Triple(ProviderHttpResponse(401, "unauthorized"), BalanceFailureReason.HttpStatus, 401),
            Triple(ProviderHttpResponse(500, "boom"), BalanceFailureReason.HttpStatus, 500),
            Triple(ProviderHttpResponse(200, "<html>nope</html>"), BalanceFailureReason.NonJson, null),
            Triple(ProviderHttpResponse(200, "   "), BalanceFailureReason.EmptyBody, null),
            Triple(ProviderHttpResponse(200, """{"data":{}}"""), BalanceFailureReason.PathMissing, null),
        )
        for ((response, reason, status) in cases) {
            val client = ProviderBalanceClient(FakeTransport { response })
            val result =
                assertIs<ProviderBalanceResult.Unknown>(client.fetch(config, "https://api.example.com/v1", secret))
            assertEquals(reason, result.reason)
            assertEquals(status, result.statusCode)
            assertFalse(result.toString().contains(secret))
        }
    }

    @Test
    fun `B-PROV-132 balance timeout network and tls failures map to unknown without raw text`() = runTest {
        val config = ProviderBalanceConfig(true, "{{baseUrl}}/balance", "data.balance")
        val timeoutTransport = FakeTransport {
            delay(5_000)
            ProviderHttpResponse(200, "{}")
        }
        val timeoutClient = ProviderBalanceClient(timeoutTransport, timeoutMs = 20)
        val timed =
            assertIs<ProviderBalanceResult.Unknown>(timeoutClient.fetch(config, "https://api.example.com/v1", secret))
        assertEquals(BalanceFailureReason.Timeout, timed.reason)

        val net = ProviderBalanceClient(FakeTransport { throw ProviderTransportFailure(ProviderTransportKind.Network) })
        assertEquals(
            BalanceFailureReason.Network,
            (net.fetch(config, "https://api.example.com/v1", secret) as ProviderBalanceResult.Unknown).reason,
        )
        val tls = ProviderBalanceClient(FakeTransport { throw ProviderTransportFailure(ProviderTransportKind.Tls) })
        assertEquals(
            BalanceFailureReason.Tls,
            (tls.fetch(config, "https://api.example.com/v1", secret) as ProviderBalanceResult.Unknown).reason,
        )
        val redirectTransport = FakeTransport { throw ProviderTransportFailure(ProviderTransportKind.Redirect) }
        val redirect = ProviderBalanceClient(redirectTransport)
        assertEquals(
            BalanceFailureReason.Network,
            (redirect.fetch(config, "https://api.example.com/v1", secret) as ProviderBalanceResult.Unknown).reason,
        )
    }

    @Test
    fun `B-PROV-133 cross-origin key token is refused without sending any request`() = runTest {
        val transport = FakeTransport { ProviderHttpResponse(200, deepseekBody) }
        val client = ProviderBalanceClient(transport)
        val config = ProviderBalanceConfig(true, "https://evil.example/balance?key={{apiKey}}", "data.balance")
        val result = client.fetch(config, "https://api.example.com/v1", secret)
        assertEquals(BalanceFailureReason.CrossOriginBlocked, (result as ProviderBalanceResult.Unknown).reason)
        assertTrue(transport.requests.isEmpty(), "no request was sent")
    }

    @Test
    fun `B-PROV-134 cross-origin url without key token is sent without authorization header`() = runTest {
        val transport = FakeTransport { ProviderHttpResponse(200, """{"data":{"balance":"5"}}""") }
        val client = ProviderBalanceClient(transport)
        val config = ProviderBalanceConfig(true, "https://status.example.com/balance", "data.balance")
        val result = client.fetch(
            config,
            "https://api.example.com/v1",
            secret,
            ProviderBalanceOptions(
                customHeaders = mapOf("X-Trace" to "1", "Host" to "evil.example"),
            ),
        )
        assertIs<ProviderBalanceResult.Known>(result)
        val headers = transport.requests.single().headers
        assertFalse(headers.keys.any { it.equals("authorization", ignoreCase = true) })
        assertFalse(headers.keys.any { it.equals("host", ignoreCase = true) })
        assertEquals("1", headers["X-Trace"])
    }

    @Test
    fun `B-PROV-135 same-origin sends bearer and expands encoded api key and sanitizes headers`() = runTest {
        val transport = FakeTransport { ProviderHttpResponse(200, """{"balance":7}""") }
        val client = ProviderBalanceClient(transport)
        val config = ProviderBalanceConfig(true, "{{baseUrl}}/balance?key={{apiKey}}", "balance")
        val key = "sk-a/b+c=d"
        val result = client.fetch(
            config,
            "https://api.example.com/v1/",
            key,
            ProviderBalanceOptions(
                customHeaders = mapOf("X-Custom" to "yes", ":method" to "POST", "Content-Length" to "10"),
            ),
        )
        assertIs<ProviderBalanceResult.Known>(result)
        val request = transport.requests.single()
        assertEquals("https://api.example.com/v1/balance?key=sk-a%2Fb%2Bc%3Dd", request.url)
        assertEquals("Bearer $key", request.headers["authorization"])
        assertEquals("yes", request.headers["X-Custom"])
        assertEquals("application/json", request.headers["accept"])
        assertFalse(request.headers.keys.any { it.startsWith(":") || it.equals("content-length", ignoreCase = true) })
        assertFalse(request.toString().contains(key), "request toString never carries the key")
    }

    @Test
    fun `B-PROV-136 config json round-trip and not-configured state`() = runTest {
        val config = ProviderBalanceConfig.fromJson("""{"enabled":true,"url":"{{baseUrl}}/b","resultPath":"data.x"}""")
        assertEquals(ProviderBalanceConfig(true, "{{baseUrl}}/b", "data.x"), config)
        assertEquals(ProviderBalanceConfig(), ProviderBalanceConfig.fromJson("bad json"))
        assertEquals(false, ProviderBalanceConfig.fromJson("""{"enabled":false}""").enabled)
        val transport = FakeTransport()
        val result =
            ProviderBalanceClient(transport).fetch(ProviderBalanceConfig(), "https://api.example.com/v1", secret)
        assertEquals(BalanceFailureReason.NotConfigured, (result as ProviderBalanceResult.Unknown).reason)
        assertTrue(transport.requests.isEmpty())
    }

    @Test
    fun `B-PROV-137 unknown result and request toString never leak api key or query`() = runTest {
        val transport = FakeTransport { ProviderHttpResponse(401, """{"error":"bad key $secret"}""") }
        val config = ProviderBalanceConfig(true, "{{baseUrl}}/balance?key={{apiKey}}", "data.balance")
        val result = ProviderBalanceClient(transport).fetch(config, "https://api.example.com/v1", secret)
        assertIs<ProviderBalanceResult.Unknown>(result)
        assertFalse(result.toString().contains(secret))
        assertFalse(transport.requests.single().toString().contains(secret))
        assertFalse(transport.requests.single().toString().contains("key="))
        assertEquals("https://api.example.com/v1/balance?…", maskUrlForLog(transport.requests.single().url))
    }

    @Test
    fun `B-PROV-138 balance passes confirmed leaf pin to transport and rejects invalid url`() = runTest {
        val pin = "ab".repeat(32)
        val transport = FakeTransport { ProviderHttpResponse(200, """{"data":{"balance":1}}""") }
        val client = ProviderBalanceClient(transport)
        val config = ProviderBalanceConfig(true, "{{baseUrl}}/balance", "data.balance")
        client.fetch(config, "https://api.example.com/v1", secret, pinnedLeafSha256 = pin)
        assertEquals(pin, transport.requests.single().pinnedLeafSha256)

        val bad = ProviderBalanceClient(FakeTransport()).fetch(
            ProviderBalanceConfig(true, "not-a-url", "data.balance"),
            "https://api.example.com/v1",
            secret,
        )
        assertEquals(BalanceFailureReason.InvalidUrl, (bad as ProviderBalanceResult.Unknown).reason)
        val creds = ProviderBalanceClient(FakeTransport()).fetch(
            ProviderBalanceConfig(true, "https://user:pass@api.example.com/balance", "data.balance"),
            "https://api.example.com/v1",
            secret,
        )
        assertEquals(BalanceFailureReason.InvalidUrl, (creds as ProviderBalanceResult.Unknown).reason)
    }

    @Test
    fun `B-PROV-136b balance config store round-trips per profile provider`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderBalanceConfigStore(prefs)
        assertEquals(ProviderBalanceConfig(), store.load("p1", "openai"))
        store.save("p1", "openai", ProviderBalanceConfig(true, "{{baseUrl}}/balance", "data.balance"))
        assertEquals(
            ProviderBalanceConfig(true, "{{baseUrl}}/balance", "data.balance"),
            store.load("p1", "openai"),
        )
        assertEquals(ProviderBalanceConfig(), store.load("p1", "deepseek"))
        assertEquals(ProviderBalanceConfig(), store.load("p2", "openai"))
    }
}
