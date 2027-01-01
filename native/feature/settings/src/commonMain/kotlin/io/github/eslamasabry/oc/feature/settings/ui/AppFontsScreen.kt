package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontFailure
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontEntry
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import io.github.eslamasabry.oc.feature.settings.presentation.AppFontsUi
import io.github.eslamasabry.oc.feature.settings.presentation.AppFontsViewModel
import io.github.eslamasabry.oc.ui.design.tokens.Space
import io.github.eslamasabry.oc.ui.kit.KitButton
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
import io.github.eslamasabry.oc.ui.kit.row.KitRow
import io.github.eslamasabry.oc.ui.kit.row.KitRowGroup
import io.github.eslamasabry.oc.ui.kit.row.KitRowTrailing
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.appFontsAdd
import io.github.eslamasabry.oc.ui.words.res.appFontsAppSection
import io.github.eslamasabry.oc.ui.words.res.appFontsChatSection
import io.github.eslamasabry.oc.ui.words.res.appFontsDefault
import io.github.eslamasabry.oc.ui.words.res.appFontsDeleteBody
import io.github.eslamasabry.oc.ui.words.res.appFontsDeleteConfirm
import io.github.eslamasabry.oc.ui.words.res.appFontsDeleteTitle
import io.github.eslamasabry.oc.ui.words.res.appFontsEmpty
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureImport
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureInvalid
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureLibraryFull
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureSave
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureTooLarge
import io.github.eslamasabry.oc.ui.words.res.appFontsFailureUnavailable
import io.github.eslamasabry.oc.ui.words.res.appFontsImported
import io.github.eslamasabry.oc.ui.words.res.appFontsIntro
import io.github.eslamasabry.oc.ui.words.res.appFontsManageSection
import io.github.eslamasabry.oc.ui.words.res.appFontsDeleteEntry
import io.github.eslamasabry.oc.ui.words.res.appFontsMonospace
import io.github.eslamasabry.oc.ui.words.res.appFontsPaused
import io.github.eslamasabry.oc.ui.words.res.appFontsSameAsApp
import io.github.eslamasabry.oc.ui.words.res.appFontsPreview
import io.github.eslamasabry.oc.ui.words.res.appFontsSerif
import io.github.eslamasabry.oc.ui.words.res.appFontsTitle
import io.github.eslamasabry.oc.ui.words.res.appFontsUnavailable
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import org.jetbrains.compose.resources.stringResource

/** Phase 3.2: the kit-only app/chat font library and picker entry. */
@Composable
public fun AppFontsScreen(ui: AppFontsUi, vm: AppFontsViewModel, onBack: () -> Unit) {
    KitScreen(
        topBar = {
            KitTopBar(
                title = stringResource(Res.string.appFontsTitle),
                exit = KitTopBarExit.Back,
                exitLabel = stringResource(Res.string.kitTopBarBack),
                onExit = onBack,
            )
        },
        width = KitScreenWidth.Reading,
        edges = KitScreenEdges.Bleed,
    ) {
        AppFontsBody(ui, vm)
    }
    AppFontsDeleteConfirm(ui, vm)
}

@Composable
private fun AppFontsBody(ui: AppFontsUi, vm: AppFontsViewModel) {
    Column(
        Modifier.fillMaxSize()
            .verticalScroll(kitPageScrollState())
            .padding(top = Space.S2.dp, bottom = Space.S6.dp),
        verticalArrangement = Arrangement.spacedBy(Space.S3.dp),
    ) {
        KitGroupNote(stringResource(Res.string.appFontsIntro))
        if (ui.paused) KitNotice(stringResource(Res.string.appFontsPaused))
        KitGroupNote(stringResource(Res.string.appFontsPreview))
        KitButton(
            label = stringResource(Res.string.appFontsAdd),
            enabled = KitEnabled.of(!ui.busy, null),
            modifier = Modifier.testTag("app-fonts-add"),
            onClick = vm::importFonts,
        )
        ui.notice?.let { notice ->
            if (notice.added > 0) KitNotice(stringResource(Res.string.appFontsImported, notice.added.toString()))
            notice.failures.firstOrNull()?.let { KitNotice(failureText(it)) }
        }
        ui.failed?.let { failure -> KitNotice(failureText(failure)) }

        FontSection(
            FontSectionSpec(
                title = stringResource(Res.string.appFontsAppSection),
                selected = ui.library.selected,
                entries = ui.library.fonts,
                unavailable = ui.unavailable,
                chat = false,
                includeSameAsApp = false,
            ),
            vm::selectApp,
        )
        FontSection(
            FontSectionSpec(
                title = stringResource(Res.string.appFontsChatSection),
                selected = ui.library.chatSelected,
                entries = ui.library.fonts,
                unavailable = ui.unavailable,
                chat = true,
                includeSameAsApp = true,
            ),
            vm::selectChat,
        )

        AppFontsManage(ui, vm)
    }
}

