package io.github.eslamasabry.oc.android.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BackupPolicyTest {
    private val now = 1_800_000_000_000L // 2027-01-15 UTC

    @Test
    fun `B-BACK-201 manifest round-trips and refuses v1 too-new and foreign formats`() {
        val manifest = BackupManifest(
            createdAt = "2027-01-15T00:00:00Z",
            selection = BackupSelection(days = 30, textOnly = true, selectedChats = 12, exportedChats = 12),
            counts = BackupCounts(settings = 4, secrets = 2, sessions = 12, messages = 88),
        )
        val decoded = BackupManifest.decode(manifest.encode())
        assertNotNull(decoded)
        assertEquals(manifest, decoded)
        assertNull(BackupManifest.problem(decoded))

        assertEquals(BackupReadFailure.V1Rejected, BackupManifest.problem(decoded.copy(formatVersion = 1)))
        assertEquals(BackupReadFailure.TooNew, BackupManifest.problem(decoded.copy(formatVersion = 3)))
        assertEquals(BackupReadFailure.NotABackup, BackupManifest.problem(decoded.copy(format = "other-app")))
        assertEquals(BackupReadFailure.Damaged, BackupManifest.problem(null))
    }

    @Test
    fun `B-BACK-202 entry paths reject traversal backslashes drives and symlink modes`() {
        val bad = listOf(
            "../evil", "a/../../evil", "/abs/path", "C:\\evil", "a\\b", "chat/\u0000x",
            "", "./chat/a.json", "chat//a.json", "chat/../config/secrets.json",
        )
        for (name in bad) assertFalse(BackupEntryPaths.safeEntry(name), "should reject: $name")
        assertTrue(BackupEntryPaths.safeEntry("manifest.json"))
        assertTrue(BackupEntryPaths.safeEntry("chat/2027-01-15-hello-abc.json"))
        assertTrue(BackupEntryPaths.safeEntry("config/secrets.json"))

        val symlinkMode = (0xA000L shl 16) or 511L
        assertFalse(BackupEntryPaths.safeUnixMode("config/secrets.json", symlinkMode))
        assertTrue(BackupEntryPaths.safeUnixMode("config/secrets.json", (0x8000L shl 16) or 420L))
        assertTrue(BackupEntryPaths.safeUnixMode("chat/", 0L))
        assertEquals("chat/a.json", BackupEntryPaths.canonical("chat//a.json"))
        assertEquals(BackupEntryPaths.canonical("chat/a.json"), BackupEntryPaths.canonical("./chat/a.json"))
        val hostile = BackupEntryPaths.chatFileLabel("../../etc/passwd", "..")
        assertEquals("etc-passwd", hostile)
        assertTrue(BackupEntryPaths.safeEntry("chat/$hostile.json"))
        assertEquals("hello-abc-1", BackupEntryPaths.chatFileLabel("hello / abc", "1"))
    }

    @Test
    fun `B-BACK-203 export plan respects windows 500 cap text-only and README warning`() {
        val chats = (0..505).map { i ->
            BackupChatInput(
                id = "s$i",
                title = "会话 $i",
                updatedEpochMillis = now - i * 3_600_000L, // hourly, 506 hours back
                messages = listOf(
                    buildJsonObject {
                        put("content", kotlinx.serialization.json.JsonArray(listOf(
                            buildJsonObject { put("type", "text"); put("text", "hello $i") },
                            buildJsonObject { put("type", "image"); put("data", "secret.bin") },
                        )))
                    },
                    buildJsonObject {
                        put("type", "tool_use")
                        put("name", "bash")
                        put("files", "secret.bin")
                    },
                ),
            )
        }
        val all = BackupExportPlanner.plan(BackupExportOptions(days = 0, nowEpochMillis = now), chats)
        assertEquals(500, all.chats.size)
        assertEquals(506, all.selectedChats)
        assertTrue(all.truncated)
        assertTrue(all.chats.all { it.entryName.startsWith("chat/") && it.entryName.endsWith(".json") })

        val week = BackupExportPlanner.plan(BackupExportOptions(days = 7, nowEpochMillis = now), chats)
        assertEquals(169, week.chats.size) // inclusive cutoff at exactly 7 days
        assertFalse(week.truncated)

        val textOnly = BackupExportPlanner.plan(
            BackupExportOptions(days = 0, textOnly = true, nowEpochMillis = now),
            listOf(chats.first()),
        ).chats.single()
        val json = Json.parseToJsonElement(textOnly.content) as JsonObject
        val messages = json["messages"] as kotlinx.serialization.json.JsonArray
        val content = (messages[0] as JsonObject)["content"] as kotlinx.serialization.json.JsonArray
        assertEquals(1, content.size)
        assertFalse(textOnly.content.contains("secret.bin"))

        val manifest = BackupManifest(
            selection = BackupSelection(days = 0, secrets = true, selectedChats = 506, exportedChats = 500),
            counts = BackupCounts(sessions = 500, messages = 1000),
            truncated = true,
        )
        val readme = BackupReadme.render(manifest)
        assertTrue(readme.contains("plain text"))
        assertTrue(readme.contains("limit reached"))
        assertFalse(readme.contains("sk-upstream"))
    }

    @Test
    fun `B-BACK-204 conflicts keep settings and secrets separate with three decisions`() {
        val current = mapOf("a" to "local-a", "b" to "local-b", "c" to "local-c", "same" to "v")
        val incoming = mapOf(
            "a" to "archive-a",
            "b" to "archive-b",
            "c" to "archive-c",
            "same" to "v",
            "new" to "fresh",
        )
        val conflicts = BackupConflicts.detect(current, incoming)
        assertEquals(listOf("a", "b", "c"), conflicts.map { it.key })
        assertTrue(conflicts.all { !it.archivePreview.contains("archive-") })

        val merged = BackupKeyValueMerge.merge(
            current = current,
            incoming = incoming,
            decisions = mapOf(
                "a" to ConflictDecision.KEEP_LOCAL,
                "b" to ConflictDecision.USE_ARCHIVE,
                "c" to ConflictDecision.SKIP,
            ),
        )
        assertEquals(mapOf("b" to "archive-b", "new" to "fresh"), merged.write)
        assertEquals(1, merged.added)
        assertEquals(1, merged.unchanged)
        assertEquals(1, merged.appliedArchive)
        assertEquals(1, merged.keptLocal)
        assertEquals(1, merged.skipped)
    }

    @Test
    fun `B-BACK-205 server config merges by provider ID and keeps local non-provider fields`() {
        val local = """{"providers":{"providerA":{"apiKey":"a"},"providerB":{"apiKey":"old-b"}},"plugin":["local"]}"""
            .toByteArray()
        val archive = """{"providers":{"providerB":{"apiKey":"new-b"},"providerC":{"apiKey":"c"}}}"""
            .toByteArray()
        val merged = assertNotNull(BackupServerConfigMerge.merge(local, archive, useArchiveForConflicts = true))
        val root = Json.parseToJsonElement(merged.bytes.toString(Charsets.UTF_8)) as JsonObject
        val providers = root["providers"] as JsonObject
        assertEquals(setOf("providerA", "providerB", "providerC"), providers.keys)
        assertEquals("a", (providers["providerA"] as JsonObject)["apiKey"]?.toString()?.trim('"'))
        assertEquals("new-b", (providers["providerB"] as JsonObject)["apiKey"]?.toString()?.trim('"'))
        assertEquals("local", root["plugin"].toString().trim('"', '[', ']'))
        assertEquals(1, merged.conflicts)
        assertTrue(merged.changed)

        val kept = assertNotNull(BackupServerConfigMerge.merge(local, archive, useArchiveForConflicts = false))
        val keptRoot = Json.parseToJsonElement(kept.bytes.toString(Charsets.UTF_8)) as JsonObject
        val keptProviders = keptRoot["providers"] as JsonObject
        assertEquals("old-b", (keptProviders["providerB"] as JsonObject)["apiKey"]?.toString()?.trim('"'))
        assertEquals(1, kept.keptConflicts)

        assertNull(BackupServerConfigMerge.merge("// jsonc".toByteArray(), archive, false))
    }
}
