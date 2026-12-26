package io.github.eslamasabry.opencode_mobile.graph

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.RefusalReason
import io.github.eslamasabry.oc.core.common.ids.ProfileId
import io.github.eslamasabry.oc.core.common.map
import io.github.eslamasabry.oc.core.data.kv.KeyValueStore
import io.github.eslamasabry.oc.core.data.kv.PrefType
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.core.data.lane.WriterLane
import io.github.eslamasabry.oc.core.data.scope.KeyScope
import io.github.eslamasabry.oc.core.data.scope.KeyShape
import io.github.eslamasabry.oc.core.data.scope.ProfileScope
import io.github.eslamasabry.oc.core.model.ServerOrigin
import io.github.eslamasabry.oc.core.net.HttpClientFactory
import io.github.eslamasabry.oc.core.net.TransportSpec
import io.github.eslamasabry.oc.core.security.AddressRules
import io.github.eslamasabry.oc.core.security.Redactor
import io.github.eslamasabry.oc.engine.agents.AgentId
import io.github.eslamasabry.oc.engine.agents.providers.OwnProviderStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.BuiltinProviderTemplates
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ModelContextLimit
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ModelContextOverrideStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceClient
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceConfig
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceConfigStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceOptions
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceResult
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderCompatibilityStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHeader
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHeaderStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHttpRequest
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHttpResponse
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHttpTransport
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderKeyRingKeys
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderKeyRingStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderOrigins
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderPrefs
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderPrefsEdit
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderSecrets
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderTlsPinStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderTransportFailure
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderTransportKind
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderVisibilityStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderWireProtocol
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedPort
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedSnapshot
import io.ktor.client.request.header
import io.ktor.client.request.setBody
import io.ktor.client.request.url
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpMethod
import io.ktor.utils.io.readAvailable
import java.util.UUID
import kotlin.time.Clock

/** [ProviderPrefs] over the Native preference store, one profile lane per write. */
internal class KvProviderPrefs(private val store: KeyValueStore, private val lane: WriterLane) : ProviderPrefs {
    override fun string(key: String): String? = (store.get(key) as? PrefValue.Str)?.value

    override fun stringList(key: String): List<String>? = (store.get(key) as? PrefValue.StrList)?.value

    override fun keys(prefix: String): Set<String> = store.keys(prefix)

    override suspend fun commit(edit: ProviderPrefsEdit.() -> Unit): Outcome<Unit> =
        store.commit(lane) {
            val target = this
            object : ProviderPrefsEdit {
                override fun putString(key: String, value: String) = target.putString(key, value)

                override fun putStringList(key: String, value: List<String>) = target.putStringList(key, value)

                override fun remove(key: String) = target.remove(key)
            }.edit()
        }
}

/** [ProviderSecrets] over the Native secret store. */
internal class StoreProviderSecrets(private val stores: PreviewStores) : ProviderSecrets {
    override suspend fun read(name: String): Outcome<String?> = stores.secrets.read(name)

    override suspend fun write(name: String, value: String): Outcome<Unit> = stores.secrets.write(name, value)

    override suspend fun delete(name: String): Outcome<Unit> = stores.secrets.delete(name)

    override suspend fun names(prefix: String): Outcome<Set<String>> = stores.secrets.names(prefix)
}

/**
 * Real HTTP transport for provider calls: uses the app's hardened [HttpClientFactory] (OkHttp engine with the trust
 * gate, no redirects, no retry), passes the confirmed leaf pin into [TransportSpec.pinnedLeafSha256] so the TLS
 * handshake itself fails closed, and converts every transport error into a value-only [ProviderTransportFailure].
 */
