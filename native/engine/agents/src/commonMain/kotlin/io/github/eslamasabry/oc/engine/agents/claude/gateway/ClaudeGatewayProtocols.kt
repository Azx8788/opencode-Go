package io.github.eslamasabry.oc.engine.agents.claude.gateway

/**
 * Decides which upstream wire protocol a Claude Code provider uses. An explicit Native binding wins,
 * then a legacy native-Anthropic preference, then the built-in template, then an `/anthropic` heuristic.
 * Everything else defaults to OpenAI Chat Completions so an OpenAI provider is never handed directly
 * to Claude Code as an Anthropic URL.
 */
public object ClaudeGatewayProtocols {
    /** Returns null for an invalid address, or a protocol the gateway cannot translate. */
    public fun resolve(
        baseUrl: String,
        binding: ClaudeUpstreamProtocol?,
        legacyPreferNative: Boolean,
        templateProtocol: ClaudeUpstreamProtocol?,
        templateUnsupported: Boolean = false,
    ): ClaudeUpstreamProtocol? {
        val normalized = ClaudeGatewayPaths.normalizeBase(baseUrl) ?: return null
        return when {
            binding != null -> binding
            legacyPreferNative -> ClaudeUpstreamProtocol.AnthropicMessages
            templateUnsupported -> null
            templateProtocol != null -> templateProtocol
            normalized.contains("/anthropic", ignoreCase = true) || normalized.contains("anthropic.") ->
                ClaudeUpstreamProtocol.AnthropicMessages
            else -> ClaudeUpstreamProtocol.ChatCompletions
        }
    }
}
