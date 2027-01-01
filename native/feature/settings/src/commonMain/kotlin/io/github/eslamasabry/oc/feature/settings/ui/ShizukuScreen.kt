package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuAccess
import io.github.eslamasabry.oc.feature.settings.presentation.ShizukuActions
import io.github.eslamasabry.oc.feature.settings.presentation.ShizukuUi
import io.github.eslamasabry.oc.ui.kit.KitButton
import io.github.eslamasabry.oc.ui.kit.KitButtonRole
import io.github.eslamasabry.oc.ui.kit.frame.KitScreen
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBar
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBarExit
import io.github.eslamasabry.oc.ui.kit.frame.kitPageScrollState
import io.github.eslamasabry.oc.ui.kit.row.KitGroupNote
import io.github.eslamasabry.oc.ui.kit.row.KitSwitchRow
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ShizukuScreen(ui: ShizukuUi, actions: ShizukuActions) {
    LifecycleResumeEffect(actions) {
        actions.refresh()
        onPauseOrDispose { }
    }
    KitScreen(topBar = {
        KitTopBar(
            title = stringResource(Res.string.shizukuTitle),
            exit = KitTopBarExit.Back,
            exitLabel = stringResource(Res.string.kitTopBarBack),
            onExit = actions::back,
        )
    }) {
        Column(Modifier.verticalScroll(kitPageScrollState())) {
            val status = ui.status
            KitSwitchRow(
            stringResource(Res.string.shizukuEnable),
            checked = status.enabled,
            onCheckedChange = actions::enable,
        )
            KitGroupNote(stringResource(Res.string.shizukuExplain))
            val message = when (status.access) {
                ShizukuAccess.Unknown -> Res.string.shizukuUnknown
                ShizukuAccess.Offline -> Res.string.shizukuOffline
                ShizukuAccess.Waiting -> Res.string.shizukuWaiting
                ShizukuAccess.Granted -> Res.string.shizukuGranted
                ShizukuAccess.Denied -> Res.string.shizukuDenied
                ShizukuAccess.Unconfirmed -> Res.string.shizukuUnconfirmed
            }
            KitGroupNote(stringResource(message))
            val overlayLabel = if (status.overlayAllowed) Res.string.shizukuOverlayOn else Res.string.shizukuOverlayOff
        KitGroupNote(stringResource(overlayLabel))
            if (ui.failed) KitNotice(stringResource(Res.string.shizukuFailed))
            if (status.enabled && status.access in setOf(ShizukuAccess.Denied, ShizukuAccess.Unconfirmed)) {
                KitButton(
            label = stringResource(Res.string.shizukuRequest),
            role = KitButtonRole.Primary,
            onClick = actions::request,
        )
            }
            KitButton(
            label = stringResource(Res.string.shizukuRefresh),
            role = KitButtonRole.Secondary,
            onClick = actions::refresh,
        )
        }
    }
}
