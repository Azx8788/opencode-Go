package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.android.backup.BackupChatInput
import io.github.eslamasabry.oc.android.backup.BackupExportOptions
import io.github.eslamasabry.oc.android.backup.BackupExportPlanner
import io.github.eslamasabry.oc.android.backup.BackupFormat
import io.github.eslamasabry.oc.android.backup.BackupChatShelf
import io.github.eslamasabry.oc.android.backup.PlannedBackupChat
import io.github.eslamasabry.oc.android.backup.RestoredBackupChat
import io.github.eslamasabry.oc.android.backup.BackupArchiveData
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.core.common.ids.SessionId
import io.github.eslamasabry.oc.core.domain.ServerGateway
import io.github.eslamasabry.oc.core.domain.SessionTransferGateway
import io.github.eslamasabry.oc.core.domain.facet
import io.github.eslamasabry.oc.engine.agents.sessionimport.SessionImportDestination
import io.github.eslamasabry.oc.engine.agents.sessionimport.SessionImportDocument
import io.github.eslamasabry.oc.engine.agents.sessionimport.SessionImportResult
import io.github.eslamasabry.oc.engine.connection.ConnectionGraph
import io.github.eslamasabry.oc.engine.connection.ConnectionRegistry

/** Result of reading and planning conversations for a v2 export. */
internal data class ExportChatBatch(
    val chats: List<PlannedBackupChat>,
    val selectedChats: Int,
    val truncated: Boolean,
    val serverLabel: String?,
)

/** Summary of where restored conversations landed (server import vs read-only shelf). */
internal data class RestoreChatSummary(
    val shelfChats: Int,
    val serverImported: Int,
    val shelfFailed: Boolean,
)

/**
 * Reads sessions from the active server for export, and on restore imports transferable server exports back into the
 * server once (never retried) and places everything else on the app's read-only shelf (`filesDir/restored-v2`).
 */
internal class BackupChatTransfer(
    private val services: BackupHostServices,
    private val connections: ConnectionRegistry,
    private val stores: PreviewStores,
) {
    suspend fun readChatsForExport(options: BackupExportOptions): ExportChatBatch {
        val graph = activeConnectionGraph(connections, stores)
        if (!options.includeChat || graph == null) {
            return ExportChatBatch(emptyList(), 0, false, graph?.profile?.name)
        }
        val metadata = pageSessionSummaries(graph.session.server)
        val (chosen, selectedCount) = ExportWindowSupport.selectChats(options, metadata)
        val transfer = graph.session.server.facet<SessionTransferGateway>()
        val fetched = mutableListOf<BackupChatInput>()
        for (item in chosen) {
            val full = fetchTransfer(item, transfer)
            if (full != null) fetched += full
        }
        val plan = BackupExportPlanner.plan(options, fetched)
        return ExportChatBatch(plan.chats, selectedCount, selectedCount > BackupFormat.MAX_CHATS, graph.profile.name)
    }

    suspend fun importChatsOrShelf(
        chats: List<RestoredBackupChat>,
        archive: BackupArchiveData,
        importedAt: String,
    ): RestoreChatSummary {
        val graph = activeConnectionGraph(connections, stores)
        val server = graph?.session?.server
        val transfer = server?.facet<SessionTransferGateway>()
        val canImport =
            server != null &&
                transfer != null &&
                server.capabilities.value.sessionImportExport &&
                server.location.value.directory?.isNotBlank() == true
        val toShelf = mutableListOf<RestoredBackupChat>()
        var imported = 0
        for (chat in chats) {
            val landed =
                if (canImport && graph != null && transfer != null) {
                    importOne(chat.content, graph, transfer)
                } else {
                    false
                }
            if (landed) imported++ else toShelf += chat
        }
        var shelfCount = 0
        var shelfFailed = false
        if (toShelf.isNotEmpty()) {
            val persisted = attempt({ Failure.StorageRefused() }) {
                BackupChatShelf.persist(services.app.filesDir, archive.copy(chats = toShelf), importedAt)
            }
            if (persisted is Outcome.Ok) shelfCount = persisted.value.chats.size else shelfFailed = true
        }
        return RestoreChatSummary(shelfCount, imported, shelfFailed)
    }

    private suspend fun pageSessionSummaries(server: ServerGateway): List<BackupChatInput> {
        val result = mutableListOf<BackupChatInput>()
        var cursor: String? = null
        var pages = 0
        var more = true
        while (more && pages < MAX_SESSION_PAGES) {
            val answer = attempt({ Failure.StorageRefused() }) { server.sessionPage(cursor, PAGE_SIZE) }
            val page = ((answer as? Outcome.Ok)?.value as? Outcome.Ok)?.value
            if (page == null) {
                more = false
            } else {
                for (session in page.items) {
                    result +=
                        BackupChatInput(
                            id = session.id.raw,
                            title = session.title,
                            updatedEpochMillis = session.time?.updatedMs ?: session.time?.createdMs,
                        )
                }
                cursor = page.nextCursor
                pages++
                more = cursor != null
            }
        }
        return result
    }

    private suspend fun fetchTransfer(meta: BackupChatInput, transfer: SessionTransferGateway?): BackupChatInput? {
        val answer = transfer?.let {
            attempt({ Failure.StorageRefused() }) { it.exportSession(SessionId(meta.id), false) }
        }
        val bytes = ((answer as? Outcome.Ok)?.value as? Outcome.Ok)?.value
        val text = bytes?.decodeToString()
        return if (text == null) {
            null
        } else {
            BackupChatInput(
                id = meta.id,
                title = meta.title,
                updatedEpochMillis = meta.updatedEpochMillis,
                messages = chatMessagesOf(text),
                transferJson = text,
            )
        }
    }

    private suspend fun importOne(
        content: String,
        graph: ConnectionGraph,
        transfer: SessionTransferGateway,
    ): Boolean {
        val document = (SessionImportDocument.fromJson(parseJsonElement(content)) as? SessionImportResult.Ok)?.value
        val location = graph.session.server.location.value
        val directory = location.directory?.takeIf { it.isNotBlank() }
        val body =
            if (document != null && directory != null) {
                val destination = SessionImportDestination(directory, location.workspace)
                (document.requestBody(destination) as? SessionImportResult.Ok)?.value
            } else {
                null
            }
        return if (body != null) {
            val answer = attempt({ Failure.StorageRefused() }) { transfer.importSession(body) }
            ((answer as? Outcome.Ok)?.value) is Outcome.Ok
        } else {
            false
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_SESSION_PAGES = 100
    }
}
