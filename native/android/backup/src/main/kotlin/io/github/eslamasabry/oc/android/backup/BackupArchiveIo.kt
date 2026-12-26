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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Thrown when an export or import exceeds a hard archive limit. */
public class BackupLimitExceeded(message: String) : IOException(message)

/** One conversation file read from `chat/` in a v2 archive. */
public data class RestoredBackupChat(
    public val fileName: String,
    public val content: String,
)

/** One server file read from `config/server-files.json` in a v2 archive. */
public data class BackupServerFile(
    public val path: String,
    public val bytes: ByteArray,
) {
    /** Server files are allowed only under the built-in server's provider config, auth and managed key paths. */
    public companion object {
        private val CONFIG_PATHS = setOf(
            ".oc-opencode2/config/opencode/opencode.json",
            ".oc-opencode2/config/opencode/opencode.jsonc",
            ".config/opencode/opencode.json",
            ".config/opencode/opencode.jsonc",
        )
        private val AUTH_PATHS = setOf(
            ".oc-opencode2/data/opencode/auth.json",
            ".local/share/opencode/auth.json",
        )
        private val KEY_PATH = Regex("^\\.secrets/opencode-plus/[a-zA-Z0-9._-]{1,48}/[a-zA-Z0-9_-]{1,48}\\.key$")

        /** True when [path] is one of the legacy allowlisted server home paths. */
        public fun allowed(path: String): Boolean =
            path in CONFIG_PATHS || path in AUTH_PATHS || KEY_PATH.matches(path)

        /** Format tag of `config/server-files.json`. */
        public const val FORMAT: String = "opencode-plus-server-files"

        /** Format version of `config/server-files.json`. */
        public const val VERSION: Int = 1
    }
}

/** Parsed v2 archive content (all entries were validated and size-capped while reading). */
public data class BackupArchiveData(
    public val manifest: BackupManifest,
    public val settings: Map<String, String> = emptyMap(),
    public val secrets: Map<String, String> = emptyMap(),
    public val serverFiles: List<BackupServerFile> = emptyList(),
    public val chats: List<RestoredBackupChat> = emptyList(),
    public val damagedChats: Int = 0,
    public val skippedSettings: Int = 0,
    public val entries: Int = 0,
    public val uncompressedBytes: Long = 0L,
)

/** Summary of a completed export. */
public data class BackupExportResult(
    public val manifest: BackupManifest,
    public val entries: Int,
    public val compressedBytes: Long,
    public val uncompressedBytes: Long,
)

/** Inputs for one v2 export, including metadata recorded in `manifest.json`. */
public data class BackupExportInput(
    public val settings: Map<String, String>,
    public val secrets: Map<String, String>,
    public val chats: List<PlannedBackupChat>,
    public val serverFiles: List<BackupServerFile>,
    public val options: BackupExportOptions,
    public val createdAt: String,
    public val appVersion: String? = null,
    public val server: String? = null,
    public val selectedChats: Int = chats.size,
    public val truncated: Boolean = false,
)

/** Streaming v2 ZIP writer: enforces entry, byte and path limits while writing. */
public object BackupZipWriter {
    private const val TRAILING_ENTRIES = 2 // manifest.json and README.txt

    private data class Content(
        val entries: List<Pair<String, ByteArray>>,
        val manifest: BackupManifest,
    )

    /** Writes a complete v2 archive to [output], including manifest and README.txt. */
    public fun write(output: OutputStream, request: BackupExportInput): BackupExportResult {
        val content = prepare(request)
        val totalEntries = content.entries.size + TRAILING_ENTRIES
        if (totalEntries > BackupFormat.MAX_ENTRIES) throw BackupLimitExceeded("too many entries")
        val emitter = ZipEmitter(output)
        for ((name, bytes) in content.entries) emitter.put(name, bytes)
        emitter.put("manifest.json", content.manifest.encode().toByteArray(Charsets.UTF_8))
        emitter.put("README.txt", BackupReadme.render(content.manifest).toByteArray(Charsets.UTF_8))
        emitter.finish()
        return BackupExportResult(content.manifest, totalEntries, emitter.compressedBytes, emitter.uncompressedBytes)
    }

