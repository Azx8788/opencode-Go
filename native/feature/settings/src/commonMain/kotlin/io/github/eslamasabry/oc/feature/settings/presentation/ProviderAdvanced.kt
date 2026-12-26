package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Assisted
import dev.zacsweers.metro.AssistedFactory
import dev.zacsweers.metro.AssistedInject
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactory
import dev.zacsweers.metrox.viewmodel.ManualViewModelAssistedFactoryKey
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ContextOverrideProblem
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ModelContextLimit
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ModelContextRules
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceConfig
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceResult
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHeader
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderKeyRing
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderTlsPin
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderWireProtocol
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import io.github.eslamasabry.oc.ui.routes.SettingsRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the provider advanced screen reads for one profile + provider. */
public data class ProviderAdvancedSnapshot(
    /** Named key ring metadata (never key values). */
    public val ring: ProviderKeyRing? = null,
    /** Saved balance query configuration. */
    public val balanceConfig: ProviderBalanceConfig = ProviderBalanceConfig(),
    /** Confirmed TLS pins by canonical origin. */
    public val pins: Map<String, ProviderTlsPin> = emptyMap(),
    /** Wire protocol used for the prompt-cache switch. */
    public val protocol: ProviderWireProtocol = ProviderWireProtocol.ChatCompletions,
    /** Effective prompt-cache switch for [protocol]. */
    public val promptCacheKey: Boolean = false,
    /** Saved context override of the current model, if any. */
    public val contextOverride: ModelContextLimit? = null,
    /** Effective context limit (override or fallback). */
    public val effectiveContext: ModelContextLimit? = null,
    /** Custom headers kept raw for editing. */
    public val headers: List<ProviderHeader> = emptyList(),
    /** Hidden built-in template ids. */
    public val hiddenTemplates: Set<String> = emptySet(),
    /** Actual loopback port when the local Claude gateway is running for this profile. */
    public val claudeGatewayPort: Int? = null,
)

/** Port the app binds to the real stores, transport and secret store. */
@Suppress("TooManyFunctions") // one operation per user control on the provider advanced page
public interface ProviderAdvancedPort {
    /** Built-in template ids offered in the provider selector. */
    public val providerIds: List<String>

    /** Loads the snapshot of one profile + provider for [modelId]. */
    public suspend fun load(profileId: String, providerId: String, modelId: String): ProviderAdvancedSnapshot

    /** Adds a named key (validates and writes to the secret store first). */
    public suspend fun addKey(profileId: String, providerId: String, label: String, key: String): Outcome<Unit>

    /** Selects the active key without touching model selection. */
    public suspend fun selectKey(profileId: String, providerId: String, entryId: String): Outcome<Unit>

    /** Removes one key entry. */
    public suspend fun removeKey(profileId: String, providerId: String, entryId: String): Outcome<Unit>

    /** Saves the balance query configuration and runs one read-only query. */
    public suspend fun checkBalance(
        profileId: String,
        providerId: String,
        url: String,
        resultPath: String,
    ): ProviderBalanceResult

    /** Stores a pin only after explicit confirmation. */
    public suspend fun confirmPin(
        profileId: String,
        providerId: String,
        address: String,
        fingerprint: String,
        confirmed: Boolean,
    ): Outcome<Unit>

    /** Removes the pin of an origin. */
    public suspend fun removePin(profileId: String, origin: String): Outcome<Unit>

    /** Persists the prompt-cache switch. */
    public suspend fun savePromptCacheKey(
        profileId: String,
        providerId: String,
        protocol: ProviderWireProtocol,
        enabled: Boolean,
    ): Outcome<Unit>

    /** Saves or clears the per-model context override. */
    public suspend fun saveContext(
        profileId: String,
        providerId: String,
        modelId: String,
        context: String,
        output: String,
    ): Outcome<ModelContextLimit?>

    /** Saves custom headers raw. */
    public suspend fun saveHeaders(profileId: String, providerId: String, headers: List<ProviderHeader>): Outcome<Unit>

    /** Hides one built-in template. */
    public suspend fun hideTemplate(profileId: String, templateId: String): Outcome<Unit>

    /** Restores one hidden built-in template. */
    public suspend fun restoreTemplate(profileId: String, templateId: String): Outcome<Unit>

    /** Actual loopback port when the local Claude gateway is running for [profileId], or null. */
    public fun claudeGatewayPort(profileId: String): Int?

    /** Stops the local Claude gateway for [profileId] and releases its port. */
    public suspend fun stopClaudeGateway(profileId: String)
}

