package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.BuiltinProviderTemplates
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ContextOverrideProblem
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderBalanceResult
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHeader
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderHeaderRules
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderOrigins
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedUi
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedViewModel
import io.github.eslamasabry.oc.ui.design.tokens.Space
import io.github.eslamasabry.oc.ui.kit.KitButton
import io.github.eslamasabry.oc.ui.kit.KitButtonRole
import io.github.eslamasabry.oc.ui.kit.frame.KitScreen
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenEdges
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenWidth
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBar
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBarExit
import io.github.eslamasabry.oc.ui.kit.frame.kitPageScrollState
import io.github.eslamasabry.oc.ui.kit.input.KitField
import io.github.eslamasabry.oc.ui.kit.input.KitFieldKind
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirm
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmKind
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmSpec
import io.github.eslamasabry.oc.ui.kit.row.KitRow
import io.github.eslamasabry.oc.ui.kit.row.KitRowGroup
import io.github.eslamasabry.oc.ui.kit.row.KitRowTrailing
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.kit.row.KitSwitchRow
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.claudeGwNotRunning
import io.github.eslamasabry.oc.ui.words.res.claudeGwRunning
import io.github.eslamasabry.oc.ui.words.res.claudeGwStop
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import io.github.eslamasabry.oc.ui.words.res.provAdvActive
import io.github.eslamasabry.oc.ui.words.res.provAdvAddHeader
import io.github.eslamasabry.oc.ui.words.res.provAdvAddKey
import io.github.eslamasabry.oc.ui.words.res.provAdvBalanceCheck
import io.github.eslamasabry.oc.ui.words.res.provAdvBalancePath
import io.github.eslamasabry.oc.ui.words.res.provAdvBalanceTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvBalanceUnknown
import io.github.eslamasabry.oc.ui.words.res.provAdvBalanceUrl
import io.github.eslamasabry.oc.ui.words.res.provAdvClearContext
import io.github.eslamasabry.oc.ui.words.res.provAdvContextOutput
import io.github.eslamasabry.oc.ui.words.res.provAdvContextTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvContextWindow
import io.github.eslamasabry.oc.ui.words.res.provAdvHeaderName
import io.github.eslamasabry.oc.ui.words.res.provAdvHeaderTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvHeaderValue
import io.github.eslamasabry.oc.ui.words.res.provAdvHideTemplate
import io.github.eslamasabry.oc.ui.words.res.provAdvKeyLabel
import io.github.eslamasabry.oc.ui.words.res.provAdvKeyValue
import io.github.eslamasabry.oc.ui.words.res.provAdvKeysTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvModelId
import io.github.eslamasabry.oc.ui.words.res.provAdvPinAction
import io.github.eslamasabry.oc.ui.words.res.provAdvPinAddress
import io.github.eslamasabry.oc.ui.words.res.provAdvPinConfirmTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvPinFingerprint
import io.github.eslamasabry.oc.ui.words.res.provAdvPinReview
import io.github.eslamasabry.oc.ui.words.res.provAdvPinTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvProblemNumber
import io.github.eslamasabry.oc.ui.words.res.provAdvProblemTooLarge
import io.github.eslamasabry.oc.ui.words.res.provAdvPromptCacheSupport
import io.github.eslamasabry.oc.ui.words.res.provAdvPromptCacheTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvProviderLabel
import io.github.eslamasabry.oc.ui.words.res.provAdvRemoveActiveKey
import io.github.eslamasabry.oc.ui.words.res.provAdvSaveContext
import io.github.eslamasabry.oc.ui.words.res.provAdvTemplatesTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvTitle
import org.jetbrains.compose.resources.stringResource

/**
 * Provider advanced settings (Phase 2.1): named keys, balance, TLS pin, prompt_cache_key, context window,
 * custom headers and template visibility, assembled from kit parts only.
 */