internal class HttpClientProviderTransport(private val http: HttpClientFactory) : ProviderHttpTransport {
    override suspend fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
        val origin = ProviderOrigins.originOf(request.url)?.let(::parseOrigin)
            ?: throw ProviderTransportFailure(ProviderTransportKind.Network)
        val spec =
            TransportSpec(
                origin = origin,
                hostClass = AddressRules.classify(origin.host),
                cleartextPermitted = false,
                pinnedLeafSha256 = request.pinnedLeafSha256?.let(ProviderOrigins::hexToBytes),
                connectTimeoutMs = minOf(request.timeoutMs, DEFAULT_CONNECT_TIMEOUT_MS),
                readTimeoutMs = request.timeoutMs,
            )
        val client = http.create(spec)
        try {
            val outcome =
                client.exchangeAnswer(
                    build = {
                        method =
                            when (request.method.uppercase()) {
                                "POST" -> HttpMethod.Post
                                "PUT" -> HttpMethod.Put
                                "DELETE" -> HttpMethod.Delete
                                else -> HttpMethod.Get
                            }
                        url(request.url)
                        request.headers.forEach { (name, value) -> header(name, value) }
                        request.body?.let { setBody(it) }
                    },
                    read = { response ->
                        val channel = response.bodyAsChannel()
                        val buffer = ByteArray(MAX_RESPONSE_BYTES + 1)
                        var size = 0
                        while (size < buffer.size) {
                            val read = channel.readAvailable(buffer, size, buffer.size - size)
                            if (read < 0) break
                            size += read
                        }
                        val bytes = buffer.copyOf(minOf(size, MAX_RESPONSE_BYTES))
                        ProviderHttpResponse(response.status.value, bytes.decodeToString())
                    },
                )
            return when (outcome) {
                is Outcome.Ok -> outcome.value
                is Outcome.Failed -> throw ProviderTransportFailure(kindOf(outcome.failure))
            }
        } finally {
            client.close()
        }
    }

    private fun parseOrigin(canonical: String): ServerOrigin? {
        val schemeEnd = canonical.indexOf("://")
        val scheme = if (schemeEnd > 0) canonical.substring(0, schemeEnd) else ""
        val hostPort = if (schemeEnd > 0) canonical.substring(schemeEnd + SCHEME_SEPARATOR_LENGTH) else ""
        val colon = hostPort.lastIndexOf(':')
        val host = if (colon > 0) hostPort.substring(0, colon).removePrefix("[").removeSuffix("]") else ""
        val port = if (colon > 0) hostPort.substring(colon + 1).toIntOrNull() else null
        return if (scheme.isNotEmpty() && host.isNotEmpty() && port != null) ServerOrigin(scheme, host, port) else null
    }

    private fun kindOf(failure: Failure): ProviderTransportKind =
        when (failure) {
            is Failure.TimedOut -> ProviderTransportKind.Timeout
            is Failure.Certificate -> ProviderTransportKind.Tls
            is Failure.Refused -> {
                val refused =
                    failure.reason == RefusalReason.OriginChanged ||
                        failure.reason == RefusalReason.CredentialsInUrl ||
                        failure.reason == RefusalReason.PinNeedsHttps ||
                        failure.reason == RefusalReason.CleartextNotConfirmed
                if (refused) ProviderTransportKind.Tls else ProviderTransportKind.Network
            }
            else -> ProviderTransportKind.Network
        }

    private companion object {
        private const val MAX_RESPONSE_BYTES = 1_048_576
        private const val DEFAULT_CONNECT_TIMEOUT_MS = 8_000L
        private const val SCHEME_SEPARATOR_LENGTH = 3
    }
}