    private fun prepare(request: BackupExportInput): Content {
        val sortedSettings = request.settings.toSortedMap()
        val sortedSecrets = if (request.options.includeSecrets) request.secrets.toSortedMap() else emptyMap()
        val includedServerFiles = if (request.options.includeSecrets && request.options.includeServerFiles) {
            request.serverFiles
        } else {
            emptyList()
        }
        val entries = mutableListOf<Pair<String, ByteArray>>()
        entries += "config/settings.json" to encodeSettings(sortedSettings)
        if (request.options.includeSecrets) {
            entries += "config/secrets.json" to encodeStringMap(sortedSecrets)
            if (includedServerFiles.isNotEmpty()) {
                entries += "config/server-files.json" to encodeServerFiles(includedServerFiles)
            }
        }
        for (chat in request.chats) entries += chat.entryName to chat.content.toByteArray(Charsets.UTF_8)
        for ((name, bytes) in entries) {
            if (!BackupEntryPaths.safeEntry(name) || bytes.size > BackupFormat.MAX_ENTRY_BYTES) {
                throw IOException("unsafe or oversized entry")
            }
        }
        return Content(entries, manifestOf(request, sortedSettings, sortedSecrets, includedServerFiles))
    }

    private fun manifestOf(
        request: BackupExportInput,
        sortedSettings: Map<String, String>,
        sortedSecrets: Map<String, String>,
        includedServerFiles: List<BackupServerFile>,
    ): BackupManifest =
        BackupManifest(
            createdAt = request.createdAt,
            app = request.appVersion,
            server = request.server,
            selection =
                BackupSelection(
                    days = request.options.days,
                    textOnly = request.options.textOnly,
                    secrets = request.options.includeSecrets,
                    chat = request.options.includeChat,
                    serverFiles = includedServerFiles.isNotEmpty(),
                    selectedChats = request.selectedChats,
                    exportedChats = request.chats.size,
                ),
            counts =
                BackupCounts(
                    settings = sortedSettings.size,
                    secrets = sortedSecrets.size,
                    sessions = request.chats.size,
                    messages = request.chats.sumOf { it.messageCount },
                    serverFiles = includedServerFiles.size,
                ),
            truncated = request.truncated,
        )

    private fun encodeSettings(values: Map<String, String>): ByteArray =
        buildJsonObject {
            for ((key, value) in values) put(key, value)
        }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeStringMap(values: Map<String, String>): ByteArray =
        buildJsonObject {
            for ((key, value) in values) put(key, value)
        }.toString().toByteArray(Charsets.UTF_8)

    private fun encodeServerFiles(files: List<BackupServerFile>): ByteArray =
        buildJsonObject {
            put("format", BackupServerFile.FORMAT)
            put("formatVersion", BackupServerFile.VERSION)
            put(
                "files",
                JsonArray(
                    files.map { file ->
                        buildJsonObject {
                            put("path", file.path)
                            put("base64", Base64.getEncoder().encodeToString(file.bytes))
                        }
                    },
                ),
            )
        }.toString().toByteArray(Charsets.UTF_8)

    private class ZipEmitter(output: OutputStream) {
        private val counter = CountingOutputStream(output)
        private val zip = ZipOutputStream(counter)
        private val seen = HashSet<String>()
        var uncompressedBytes: Long = 0L
            private set

        val compressedBytes: Long get() = counter.count

        fun put(name: String, bytes: ByteArray) {
            requireSafe(name, bytes.size.toLong())
            uncompressedBytes += bytes.size
            if (uncompressedBytes > BackupFormat.MAX_UNCOMPRESSED_BYTES) {
                throw BackupLimitExceeded("uncompressed limit exceeded")
            }
            zip.putNextEntry(ZipEntry(name).apply { method = ZipEntry.DEFLATED })
            zip.write(bytes)
            zip.closeEntry()
            if (counter.count > BackupFormat.MAX_ZIP_BYTES) throw BackupLimitExceeded("zip size exceeded")
        }

        private fun requireSafe(name: String, size: Long) {
            if (!BackupEntryPaths.safeEntry(name) || !seen.add(BackupEntryPaths.canonical(name))) {
                throw IOException("unsafe or duplicate entry name")
            }
            if (size > BackupFormat.MAX_ENTRY_BYTES) throw BackupLimitExceeded("entry too large")
        }

        fun finish() = zip.finish()
    }

    private class CountingOutputStream(private val delegate: OutputStream) : OutputStream() {
        var count: Long = 0L
            private set

        override fun write(byte: Int) {
            delegate.write(byte)
            count++
        }

        override fun write(bytes: ByteArray, offset: Int, length: Int) {
            delegate.write(bytes, offset, length)
            count += length
        }

        override fun flush(): Unit = delegate.flush()

        override fun close(): Unit = delegate.close()
    }
}

/** Streaming v2 ZIP reader: validates every entry before returning an archive (never applies it). */
public object BackupZipReader {
    /**
     * Reads a file-backed archive, auditing the ZIP central directory for symlink/special Unix mode bits before
     * streaming its entries. Callers must delete [staging] in a `finally` block.
     */
    public fun read(file: File, staging: File): BackupArchiveData {
        val modes = ZipCentralDirectory.externalAttributes(file)
        for ((name, attributes) in modes) {
            if (!BackupEntryPaths.safeEntry(name) || !BackupEntryPaths.safeUnixMode(name, attributes)) {
                throw IOException("unsafe zip entry attribute")
            }
        }
        return file.inputStream().use { read(it, staging) }
    }

