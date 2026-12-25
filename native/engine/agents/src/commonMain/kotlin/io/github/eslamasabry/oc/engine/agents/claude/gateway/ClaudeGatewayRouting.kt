package io.github.eslamasabry.oc.engine.agents.claude.gateway

import io.github.eslamasabry.oc.engine.agents.providers.OwnProvider
import io.github.eslamasabry.oc.engine.agents.providers.OwnProviderScript

/** A running loopback gateway endpoint for one profile. */
public data class ClaudeGatewayEndpoint(
    /** Actual listening port on 127.0.0.1. */
    public val port: Int,
    /** Random local gateway token (never the upstream provider key). */
    public val token: String,
) {
    /** `http://127.0.0.1:<port>` base URL for `ANTHROPIC_BASE_URL`. */
    public val baseUrl: String get() = "http://127.0.0.1:$port"
}

/** Why a Claude agent cannot be routed to its selected provider. */
public enum class GatewayUnavailableReason {
    /** The loopback gateway is not running for this profile. */
    GatewayNotRunning,

    /** The provider key is missing. */
    MissingKey,

    /** The provider address is invalid. */
    InvalidBaseUrl,

    /** The provider speaks a protocol this gateway cannot translate. */
    UnsupportedProtocol,
}

/** Routing decision for one Claude Code provider selection. */
public sealed interface ClaudeGatewayRoute {
    /** Native Anthropic provider: Claude Code talks to the provider directly with the real key. */
    public data class Direct(val provider: OwnProvider, val key: String) : ClaudeGatewayRoute

    /** OpenAI Chat/Responses provider: Claude Code talks to the loopback gateway with the gateway token. */
    public data class ViaGateway(
        val provider: OwnProvider,
        val gatewayToken: String,
        val port: Int,
    ) : ClaudeGatewayRoute

    /** The provider cannot be used right now; the caller shows an actionable message. */
    public data class Unavailable(val reason: GatewayUnavailableReason) : ClaudeGatewayRoute
}

/**
 * Decides how Claude Code reaches the selected provider: native Anthropic providers connect directly (never routed
 * through or rewritten by the gateway), OpenAI Chat/Responses providers go through the loopback gateway using the
 * random gateway token as `ANTHROPIC_AUTH_TOKEN`; the real upstream key never enters Claude's settings.
 */
public object ClaudeGatewayRouting {
    /** Computes the route for [protocol] and [providerBaseUrl] with [apiKey] and the running [endpoint]. */
    public fun route(
        protocol: ClaudeUpstreamProtocol,
        providerBaseUrl: String,
        model: String?,
        apiKey: String,
        endpoint: ClaudeGatewayEndpoint?,
    ): ClaudeGatewayRoute {
        val key = apiKey.trim()
        return when {
            protocol == ClaudeUpstreamProtocol.AnthropicMessages -> {
                val base = ClaudeGatewayPaths.anthropicDirectBase(providerBaseUrl)
                when {
                    key.isEmpty() -> ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.MissingKey)
                    base == null -> ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.InvalidBaseUrl)
                    else -> ClaudeGatewayRoute.Direct(OwnProvider(base, model?.trim()?.ifEmpty { null }), key)
                }
            }
            key.isEmpty() -> ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.MissingKey)
            ClaudeGatewayPaths.normalizeBase(providerBaseUrl) == null ->
                ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.InvalidBaseUrl)
            endpoint == null -> ClaudeGatewayRoute.Unavailable(GatewayUnavailableReason.GatewayNotRunning)
            else ->
                ClaudeGatewayRoute.ViaGateway(
                    provider = OwnProvider(endpoint.baseUrl, model?.trim()?.ifEmpty { null }),
                    gatewayToken = endpoint.token,
                    port = endpoint.port,
                )
        }
    }

    /**
     * The stdin payload for [OwnProviderScript] (`settings.json` env): for [ClaudeGatewayRoute.ViaGateway] it carries
     * only the loopback URL and the gateway token; for [ClaudeGatewayRoute.Direct] the native provider URL and key;
     * null when unavailable (nothing is written, so Claude never sees a wrong protocol URL).
     */
    public fun settingsPayload(route: ClaudeGatewayRoute): String? =
        when (route) {
            is ClaudeGatewayRoute.Direct -> OwnProviderScript.apply(route.provider, route.key)
            is ClaudeGatewayRoute.ViaGateway -> OwnProviderScript.apply(route.provider, route.gatewayToken)
            is ClaudeGatewayRoute.Unavailable -> null
        }
}
