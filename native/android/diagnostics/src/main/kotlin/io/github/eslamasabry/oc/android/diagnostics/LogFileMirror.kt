package io.github.eslamasabry.oc.android.diagnostics

import io.github.eslamasabry.oc.core.common.LogEntry
import java.io.File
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
    private val public: PublicMirror,
    private val clock: Clock,
    private val runId: String,
    private val limits: Limits = Limits(),
) {
    /** Where the optional public mirror writes and whether the person has granted access to it. */
    data class PublicMirror(
        val dir: () -> File?,
        val pathLabel: String,
        val granted: () -> Boolean,
    )
    /** The size cap and retention a mirror uses; tests pass tiny values to exercise rotation and pruning. */
    data class Limits(
        val maxFileBytes: Long = MAX_FILE_BYTES,
        val keepDays: Int = KEEP_DAYS,
    )

    data class Status(
        val privatePath: String?,
        val publicPath: String,
        val publicEnabled: Boolean,
        val allFilesGranted: Boolean,
    )

    private val privateSink = DailyLogSink(privateDir, clock, runId, limits)
    private var publicSink: DailyLogSink? = null
    private var publicProbed = false
    private var publicEnabled = false

    @Synchronized
    fun write(entry: LogEntry) {
        val line = LogFormatting.encode(entry, clock, runId)
        privateSink.append(line)
        writePublic(line)
    }

    /** Re-probes the public folder after the person grants or revokes All files access. */
    @Synchronized
    fun refreshPublic() {
        closePublic()
        publicProbed = false
        probePublic(replayToday = true)
    }

    @Synchronized
    fun status(): Status =
        Status(
            privatePath = privateDir.absolutePath,
            publicPath = public.pathLabel,
            publicEnabled = publicEnabled,
            allFilesGranted = public.granted(),
        )

    @Synchronized
    fun close() {
        privateSink.close()
        closePublic()
    }

    private fun writePublic(line: String) {
        // A grant can be revoked while the app is still in the background with an open stream.
        if (!public.granted()) {
            closePublic()
            return
        }
        // The current record is already in the private file. Replay only on an explicit refresh.
        if (!publicProbed) probePublic(replayToday = false)
        if (publicEnabled) publicSink?.append(line)
    }

    private fun probePublic(replayToday: Boolean) {
        if (publicProbed) return
        publicProbed = true
        val root = if (public.granted()) public.dir() else null
        val sink = root?.let { DailyLogSink(it, clock, runId, limits) }
        val today = LogFormatting.dayOf(clock.now().toEpochMilliseconds())
        if (sink != null && sink.ensureOpen()) {
            // Replay only into a file this refresh just created: an already mirrored file must not get today's
            // lines twice.
            if (replayToday && privateSink.day == today && sink.written == 0L) privateSink.replayTo(sink)
            publicSink = sink
            publicEnabled = true
        } else {
            sink?.close()
        }
    }

    private fun closePublic() {
        publicSink?.close()
        publicSink = null
        publicEnabled = false
    }

    companion object {
        const val MAX_FILE_BYTES: Long = 8L * 1024 * 1024
        const val KEEP_DAYS: Int = 7
        const val MAX_FIELD_CHARS: Int = 2000
    }
}
