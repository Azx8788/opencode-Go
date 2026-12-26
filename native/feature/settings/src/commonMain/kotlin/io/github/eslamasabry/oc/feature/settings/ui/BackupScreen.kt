package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictChoice
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictPreview
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.feature.settings.presentation.BackupEvent
import io.github.eslamasabry.oc.feature.settings.presentation.BackupNotice
import io.github.eslamasabry.oc.feature.settings.presentation.BackupUi
import io.github.eslamasabry.oc.feature.settings.presentation.BackupViewModel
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
import io.github.eslamasabry.oc.ui.kit.row.KitRow
import io.github.eslamasabry.oc.ui.kit.row.KitRowGroup
import io.github.eslamasabry.oc.ui.kit.row.KitRowTrailing
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.kit.row.KitSwitchRow
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.backupConflictArchive
import io.github.eslamasabry.oc.ui.words.res.backupConflictKeep
import io.github.eslamasabry.oc.ui.words.res.backupConflictSecrets
import io.github.eslamasabry.oc.ui.words.res.backupConflictServer
import io.github.eslamasabry.oc.ui.words.res.backupConflictSettings
import io.github.eslamasabry.oc.ui.words.res.backupConflictSkip
import io.github.eslamasabry.oc.ui.words.res.backupBulkArchive
import io.github.eslamasabry.oc.ui.words.res.backupBulkKeep
import io.github.eslamasabry.oc.ui.words.res.backupBulkSkip
import io.github.eslamasabry.oc.ui.words.res.backupExported
import io.github.eslamasabry.oc.ui.words.res.backupExportedSize
import io.github.eslamasabry.oc.ui.words.res.backupExportedTruncated
import io.github.eslamasabry.oc.ui.words.res.backupExportAction
import io.github.eslamasabry.oc.ui.words.res.backupExportTitle
import io.github.eslamasabry.oc.ui.words.res.backupImportAction
import io.github.eslamasabry.oc.ui.words.res.backupImportTitle
import io.github.eslamasabry.oc.ui.words.res.backupIncludeChat
import io.github.eslamasabry.oc.ui.words.res.backupIncludeSecrets
import io.github.eslamasabry.oc.ui.words.res.backupIncludeServerFiles
import io.github.eslamasabry.oc.ui.words.res.backupLegacyMigrated
import io.github.eslamasabry.oc.ui.words.res.backupProblemDamaged
import io.github.eslamasabry.oc.ui.words.res.backupProblemDevice
import io.github.eslamasabry.oc.ui.words.res.backupProblemEmpty
import io.github.eslamasabry.oc.ui.words.res.backupProblemNotABackup
import io.github.eslamasabry.oc.ui.words.res.backupProblemStorage
import io.github.eslamasabry.oc.ui.words.res.backupProblemTooNew
import io.github.eslamasabry.oc.ui.words.res.backupPreflightSummary
import io.github.eslamasabry.oc.ui.words.res.backupPreflightTaken
import io.github.eslamasabry.oc.ui.words.res.backupProblemV1Rejected
import io.github.eslamasabry.oc.ui.words.res.backupServerFilesNote
import io.github.eslamasabry.oc.ui.words.res.backupReadonlyShelf
import io.github.eslamasabry.oc.ui.words.res.backupRestoreCancel
import io.github.eslamasabry.oc.ui.words.res.backupRestoreConfirm
import io.github.eslamasabry.oc.ui.words.res.backupRestored
import io.github.eslamasabry.oc.ui.words.res.backupShelfEntry
import io.github.eslamasabry.oc.ui.words.res.backupShelfTitle
import io.github.eslamasabry.oc.ui.words.res.backupTextOnly
import io.github.eslamasabry.oc.ui.words.res.backupTitle
import io.github.eslamasabry.oc.ui.words.res.backupWarningBody
import io.github.eslamasabry.oc.ui.words.res.backupWarningConfirm
import io.github.eslamasabry.oc.ui.words.res.backupWarningTitle
import io.github.eslamasabry.oc.ui.words.res.backupWindow30
import io.github.eslamasabry.oc.ui.words.res.backupWindow7
import io.github.eslamasabry.oc.ui.words.res.backupWindow90
import io.github.eslamasabry.oc.ui.words.res.backupWindowAll
import io.github.eslamasabry.oc.ui.words.res.backupWindowTitle
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import org.jetbrains.compose.resources.stringResource

