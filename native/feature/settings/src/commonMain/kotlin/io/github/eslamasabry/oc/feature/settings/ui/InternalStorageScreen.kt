package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.feature.settings.presentation.InternalStorageUi
import io.github.eslamasabry.oc.feature.settings.presentation.InternalStorageViewModel
import io.github.eslamasabry.oc.ui.design.tokens.Space
import io.github.eslamasabry.oc.ui.kit.KitButton
import io.github.eslamasabry.oc.ui.kit.KitButtonRole
import io.github.eslamasabry.oc.ui.kit.foundation.KitEnabled
import io.github.eslamasabry.oc.ui.kit.frame.KitScreen
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenEdges
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenWidth
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBar
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBarExit
import io.github.eslamasabry.oc.ui.kit.frame.kitPageScrollState
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirm
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmKind
import io.github.eslamasabry.oc.ui.kit.modal.KitConfirmSpec
import io.github.eslamasabry.oc.ui.kit.row.KitGroupNote
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.internalStorageAsk
import io.github.eslamasabry.oc.ui.words.res.internalStorageDescription
import io.github.eslamasabry.oc.ui.words.res.internalStorageFailed
import io.github.eslamasabry.oc.ui.words.res.internalStorageTitle
import io.github.eslamasabry.oc.ui.words.res.internalStorageWarningBody
import io.github.eslamasabry.oc.ui.words.res.internalStorageWarningConfirm
import io.github.eslamasabry.oc.ui.words.res.internalStorageWarningTitle
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import org.jetbrains.compose.resources.stringResource

/** Phase 3.4: explains the private-storage SAF root and opens the system picker after a warning. */
@Composable
public fun InternalStorageScreen(ui: InternalStorageUi, vm: InternalStorageViewModel, onBack: () -> Unit) {
    KitScreen(
        topBar = {
            KitTopBar(
                title = stringResource(Res.string.internalStorageTitle),
                exit = KitTopBarExit.Back,
                exitLabel = stringResource(Res.string.kitTopBarBack),
                onExit = onBack,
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
            if (ui.failed) KitNotice(stringResource(Res.string.internalStorageFailed))
            KitSectionLabel(stringResource(Res.string.internalStorageTitle))
            KitGroupNote(stringResource(Res.string.internalStorageDescription))
            KitGroupNote(stringResource(Res.string.internalStorageWarningBody))
            KitButton(
                label = stringResource(Res.string.internalStorageAsk),
                role = KitButtonRole.Primary,
                enabled = KitEnabled.of(!ui.busy, null),
                working = ui.busy,
                onClick = vm::ask,
            )
        }
    }
    KitConfirm(
        spec =
            if (ui.confirmOpen) {
                KitConfirmSpec(
                    title = stringResource(Res.string.internalStorageWarningTitle),
                    confirmLabel = stringResource(Res.string.internalStorageWarningConfirm),
                    kind = KitConfirmKind.Neutral,
                    body = stringResource(Res.string.internalStorageWarningBody),
                )
            } else {
                null
            },
        onConfirm = vm::confirm,
        onCancel = vm::dismiss,
    )
}
