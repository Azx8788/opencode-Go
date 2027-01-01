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

/** One day-rotated append-only log file; the private log and the public mirror each own a sink. */
internal class DailyLogSink(
    private val directory: File,
    private val clock: Clock,
    private val runId: String,
    private val limits: LogFileMirror.Limits,
) {
    var out: OutputStream? = null
        private set
    var file: File? = null
        private set
    var day: String? = null
        private set
    var written: Long = 0L
        private set

    fun append(line: String) {
        try {
            if (ensureOpen()) writeBytes(line)
        } catch (_: Throwable) {
            close()
        }
    }

    private fun writeBytes(line: String) {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (written + bytes.size > limits.maxFileBytes) rotateFull()
        val stream = out
        if (stream != null) {
            stream.write(bytes)
            written += bytes.size
            stream.flush()
        }
    }

    fun ensureOpen(): Boolean {
        val nowMs = clock.now().toEpochMilliseconds()
        val today = LogFormatting.dayOf(nowMs)
        return if (day == today && out != null) true else openToday(nowMs, today)
    }

    private fun openToday(nowMs: Long, today: String): Boolean {
        closeStream()
        val opened =
            try {
                if (LogFiles.prepareDirectory(directory)) {
                    LogFiles.prune(directory, nowMs - limits.keepDays * MILLIS_PER_DAY)
                    val next = LogFiles.firstWithRoom(directory, today, limits.maxFileBytes)
                    out = LogFiles.openLog(next)
                    file = next
                    day = today
                    written = next.length()
                    true
                } else {
                    false
                }
            } catch (_: Throwable) {
                false
            }
        if (!opened) close()
        return opened
    }

    private fun rotateFull() {
        val today = day ?: LogFormatting.dayOf(clock.now().toEpochMilliseconds())
        try {
            out?.write(LogFormatting.marker(clock.now().toString(), runId).toByteArray(Charsets.UTF_8))
            out?.flush()
        } catch (_: Throwable) {
            // The rotation below still opens the next file; a marker failure never stops logging.
        }
        closeStream()
        try {
            if (LogFiles.prepareDirectory(directory)) {
                val next = LogFiles.firstUnused(directory, today)
                out = LogFiles.openLog(next)
                file = next
                day = today
                written = 0L
            }
        } catch (_: Throwable) {
            close()
        }
    }

    /** Copies this sink's current file into [target] so a freshly granted public file starts with today's lines. */
    fun replayTo(target: DailyLogSink) {
        val source = file?.toPath()
        val output = target.out
        val size = written
        if (source == null || output == null) return
        val eligible =
            size in 1..limits.maxFileBytes &&
                Files.isRegularFile(source, NOFOLLOW_LINKS) && Files.size(source) == size
        if (eligible) {
            copyRange(source, output, size)
            target.written += size
        }
    }

    private fun copyRange(source: java.nio.file.Path, output: OutputStream, size: Long) {
        Files.newInputStream(source, NOFOLLOW_LINKS).use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            var copied = 0L
            while (copied < size) {
                val remaining = minOf(buffer.size.toLong(), size - copied).toInt()
                val read = input.read(buffer, 0, remaining)
                if (read <= 0) break
                output.write(buffer, 0, read)
                copied += read
            }
        }
        output.flush()
    }

    fun closeStream() {
        try {
            out?.flush()
            out?.close()
        } catch (_: Throwable) {
            // Closing a log file never throws out of the sink.
        }
        out = null
    }

    fun close() {
        closeStream()
        file = null
        day = null
        written = 0L
    }

    private companion object {
        const val MILLIS_PER_DAY = 24L * 60 * 60 * 1000
    }
}

/** File-system plumbing for daily logs: directory checks, name selection, pruning and no-follow opens. */
internal object LogFiles {
    private val LOG_NAME = Regex("""app-\d{4}-\d{2}-\d{2}(?:\.\d+)?\.log""")

    fun prepareDirectory(dir: File): Boolean {
        if (dir.parentFile?.let { Files.isSymbolicLink(it.toPath()) } == true) return false
        val available = dir.exists() || dir.mkdirs()
        return available && Files.isDirectory(dir.toPath(), NOFOLLOW_LINKS)
    }

    /** The current day's file when it still has room, otherwise the first numbered successor. */
    fun firstWithRoom(dir: File, day: String, maxFileBytes: Long): File {
        var index = 0
        var file = File(dir, "app-$day.log")
        while (file.exists() && file.length() >= maxFileBytes) {
            index++
            file = File(dir, "app-$day.$index.log")
        }
        return file
    }

    fun firstUnused(dir: File, day: String): File {
        var index = 1
        var file = File(dir, "app-$day.$index.log")
        while (file.exists()) {
            index++
            file = File(dir, "app-$day.$index.log")
        }
        return file
    }

    fun openLog(file: File): OutputStream {
        val path = file.toPath()
        require(!Files.exists(path, NOFOLLOW_LINKS) || Files.isRegularFile(path, NOFOLLOW_LINKS))
        return Files.newOutputStream(path, CREATE, APPEND, NOFOLLOW_LINKS)
    }

    fun prune(dir: File, cutoff: Long) {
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
}

/** JSON-lines encoding for the log mirror, with every field flattened and bounded. */
internal object LogFormatting {
    private const val BUFFER_SLACK = 8
    private const val HEX_RADIX = 16
    private const val HEX_PAD = 4
    private const val CONTROL_LIMIT = 0x20
    private const val ROTATION_MESSAGE = "log file reached maxFileBytes; continuing in a new file"

    fun encode(entry: LogEntry, clock: Clock, runId: String): String {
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
            val detail =
                buildString {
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

    /** The warning line a full file gets before logging continues in a new one. */
    fun marker(now: String, runId: String): String =
        "{\"t\":\"" + escape(now) + "\",\"lvl\":\"warn\",\"run\":\"" + escape(runId) +
            "\",\"src\":\"applog\",\"msg\":\"" + ROTATION_MESSAGE + "\"}\n"

    fun dayOf(epochMillis: Long): String =
        DateTimeFormatter.ofPattern("yyyy-MM-dd")
            .format(Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()))

    private fun levelName(severity: Severity): String =
        when (severity) {
            Severity.Debug -> "debug"
            Severity.Info -> "info"
            Severity.Warn -> "warn"
            Severity.Error -> "error"
        }

    private fun oneLine(value: String): String {
        val flat = value.replace("\r", "\\n").replace("\n", "\\n").trim()
        val limit = LogFileMirror.MAX_FIELD_CHARS
        return if (flat.length <= limit) flat else flat.substring(0, limit) + "…"
    }

    private fun escape(value: String): String =
        buildString(value.length + BUFFER_SLACK) {
            for (ch in value) {
                when (ch) {
                    '\\' -> append("\\\\")
                    '"' -> append("\\\"")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else ->
                        if (ch.code < CONTROL_LIMIT) {
                            append("\\u").append(ch.code.toString(HEX_RADIX).padStart(HEX_PAD, '0'))
                        } else {
                            append(ch)
                        }
                }
            }
        }
}
