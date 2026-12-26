package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.runtime.Composable
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedUi
import io.github.eslamasabry.oc.feature.settings.presentation.ProviderAdvancedViewModel
import io.github.eslamasabry.oc.ui.kit.KitButton
import io.github.eslamasabry.oc.ui.kit.KitButtonRole
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.claudeGwNotRunning
import io.github.eslamasabry.oc.ui.words.res.claudeGwRunning
import io.github.eslamasabry.oc.ui.words.res.claudeGwStop
import org.jetbrains.compose.resources.stringResource

/** Phase 2.2: the local loopback gateway status of the selected Claude provider. */
@Composable
internal fun ClaudeGatewaySection(ui: ProviderAdvancedUi, vm: ProviderAdvancedViewModel) {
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