@Composable
public fun ProviderAdvancedScreen(
    ui: ProviderAdvancedUi,
    vm: ProviderAdvancedViewModel,
) {
    KitScreen(
        topBar = {
            KitTopBar(
                title = stringResource(Res.string.provAdvTitle),
                exit = KitTopBarExit.Back,
                exitLabel = stringResource(Res.string.kitTopBarBack),
                onExit = vm::back,
            )
        },
        width = KitScreenWidth.Reading,
        edges = KitScreenEdges.Bleed,
    ) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(kitPageScrollState())
                .padding(top = Space.S2.dp, bottom = Space.S6.dp),
            verticalArrangement = Arrangement.spacedBy(Space.S3.dp),
        ) {
            ui.message?.let { KitNotice(it) }
            ProviderSelector(ui, vm)
            KeyRingSection(ui, vm)
            BalanceSection(ui, vm)
            TlsPinSection(ui, vm)
            CompatibilitySection(ui, vm)
            ContextSection(ui, vm)
            HeadersSection(ui, vm)
            ClaudeGatewaySection(ui, vm)
            TemplatesSection(ui, vm)
        }
    }
    val pending = ui.pendingPinAddress to ui.pendingPinFingerprint
    val old = ui.pins[ProviderOrigins.originOf(pending.first).orEmpty()]?.fingerprintSha256
    val consequences =
        buildList {
            add("${pending.first} · ${ProviderOrigins.colonHex(pending.second)}")
            if (old != null && old != pending.second) add("Old: ${ProviderOrigins.colonHex(old)}")
        }
    KitConfirm(
        spec =
            if (ui.pinConfirmOpen) {
                KitConfirmSpec(
                    title = stringResource(Res.string.provAdvPinConfirmTitle),
                    confirmLabel = stringResource(Res.string.provAdvPinAction),
                    kind = KitConfirmKind.Neutral,
                    body = stringResource(Res.string.provAdvPinFingerprint),
                    consequences = consequences,
                )
            } else {
                null
            },
        onConfirm = vm::confirmPendingPin,
        onCancel = vm::dismissPinConfirm,
    )
}

@Composable
private fun ProviderSelector(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvProviderLabel))
    KitRowGroup {
        ui.providerIds.forEach { id ->
            KitRow(
                title = id,
                supporting = BuiltinProviderTemplates.byId(id)?.baseUrl,
                selected = id == ui.providerId,
                trailing = if (id == ui.providerId) KitRowTrailing.Check else KitRowTrailing.Chevron,
                onClick = { vm.selectProvider(id) },
            )
        }
    }
}

@Composable
private fun KeyRingSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvKeysTitle))
    KitRowGroup {
        ui.ring?.keys.orEmpty().forEach { entry ->
            val active = ui.ring?.activeId == entry.id
            KitRow(
                title = entry.label,
                supporting = entry.preview + if (active) " · ${stringResource(Res.string.provAdvActive)}" else "",
                selected = active,
                trailing = if (active) KitRowTrailing.Check else KitRowTrailing.Chevron,
                onClick = { vm.selectKey(entry.id) },
            )
        }
    }
    val label = rememberTextFieldState()
    val key = rememberTextFieldState()
    KitField(state = label, label = stringResource(Res.string.provAdvKeyLabel))
    KitField(state = key, label = stringResource(Res.string.provAdvKeyValue), kind = KitFieldKind.Secret)
    KitButton(
        label = stringResource(Res.string.provAdvAddKey),
        onClick = { vm.addKey(label.text.toString(), key.text.toString()) },
    )
    ui.ring?.activeId?.let { activeId ->
        KitButton(
            label = stringResource(Res.string.provAdvRemoveActiveKey),
            role = KitButtonRole.Tertiary,
            destructive = true,
            onClick = { vm.removeKey(activeId) },
        )
    }
}

@Composable
private fun BalanceSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvBalanceTitle))
    val url = rememberTextFieldState(ui.balanceConfig.url)
    val path = rememberTextFieldState(ui.balanceConfig.resultPath)
    KitField(state = url, label = stringResource(Res.string.provAdvBalanceUrl), kind = KitFieldKind.Url)
    KitField(state = path, label = stringResource(Res.string.provAdvBalancePath))
    KitButton(
        label = stringResource(Res.string.provAdvBalanceCheck),
        role = KitButtonRole.Secondary,
        onClick = { vm.checkBalance(url.text.toString(), path.text.toString()) },
    )
    when (val result = ui.balanceResult) {
        is ProviderBalanceResult.Known ->
            KitNotice("${result.displayValue} ${result.currency.orEmpty()}".trim())
        is ProviderBalanceResult.Unknown ->
            KitNotice(stringResource(Res.string.provAdvBalanceUnknown, result.statusCode?.toString().orEmpty()))
        null -> Unit
    }
}

@Composable
private fun TlsPinSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvPinTitle))
    ui.pins.values.forEach { pin ->
        KitRow(
            title = pin.origin,
            supporting = ProviderOrigins.colonHex(pin.fingerprintSha256),
            trailing = KitRowTrailing.Chevron,
            onClick = { vm.removePin(pin.origin) },
        )
    }
    val address = rememberTextFieldState()
    val fingerprint = rememberTextFieldState()
    KitField(state = address, label = stringResource(Res.string.provAdvPinAddress), kind = KitFieldKind.Url)
    KitField(state = fingerprint, label = stringResource(Res.string.provAdvPinFingerprint), kind = KitFieldKind.Mono)
    KitButton(
        label = stringResource(Res.string.provAdvPinReview),
        role = KitButtonRole.Secondary,
        onClick = { vm.requestPinConfirm(address.text.toString(), fingerprint.text.toString()) },
    )
}

