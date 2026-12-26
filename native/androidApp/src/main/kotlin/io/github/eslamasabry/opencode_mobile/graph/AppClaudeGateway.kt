package io.github.eslamasabry.opencode_mobile.graph

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.ok
import io.github.eslamasabry.oc.core.common.ids.ProfileId
import io.github.eslamasabry.oc.core.net.HttpClientFactory
import io.github.eslamasabry.oc.core.security.Redactor
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayAuth
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayEndpoint
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayPaths
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayProtocols
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayRouting
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayStore
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import io.github.eslamasabry.oc.engine.agents.claude.gateway.GatewayUnavailableReason
import io.github.eslamasabry.oc.engine.agents.providers.OwnProvider
import io.github.eslamasabry.oc.engine.agents.providers.OwnProviderScript
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.BuiltinProviderTemplates
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderWireProtocol
import io.github.eslamasabry.oc.android.claudegateway.ClaudeGatewayConfig
import io.github.eslamasabry.oc.android.claudegateway.ClaudeGatewayServer
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Outcome of preparing Claude Code's `settings.json` for one own-provider save. */
public sealed interface ClaudeGatewayPreparation {
    /** Stdin for [OwnProviderScript]; for OpenAI providers this carries only the loopback URL and gateway token. */
    public data class Ready(
        public val stdin: String,
        public val viaGateway: Boolean,
        public val port: Int?,
    ) : ClaudeGatewayPreparation

    /** The provider cannot be reached right now; nothing is written to Claude Code's settings. */
    public data class Unavailable(public val reason: GatewayUnavailableReason) : ClaudeGatewayPreparation
}

/**
 * App-level lifecycle of the loopback Claude gateway. Native Anthropic providers talk straight to their endpoint;
 * OpenAI Chat Completions / Responses providers get a `127.0.0.1` translator with a per-profile random local token,
 * and only this server ever sees the real upstream key (from the secure store). At most one server is active: saving a
 * different provider, profile, protocol or key stops the previous one and releases its port.
 */