/** Screen state of the provider advanced page; contains no secret values or raw input text. */
public data class ProviderAdvancedUi(
    /** Profile the page edits. */
    public val profileId: String = "",
    /** Provider id selected in the page. */
    public val providerId: String = "openai",
    /** Available template ids. */
    public val providerIds: List<String> = emptyList(),
    /** Ring metadata of the selected provider. */
    public val ring: ProviderKeyRing? = null,
    /** Balance configuration. */
    public val balanceConfig: ProviderBalanceConfig = ProviderBalanceConfig(),
    /** Last balance result. */
    public val balanceResult: ProviderBalanceResult? = null,
    /** True while a balance query runs. */
    public val balanceBusy: Boolean = false,
    /** Confirmed pins of the profile. */
    public val pins: Map<String, ProviderTlsPin> = emptyMap(),
    /** Address waiting for user confirmation. */
    public val pendingPinAddress: String = "",
    /** Fingerprint waiting for user confirmation. */
    public val pendingPinFingerprint: String = "",
    /** True while the trust confirmation dialog is shown. */
    public val pinConfirmOpen: Boolean = false,
    /** Protocol used for the prompt-cache switch. */
    public val protocol: ProviderWireProtocol = ProviderWireProtocol.ChatCompletions,
    /** Effective prompt-cache switch. */
    public val promptCacheKey: Boolean = false,
    /** Model id used for the context override. */
    public val modelId: String = "default",
    /** Saved context override. */
    public val contextOverride: ModelContextLimit? = null,
    /** Effective context limit. */
    public val effectiveContext: ModelContextLimit? = null,
    /** Validation problem of the last context input, if any. */
    public val contextProblem: ContextOverrideProblem? = null,
    /** Custom headers kept raw. */
    public val headers: List<ProviderHeader> = emptyList(),
    /** Hidden template ids. */
    public val hiddenTemplates: Set<String> = emptySet(),
    /** Loopback port of the running local Claude gateway, or null when it is not running. */
    public val claudeGatewayPort: Int? = null,
    /** Plain result message (never raw exception text). */
    public val message: String? = null,
) {
    /** Prints counts only; never header values or key material. */
    override fun toString(): String =
        "ProviderAdvancedUi(profileId=$profileId, providerId=$providerId, keys=${ring?.keys?.size ?: 0}, " +
            "pins=${pins.size}, headers=${headers.size}, hidden=${hiddenTemplates.size})"
}

