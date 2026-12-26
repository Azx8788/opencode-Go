package io.github.eslamasabry.oc.android.backup

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.serialization.json.JsonPrimitive
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class BackupZipIoTest {
    @get:Rule val temp = TemporaryFolder()

    private class MemoryStore(
        initial: Map<String, String> = emptyMap(),
    ) : BackupKeyValueStore {
        private val values = initial.toMutableMap()
        var failKey: String? = null
        var lieOnKey: String? = null
        override fun readAll(): Map<String, String> = values.toMap()
        override fun write(key: String, value: String) {
            if (key == failKey) throw IOException("injected write failure")
            values[key] = if (key == lieOnKey) "stale" else value
        }
    }

    private class ServerTarget(
        initial: Map<String, ByteArray> = emptyMap(),
    ) : BackupServerFileTarget {
        private val files = initial.toMutableMap()
        override fun read(path: String): ByteArray? = files[path]
        override fun write(path: String, bytes: ByteArray) { files[path] = bytes }
        fun all(): Map<String, ByteArray> = files.toMap()
    }

    private fun zipOf(vararg entries: Pair<String, ByteArray>, mode: Map<String, Long> = emptyMap()): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        val data = out.toByteArray()
        return if (mode.isEmpty()) data else patchExternalAttributes(data, mode)
    }

    /** Patches Unix external attribute bits in the ZIP central directory (Android's ZipEntry cannot set them). */
    private fun patchExternalAttributes(zip: ByteArray, mode: Map<String, Long>): ByteArray {
        val file = temp.newFile("patch.zip")
        file.writeBytes(zip)
        RandomAccessFile(file, "rw").use { raf ->
            var eocd = raf.length() - 22
            while (eocd >= 0) {
                raf.seek(eocd)
                if (le(raf, 4) == 0x06054b50L) break
                eocd--
            }
            raf.seek(eocd + 10)
            val count = le(raf, 2).toInt()
            le(raf, 4) // central directory size
            val offset = le(raf, 4)
            var pos = offset
            for (i in 0 until count) {
                raf.seek(pos)
                if (le(raf, 4) != 0x02014b50L) break
                le(raf, 24)
                val nameLen = le(raf, 2).toInt()
                val extraLen = le(raf, 2).toInt()
                val commentLen = le(raf, 2).toInt()
                le(raf, 12) // disk start, internal attrs, external attrs, local header offset
                val nameBytes = ByteArray(nameLen)
                raf.readFully(nameBytes)
                val name = String(nameBytes, Charsets.UTF_8)
                mode[name]?.let { attrs ->
                    raf.seek(pos + 38)
                    raf.write(byteArrayOf(
                        (attrs and 0xff).toByte(),
                        ((attrs shr 8) and 0xff).toByte(),
                        ((attrs shr 16) and 0xff).toByte(),
                        ((attrs shr 24) and 0xff).toByte(),
                    ))
                }
                pos += 46L + nameLen + extraLen + commentLen
            }
        }
        return file.readBytes()
    }

    private fun le(raf: RandomAccessFile, bytes: Int): Long {
        var value = 0L
        for (i in 0 until bytes) value = value or (raf.read().toLong() shl (8 * i))
        return value
    }

    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    @Test
    fun `B-BACK-206 round-trip preserves settings secrets chats and README warning`() {
        val plan = BackupExportPlanner.plan(
            BackupExportOptions(days = 0, nowEpochMillis = 1_800_000_000_000L),
            listOf(
                BackupChatInput(
                    id = "sess-1",
                    title = "中文 会话",
                    updatedEpochMillis = 1_800_000_000_000L,
                    messages = listOf(
                        kotlinx.serialization.json.buildJsonObject {
                            put("content", kotlinx.serialization.json.JsonArray(listOf(
                                kotlinx.serialization.json.buildJsonObject {
                                    put("type", JsonPrimitive("text"))
                                    put("text", JsonPrimitive("hello 世界"))
                                },
                            )))
                        },
                    ),
                ),
            ),
        )
        val out = ByteArrayOutputStream()
        val result = BackupZipWriter.write(
            output = out,
            request = BackupExportInput(
                settings = mapOf("theme" to "dark", "lang" to "zh"),
                secrets = mapOf("oc.providerKey" to "sk-sample-SECRET-1234"),
                chats = plan.chats,
                serverFiles = emptyList(),
                options = BackupExportOptions(days = 0, nowEpochMillis = 1_800_000_000_000L),
                createdAt = "2027-01-15T00:00:00Z",
            ),
        )
        assertTrue(result.compressedBytes <= BackupFormat.MAX_ZIP_BYTES)
        val staging = temp.newFolder("staging")
        val archive = BackupZipReader.read(ByteArrayInputStream(out.toByteArray()), staging)
        assertEquals(2, archive.settings.size)
        assertEquals("sk-sample-SECRET-1234", archive.secrets["oc.providerKey"])
        assertEquals(1, archive.chats.size)
        assertEquals(plan.chats.single().content, archive.chats.single().content)
        assertEquals(result.manifest.counts.sessions, archive.chats.size)
        assertTrue(BackupReadme.render(archive.manifest).contains("plain text"))

        val settings = MemoryStore()
        val secrets = MemoryStore()
        val report = BackupRestoreSession.apply(archive, settings, secrets, RestoreDecisions(), null)
        assertFalse(report.hasFailures)
        assertEquals(2, report.appliedSettings)
        assertEquals(1, report.appliedSecrets)
        assertEquals("dark", settings.readAll()["theme"])
        assertEquals("sk-sample-SECRET-1234", secrets.readAll()["oc.providerKey"])
    }

    @Test
    fun `B-BACK-207 v1 archives are refused by name and by manifest version`() {
        val staging = temp.newFolder("v1-staging")
        val v1 = zipOf("manifest.json" to bytes("""{"format":"opencode-plus-backup","formatVersion":1}"""))
        val byName = BackupRestoreSession.run(
            ByteArrayInputStream(v1),
            staging,
            BackupRestoreTargets(MemoryStore(), MemoryStore(), displayName = "opencode-backup-v1.zip"),
            RestoreDecisions(),
        )
        assertEquals(BackupReadFailure.V1Rejected, assertIs<BackupRestoreOutcome.Rejected>(byName).failure)
        assertFalse(staging.exists())

        val byManifest = BackupRestoreSession.run(
            ByteArrayInputStream(v1),
            staging,
            BackupRestoreTargets(MemoryStore(), MemoryStore()),
            RestoreDecisions(),
        )
        assertEquals(BackupReadFailure.V1Rejected, assertIs<BackupRestoreOutcome.Rejected>(byManifest).failure)
    }

    @Test(timeout = 30_000)
    fun `B-BACK-208 traversal symlink collisions and corrupt zips are rejected without escaping staging`() {
        val outside = temp.newFile("outside.txt")
        val parent = outside.parentFile!!
        val manifest = bytes("""{"format":"opencode-plus-backup","formatVersion":2,"counts":{},"selection":{}}""")
        val symlinkMode = (0xA000L shl 16) or 511L
        val adversarial = listOf(
            zipOf("manifest.json" to manifest, "../outside.txt" to bytes("escape")),
            zipOf("manifest.json" to manifest, "config/../outside.txt" to bytes("escape")),
            zipOf(
                "manifest.json" to manifest,
                "config/secrets.json" to bytes("{}"),
                mode = mapOf("config/secrets.json" to symlinkMode),
            ),
            zipOf("manifest.json" to manifest, "chat/a.json" to bytes("{}"), "chat//a.json" to bytes("{}")),
            bytes("not a zip at all"),
        )
        for ((index, data) in adversarial.withIndex()) {
            val staging = temp.newFolder("adv")
            val archiveFile = File(temp.root, "case-$index.zip")
            archiveFile.writeBytes(data)
            val outcome = BackupRestoreSession.run(
                archiveFile,
                staging,
                BackupRestoreTargets(MemoryStore(), MemoryStore()),
                RestoreDecisions(),
            )
            assertIs<BackupRestoreOutcome.Rejected>(outcome)
            assertFalse(staging.exists(), "staging must be cleaned in finally")
        }
        assertEquals("", outside.readText())
        assertFalse(parent.listFiles()!!.any { it.name.contains("escape") || it.name.contains("evil") })
    }

    @Test(timeout = 30_000)
    fun `B-BACK-209 entry-count and zip-bomb limits stop before exhausting memory`() {
        val manifest = bytes("""{"format":"opencode-plus-backup","formatVersion":2,"counts":{},"selection":{}}""")
        val many = zipOf(*(listOf("manifest.json" to manifest) + (0..20_000).map { "x/$it" to ByteArray(0) })
            .toTypedArray())
        val staging = temp.newFolder("many")
        assertIs<BackupRestoreOutcome.Rejected>(
            BackupRestoreSession.run(
                ByteArrayInputStream(many),
                staging,
                BackupRestoreTargets(MemoryStore(), MemoryStore()),
                RestoreDecisions(),
            ),
        )
        assertFalse(staging.exists())

        val bomb = zipOf(
            "manifest.json" to manifest,
            "chat/bomb.json" to ByteArray(32 * 1024 * 1024) { 'a'.code.toByte() },
        )
        val staging2 = temp.newFolder("bomb")
        assertIs<BackupRestoreOutcome.Rejected>(
            BackupRestoreSession.run(
                ByteArrayInputStream(bomb),
                staging2,
                BackupRestoreTargets(MemoryStore(), MemoryStore()),
                RestoreDecisions(),
            ),
        )
        assertFalse(staging2.exists())
    }

    @Test
    fun `B-BACK-210 export caps at 500 chats and records truncation in manifest`() {
        val options = BackupExportOptions(days = 0, nowEpochMillis = 1_800_000_000_000L)
        val chats = (0..510).map { i ->
            BackupChatInput(id = "s$i", updatedEpochMillis = options.nowEpochMillis - i * 1000L)
        }
        val plan = BackupExportPlanner.plan(options, chats)
        val out = ByteArrayOutputStream()
        val result = BackupZipWriter.write(
            output = out,
            request = BackupExportInput(
                settings = emptyMap(),
                secrets = emptyMap(),
                chats = plan.chats,
                serverFiles = emptyList(),
                options = options,
                createdAt = "2027-01-15T00:00:00Z",
                selectedChats = plan.selectedChats,
                truncated = plan.truncated,
            ),
        )
        assertTrue(result.manifest.truncated)
        assertEquals(511, result.manifest.selection.selectedChats)
        assertEquals(500, result.manifest.counts.sessions)
        val staging = temp.newFolder("cap")
        val archive = BackupZipReader.read(ByteArrayInputStream(out.toByteArray()), staging)
        assertEquals(500, archive.chats.size)
        assertTrue(BackupReadme.render(archive.manifest).contains("limit reached"))
        staging.deleteRecursively()
    }

    @Test
    fun `B-BACK-211 conflicts are per key and partial verification failures are reported`() {
        val archive = BackupArchiveData(
            manifest = BackupManifest(),
            settings = mapOf("a" to "archive-a", "b" to "archive-b", "c" to "archive-c"),
            secrets = mapOf("token" to "archive-token"),
        )
        val settings = MemoryStore(mapOf("a" to "local-a", "b" to "local-b", "c" to "local-c"))
        val secrets = MemoryStore(mapOf("token" to "local-token"))
        secrets.failKey = "token"
        val report = BackupRestoreSession.apply(
            archive = archive,
            settingsStore = settings,
            secretsStore = secrets,
            decisions = RestoreDecisions(
                settings = mapOf(
                    "a" to ConflictDecision.KEEP_LOCAL,
                    "b" to ConflictDecision.USE_ARCHIVE,
                    "c" to ConflictDecision.SKIP,
                ),
                secrets = mapOf("token" to ConflictDecision.USE_ARCHIVE),
            ),
            serverFileTarget = null,
        )
        assertEquals("local-a", settings.readAll()["a"])
        assertEquals("archive-b", settings.readAll()["b"])
        assertEquals("local-c", settings.readAll()["c"])
        assertEquals("local-token", secrets.readAll()["token"])
        assertEquals(1, report.appliedSettings)
        assertEquals(1, report.keptLocalSettings)
        assertEquals(1, report.skippedSettings)
        assertEquals(1, report.failed)

        secrets.failKey = null
        secrets.lieOnKey = "token"
        val readBack = BackupRestoreSession.apply(
            archive, settings, secrets,
            RestoreDecisions(secrets = mapOf("token" to ConflictDecision.USE_ARCHIVE)), null,
        )
        assertEquals(1, readBack.failedVerification)
    }

    @Test
    fun `B-BACK-212 server files merge by provider ID only for built-in server`() {
        val local = """{"providers":{"providerA":{"key":"a"},"providerB":{"key":"old-b"}},"plugin":["x"]}"""
        val archive = BackupArchiveData(
            manifest = BackupManifest(),
            serverFiles = listOf(
                BackupServerFile(
                    ".oc-opencode2/config/opencode/opencode.json",
                    bytes("""{"providers":{"providerB":{"key":"new-b"},"providerC":{"key":"c"}}}"""),
                ),
            ),
        )
        val target = ServerTarget(mapOf(".oc-opencode2/config/opencode/opencode.json" to bytes(local)))
        val report = BackupRestoreSession.apply(
            archive, MemoryStore(), MemoryStore(),
            RestoreDecisions(useArchiveForServerConflicts = true), target,
        )
        assertEquals(1, report.serverFilesApplied)
        assertEquals(1, report.serverProviderConflicts)
        val merged = assertNotNull(target.read(".oc-opencode2/config/opencode/opencode.json")).toString(Charsets.UTF_8)
        assertTrue(merged.contains("providerA"))
        assertTrue(merged.contains("new-b"))
        assertTrue(merged.contains("providerC"))
        assertTrue(merged.contains("plugin"))

        val noServer = BackupRestoreSession.apply(archive, MemoryStore(), MemoryStore(), RestoreDecisions(), null)
        assertEquals(0, noServer.serverFilesApplied)
    }

    @Test
    fun `B-BACK-213 read-only shelf deduplicates by session id on repeated import`() {
        val archive = BackupArchiveData(
            manifest = BackupManifest(createdAt = "2027-01-15T00:00:00Z"),
            chats = listOf(
                RestoredBackupChat("2027-01-15-a.json", """{"id":"s1","title":"One","updated":100,"messages":[]}"""),
                RestoredBackupChat(
                    "2027-01-15-b.json",
                    """{"id":"s1","title":"One copy","updated":200,"messages":[]}""",
                ),
                RestoredBackupChat("2027-01-15-c.json", """{"id":"s2","title":"Two","updated":300,"messages":[]}"""),
            ),
        )
        val root = temp.newFolder("shelf")
        val first = BackupChatShelf.persist(root, archive, "2027-01-15T01:00:00Z")
        assertEquals(2, first.chats.size)
        assertEquals(1, first.duplicatesRemoved)
        val second = BackupChatShelf.persist(root, archive, "2027-01-15T02:00:00Z")
        assertEquals(first.folder, second.folder)
        assertEquals(2, BackupChatShelf.read(root).size)
        assertEquals(listOf("s2", "s1"), BackupChatShelf.read(root).map { it.id })
    }
}
