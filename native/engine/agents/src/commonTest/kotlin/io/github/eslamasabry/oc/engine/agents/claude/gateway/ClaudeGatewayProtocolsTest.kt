package io.github.eslamasabry.oc.engine.agents.claude.gateway

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClaudeGatewayProtocolsTest {
    @Test
    fun `B-CLGW-150 explicit binding wins over legacy template and address heuristic`() {
        assertEquals(
            ClaudeUpstreamProtocol.Responses,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://api.openai.com/v1",
                binding = ClaudeUpstreamProtocol.Responses,
                legacyPreferNative = true,
                templateProtocol = ClaudeUpstreamProtocol.ChatCompletions,
            ),
        )
    }

    @Test
    fun `B-CLGW-151 legacy native anthropic preference routes directly`() {
        assertEquals(
            ClaudeUpstreamProtocol.AnthropicMessages,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://api.example.com/anthropic/v1",
                binding = null,
                legacyPreferNative = true,
                templateProtocol = ClaudeUpstreamProtocol.ChatCompletions,
            ),
        )
    }

    @Test
    fun `B-CLGW-152 template protocol decides known providers including unsupported google`() {
        assertEquals(
            ClaudeUpstreamProtocol.ChatCompletions,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://api.tokenrouter.com/v1",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = ClaudeUpstreamProtocol.ChatCompletions,
            ),
        )
        assertEquals(
            ClaudeUpstreamProtocol.AnthropicMessages,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://api.minimaxi.com/anthropic/v1",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = ClaudeUpstreamProtocol.AnthropicMessages,
            ),
        )
        assertNull(
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://generativelanguage.googleapis.com/v1beta",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = null,
                templateUnsupported = true,
            ),
        )
    }

    @Test
    fun `B-CLGW-153 unknown addresses default to chat completions unless anthropic path`() {
        assertEquals(
            ClaudeUpstreamProtocol.ChatCompletions,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://custom.example.com/api/v3",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = null,
            ),
        )
        assertEquals(
            ClaudeUpstreamProtocol.AnthropicMessages,
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://relay.example.com/anthropic/v1",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = null,
            ),
        )
        assertNull(
            ClaudeGatewayProtocols.resolve(
                baseUrl = "https://user:pass@bad.example.com/v1",
                binding = null,
                legacyPreferNative = false,
                templateProtocol = ClaudeUpstreamProtocol.ChatCompletions,
            ),
        )
    }
}
