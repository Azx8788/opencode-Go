package io.github.eslamasabry.oc.android.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** One read-only conversation restored from a v2 archive (never written into the OpenCode server DB). */
public data class ShelfChat(
    public val id: String,
    public val title: String?,
    public val updated: Long?,
    public val fileName: String,
    public val messagesJson: String,
)

/** Summary of persisting one archive's conversations into the read-only shelf. */
public data class ShelfPersistResult(
    public val folder: String,
    public val chats: List<ShelfChat>,
    public val duplicatesRemoved: Int,
)

/**
 * In-app read-only shelf for restored conversations. Imports are idempotent by session id: importing the same archive
 * twice replaces its own folder instead of piling up a second copy, and duplicate ids inside one archive are collapsed.
 */
public object BackupChatShelf {
    private val JSON = Json { ignoreUnknownKeys = true }
    private const val ROOT = "restored-v2"
    private const val MAX_LABEL_LENGTH = 120
    private const val DATE_PART_LENGTH = 10
    private const val DIGEST_BYTES = 8
    private const val BYTE_MASK = 0xff

    /** Persists [archive]'s chat files under [root], returning the chats that were stored. */
    public fun persist(root: File, archive: BackupArchiveData, importedAt: String): ShelfPersistResult {
        val (byId, duplicates) = deduplicate(archive.chats)
        val folderName = folderName(archive, byId.keys)
        val target = File(File(root, ROOT), folderName)
        val staged = File(File(root, ROOT), ".staging-${System.nanoTime()}")
        var previous: File? = null
        var published = false
        try {
            val chats = writeStaged(staged, byId, archive, importedAt)
            previous = publish(target, staged)
            published = true
            return ShelfPersistResult(folderName, chats, duplicates)
        } finally {
            cleanup(published, previous, target, staged)
        }
    }

    private fun deduplicate(
        chats: List<RestoredBackupChat>,
    ): Pair<LinkedHashMap<String, RestoredBackupChat>, Int> {
        val byId = LinkedHashMap<String, RestoredBackupChat>()
        var duplicates = 0
        for (chat in chats) {
            val id = chatId(chat.content) ?: chat.fileName.removeSuffix(".json")
            if (byId.put(id, chat) != null) duplicates++
        }
        return byId to duplicates
    }

    private fun writeStaged(
        staged: File,
        byId: Map<String, RestoredBackupChat>,
        archive: BackupArchiveData,
        importedAt: String,
    ): List<ShelfChat> {
        val chatDir = File(staged, "chat")
        if (!chatDir.mkdirs()) throw IOException("cannot create shelf staging")
        val chats = mutableListOf<ShelfChat>()
        for ((id, file) in byId) {
            val label = BackupEntryPaths.plainFileLabel(file.fileName.removeSuffix(".json"), MAX_LABEL_LENGTH)
            val safeName = "$label.json"
            val dest = File(chatDir, safeName)
            dest.writeText(file.content, Charsets.UTF_8)
            val meta = parseMeta(file.content)
            chats += ShelfChat(id, meta.title, meta.updated, safeName, file.content)
        }
        File(staged, "archive.json").writeText(
            buildJsonObject {
                put("format", BackupFormat.FORMAT)
                put("formatVersion", BackupFormat.VERSION)
                archive.manifest.createdAt?.let { put("createdAt", it) }
                put("chats", chats.size)
                put("importedAt", importedAt)
            }.toString(),
            Charsets.UTF_8,
        )
        return chats
    }

    private fun publish(target: File, staged: File): File? {
        target.parentFile?.mkdirs()
        val previous =
            if (target.exists()) {
                val moved = File(target.parentFile, ".previous-${System.nanoTime()}")
                if (!target.renameTo(moved)) throw IOException("cannot move previous shelf folder")
                moved
            } else {
                null
            }
        if (!staged.renameTo(target)) throw IOException("cannot publish shelf folder")
        return previous
    }

    private fun cleanup(published: Boolean, previous: File?, target: File, staged: File) {
        if (previous != null && previous.exists()) {
            if (published) previous.deleteRecursively()
            else if (!target.exists()) previous.renameTo(target)
        }
        if (staged.exists()) staged.deleteRecursively()
    }

    /** Lists all unique read-only conversations, newest activity first. */
    public fun read(root: File): List<ShelfChat> {
        val base = File(root, ROOT)
        if (!base.isDirectory) return emptyList()
        val byId = LinkedHashMap<String, ShelfChat>()
        for (folder in base.listFiles()?.sortedBy { it.name }.orEmpty()) {
            if (!folder.isDirectory || folder.name.startsWith('.')) continue
            val chatDir = File(folder, "chat")
            for (file in chatDir.listFiles()?.sortedBy { it.name }.orEmpty()) {
                if (!file.isFile || !file.name.endsWith(".json")) continue
                val content = file.readText(Charsets.UTF_8)
                val id = chatId(content) ?: file.name.removeSuffix(".json")
                val meta = parseMeta(content)
                byId[id] = ShelfChat(id, meta.title, meta.updated, file.name, content)
            }
        }
        return byId.values.sortedWith(compareByDescending<ShelfChat> { it.updated ?: Long.MIN_VALUE }.thenBy { it.id })
    }

    private data class Meta(val title: String?, val updated: Long?)

    private fun parseMeta(raw: String): Meta {
        val obj = parseObject(raw) ?: return Meta(null, null)
        val title = (obj["title"] as? JsonPrimitive)?.contentOrNull
        val updated = (obj["updated"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
        return Meta(title, updated)
    }

    private fun chatId(raw: String): String? =
        parseObject(raw)?.let { (it["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { id -> id.isNotEmpty() } }

    private fun parseObject(raw: String): JsonObject? =
        try {
            JSON.parseToJsonElement(raw) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun folderName(archive: BackupArchiveData, ids: Set<String>): String {
        val date = archive.manifest.createdAt?.take(DATE_PART_LENGTH)?.replace(Regex("[^0-9-]"), "") ?: "undated"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(ids.sorted().joinToString("\u0000").toByteArray(Charsets.UTF_8))
            .take(DIGEST_BYTES)
            .joinToString("") { "%02x".format(it.toInt() and BYTE_MASK) }
        return "$date-$digest"
    }
}