/**
 * App binding of the provider advanced settings port: real key ring (secret store + prefs metadata), balance client,
 * TLS pin store, compatibility store, context override store, header store and template visibility store.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<ProviderAdvancedPort>())
@Inject
@Suppress("TooManyFunctions") // implements the provider advanced port (one method per store operation)
class AndroidProviderAdvancedPort(
    private val stores: PreviewStores,
    private val redactor: Redactor,
    private val clock: Clock,
    private val http: HttpClientFactory,
    private val claudeGateway: AppClaudeGateway,
) : ProviderAdvancedPort {
    private val transport = HttpClientProviderTransport(http)

    override val providerIds: List<String> = BuiltinProviderTemplates.all.map { it.id }

    override suspend fun load(profileId: String, providerId: String, modelId: String): ProviderAdvancedSnapshot {
        val prefs = prefs(profileId)
        val protocol = BuiltinProviderTemplates.byId(providerId)?.protocol ?: ProviderWireProtocol.ChatCompletions
        val contextStore = ModelContextOverrideStore(prefs)
        val override = contextStore.get(profileId, providerId, modelId)
        val effective = contextStore.resolve(profileId, providerId, modelId, endpointModelEntry = null)
        return ProviderAdvancedSnapshot(
            ring = (ringStore(profileId).ring(profileId, providerId) as? Outcome.Ok)?.value,
            balanceConfig = ProviderBalanceConfigStore(prefs).load(profileId, providerId),
            pins = ProviderTlsPinStore(prefs, clock).pins(profileId),
            protocol = protocol,
            promptCacheKey = ProviderCompatibilityStore(prefs).promptCacheKey(profileId, providerId, protocol),
            contextOverride = override,
            effectiveContext = effective,
            headers = ProviderHeaderStore(prefs).load(profileId, providerId),
            hiddenTemplates = ProviderVisibilityStore(prefs).hidden(profileId),
            claudeGatewayPort = claudeGateway.activeEndpoint(ProfileId(profileId))?.port,
        )
    }

    override suspend fun addKey(profileId: String, providerId: String, label: String, key: String): Outcome<Unit> =
        ringStore(profileId).add(profileId, providerId, label, key).map { }

    override suspend fun selectKey(profileId: String, providerId: String, entryId: String): Outcome<Unit> =
        ringStore(profileId).select(profileId, providerId, entryId)

    override suspend fun removeKey(profileId: String, providerId: String, entryId: String): Outcome<Unit> =
        ringStore(profileId).remove(profileId, providerId, entryId).map { }

    override suspend fun checkBalance(
        profileId: String,
        providerId: String,
        url: String,
        resultPath: String,
    ): ProviderBalanceResult {
        val prefs = prefs(profileId)
        val config = ProviderBalanceConfig(enabled = true, url = url.trim(), resultPath = resultPath.trim())
        ProviderBalanceConfigStore(prefs).save(profileId, providerId, config)
        val baseUrl = BuiltinProviderTemplates.byId(providerId)?.baseUrl
            ?: return ProviderBalanceResult.Unknown(
                io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.BalanceFailureReason.InvalidUrl,
            )
        val apiKey = (ringStore(profileId).activeKey(profileId, providerId) as? Outcome.Ok)?.value.orEmpty()
        val pinned = ProviderTlsPinStore(prefs, clock).pinnedLeafHexFor(profileId, baseUrl)
        val headers = ProviderHeaderStore(prefs).sanitizedForSend(profileId, providerId).headers
        return ProviderBalanceClient(transport).fetch(
            config = config,
            baseUrl = baseUrl,
            apiKey = apiKey,
            options = ProviderBalanceOptions(customHeaders = headers, allowCrossOrigin = false),
            pinnedLeafSha256 = pinned,
        )
    }

    override suspend fun confirmPin(
        profileId: String,
        providerId: String,
        address: String,
        fingerprint: String,
        confirmed: Boolean,
    ): Outcome<Unit> =
        ProviderTlsPinStore(prefs(profileId), clock).confirmPin(profileId, address, fingerprint, confirmed).map { }

    override suspend fun removePin(profileId: String, origin: String): Outcome<Unit> =
        ProviderTlsPinStore(prefs(profileId), clock).removePin(profileId, origin)

    override suspend fun savePromptCacheKey(
        profileId: String,
        providerId: String,
        protocol: ProviderWireProtocol,
        enabled: Boolean,
    ): Outcome<Unit> =
        ProviderCompatibilityStore(prefs(profileId)).savePromptCacheKey(profileId, providerId, protocol, enabled)

    override suspend fun saveContext(
        profileId: String,
        providerId: String,
        modelId: String,
        context: String,
        output: String,
    ): Outcome<ModelContextLimit?> =
        ModelContextOverrideStore(prefs(profileId)).save(profileId, providerId, modelId, context, output)

    override suspend fun saveHeaders(
        profileId: String,
        providerId: String,
        headers: List<ProviderHeader>,
    ): Outcome<Unit> = ProviderHeaderStore(prefs(profileId)).save(profileId, providerId, headers)

    override suspend fun hideTemplate(profileId: String, templateId: String): Outcome<Unit> =
        ProviderVisibilityStore(prefs(profileId)).hide(profileId, templateId)

    override suspend fun restoreTemplate(profileId: String, templateId: String): Outcome<Unit> {
        val visibility = ProviderVisibilityStore(prefs(profileId))
        return visibility.setHidden(profileId, visibility.hidden(profileId) - templateId)
    }

    override fun claudeGatewayPort(profileId: String): Int? =
        claudeGateway.activeEndpoint(ProfileId(profileId))?.port

    override suspend fun stopClaudeGateway(profileId: String): Unit = claudeGateway.stop(ProfileId(profileId))

    private fun prefs(profileId: String): KvProviderPrefs =
        KvProviderPrefs(stores.prefs, stores.lanes.forProfile(ProfileId(profileId)))

    private fun ringStore(profileId: String): ProviderKeyRingStore {
        val lane = stores.lanes.forProfile(ProfileId(profileId))
        val legacy =
            OwnProviderStore(KvAgentPrefs(stores.prefs, lane), StoreSecrets(stores), redactor::registerSecret)
        return ProviderKeyRingStore(
            prefs = KvProviderPrefs(stores.prefs, lane),
            secrets = StoreProviderSecrets(stores),
            clock = clock,
            newId = { UUID.randomUUID().toString().replace("-", "").take(NEW_ID_LENGTH) },
            registerSecret = redactor::registerSecret,
            legacyKeyFallback = { owner, _ ->
                (legacy.key(ProfileId(owner), AgentId.CLAUDE) as? Outcome.Ok)?.value
            },
        )
    }

    private companion object {
        private const val NEW_ID_LENGTH = 24
    }
}

/** Profile deletion finds the provider key-ring secrets and every provider advanced preference family. */
internal object ProviderAdvancedSweep {
    fun register(scope: ProfileScope) {
        scope.registerSecret(ProviderKeyRingKeys.SECRET_PREFIX, ":engine:integrations-catalog")
        val shapes =
            listOf(
                Triple(ProviderKeyRingKeys.META_PREFIX, PrefType.Str, "provider key ring metadata (never key values)"),
                Triple(ProviderTlsPinStore.PREFIX, PrefType.Str, "confirmed provider TLS pins per origin"),
                Triple(ProviderHeaderStore.PREFIX, PrefType.Str, "provider custom headers"),
                Triple(ModelContextOverrideStore.PREFIX, PrefType.Str, "provider model context overrides"),
                Triple(ProviderBalanceConfigStore.PREFIX, PrefType.Str, "provider balance query config"),
                Triple(ProviderCompatibilityStore.PREFIX, PrefType.Str, "provider compatibility switch"),
                Triple(ProviderVisibilityStore.PREFIX, PrefType.StrList, "hidden built-in provider templates"),
            )
        for ((prefix, type, why) in shapes) {
            scope.register(KeyShape(prefix, KeyScope.Profile, type, ":engine:integrations-catalog", why))
        }
    }
}