@Composable
private fun AppFontsManage(ui: AppFontsUi, vm: AppFontsViewModel) {
    KitSectionLabel(stringResource(Res.string.appFontsManageSection))
    if (ui.library.fonts.isEmpty()) {
        KitGroupNote(stringResource(Res.string.appFontsEmpty))
    } else {
        KitRowGroup {
            ui.library.fonts.forEach { entry ->
                KitRow(
                    title = entry.name,
                    supporting =
                        if (entry.id in ui.unavailable) stringResource(Res.string.appFontsUnavailable)
                        else stringResource(Res.string.appFontsDeleteEntry),
                    trailing = KitRowTrailing.Chevron,
                    onClick = { vm.askDelete(entry) },
                    onLongClick = { vm.askDelete(entry) },
                )
            }
        }
    }
}

@Composable
private fun AppFontsDeleteConfirm(ui: AppFontsUi, vm: AppFontsViewModel) {
    KitConfirm(
        spec =
            ui.deleteCandidate?.let { entry ->
                KitConfirmSpec(
                    title = stringResource(Res.string.appFontsDeleteTitle),
                    confirmLabel = stringResource(Res.string.appFontsDeleteConfirm),
                    kind = KitConfirmKind.Destructive,
                    body = stringResource(Res.string.appFontsDeleteBody, entry.name),
                )
            },
        onConfirm = vm::confirmDelete,
        onCancel = vm::cancelDelete,
        working = ui.busy,
    )
}

private data class FontSectionSpec(
    val title: String,
    val selected: String,
    val entries: List<AppFontEntry>,
    val unavailable: Set<String>,
    val chat: Boolean,
    val includeSameAsApp: Boolean,
)

@Composable
private fun FontSection(spec: FontSectionSpec, onSelect: (String) -> Unit) {
    val title = spec.title
    val selected = spec.selected
    val entries = spec.entries
    val unavailable = spec.unavailable
    val chat = spec.chat
    KitSectionLabel(title)
    KitRowGroup {
        if (spec.includeSameAsApp) {
            ChoiceRow(
                title = stringResource(Res.string.appFontsSameAsApp),
                selected = selected == AppFontsState.CHAT_SAME_AS_APP,
                tag = "app-font-chat-app",
                onClick = { onSelect(AppFontsState.CHAT_SAME_AS_APP) },
            )
        }
        ChoiceRow(
            title = stringResource(Res.string.appFontsDefault),
            selected = selected == AppFontsState.DEFAULT_SELECTED,
            tag = if (chat) "app-font-chat-default" else "app-font-app-default",
            onClick = { onSelect(AppFontsState.DEFAULT_SELECTED) },
        )
        ChoiceRow(
            title = stringResource(Res.string.appFontsSerif),
            selected = selected == "serif",
            tag = if (chat) "app-font-chat-serif" else "app-font-app-serif",
            onClick = { onSelect("serif") },
        )
        ChoiceRow(
            title = stringResource(Res.string.appFontsMonospace),
            selected = selected == "monospace",
            tag = if (chat) "app-font-chat-mono" else "app-font-app-mono",
            onClick = { onSelect("monospace") },
        )
        entries.forEach { entry ->
            ChoiceRow(
                title = entry.name,
                selected = selected == entry.id,
                unavailable = entry.id in unavailable,
                tag = (if (chat) "app-font-chat-" else "app-font-app-") + entry.id,
                onClick = { onSelect(entry.id) },
            )
        }
    }
}

@Composable
private fun ChoiceRow(
    title: String,
    selected: Boolean,
    tag: String,
    unavailable: Boolean = false,
    onClick: () -> Unit,
) {
    KitRow(
        title = title,
        supporting = if (unavailable) stringResource(Res.string.appFontsUnavailable) else null,
        selected = selected,
        trailing = if (selected) KitRowTrailing.Check else KitRowTrailing.None,
        modifier = Modifier.testTag(tag),
        onClick = onClick,
    )
}

@Composable
private fun failureText(failure: AppFontFailure): String =
    when (failure) {
        AppFontFailure.InvalidFile -> stringResource(Res.string.appFontsFailureInvalid)
        AppFontFailure.TooLarge -> stringResource(Res.string.appFontsFailureTooLarge)
        AppFontFailure.LibraryFull -> stringResource(Res.string.appFontsFailureLibraryFull)
        AppFontFailure.ImportFailed -> stringResource(Res.string.appFontsFailureImport)
        AppFontFailure.Unavailable -> stringResource(Res.string.appFontsFailureUnavailable)
        AppFontFailure.SaveFailed -> stringResource(Res.string.appFontsFailureSave)
    }