@SingleIn(AppScope::class)
@Inject
public class AppClaudeGateway(
    private val stores: PreviewStores,
    private val dispatchers: AppDispatchers,
    private val http: HttpClientFactory,
    private val redactor: Redactor,
) {
    private val lane = Mutex()
    private val secureRandom = SecureRandom()
    private var active: Running? = null

    /** Prepares the settings payload, starting or reusing the loopback server when the provider is OpenAI-wire. */
    public suspend fun prepare(
        owner: ProfileId,
        endpoint: String,
        key: String,
        model: String?,
    ): Outcome<ClaudeGatewayPreparation> =
        lane.withLock {
            val normalized = ClaudeGatewayPaths.normalizeBase(endpoint)
            if (normalized == null) {
                stopLocked()
                return@withLock ClaudeGatewayPreparation.Unavailable(GatewayUnavailableReason.InvalidBaseUrl).ok()
            }
            val protocol = protocolFor(owner, normalized)
            when {
                protocol == ClaudeUpstreamProtocol.AnthropicMessages -> {
                    stopLocked()
                    val base = ClaudeGatewayPaths.anthropicDirectBase(normalized) ?: normalized
                    val direct = OwnProvider(base, model?.trim()?.ifEmpty { null })
                    ClaudeGatewayPreparation.Ready(OwnProviderScript.apply(direct, key), false, null).ok()
                }
                protocol == null -> {
                    stopLocked()
                    ClaudeGatewayPreparation.Unavailable(GatewayUnavailableReason.UnsupportedProtocol).ok()
                }
                key.isBlank() -> {
                    stopLocked()
                    ClaudeGatewayPreparation.Unavailable(GatewayUnavailableReason.MissingKey).ok()
                }
                else -> prepareGateway(owner, normalized, protocol, key, model)
            }
        }

    /** Stops the running gateway when it belongs to [owner], releasing its loopback port. */
    public suspend fun stop(owner: ProfileId): Unit =
        lane.withLock {
            if (active?.owner == owner) stopLocked()
        }

    /** The endpoint of the running loopback gateway for [owner], or null when it is not running. */
    public fun activeEndpoint(owner: ProfileId): ClaudeGatewayEndpoint? =
        active?.takeIf { it.owner == owner }?.endpoint

    /** The upstream protocol chosen for [owner]'s [baseUrl], or null when the gateway cannot translate it. */
    public fun protocolFor(owner: ProfileId, baseUrl: String): ClaudeUpstreamProtocol? {
        val normalized = ClaudeGatewayPaths.normalizeBase(baseUrl) ?: return null
        val providerId =
            BuiltinProviderTemplates.all.firstOrNull { ClaudeGatewayPaths.normalizeBase(it.baseUrl) == normalized }?.id
        val store = gatewayStore(owner)
        val binding = providerId?.let { store.binding(owner.raw, it)?.protocol }
        val legacyNative =
            providerId?.let { id ->
                store.legacy(owner.raw, id)?.let {
                    it.useNativeAnthropic == true || it.auth == ClaudeGatewayAuth.ApiKey
                }
            } ?: false
        val template = providerId?.let { BuiltinProviderTemplates.byId(it)?.protocol }
        return ClaudeGatewayProtocols.resolve(
            baseUrl = normalized,
            binding = binding,
            legacyPreferNative = legacyNative,
            templateProtocol = template?.toUpstream(),
            templateUnsupported = template == ProviderWireProtocol.Google,
        )
    }

    private suspend fun prepareGateway(
        owner: ProfileId,
        normalized: String,
        protocol: ClaudeUpstreamProtocol,
        key: String,
        model: String?,
    ): Outcome<ClaudeGatewayPreparation> {
        val store = gatewayStore(owner)
        return when (val read = store.gatewayToken(owner.raw)) {
            is Outcome.Failed -> read
            is Outcome.Ok -> {
                val signature = signatureOf(normalized, protocol, key, model)
                val config =
                    ClaudeGatewayConfig(
                        baseUrl = normalized,
                        protocol = protocol,
                        auth = ClaudeGatewayAuth.Bearer,
                        apiKey = key,
                        model = model?.trim()?.ifEmpty { null },
                    )
                val endpoint =
                    active?.takeIf { it.owner == owner && it.signature == signature }?.endpoint
                        ?: startLocked(owner, config, read.value, signature)
                val stdin =
                    endpoint?.let {
                        ClaudeGatewayRouting.settingsPayload(
                            ClaudeGatewayRouting.route(protocol, normalized, model, key, it),
                        )
                    }
                if (endpoint != null && stdin != null) {
                    ClaudeGatewayPreparation.Ready(stdin, viaGateway = true, port = endpoint.port).ok()
                } else {
                    ClaudeGatewayPreparation.Unavailable(GatewayUnavailableReason.GatewayNotRunning).ok()
                }
            }
        }
    }

    private fun startLocked(
        owner: ProfileId,
        config: ClaudeGatewayConfig,
        token: String,
        signature: String,
    ): ClaudeGatewayEndpoint? {
        stopLocked()
        val server =
            ClaudeGatewayServer(
                config = config,
                token = token,
                http = http,
                dispatchers = dispatchers,
                redact = redactor::redact,
            )
        return when (val started = server.start()) {
            is Outcome.Failed -> null
            is Outcome.Ok -> {
                active = Running(owner, server, started.value, signature)
                started.value
            }
        }
    }

    private fun stopLocked() {
        active?.server?.stop()
        active = null
    }

    private fun gatewayStore(owner: ProfileId): ClaudeGatewayStore =
        ClaudeGatewayStore(
            prefs = KvAgentPrefs(stores.prefs, stores.lanes.forProfile(owner)),
            secrets = StoreSecrets(stores),
            newToken = ::newToken,
            registerSecret = redactor::registerSecret,
        )

    private fun newToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(bytes)
        return hex(bytes)
    }

    private fun signatureOf(
        base: String,
        protocol: ClaudeUpstreamProtocol,
        key: String,
        model: String?,
    ): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(
            "$base\u0000${protocol.name}\u0000${model.orEmpty()}\u0000$key".toByteArray(Charsets.UTF_8),
        )
        return hex(digest)
    }

    private data class Running(
        val owner: ProfileId,
        val server: ClaudeGatewayServer,
        val endpoint: ClaudeGatewayEndpoint,
        val signature: String,
    )

    private companion object {
        private const val TOKEN_BYTES = 32
    }
}

private const val BYTE_MASK = 0xff
private const val HEX_MASK = 0x0f
private const val HEX_SHIFT = 4
private const val HEX = "0123456789abcdef"

private fun hex(bytes: ByteArray): String =
    bytes.joinToString("") { byte ->
        val unsigned = byte.toInt() and BYTE_MASK
        "${HEX[unsigned ushr HEX_SHIFT]}${HEX[unsigned and HEX_MASK]}"
    }

private fun ProviderWireProtocol.toUpstream(): ClaudeUpstreamProtocol? =
    when (this) {
        ProviderWireProtocol.ChatCompletions -> ClaudeUpstreamProtocol.ChatCompletions
        ProviderWireProtocol.Responses -> ClaudeUpstreamProtocol.Responses
        ProviderWireProtocol.Anthropic -> ClaudeUpstreamProtocol.AnthropicMessages
        ProviderWireProtocol.Google -> null
    }