/** Phase 2.3: whole-device backup v2 export and import, assembled from kit parts only. */
@Composable
public fun BackupScreen(ui: BackupUi, vm: BackupViewModel, onBack: () -> Unit) {
    KitScreen(
        topBar = {
            KitTopBar(
                title = stringResource(Res.string.backupTitle),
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
            (ui.notice as? BackupNotice.Refused)?.let { KitNotice(noticeText(it)) }
            ui.exportReceipt?.let { receipt ->
                KitNotice(
                    stringResource(
                        Res.string.backupExported,
                        receipt.sessions.toString(),
                        receipt.settings.toString(),
                        receipt.secrets.toString(),
                    ),
                )
                if (receipt.truncated) KitNotice(stringResource(Res.string.backupExportedTruncated))
                KitNotice(
                    stringResource(
                        Res.string.backupExportedSize,
                        (receipt.compressedBytes / BYTES_PER_KIB).toString(),
                    ),
                )
            }
            ExportBody(ui, vm)
            ImportBody(ui, vm)
            RestoreResultNotes(ui)
            ShelfEntry(vm)
        }
    }
    BackupDialogs(ui, vm)
}

@Composable
private fun ExportBody(ui: BackupUi, vm: BackupViewModel) {
    KitSectionLabel(stringResource(Res.string.backupExportTitle))
    KitRowGroup {
        listOf(
            BackupEvent.Export.Window(DAYS_WEEK) to Res.string.backupWindow7,
            BackupEvent.Export.Window(DAYS_MONTH) to Res.string.backupWindow30,
            BackupEvent.Export.Window(DAYS_QUARTER) to Res.string.backupWindow90,
            BackupEvent.Export.Window(DAYS_ALL) to Res.string.backupWindowAll,
        ).forEach { (event, label) ->
            val days = (event as BackupEvent.Export.Window).days
            KitRow(
                title = stringResource(label),
                selected = ui.days == days,
                trailing = if (ui.days == days) KitRowTrailing.Check else KitRowTrailing.Chevron,
                onClick = { vm.on(event) },
            )
        }
    }
    KitSwitchRow(
        title = stringResource(Res.string.backupTextOnly),
        checked = ui.textOnly,
        onCheckedChange = { vm.on(BackupEvent.Export.TextOnly(it)) },
    )
    KitSwitchRow(
        title = stringResource(Res.string.backupIncludeSecrets),
        checked = ui.includeSecrets,
        onCheckedChange = { vm.on(BackupEvent.Export.Secrets(it)) },
    )
    KitSwitchRow(
        title = stringResource(Res.string.backupIncludeChat),
        checked = ui.includeChat,
        onCheckedChange = { vm.on(BackupEvent.Export.Chat(it)) },
    )
    KitSwitchRow(
        title = stringResource(Res.string.backupIncludeServerFiles),
        checked = ui.includeServerFiles,
        onCheckedChange = { vm.on(BackupEvent.Export.ServerFiles(it)) },
    )
    KitGroupNote(stringResource(Res.string.backupServerFilesNote))
    KitButton(
        label = stringResource(Res.string.backupExportAction),
        enabled = KitEnabled.of(!ui.busy, null),
        onClick = { vm.on(BackupEvent.Export.Ask) },
    )
}

@Composable
private fun ImportBody(ui: BackupUi, vm: BackupViewModel) {
    KitSectionLabel(stringResource(Res.string.backupImportTitle))
    KitButton(
        label = stringResource(Res.string.backupImportAction),
        role = KitButtonRole.Secondary,
        enabled = KitEnabled.of(!ui.busy, null),
        onClick = { vm.on(BackupEvent.Restore.Choose) },
    )
    val preflight = ui.preflight ?: return
    KitNotice(
        stringResource(
            Res.string.backupPreflightSummary,
            preflight.displayName,
            preflight.sessions.toString(),
            preflight.settings.toString(),
            preflight.secrets.toString(),
        ),
    )
    preflight.createdAt?.let { KitGroupNote(stringResource(Res.string.backupPreflightTaken, it)) }
    ConflictGroup(
        stringResource(Res.string.backupConflictSettings),
        preflight.settingConflicts,
        ui.settingChoices,
        { key, choice -> vm.on(BackupEvent.Restore.SettingChoice(key, choice)) },
        { choice -> vm.on(BackupEvent.Restore.BulkSettings(choice)) },
    )
    ConflictGroup(
        stringResource(Res.string.backupConflictSecrets),
        preflight.secretConflicts,
        ui.secretChoices,
        { key, choice -> vm.on(BackupEvent.Restore.SecretChoice(key, choice)) },
        { choice -> vm.on(BackupEvent.Restore.BulkSecrets(choice)) },
    )
    if (preflight.serverProviderConflicts > 0) {
        KitSwitchRow(
            title = stringResource(Res.string.backupConflictServer),
            checked = ui.useArchiveForServerConflicts,
            onCheckedChange = { vm.on(BackupEvent.Restore.ServerConflict(it)) },
        )
    }
    KitButton(
        label = stringResource(Res.string.backupRestoreConfirm),
        enabled = KitEnabled.of(!ui.busy, null),
        onClick = { vm.on(BackupEvent.Restore.Confirm) },
    )
    KitButton(
        label = stringResource(Res.string.backupRestoreCancel),
        role = KitButtonRole.Tertiary,
        onClick = { vm.on(BackupEvent.Restore.Cancel) },
    )
}

@Composable
private fun ConflictGroup(
    title: String,
    items: List<BackupConflictPreview>,
    choices: Map<String, BackupConflictChoice>,
    onChoice: (String, BackupConflictChoice) -> Unit,
    onBulk: (BackupConflictChoice) -> Unit,
) {
    if (items.isEmpty()) return
    KitSectionLabel(title)
    KitGroupNote(stringResource(Res.string.backupConflictKeep) + " / " +
        stringResource(Res.string.backupConflictArchive) + " / " +
        stringResource(Res.string.backupConflictSkip))
    KitRowGroup {
        items.forEach { item ->
            val choice = choices[item.key] ?: BackupConflictChoice.KEEP_LOCAL
            KitRow(
                title = item.key,
                supporting = "${item.localPreview} → ${item.archivePreview}",
                trailing = KitRowTrailing.Value(choiceLabel(choice)),
                onClick = { onChoice(item.key, nextChoice(choice)) },
            )
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.S2.dp)) {
        KitButton(
            label = stringResource(Res.string.backupBulkKeep),
            role = KitButtonRole.Secondary,
            onClick = { onBulk(BackupConflictChoice.KEEP_LOCAL) },
        )
        KitButton(
            label = stringResource(Res.string.backupBulkArchive),
            role = KitButtonRole.Secondary,
            onClick = { onBulk(BackupConflictChoice.USE_ARCHIVE) },
        )
        KitButton(
            label = stringResource(Res.string.backupBulkSkip),
            role = KitButtonRole.Tertiary,
            onClick = { onBulk(BackupConflictChoice.SKIP) },
        )
    }
}

@Composable
private fun ShelfEntry(vm: BackupViewModel) {
    KitSectionLabel(stringResource(Res.string.backupShelfTitle))
    KitRowGroup {
        KitRow(
            title = stringResource(Res.string.backupShelfEntry),
            trailing = KitRowTrailing.Chevron,
            onClick = { vm.on(BackupEvent.OpenShelf) },
        )
    }
}

@Composable
private fun RestoreResultNotes(ui: BackupUi) {
    val receipt = ui.restoreReceipt ?: return
    KitNotice(
        stringResource(
            Res.string.backupRestored,
            (receipt.appliedSettings + receipt.unchangedSettings).toString(),
            (receipt.appliedSecrets + receipt.unchangedSecrets).toString(),
            (receipt.failed + receipt.failedVerification).toString(),
        ),
    )
    if (receipt.shelfChats > 0) {
        KitNotice(stringResource(Res.string.backupReadonlyShelf, receipt.shelfChats.toString()))
    }
    if (receipt.legacyMigrated > 0) {
        KitNotice(stringResource(Res.string.backupLegacyMigrated, receipt.legacyMigrated.toString()))
    }
}

@Composable
private fun BackupDialogs(ui: BackupUi, vm: BackupViewModel) {
    KitConfirm(
        spec =
            if (ui.exportWarningOpen) {
                KitConfirmSpec(
                    title = stringResource(Res.string.backupWarningTitle),
                    confirmLabel = stringResource(Res.string.backupWarningConfirm),
                    kind = KitConfirmKind.Neutral,
                    body = stringResource(Res.string.backupWarningBody),
                )
            } else {
                null
            },
        onConfirm = { vm.on(BackupEvent.Export.Confirm) },
        onCancel = { vm.on(BackupEvent.Export.Dismiss) },
    )
}

@Composable
private fun choiceLabel(choice: BackupConflictChoice): String =
    when (choice) {
        BackupConflictChoice.KEEP_LOCAL -> stringResource(Res.string.backupConflictKeep)
        BackupConflictChoice.USE_ARCHIVE -> stringResource(Res.string.backupConflictArchive)
        BackupConflictChoice.SKIP -> stringResource(Res.string.backupConflictSkip)
    }

private fun nextChoice(choice: BackupConflictChoice): BackupConflictChoice =
    when (choice) {
        BackupConflictChoice.KEEP_LOCAL -> BackupConflictChoice.USE_ARCHIVE
        BackupConflictChoice.USE_ARCHIVE -> BackupConflictChoice.SKIP
        BackupConflictChoice.SKIP -> BackupConflictChoice.KEEP_LOCAL
    }

@Composable
private fun noticeText(notice: BackupNotice.Refused): String =
    when (notice.problem) {
        BackupProblem.NotABackup ->
            stringResource(Res.string.backupProblemNotABackup)
        BackupProblem.V1Rejected ->
            stringResource(Res.string.backupProblemV1Rejected)
        BackupProblem.TooNew ->
            stringResource(Res.string.backupProblemTooNew)
        BackupProblem.Damaged ->
            stringResource(Res.string.backupProblemDamaged)
        BackupProblem.Empty ->
            stringResource(Res.string.backupProblemEmpty)
        BackupProblem.Device ->
            stringResource(Res.string.backupProblemDevice)
        BackupProblem.Storage ->
            stringResource(Res.string.backupProblemStorage)
    }

private const val BYTES_PER_KIB = 1024
private const val DAYS_WEEK = 7
private const val DAYS_MONTH = 30
private const val DAYS_QUARTER = 90
private const val DAYS_ALL = 0
