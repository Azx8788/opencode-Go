package io.github.eslamasabry.oc.engine.agents.claude.gateway

import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.agents.providers.OwnProviderScript
import io.github.eslamasabry.oc.engine.agents.testing.FakeAgentPrefs
import io.github.eslamasabry.oc.engine.agents.testing.FakeAgentSecrets
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ClaudeGatewayRoutingTest {
    private val key = "sk-upstream-SECRET-9999"
    private val token = "t".repeat(48)

    @Test
    fun `B-CLGW-140 anthropic provider connects directly and is never routed through the gateway`() {
        val route =
            ClaudeGatewayRouting.route(
                protocol = ClaudeUpstreamProtocol.AnthropicMessages,
                providerBaseUrl = "https://api.anthropic.com/v1",
                model = "claude-sonnet-4-5",
                apiKey = key,
                endpoint = ClaudeGatewayEndpoint(port = 4102, token = token),
            )
        val direct = assertIs<ClaudeGatewayRoute.Direct>(route)
        assertEquals("https://api.anthropic.com", direct.provider.endpoint)
        assertEquals("claude-sonnet-4-5", direct.provider.model)
        assertEquals(key, direct.key)
        val payload = assertNotNull(ClaudeGatewayRouting.settingsPayload(route))
        assertTrue(payload.contains("https://api.anthropic.com"))
        assertTrue(payload.contains(key))
        assertFalse(payload.contains("127.0.0.1"))
        assertFalse(payload.contains(token))
    }

    @Test
    fun `B-CLGW-141 openai providers require the gateway and settings carry gateway token only`() {
        val missing =
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.ChatCompletions,
                "https://api.example.com/v1",
                "gpt-4o",
                key,
                endpoint = null,
            )
        assertEquals(ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.GatewayNotRunning), missing)
        assertNull(ClaudeGatewayRouting.settingsPayload(missing))

        val route =
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.Responses,
                "https://api.example.com/v1",
                "gpt-4.1",
                key,
                endpoint = ClaudeGatewayEndpoint(port = 49152, token = token),
            )
        val via = assertIs<ClaudeGatewayRoute.ViaGateway>(route)
        assertEquals("http://127.0.0.1:49152", via.provider.endpoint)
        assertEquals("gpt-4.1", via.provider.model)
        assertEquals(token, via.gatewayToken)
        val payload = assertNotNull(ClaudeGatewayRouting.settingsPayload(route))
        assertTrue(payload.contains("http://127.0.0.1:49152"))
        assertTrue(payload.contains(token))
        assertFalse(payload.contains(key))
        val expected = OwnProviderScript.apply(via.provider, token)
        assertEquals(expected, payload)
    }

    @Test
    fun `B-CLGW-142 routing refuses missing key and invalid base url`() {
        assertEquals(
            ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.MissingKey),
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.ChatCompletions,
                "https://api.example.com/v1",
                "m",
                "  ",
                ClaudeGatewayEndpoint(4102, token),
            ),
        )
        assertEquals(
            ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.InvalidBaseUrl),
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.ChatCompletions,
                "https://user:pass@api.example.com/v1",
                "m",
                key,
                ClaudeGatewayEndpoint(4102, token),
            ),
        )
        assertEquals(
            ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.InvalidBaseUrl),
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.AnthropicMessages,
                "ftp://bad",
                "m",
                key,
                null,
            ),
        )
        assertEquals(
            ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.MissingKey),
            ClaudeGatewayRouting.route(
                ClaudeUpstreamProtocol.AnthropicMessages,
                "https://api.anthropic.com",
                "m",
                "",
                null,
            ),
        )
    }

    @Test
    fun `B-CLGW-143 store reads legacy preference with fallback profile and saves binding`() = runTest {
        val prefs = FakeAgentPrefs()
        val secrets = FakeAgentSecrets()
        val registered = mutableListOf<String>()
        val legacy =
            """{"v":1,"providerBaseUrl":"https://api.deepseek.com/v1","baseUrl":"https://api.deepseek.com/anthropic",
            "auth":"bearer","model":"deepseek-chat","opus":"deepseek-chat","sonnet":"deepseek-chat",
            "haiku":"deepseek-chat","discovery":false,"disableAttribution":true}"""
        prefs.values["oc.claudeGateway.v1.p2.deepseek"] = legacy
        val store = ClaudeGatewayStore(prefs, secrets, { token }, { registered += it })
        assertNull(store.legacy("p1", "deepseek"))
        val fallback = assertNotNull(store.legacy("p1", "deepseek", fallbackProfileId = "p2"))
        assertEquals("deepseek-chat", fallback.model)
        assertEquals(ClaudeGatewayAuth.Bearer, fallback.auth)
        assertNull(store.binding("p1", "deepseek"))
        val binding =
            ClaudeGatewayBinding(
                protocol = ClaudeUpstreamProtocol.ChatCompletions,
                baseUrl = "https://api.deepseek.com/v1",
                model = "deepseek-chat",
                auth = ClaudeGatewayAuth.Bearer,
            )
        assertIs<Outcome.Ok<Unit>>(store.saveBinding("p1", "deepseek", binding))
        assertEquals(binding, store.binding("p1", "deepseek"))
        assertNull(store.binding("p1", "openai"))
        assertIs<Outcome.Ok<Unit>>(store.deleteBinding("p1", "deepseek"))
        assertNull(store.binding("p1", "deepseek"))
    }

    @Test
    fun `B-CLGW-144 gateway token is random stored in secret store and registered with redactor`() = runTest {
        val prefs = FakeAgentPrefs()
        val secrets = FakeAgentSecrets()
        val registered = mutableListOf<String>()
        val store = ClaudeGatewayStore(prefs, secrets, { token }, { registered += it })
        val first = (store.gatewayToken("p1") as Outcome.Ok).value
        assertEquals(token, first)
        assertEquals(token, secrets.values["oc.claudeGatewayToken.p1"])
        assertTrue(token in registered)
        assertFalse(prefs.values.values.any { it.toString().contains(token) }, "token never in prefs")
        assertEquals(first, (store.gatewayToken("p1") as Outcome.Ok).value)
        val rotated = (store.rotateToken("p1") as Outcome.Ok).value
        assertEquals(token, rotated)
        assertIs<Outcome.Ok<Unit>>(store.deleteToken("p1"))
        assertNull(secrets.values["oc.claudeGatewayToken.p1"])
        val shortStore = ClaudeGatewayStore(prefs, secrets, { "short" }, {})
        assertIs<Outcome.Failed>(shortStore.gatewayToken("p1"))
    }
}
