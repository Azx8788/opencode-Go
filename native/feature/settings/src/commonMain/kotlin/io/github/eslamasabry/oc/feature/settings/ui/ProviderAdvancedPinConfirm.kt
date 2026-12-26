package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.runtime.Composable
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderOrigins
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedUi
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedViewModel
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirm
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmKind
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmSpec
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.provAdvPinAction
import io.github.eslamasabry.oc.ui.words.res.provAdvPinConfirmTitle
import io.github.eslamasabry.oc.ui.words.res.provAdvPinFingerprint
import org.jetbrains.compose.resources.stringResource

/** TLS pin confirmation dialog for provider advanced settings. */
@Composable
internal fun PinConfirmDialog(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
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