    /**
     * Reads [input] into memory under hard entry and byte limits, writing nothing outside [staging].
     * Callers must delete [staging] in a `finally` block.
     */
    public fun read(input: InputStream, staging: File): BackupArchiveData {
        val collector = Collector(staging)
        ZipInputStream(input).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                collector.accept(entry, zip)
                zip.closeEntry()
            }
        }
        return collector.result()
    }

    /** Refused by the v2 format rules (v1, too new, foreign, damaged). */
    public class BackupFormatRejected(public val failure: BackupReadFailure) : IOException("backup rejected: $failure")

    private fun readCapped(input: InputStream, entryLimit: Long, remainingTotal: Long): ByteArray {
        val limit = minOf(entryLimit, remainingTotal)
        if (limit < 0) throw BackupLimitExceeded("uncompressed limit exceeded")
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(READ_BUFFER_BYTES)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (out.size() + read > limit) throw BackupLimitExceeded("uncompressed limit exceeded")
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private const val READ_BUFFER_BYTES = 16 * 1024

    private fun decodeSettings(raw: String?, onSkipped: () -> Unit): Map<String, String> {
        val root = parseObject(raw) ?: return emptyMap()
        return buildMap {
            for ((key, value) in root) {
                val text = when (value) {
                    is JsonPrimitive -> value.contentOrNull
                    is JsonArray -> if (value.all { it is JsonPrimitive && it.isString }) value.toString() else null
                    else -> null
                }
                if (text != null) put(key, text) else onSkipped()
            }
        }
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        val root = parseObject(raw) ?: return emptyMap()
        return root.mapNotNull { (key, value) ->
            (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { key to it }
        }.toMap()
    }

    private fun decodeServerFiles(raw: String?): List<BackupServerFile> {
        val root = parseObject(raw) ?: return emptyList()
        val version = (root["formatVersion"] as? JsonPrimitive)?.longOrNull
        val files = root["files"] as? JsonArray
        if (root.string("format") != BackupServerFile.FORMAT ||
            version != BackupServerFile.VERSION.toLong() || files == null
        ) {
            throw IOException("unsupported server files format")
        }
        val seen = HashSet<String>()
        return files.mapNotNull { decodeServerFile(it, seen) }
            .also { if (it.size != files.size) throw IOException("invalid server file entry") }
    }

    private fun decodeServerFile(element: JsonElement, seen: MutableSet<String>): BackupServerFile? {
        val obj = element as? JsonObject ?: return null
        val path = obj.string("path")
        val base64 = obj.string("base64")
        return when {
            path == null || base64 == null -> null
            !BackupServerFile.allowed(path) || !seen.add(path) -> null
            else -> {
                val bytes = Base64.getDecoder().decode(base64)
                if (bytes.size > BackupFormat.MAX_ENTRY_BYTES) throw BackupLimitExceeded("server file too large")
                BackupServerFile(path, bytes)
            }
        }
    }

    private class Collector(private val staging: File) {
        private val canonicalRoot = staging.canonicalPath + File.separator
        private val seen = HashSet<String>()
        private var entries = 0
        private var totalBytes = 0L
        private var manifestRaw: String? = null
        private var settingsRaw: String? = null
        private var secretsRaw: String? = null
        private var serverFilesRaw: String? = null
        private val chats = mutableListOf<RestoredBackupChat>()
        private var damagedChats = 0
        private var skippedSettings = 0

        fun accept(entry: ZipEntry, zip: ZipInputStream) {
            entries++
            if (entries > BackupFormat.MAX_ENTRIES) throw BackupLimitExceeded("too many entries")
            val name = entry.name
            val target = safeTarget(name)
            if (entry.isDirectory) return
            val bytes = readCapped(zip, BackupFormat.MAX_ENTRY_BYTES, BackupFormat.MAX_UNCOMPRESSED_BYTES - totalBytes)
            totalBytes += bytes.size
            target.parentFile?.mkdirs()
            target.writeBytes(bytes) // private staging only; deleted in the caller's finally block
            dispatch(name, bytes)
        }

        private fun safeTarget(name: String): File {
            if (!BackupEntryPaths.safeEntry(name) || !seen.add(BackupEntryPaths.canonical(name))) {
                throw IOException("unsafe or colliding entry name")
            }
            val target = File(staging, name)
            if (!target.canonicalPath.startsWith(canonicalRoot)) throw IOException("entry escaped staging")
            return target
        }

        private fun dispatch(name: String, bytes: ByteArray) {
            when (name) {
                "manifest.json" -> manifestRaw = bytes.toString(Charsets.UTF_8)
                "config/settings.json" -> settingsRaw = bytes.toString(Charsets.UTF_8)
                "config/secrets.json" -> secretsRaw = bytes.toString(Charsets.UTF_8)
                "config/server-files.json" -> serverFilesRaw = bytes.toString(Charsets.UTF_8)
                else -> collectChat(name, bytes)
            }
        }

        private fun collectChat(name: String, bytes: ByteArray) {
            if (!name.startsWith("chat/") || !name.endsWith(".json")) return
            val text = bytes.toString(Charsets.UTF_8)
            if (parseObject(text) != null) chats += RestoredBackupChat(name.removePrefix("chat/"), text)
            else damagedChats++
        }

        fun result(): BackupArchiveData {
            val manifest = BackupManifest.decode(manifestRaw ?: throw BackupFormatRejected(BackupReadFailure.Missing))
            val problem = BackupManifest.problem(manifest)
            if (problem != null) throw BackupFormatRejected(problem)
            return BackupArchiveData(
                manifest = requireNotNull(manifest),
                settings = decodeSettings(settingsRaw) { skippedSettings++ },
                secrets = decodeStringMap(secretsRaw),
                serverFiles = decodeServerFiles(serverFilesRaw),
                chats = chats,
                damagedChats = damagedChats,
                skippedSettings = skippedSettings,
                entries = entries,
                uncompressedBytes = totalBytes,
            )
        }
    }
}

private val JSON = Json { ignoreUnknownKeys = true }

private fun parseObject(raw: String?): JsonObject? =
    try {
        raw?.let { JSON.parseToJsonElement(it) as? JsonObject }
    } catch (_: IllegalArgumentException) {
        null
    }

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** Reads ZIP central-directory external attributes so symlink and special-file entries can be fail-closed. */
private object ZipCentralDirectory {
    private const val EOCD = 0x06054b50
    private const val CENTRAL = 0x02014b50
    private const val EOCD_MIN_SIZE = 22
    private const val MAX_EOCD_COMMENT = 65_557
    private const val EOCD_COUNT_OFFSET = 10
    private const val CENTRAL_HEADER_SIZE = 46
    private const val SHORT_BYTES = 2
    private const val WORD_BYTES = 4
    private const val SKIP_TO_NAME_LENGTH = 24
    private const val BITS_PER_BYTE = 8

    fun externalAttributes(file: File): Map<String, Long> {
        RandomAccessFile(file, "r").use { raf ->
            val eocd = findEocd(raf)
            raf.seek(eocd + EOCD_COUNT_OFFSET)
            val count = readLE(raf, SHORT_BYTES).toInt()
            readLE(raf, WORD_BYTES) // central directory size
            val offset = readLE(raf, WORD_BYTES)
            raf.seek(offset)
            val result = LinkedHashMap<String, Long>()
            for (i in 0 until count) {
                if (readLE(raf, WORD_BYTES).toInt() != CENTRAL) throw IOException("damaged central directory")
                readLE(raf, SKIP_TO_NAME_LENGTH) // skip to name length at +28
                val nameLength = readLE(raf, SHORT_BYTES).toInt()
                val extraLength = readLE(raf, SHORT_BYTES).toInt()
                val commentLength = readLE(raf, SHORT_BYTES).toInt()
                readLE(raf, SHORT_BYTES) // disk number start
                readLE(raf, SHORT_BYTES) // internal attributes
                val externalAttributes = readLE(raf, WORD_BYTES)
                readLE(raf, WORD_BYTES) // local header offset
                val nameBytes = ByteArray(nameLength)
                raf.readFully(nameBytes)
                result[String(nameBytes, Charsets.UTF_8)] = externalAttributes
                val next = offset + CENTRAL_HEADER_SIZE + nameLength + extraLength + commentLength
                raf.seek(next)
            }
            return result
        }
    }

    private fun findEocd(raf: RandomAccessFile): Long {
        val length = raf.length()
        val min = maxOf(0L, length - MAX_EOCD_COMMENT)
        var pos = length - EOCD_MIN_SIZE
        while (pos >= min) {
            raf.seek(pos)
            if (readLE(raf, WORD_BYTES).toInt() == EOCD) return pos
            pos--
        }
        throw IOException("missing zip end of central directory")
    }

    private fun readLE(raf: RandomAccessFile, bytes: Int): Long {
        var value = 0L
        for (i in 0 until bytes) {
            val b = raf.read()
            if (b < 0) throw IOException("truncated zip")
            value = value or (b.toLong() shl (BITS_PER_BYTE * i))
        }
        return value
    }
}
