package io.github.eslamasabry.opencode_mobile.graph

import android.app.Application
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.android.backup.BackupChatShelf
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfItem
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfMessage
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfPort
import kotlinx.coroutines.withContext

/**
 * Read-only shelf browser over `app.filesDir` (shelf folders live under `filesDir/restored-v2`).
 * Reads never open or touch an OpenCode server database.
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<BackupShelfPort>())
@Inject
class AndroidBackupShelfPort(
    private val app: Application,
    private val dispatchers: AppDispatchers,
) : BackupShelfPort {
    override suspend fun items(): List<BackupShelfItem> =
        withContext(dispatchers.io) {
            when (val read = attempt({ Failure.StorageRefused() }) { BackupChatShelf.read(app.filesDir) }) {
                is Outcome.Failed -> emptyList()
                is Outcome.Ok ->
                    read.value.map { chat ->
                        BackupShelfItem(
                            id = chat.id,
                            title = chat.title,
                            updatedEpochMillis = chat.updated,
                            messageCount = ShelfJsonCodec.messageCountOf(chat.messagesJson),
                        )
                    }
            }
        }

    override suspend fun messages(chatId: String): List<BackupShelfMessage> =
        withContext(dispatchers.io) {
            val read = attempt({ Failure.StorageRefused() }) { BackupChatShelf.read(app.filesDir) }
            val chat = (read as? Outcome.Ok)?.value?.firstOrNull { it.id == chatId }
            chat?.let { shelfChat ->
                ShelfJsonCodec.shelfMessages(shelfChat.messagesJson).map { (role, text) ->
                    BackupShelfMessage(role, text)
                }
            }.orEmpty()
        }
}
