package io.github.eslamasabry.oc.android.diagnostics

import io.github.eslamasabry.oc.core.common.LogEntry
import io.github.eslamasabry.oc.core.common.Severity
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardOpenOption.APPEND
import java.nio.file.StandardOpenOption.CREATE
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Clock

/**
 * Phase 3.5: append-only daily JSON-lines log with a 7-day retention and an 8 MiB cap per file. The private copy is
 * always written; the public mirror is an extra sink that is enabled only while a writable folder is provided (All
 * files access granted), and a failure there never affects the private log.
 *
 * Every line arrives already redacted through [io.github.eslamasabry.oc.core.security.RedactingWriter]; this writer
 * only formats and stores it, flattening newlines and bounding each field so one entry cannot fill a file.
 */
class LogFileMirror(
    private val privateDir: File,
    private val publicDir: () -> File?,
    private val publicPathLabel: String,
    private val allFilesGranted: () -> Boolean,
    private val clock: Clock,
    private val runId: String,
    private val maxFileBytes: Long = MAX_FILE_BYTES,
    private val keepDays: Int = KEEP_DAYS,
) {
    data class Status(
        val privatePath: String?,
        val publicPath: String,
        val publicEnabled: Boolean,
        val allFilesGranted: Boolean,
    )

    private var privateOut: OutputStream? = null
    private var privateFile: File? = null
    private var privateDay: String? = null
    private var privateWritten = 0L

    private var publicOut: OutputStream? = null
    private var publicDay: String? = null
    private var publicWritten = 0L
    private var publicRoot: File? = null
    private var publicProbed = false
    private var publicEnabled = false

    @Synchronized
    fun write(entry: LogEntry) {
        val line = encode(entry)
        writePrivate(line)
        writePublic(line)
    }

    /** Re-probes the public folder after the person grants or revokes All files access. */
    @Synchronized
    fun refreshPublic() {
        closePublic()
        publicProbed = false
        publicEnabled = false
        publicRoot = null
        probePublic(replayToday = true)
    }

    @Synchronized
    fun status(): Status =
        Status(
            privatePath = privateDir.absolutePath,
            publicPath = publicPathLabel,
            publicEnabled = publicEnabled,
            allFilesGranted = allFilesGranted(),
        )

    @Synchronized
    fun close() {
        closePrivate()
        closePublic()
    }

    private fun encode(entry: LogEntry): String {
        val now = clock.now()
        val fields = StringBuilder()
        fields.append('{')
        fields.append("\"t\":\"").append(escape(now.toString())).append("\",")
        fields.append("\"lvl\":\"").append(levelName(entry.severity)).append("\",")
        fields.append("\"run\":\"").append(escape(runId)).append("\",")
        fields.append("\"src\":\"").append(escape(oneLine(entry.tag))).append('"')
        if (entry.message.isNotEmpty()) {
            fields.append(",\"msg\":\"").append(escape(oneLine(entry.message))).append('"')
        }
        entry.error?.let { shape ->
            val detail = buildString {
                append(shape.type)
                if (shape.frames.isNotEmpty()) {
                    append(' ')
                    append(shape.frames.joinToString(" <- "))
                }
            }
            fields.append(",\"err\":\"").append(escape(oneLine(detail))).append('"')
        }
        fields.append('}')
        return fields.toString()
    }

    private fun writePrivate(line: String) {
        try {
            if (!ensurePrivateOpen()) return
            val out = privateOut ?: return
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            if (privateWritten + bytes.size > maxFileBytes) {
                rotatePrivateFull()
                val reopened = privateOut ?: return
                reopened.write(bytes)
                privateWritten += bytes.size
                reopened.flush()
                return
            }
            out.write(bytes)
            privateWritten += bytes.size
            out.flush()
        } catch (_: Throwable) {
            closePrivate()
        }
    }

    private fun ensurePrivateOpen(): Boolean {
        val nowMs = clock.now().toEpochMilliseconds()
        val day = dayOf(nowMs)
        if (privateDay == day && privateOut != null) return true
        closePrivate()
        try {
            if (!prepareDirectory(privateDir)) return false
            prune(privateDir, nowMs)
            var index = 0
            var file = File(privateDir, "app-$day.log")
            while (file.exists() && file.length() >= maxFileBytes) {
                index++
                file = File(privateDir, "app-$day.$index.log")
            }
            privateOut = openLog(file)
            privateFile = file
            privateDay = day
            privateWritten = file.length()
            return true
        } catch (_: Throwable) {
            closePrivate()
            return false
        }
    }

    private fun rotatePrivateFull() {
        try {
            privateOut?.write(
                ("{\"t\":\"" + escape(clock.now().toString()) +
                    "\",\"lvl\":\"warn\",\"run\":\"" + escape(runId) +
                    "\",\"src\":\"applog\",\"msg\":\"log file reached maxFileBytes; continuing in a new file\"}\n")
                    .toByteArray(Charsets.UTF_8),
            )
            privateOut?.flush()
        } catch (_: Throwable) {
            // The rotation below still opens the next file; a marker failure never stops logging.
        }
        closePrivate()
        val day = privateDay ?: dayOf(clock.now().toEpochMilliseconds())
        try {
            if (!prepareDirectory(privateDir)) return
            var index = 1
            var next: File
            do {
                next = File(privateDir, "app-$day.$index.log")
                index++
            } while (next.exists())
            privateOut = openLog(next)
            privateFile = next
            privateDay = day
            privateWritten = 0L
        } catch (_: Throwable) {
            closePrivate()
        }
    }

    private fun writePublic(line: String) {
        try {
            // A grant can be revoked while the app is still in the background with an open stream.
            if (!allFilesGranted()) {
                if (publicEnabled) closePublic()
                return
            }
            // The current record is already in the private file. Replay only on an explicit refresh.
            if (!publicProbed) probePublic(replayToday = false)
            if (!publicEnabled) return
            val nowMs = clock.now().toEpochMilliseconds()
            val day = dayOf(nowMs)
            if (publicDay != day || publicOut == null) {
                if (!openPublic(nowMs, day)) return closePublic()
            }
            val out = publicOut ?: return
            val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
            if (publicWritten + bytes.size > maxFileBytes) {
                rotatePublicFull(day)
                val reopened = publicOut ?: return
                reopened.write(bytes)
                publicWritten += bytes.size
                reopened.flush()
                return
            }
            out.write(bytes)
            publicWritten += bytes.size
            out.flush()
        } catch (_: Throwable) {
            closePublic()
        }
    }

    private fun probePublic(replayToday: Boolean) {
        if (publicProbed) return
        publicProbed = true
        try {
            if (!allFilesGranted()) return
            publicRoot = publicDir() ?: return
            val nowMs = clock.now().toEpochMilliseconds()
            val day = dayOf(nowMs)
            if (openPublic(nowMs, day)) {
                if (replayToday && privateDay == day && publicWritten == 0L) replayPrivateToPublic()
                publicEnabled = true
            } else {
                publicRoot = null
            }
        } catch (_: Throwable) {
            publicRoot = null
            closePublic()
        }
    }

    private fun openPublic(nowMs: Long, day: String): Boolean {
        val dir = publicRoot ?: return false
        try {
            closePublicStreamOnly()
            if (!prepareDirectory(dir)) return false
            prune(dir, nowMs)
            var index = 0
            var file = File(dir, "app-$day.log")
            while (file.exists() && file.length() >= maxFileBytes) {
                index++
                file = File(dir, "app-$day.$index.log")
            }
            publicOut = openLog(file)
            publicDay = day
            publicWritten = file.length()
            return true
        } catch (_: Throwable) {
            closePublicStreamOnly()
            return false
        }
    }

    private fun replayPrivateToPublic() {
        val source = privateFile?.toPath() ?: return
        val output = publicOut ?: return
        if (!Files.isRegularFile(source, NOFOLLOW_LINKS)) return
        if (privateWritten !in 1..maxFileBytes || Files.size(source) != privateWritten) return
        Files.newInputStream(source, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (publicWritten < privateWritten) {
                val remaining = minOf(buffer.size.toLong(), privateWritten - publicWritten).toInt()
                val n = input.read(buffer, 0, remaining)
                if (n <= 0) break
                output.write(buffer, 0, n)
                publicWritten += n
            }
        }
        output.flush()
    }

    private fun rotatePublicFull(day: String) {
        val dir = publicRoot ?: run {
            closePublic()
            return
        }
        try {
            publicOut?.write(
                ("{\"t\":\"" + escape(clock.now().toString()) +
                    "\",\"lvl\":\"warn\",\"run\":\"" + escape(runId) +
                    "\",\"src\":\"applog\",\"msg\":\"log file reached maxFileBytes; continuing in a new file\"}\n")
                    .toByteArray(Charsets.UTF_8),
            )
            publicOut?.flush()
        } catch (_: Throwable) {
            // continue to reopen the next file
        }
        closePublicStreamOnly()
        try {
            var index = 1
            var next: File
            do {
                next = File(dir, "app-$day.$index.log")
                index++
            } while (next.exists())
            publicOut = openLog(next)
            publicDay = day
            publicWritten = 0L
        } catch (_: Throwable) {
            closePublic()
        }
    }

    private fun prepareDirectory(dir: File): Boolean {
        if (dir.parentFile?.let { Files.isSymbolicLink(it.toPath()) } == true) return false
        if (!dir.exists() && !dir.mkdirs()) return false
        return Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)
    }

    private fun openLog(file: File): OutputStream {
        val path = file.toPath()
        require(!Files.exists(path, NOFOLLOW_LINKS) || Files.isRegularFile(path, NOFOLLOW_LINKS))
        return Files.newOutputStream(path, CREATE, APPEND, NOFOLLOW_LINKS)
    }

    private fun prune(dir: File, nowMs: Long) {
        val cutoff = nowMs - keepDays * 24L * 60 * 60 * 1000
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (!LOG_NAME.matches(file.name) || !Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) continue
            try {
                if (file.lastModified() < cutoff) file.delete()
            } catch (_: Throwable) {
                // A file that cannot be inspected or deleted stays; pruning is best-effort.
            }
        }
    }

    private fun closePrivate() {
        try {
            privateOut?.flush()
            privateOut?.close()
        } catch (_: Throwable) {
            // Closing a log file never throws out of the sink.
        }
        privateOut = null
        privateFile = null
        privateDay = null
        privateWritten = 0L
    }

    private fun closePublicStreamOnly() {
        try {
            publicOut?.flush()
            publicOut?.close()
        } catch (_: Throwable) {
            // best-effort mirror
        }
        publicOut = null
        publicDay = null
        publicWritten = 0L
    }

    private fun closePublic() {
        closePublicStreamOnly()
        publicEnabled = false
    }

    private fun dayOf(epochMillis: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

    private fun levelName(severity: Severity): String =
        when (severity) {
            Severity.Debug -> "debug"
            Severity.Info -> "info"
            Severity.Warn -> "warn"
            Severity.Error -> "error"
        }

    private fun oneLine(value: String): String =
        value.replace("\r", "\\n").replace("\n", "\\n").trim().let {
            if (it.length <= MAX_FIELD_CHARS) it else it.substring(0, MAX_FIELD_CHARS) + "…"
        }

    private fun escape(value: String): String =
        buildString(value.length + 8) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append("\\u").append(ch.code.toString(16).padStart(4, '0')) else append(ch)
                }
            }
        }

    companion object {
        private val LOG_NAME = Regex("""app-\d{4}-\d{2}-\d{2}(?:\.\d+)?\.log""")
        const val MAX_FILE_BYTES: Long = 8L * 1024 * 1024
        const val KEEP_DAYS: Int = 7
        const val MAX_FIELD_CHARS: Int = 2000
    }
}
