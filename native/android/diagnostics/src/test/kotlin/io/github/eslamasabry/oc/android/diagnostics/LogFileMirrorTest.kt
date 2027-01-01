package io.github.eslamasabry.oc.android.diagnostics

import io.github.eslamasabry.oc.core.common.ErrorShape
import io.github.eslamasabry.oc.core.common.LogEntry
import io.github.eslamasabry.oc.core.common.Severity
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.json.JSONObject
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Phase 3.5: private daily log file, 8 MiB rotation, 7-day pruning, public mirror and day rollover. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LogFileMirrorTest {
    @get:Rule val temp = TemporaryFolder()

    private class FakeClock(var millis: Long) : Clock {
        override fun now(): Instant = Instant.fromEpochMilliseconds(millis)
    }

    private fun entry(message: String, severity: Severity = Severity.Info, error: ErrorShape? = null) =
        LogEntry(severity, "TestTag", message, error)

    @Test
    fun `B-LOG-401 private daily file gets JSON lines and rotates at the size cap`() {
        val dir = File(temp.root, "private")
        val clock = FakeClock(System.currentTimeMillis()) // a stable real-time base so pruning sees fresh files
        val mirror =
            LogFileMirror(
                privateDir = dir,
                public = LogFileMirror.PublicMirror({ null }, "/tmp/public", { false }),
                clock = clock,
                runId = "run-1",
                limits = LogFileMirror.Limits(maxFileBytes = 120),
            )
        mirror.write(entry("first line"))
        mirror.write(entry("second\nline", Severity.Warn, ErrorShape("IllegalState", listOf("A.f(1)", "B.g(2)"))))
        mirror.write(entry("third line that pushes the file past the tiny cap", Severity.Error))
        mirror.close()

        val files = dir.listFiles()!!.filter { it.name.endsWith(".log") }.sortedBy { it.name }
        assertTrue(files.size >= 2, "expected rotation, got ${files.map { it.name }}")
        val all = files.joinToString("\n") { it.readText() }
        assertTrue(all.contains("\"lvl\":\"info\""))
        assertTrue(all.contains("\"src\":\"TestTag\""))
        assertTrue(all.contains("\"run\":\"run-1\""))
        val messages =
            files.flatMap { file ->
                file.readLines().filter { it.isNotBlank() }.map { JSONObject(it).optString("msg") }
            }
        assertTrue(messages.contains("second\\nline"), "newlines are flattened into a JSON-safe backslash-n")
        assertTrue(all.contains("\"err\":\"IllegalState A.f(1) <- B.g(2)\""))
        assertTrue(all.contains("maxFileBytes"), "the full file gets the rotation marker")
        files.forEach { file ->
            assertFalse(file.readText().trimEnd('\n').contains("\n\n"), "one record per line in ${file.name}")
        }
    }

    @Test
    fun `B-LOG-402 retention drops files older than seven days and keeps recent logs`() {
        val dir = File(temp.root, "private")
        dir.mkdirs()
        val clock = FakeClock(System.currentTimeMillis())
        val dayMs = 24L * 60 * 60 * 1000
        // Names come from the clock: a fixed date can equal today's log file and be recreated after pruning.
        val oldDay = LogFormatting.dayOf(clock.millis - 8 * dayMs)
        val recentDay = LogFormatting.dayOf(clock.millis - dayMs)
        val old = File(dir, "app-$oldDay.log").apply { writeText("old\n") }
        val recent = File(dir, "app-$recentDay.log").apply { writeText("recent\n") }
        val other = File(dir, "keep.txt").apply { writeText("keep\n") }
        val otherLog = File(dir, "notes.log").apply { writeText("keep\n") }
        old.setLastModified(clock.millis - 8L * 24 * 60 * 60 * 1000)
        recent.setLastModified(clock.millis - 1L * 24 * 60 * 60 * 1000)
        other.setLastModified(clock.millis - 30L * 24 * 60 * 60 * 1000)
        otherLog.setLastModified(clock.millis - 30L * 24 * 60 * 60 * 1000)
        val mirror =
            LogFileMirror(
                privateDir = dir,
                public = LogFileMirror.PublicMirror({ null }, "/tmp/public", { false }),
                clock = clock,
                runId = "run-1",
            )
        mirror.write(entry("today"))
        mirror.close()
        assertFalse(old.exists(), "a file older than 7 days is pruned")
        assertTrue(recent.exists(), "a recent log stays")
        assertTrue(other.exists(), "non-log files are never touched")
        assertEquals("keep\n", otherLog.readText(), "retention only owns the daily app logs")
    }

    @Test
    fun `B-LOG-403 public mirror writes when writable and a failure never breaks private logging`() {
        val privateDir = File(temp.root, "private")
        val publicDir = File(temp.root, "public")
        val clock = FakeClock(System.currentTimeMillis())
        var granted = true
        val mirror =
            LogFileMirror(
                privateDir = privateDir,
                public =
                    LogFileMirror.PublicMirror(
                        { if (granted) publicDir else null },
                        publicDir.absolutePath,
                        { granted },
                    ),
                clock = clock,
                runId = "run-2",
            )
        mirror.write(entry("mirrored"))
        val privateFile = privateDir.listFiles()!!.single { it.name.endsWith(".log") }
        val publicFile = publicDir.listFiles()!!.single { it.name.endsWith(".log") }
        assertTrue(privateFile.readText().contains("mirrored"))
        assertTrue(publicFile.readText().contains("mirrored"))
        assertTrue(mirror.status().publicEnabled)
        assertTrue(mirror.status().allFilesGranted)
        assertFalse(File(publicDir, ".probe").exists(), "probe is removed")

        // Permission can change before the next Activity.onResume callback.
        granted = false
        mirror.write(entry("still private"))
        assertFalse(mirror.status().publicEnabled)
        assertFalse(publicFile.readText().contains("still private"))
        assertTrue(privateFile.readText().contains("still private"))
        mirror.close()

        // A broken public path (a regular file where the folder should be) fails closed.
        val broken = File(temp.root, "broken").apply { writeText("not a dir") }
        val mirror2 =
            LogFileMirror(
                privateDir = File(temp.root, "private2"),
                public = LogFileMirror.PublicMirror({ broken }, broken.absolutePath, { true }),
                clock = clock,
                runId = "run-3",
            )
        mirror2.write(entry("private survives"))
        assertFalse(mirror2.status().publicEnabled)
        val private2 = File(temp.root, "private2").listFiles()!!.single { it.name.endsWith(".log") }
        assertTrue(private2.readText().contains("private survives"))
        mirror2.close()
    }

    @Test
    fun `B-LOG-404 day rollover opens a new daily file and replays today's private lines to a fresh public file`() {
        val privateDir = File(temp.root, "private")
        val publicDir = File(temp.root, "public")
        val clock = FakeClock(System.currentTimeMillis())
        var publicRoot: File? = null
        val mirror =
            LogFileMirror(
                privateDir = privateDir,
                public = LogFileMirror.PublicMirror({ publicRoot }, publicDir.absolutePath, { publicRoot != null }),
                clock = clock,
                runId = "run-4",
            )
        mirror.write(entry("before grant"))
        val dayOne = privateDir.listFiles()!!.single { it.name.endsWith(".log") }.name
        publicRoot = publicDir
        mirror.refreshPublic()
        val publicFile = publicDir.listFiles()!!.single { it.name.endsWith(".log") }
        assertTrue(
            publicFile.readText().contains("before grant"),
            "today's private lines replay into a fresh public file",
        )

        clock.millis += 24L * 60 * 60 * 1000
        mirror.write(entry("next day"))
        val names = privateDir.listFiles()!!.filter { it.name.endsWith(".log") }.map { it.name }
        assertEquals(2, names.size, "a new day opens a new file: $names")
        assertTrue(names.any { it != dayOne })
        mirror.close()
    }

    @Test
    fun `B-LOG-405 public log folder is OpenCodePlus logs under shared storage`() {
        val dir = AllFilesAccess.publicLogDir()
        assertTrue(dir.path.endsWith("OpenCodePlus/logs"), "unexpected public log dir ${dir.path}")
        assertEquals("OpenCodePlus", dir.parentFile?.name)
        assertEquals("logs", dir.name)
    }

    @Test
    fun `B-LOG-406 a linked mirror folder stays untouched while the private log records the entry`() {
        val real = File(temp.root, "real")
        real.mkdirs()
        val link = File(temp.root, "link")
        Files.createSymbolicLink(link.toPath(), real.toPath())
        val privateDir = File(temp.root, "private")
        val public = LogFileMirror.PublicMirror({ link }, link.path, { true })
        val mirror = LogFileMirror(privateDir, public, FakeClock(0), "run-5")
        mirror.write(entry("private only"))
        assertFalse(mirror.status().publicEnabled)
        mirror.close()
        assertTrue(real.listFiles()!!.isEmpty())
        assertTrue(privateDir.listFiles()!!.single().readText().contains("private only"))
    }

    @Test
    fun `B-LOG-407 granting access on a new day only copies the current day's records`() {
        val privateDir = File(temp.root, "private")
        val shared = File(temp.root, "public")
        val clock = FakeClock(System.currentTimeMillis())
        var granted = false
        val public = LogFileMirror.PublicMirror({ shared.takeIf { granted } }, shared.path, { granted })
        val mirror = LogFileMirror(privateDir, public, clock, "run-6")
        mirror.write(entry("yesterday"))
        clock.millis += 24L * 60 * 60 * 1000
        granted = true
        mirror.refreshPublic()
        mirror.write(entry("today"))
        mirror.close()
        val lines = shared.listFiles()!!.single { it.name.endsWith(".log") }.readLines()
        assertEquals(listOf("today"), lines.map { JSONObject(it).getString("msg") })
    }

    @Test
    fun `B-LOG-408 starting with permission mirrors each record once and preserves unrelated files`() {
        val shared = temp.newFolder("shared")
        val existing = File(shared, ".probe").apply { writeText("other app") }
        val public = LogFileMirror.PublicMirror({ shared }, shared.path, { true })
        val mirror = LogFileMirror(temp.newFolder("private"), public, FakeClock(0), "run-7")
        mirror.write(entry("first"))
        mirror.refreshPublic()
        mirror.write(entry("second"))
        mirror.close()
        val lines = shared.listFiles()!!.single { it.name.endsWith(".log") }.readLines()
        assertEquals(listOf("first", "second"), lines.map { JSONObject(it).getString("msg") })
        assertEquals("other app", existing.readText())
    }
}