@Composable
private fun CompatibilitySection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSwitchRow(
        title = stringResource(Res.string.provAdvPromptCacheTitle),
        checked = ui.promptCacheKey,
        supporting = stringResource(Res.string.provAdvPromptCacheSupport),
        onCheckedChange = vm::setPromptCacheKey,
    )
}

@Composable
private fun ContextSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvContextTitle))
    val model = rememberTextFieldState(ui.modelId)
    val context = rememberTextFieldState(ui.contextOverride?.context?.toString().orEmpty())
    val output = rememberTextFieldState(ui.contextOverride?.output?.toString().orEmpty())
    KitField(state = model, label = stringResource(Res.string.provAdvModelId))
    KitField(
        state = context,
        label = stringResource(Res.string.provAdvContextWindow),
        kind = KitFieldKind.Number,
        error = ui.contextProblem?.let { stringResource(contextProblemText(it)) },
    )
    KitField(
        state = output,
        label = stringResource(Res.string.provAdvContextOutput),
        kind = KitFieldKind.Number,
    )
    KitButton(
        label = stringResource(Res.string.provAdvSaveContext),
        onClick = {
            vm.selectModel(model.text.toString())
            vm.saveContext(context.text.toString(), output.text.toString())
        },
    )
    KitButton(
        label = stringResource(Res.string.provAdvClearContext),
        role = KitButtonRole.Tertiary,
        onClick = vm::clearContext,
    )
    ui.effectiveContext?.let {
        KitNotice("${stringResource(Res.string.provAdvContextWindow)}: ${it.context}")
    }
}

private fun contextProblemText(problem: ContextOverrideProblem) =
    when (problem) {
        ContextOverrideProblem.TooLarge -> Res.string.provAdvProblemTooLarge
        ContextOverrideProblem.OutputExceedsContext,
        ContextOverrideProblem.OutputNotPositive,
        ContextOverrideProblem.OutputNotNumber,
        ContextOverrideProblem.NotPositive,
        ContextOverrideProblem.NotNumber -> Res.string.provAdvProblemNumber
    }

@Composable
private fun HeadersSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvHeaderTitle))
    KitRowGroup {
        ui.headers.forEachIndexed { index, header ->
            val shown = if (ProviderHeaderRules.isSensitiveName(header.name)) "***" else header.value
            KitRow(
                title = header.name,
                supporting = shown,
                trailing = KitRowTrailing.Chevron,
                onClick = { vm.saveHeaders(ui.headers.filterIndexed { i, _ -> i != index }) },
            )
        }
    }
    val name = rememberTextFieldState()
    val value = rememberTextFieldState()
    KitField(state = name, label = stringResource(Res.string.provAdvHeaderName))
    KitField(state = value, label = stringResource(Res.string.provAdvHeaderValue), kind = KitFieldKind.Secret)
    KitButton(
        label = stringResource(Res.string.provAdvAddHeader),
        role = KitButtonRole.Secondary,
        onClick = {
            val header = ProviderHeader(name.text.toString(), value.text.toString())
            vm.saveHeaders(ui.headers + header)
        },
    )
}

@Composable
private fun ClaudeGatewaySection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    val port = ui.claudeGatewayPort
    if (port != null) {
        KitNotice(stringResource(Res.string.claudeGwRunning, port.toString()))
        KitButton(
            label = stringResource(Res.string.claudeGwStop),
            role = KitButtonRole.Tertiary,
            onClick = vm::stopClaudeGateway,
        )
    } else {
        KitNotice(stringResource(Res.string.claudeGwNotRunning))
    }
}

@Composable
private fun TemplatesSection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
    KitSectionLabel(stringResource(Res.string.provAdvTemplatesTitle))
    BuiltinProviderTemplates.all.forEach { template ->
        val visible = template.id !in ui.hiddenTemplates
        KitSwitchRow(
            title = template.name,
            checked = visible,
            supporting = template.baseUrl,
            onCheckedChange = { on ->
                if (on) vm.restoreTemplate(template.id) else vm.hideTemplate(template.id)
            },
        )
    }
    if (ui.hiddenTemplates.isNotEmpty()) {
        KitNotice(stringResource(Res.string.provAdvHideTemplate, ui.hiddenTemplates.size.toString()))
    }
}
