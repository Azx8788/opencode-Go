package io.github.eslamasabry.oc.android.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** One conversation offered to the export planner. */
public data class BackupChatInput(
    public val id: String,
    public val title: String? = null,
    /** Epoch millis of last activity, or null when unknown (kept rather than dropped). */
    public val updatedEpochMillis: Long? = null,
    public val messages: List<JsonObject> = emptyList(),
    /** Verbatim server `/session/:id/export` document, when available. */
    public val transferJson: String? = null,
) {
    /** Latest known activity: updated, then message `time.created`, or null. */
    public fun activity(): Long? {
        val explicit = updatedEpochMillis
        if (explicit != null) return explicit
        return messages.firstNotNullOfOrNull { msg ->
            (msg["time"] as? JsonObject)?.let { (it["created"] as? JsonPrimitive)?.longOrNull }
        }
    }
}

/** Export choices (no platform API; time is injected). */
public data class BackupExportOptions(
    public val days: Int = 30,
    public val textOnly: Boolean = false,
    public val includeSecrets: Boolean = true,
    public val includeChat: Boolean = true,
    public val includeServerFiles: Boolean = false,
    public val nowEpochMillis: Long,
)

/** One chat file ready to be written to the zip. */
public data class PlannedBackupChat(
    public val entryName: String,
    public val content: String,
    public val messageCount: Int,
)

/** Result of filtering, text-only trimming and the 500-chat cap. */
public data class BackupExportPlan(
    public val chats: List<PlannedBackupChat>,
    public val selectedChats: Int,
    public val truncated: Boolean,
    public val messageCount: Int,
) {
    /** True when the cap stopped the export before all selected conversations were written. */
    public val capped: Boolean get() = truncated
}

/** Pure export planning: window filter, 500-chat cap, text-only stripping and safe chat file names. */
public object BackupExportPlanner {
    private const val DAY_MILLIS = 86_400_000L

    /** Plans [chats] for [options], keeping the most recently active conversations when capped. */
    public fun plan(options: BackupExportOptions, chats: List<BackupChatInput>): BackupExportPlan {
        if (!options.includeChat) return BackupExportPlan(emptyList(), 0, false, 0)
        val cutoff = if (options.days > 0) options.nowEpochMillis - options.days * DAY_MILLIS else null
        val selected = chats.filter { chat ->
            val activity = chat.activity()
            activity == null || cutoff == null || activity >= cutoff
        }
        val ordered = selected.sortedWith(compareByDescending<BackupChatInput> { it.activity() ?: Long.MIN_VALUE }
            .thenBy { it.id })
        val capped = ordered.take(BackupFormat.MAX_CHATS)
        val planned = capped.map { chat -> planChat(chat, options) }
        return BackupExportPlan(
            chats = planned,
            selectedChats = selected.size,
            truncated = selected.size > BackupFormat.MAX_CHATS,
            messageCount = planned.sumOf { it.messageCount },
        )
    }

    /** Keeps only text parts of a message, dropping files, snapshots, patches, tool calls and tool output. */
    public fun textOnlyMessage(raw: JsonObject): JsonObject =
        buildJsonObject {
            for ((key, value) in raw) {
                when {
                    key == "files" || key == "snapshot" || key == "patch" -> Unit
                    (key == "content" || key == "parts") && value is JsonArray ->
                        put(key, JsonArray(value.filter { (it as? JsonObject)?.string("type") == "text" }))
                    else -> put(key, value)
                }
            }
        }

    private fun planChat(chat: BackupChatInput, options: BackupExportOptions): PlannedBackupChat {
        val stamp = chat.activity() ?: options.nowEpochMillis
        val day = epochDay(stamp)
        val label = BackupEntryPaths.chatFileLabel(chat.title, chat.id)
        val transfer = chat.transferJson
        val content =
            if (transfer != null && !options.textOnly) {
                transfer
            } else {
                val messages = chat.messages.map { if (options.textOnly) textOnlyMessage(it) else it }
                buildJsonObject {
                    put("kind", "transcript")
                    put("id", chat.id)
                    chat.title?.let { put("title", it) }
                    put("updated", stamp)
                    put("messages", JsonArray(messages))
                }.toString()
            }
        return PlannedBackupChat("chat/$day-$label.json", content, chat.messages.size)
    }

    private fun epochDay(epochMillis: Long): String {
        // java.time is allowed in :android:backup (src/main); UTC calendar day matches the legacy export.
        return java.time.Instant.ofEpochMilli(epochMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
}

/** Human-readable `README.txt` generated into every export (never holds a secret value). */
public object BackupReadme {
    /** Renders the README using [manifest] counts and the selection window. */
    public fun render(manifest: BackupManifest): String = buildString {
        appendLine("OpenCode Plus backup")
        appendLine("Taken: ${manifest.createdAt.orEmpty()}")
        appendLine()
        appendLine("Contents")
        appendLine("  manifest.json          what this archive holds and how it was made")
        appendLine("  config/settings.json   the app settings")
        if (manifest.selection.secrets) {
            appendLine("  config/secrets.json    credentials, in plain text")
        } else {
            appendLine("  (credentials were left out of this archive)")
        }
        val window = if (manifest.selection.days <= 0) "every conversation"
        else "conversations with activity in the last ${manifest.selection.days} days"
        appendLine("  chat/                  $window")
        appendLine("                         ${manifest.counts.sessions} conversations, " +
            "${manifest.counts.messages} messages")
        appendLine()
        if (manifest.selection.secrets) {
            appendLine("WARNING: This archive holds credentials in plain text. Anyone who opens it")
            appendLine("can use them. Keep it somewhere you would keep a password, and do not")
            appendLine("send it through a chat app or store it in an untrusted cloud location.")
            appendLine()
        }
        appendLine("Restoring")
        appendLine("  In OpenCode Plus 5.0+, open Settings > Backup and restore, choose this")
        appendLine("  file, review the settings and credential conflicts separately, then")
        appendLine("  start the restore. Conversations return to the server when it supports")
        appendLine("  import; otherwise a read-only copy is kept in the app.")
        appendLine()
        appendLine("Text only: ${if (manifest.selection.textOnly) "yes" else "no"}")
        if (manifest.truncated) {
            appendLine("Conversation cap: ${manifest.selection.selectedChats} selected, " +
                "${BackupFormat.MAX_CHATS} exported (limit reached).")
        }
    }
}
