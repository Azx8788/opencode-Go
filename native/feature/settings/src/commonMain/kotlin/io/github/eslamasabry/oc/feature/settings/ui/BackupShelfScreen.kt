package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfItem
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfMessage
import io.github.eslamasabry.oc.feature.settings.presentation.BackupShelfUi
import io.github.eslamasabry.oc.feature.settings.presentation.BackupShelfViewModel
import io.github.eslamasabry.oc.ui.design.tokens.Space
import io.github.eslamasabry.oc.ui.kit.KitButton
import io.github.eslamasabry.oc.ui.kit.KitButtonRole
import io.github.eslamasabry.oc.ui.kit.KitText
import io.github.eslamasabry.oc.ui.kit.KitTextRole
import io.github.eslamasabry.oc.ui.kit.frame.KitScreen
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenEdges
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenWidth
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBar
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBarExit
import io.github.eslamasabry.oc.ui.kit.frame.kitPageScrollState
import io.github.eslamasabry.oc.ui.kit.modal.KitBackGuard
import io.github.eslamasabry.oc.ui.kit.row.KitGroupNote
import io.github.eslamasabry.oc.ui.kit.row.KitRow
import io.github.eslamasabry.oc.ui.kit.row.KitRowGroup
import io.github.eslamasabry.oc.ui.kit.row.KitRowTrailing
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.backupShelfAllConversations
import io.github.eslamasabry.oc.ui.words.res.backupShelfEmpty
import io.github.eslamasabry.oc.ui.words.res.backupShelfListTitle
import io.github.eslamasabry.oc.ui.words.res.backupShelfLoading
import io.github.eslamasabry.oc.ui.words.res.backupShelfMessagesCount
import io.github.eslamasabry.oc.ui.words.res.backupShelfNoMessages
import io.github.eslamasabry.oc.ui.words.res.backupShelfNotice
import io.github.eslamasabry.oc.ui.words.res.backupShelfRoleAssistant
import io.github.eslamasabry.oc.ui.words.res.backupShelfRoleOther
import io.github.eslamasabry.oc.ui.words.res.backupShelfRoleSystem
import io.github.eslamasabry.oc.ui.words.res.backupShelfRoleUser
import io.github.eslamasabry.oc.ui.words.res.backupShelfTitle
import io.github.eslamasabry.oc.ui.words.res.backupShelfUntitled
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import kotlin.time.Instant
import org.jetbrains.compose.resources.stringResource

/** Read-only shelf browser: list of restored conversations and their read-only text messages (en/zh strings). */
@Composable
public fun BackupShelfScreen(ui: BackupShelfUi, vm: BackupShelfViewModel, onBack: () -> Unit) {
    KitBackGuard(enabled = ui.openChatId != null, onBack = vm::closeChat)
    val openTitle = ui.openTitle?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.backupShelfUntitled)
    KitScreen(
        topBar = {
            KitTopBar(
                title = if (ui.openChatId != null) openTitle else stringResource(Res.string.backupShelfTitle),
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
                .padding(vertical = Space.S3.dp),
            verticalArrangement = Arrangement.spacedBy(Space.S3.dp),
        ) {
            KitGroupNote(stringResource(Res.string.backupShelfNotice))
            if (ui.openChatId != null) OpenChatBody(ui, vm) else ShelfListBody(ui, vm)
        }
    }
}

@Composable
private fun ShelfListBody(ui: BackupShelfUi, vm: BackupShelfViewModel) {
    KitSectionLabel(stringResource(Res.string.backupShelfListTitle))
    if (ui.loading) {
        KitGroupNote(stringResource(Res.string.backupShelfLoading))
    } else if (ui.items.isEmpty()) {
        KitGroupNote(stringResource(Res.string.backupShelfEmpty))
    } else {
        KitRowGroup {
            ui.items.forEach { item ->
                KitRow(
                    title = item.title?.takeIf { it.isNotBlank() } ?: stringResource(Res.string.backupShelfUntitled),
                    supporting = supportingText(item),
                    trailing = KitRowTrailing.Chevron,
                    onClick = { vm.open(item.id) },
                )
            }
        }
    }
}

@Composable
private fun OpenChatBody(ui: BackupShelfUi, vm: BackupShelfViewModel) {
    KitButton(
        label = stringResource(Res.string.backupShelfAllConversations),
        role = KitButtonRole.Secondary,
        onClick = vm::closeChat,
    )
    if (ui.loadingMessages) {
        KitGroupNote(stringResource(Res.string.backupShelfLoading))
    } else if (ui.messages.isEmpty()) {
        KitGroupNote(stringResource(Res.string.backupShelfNoMessages))
    } else {
        Column(
            Modifier.padding(horizontal = Space.S4.dp),
            verticalArrangement = Arrangement.spacedBy(Space.S3.dp),
        ) {
            ui.messages.forEach { message ->
                Column(verticalArrangement = Arrangement.spacedBy(Space.S1.dp)) {
                    KitText(text = speakerLabel(message), role = KitTextRole.Supporting)
                    KitText(text = message.text, role = KitTextRole.Body)
                }
            }
        }
    }
}

@Composable
private fun supportingText(item: BackupShelfItem): String {
    val count = stringResource(Res.string.backupShelfMessagesCount, item.messageCount.toString())
    val day = item.updatedEpochMillis?.let { Instant.fromEpochMilliseconds(it).toString().take(DATE_LENGTH) }
    return if (day != null) "$day · $count" else count
}

@Composable
private fun speakerLabel(message: BackupShelfMessage): String =
    when (message.role) {
        "user" -> stringResource(Res.string.backupShelfRoleUser)
        "assistant" -> stringResource(Res.string.backupShelfRoleAssistant)
        "system" -> stringResource(Res.string.backupShelfRoleSystem)
        else -> stringResource(Res.string.backupShelfRoleOther)
    }

private const val DATE_LENGTH = 10