/** View model of the provider advanced settings page. */
@Suppress("TooManyFunctions") // one action per control on the provider advanced page
@AssistedInject
public class ProviderAdvancedViewModel(
    @Assisted private val route: SettingsRoute.ProviderAdvanced,
    private val port: ProviderAdvancedPort,
    private val nav: AppNavigator,
) : ViewModel() {
    private val mutable =
        MutableStateFlow(ProviderAdvancedUi(profileId = route.profileId, providerId = route.providerId))
    /** Current screen state. */
    public val state: StateFlow<ProviderAdvancedUi> = mutable.asStateFlow()

    /** Assisted factory for the route entry. */
    @AssistedFactory
    @ManualViewModelAssistedFactoryKey
    @ContributesIntoMap(AppScope::class)
    public fun interface Factory : ManualViewModelAssistedFactory {
        /** Creates the view model for [route]. */
        public fun create(@Assisted route: SettingsRoute.ProviderAdvanced): ProviderAdvancedViewModel
    }

    init {
        refresh()
    }

    /** Reloads the snapshot of the selected profile + provider. */
    public fun refresh() {
        viewModelScope.launch { reload() }
    }

    /** Switches the provider shown in the page. */
    public fun selectProvider(providerId: String) {
        mutable.update { it.copy(providerId = providerId, message = null, balanceResult = null) }
        refresh()
    }

    /** Sets the model id used for context override lookups. */
    public fun selectModel(modelId: String) {
        mutable.update { it.copy(modelId = modelId.ifBlank { "default" }) }
        refresh()
    }

    /** Adds a named key; the key value goes straight to the port. */
    public fun addKey(label: String, key: String) {
        val current = state.value
        viewModelScope.launch {
            val result = port.addKey(current.profileId, current.providerId, label, key)
            mutable.update { it.copy(message = if (result is Outcome.Ok) "Key saved" else "Could not save key") }
            reload()
        }
    }

    /** Selects an active key. */
    public fun selectKey(entryId: String) {
        val current = state.value
        viewModelScope.launch {
            port.selectKey(current.profileId, current.providerId, entryId)
            reload()
        }
    }

    /** Removes one key. */
    public fun removeKey(entryId: String) {
        val current = state.value
        viewModelScope.launch {
            val result = port.removeKey(current.profileId, current.providerId, entryId)
            mutable.update { it.copy(message = if (result is Outcome.Ok) "Key removed" else "Could not remove key") }
            reload()
        }
    }

    /** Runs one read-only balance query with the typed URL and JSON path. */
    public fun checkBalance(url: String, resultPath: String) {
        val current = state.value
        mutable.update { it.copy(balanceBusy = true, balanceResult = null) }
        viewModelScope.launch {
            val result = port.checkBalance(current.profileId, current.providerId, url, resultPath)
            mutable.update { it.copy(balanceBusy = false, balanceResult = result) }
            reload()
        }
    }

    /** Opens the trust confirmation for the typed address and fingerprint (nothing is stored yet). */
    public fun requestPinConfirm(address: String, fingerprint: String) {
        mutable.update {
            it.copy(pendingPinAddress = address, pendingPinFingerprint = fingerprint, pinConfirmOpen = true)
        }
    }

    /** Stores the pending pin after explicit user confirmation. */
    public fun confirmPendingPin() {
        val current = state.value
        mutable.update { it.copy(pinConfirmOpen = false) }
        viewModelScope.launch {
            val result =
                port.confirmPin(
                    current.profileId,
                    current.providerId,
                    current.pendingPinAddress,
                    current.pendingPinFingerprint,
                    confirmed = true,
                )
            mutable.update {
                it.copy(
                    pendingPinAddress = "",
                    pendingPinFingerprint = "",
                    message = if (result is Outcome.Ok) "Certificate pin saved" else "Could not save the pin",
                )
            }
            reload()
        }
    }

    /** Dismisses the trust confirmation without storing anything. */
    public fun dismissPinConfirm() {
        mutable.update { it.copy(pinConfirmOpen = false, pendingPinAddress = "", pendingPinFingerprint = "") }
    }

    /** Removes the pin of an origin. */
    public fun removePin(origin: String) {
        val current = state.value
        viewModelScope.launch {
            port.removePin(current.profileId, origin)
            reload()
        }
    }

    /** Persists the prompt-cache switch. */
    public fun setPromptCacheKey(enabled: Boolean) {
        val current = state.value
        viewModelScope.launch {
            port.savePromptCacheKey(current.profileId, current.providerId, current.protocol, enabled)
            reload()
        }
    }

    /** Validates and saves the context override (blank context clears it). */
    public fun saveContext(context: String, output: String) {
        val current = state.value
        val problem = ModelContextRules.validate(context, output)
        mutable.update { it.copy(contextProblem = problem) }
        if (problem != null) return
        viewModelScope.launch {
            val result = port.saveContext(current.profileId, current.providerId, current.modelId, context, output)
            mutable.update { it.copy(message = if (result is Outcome.Ok) "Context window saved" else "Could not save") }
            reload()
        }
    }

    /** Clears the context override of the current model. */
    public fun clearContext() {
        saveContext("", "")
    }

    /** Saves the full header list raw. */
    public fun saveHeaders(headers: List<ProviderHeader>) {
        val current = state.value
        viewModelScope.launch {
            port.saveHeaders(current.profileId, current.providerId, headers)
            reload()
        }
    }

    /** Hides one built-in template. */
    public fun hideTemplate(templateId: String) {
        val current = state.value
        viewModelScope.launch {
            port.hideTemplate(current.profileId, templateId)
            reload()
        }
    }

    /** Restores one hidden template. */
    public fun restoreTemplate(templateId: String) {
        val current = state.value
        viewModelScope.launch {
            port.restoreTemplate(current.profileId, templateId)
            reload()
        }
    }

    /** Stops the local Claude gateway and releases its loopback port. */
    public fun stopClaudeGateway() {
        val current = state.value
        viewModelScope.launch {
            port.stopClaudeGateway(current.profileId)
            reload()
        }
    }

    /** Leaves the page. */
    public fun back(): Unit = nav.back()

    private suspend fun reload() {
        val current = state.value
        val snapshot = port.load(current.profileId, current.providerId, current.modelId)
        mutable.update {
            it.copy(
                providerIds = port.providerIds,
                ring = snapshot.ring,
                balanceConfig = snapshot.balanceConfig,
                pins = snapshot.pins,
                protocol = snapshot.protocol,
                promptCacheKey = snapshot.promptCacheKey,
                contextOverride = snapshot.contextOverride,
                effectiveContext = snapshot.effectiveContext,
                headers = snapshot.headers,
                hiddenTemplates = snapshot.hiddenTemplates,
                claudeGatewayPort = snapshot.claudeGatewayPort,
            )
        }
    }
}
