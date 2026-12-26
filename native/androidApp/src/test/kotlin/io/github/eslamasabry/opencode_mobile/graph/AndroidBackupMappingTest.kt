package io.github.eslamasabry.opencode_mobile.graph

import android.app.Application
import io.github.eslamasabry.oc.android.backup.BackupArchiveData
import io.github.eslamasabry.oc.android.backup.BackupChatInput
import io.github.eslamasabry.oc.android.backup.BackupCounts
import io.github.eslamasabry.oc.android.backup.BackupExportOptions
import io.github.eslamasabry.oc.android.backup.BackupExportPlanner
import io.github.eslamasabry.oc.android.backup.BackupExportResult
import io.github.eslamasabry.oc.android.backup.BackupFormat
import io.github.eslamasabry.oc.android.backup.BackupManifest
import io.github.eslamasabry.oc.android.backup.BackupReadFailure
import io.github.eslamasabry.oc.android.backup.BackupRestoreReport
import io.github.eslamasabry.oc.android.backup.BackupServerFile
import io.github.eslamasabry.oc.android.backup.BackupServerFileTarget
import io.github.eslamasabry.oc.android.backup.ConflictDecision
import io.github.eslamasabry.oc.android.backup.RestoredBackupChat
import io.github.eslamasabry.oc.core.data.kv.PrefEdit
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.core.data.kv.UndecodableKind
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayAuth
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictChoice
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportRequest
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreChoices
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Phase 2.3 port-layer mapping tests (pure mappings, pref codec, legacy conversion, server file target). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AndroidBackupMappingTest {
    @get:Rule val temp = TemporaryFolder()

    private class RecordingEdit : PrefEdit {
        val ops = mutableListOf<String>()

        override fun putString(key: String, value: String) {
            ops += "str:$key=$value"
        }

        override fun putBool(key: String, value: Boolean) {
            ops += "bool:$key=$value"
        }

        override fun putLong(key: String, value: Long) {
            ops += "long:$key=$value"
        }

        override fun putStringList(key: String, value: List<String>) {
            ops += "list:$key=${value.joinToString(",")}"
        }

        override fun putDouble(key: String, value: Double) {
            ops += "dbl:$key=$value"
        }

        override fun remove(key: String) {
            ops += "rm:$key"
        }
    }

    private class FakeServerTarget(private val files: MutableMap<String, ByteArray>) : BackupServerFileTarget {
        override fun read(path: String): ByteArray? = files[path]

        override fun write(path: String, bytes: ByteArray) {
            files[path] = bytes
        }
    }

    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    private fun zipFile(name: String, vararg entries: Pair<String, ByteArray>): File {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((entryName, data) in entries) {
                zip.putNextEntry(ZipEntry(entryName))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return File(temp.root, name).apply { writeBytes(out.toByteArray()) }
    }

    private fun undecodable(): PrefValue = PrefValue.Undecodable(UndecodableKind.UnknownType)

    @Test
    fun `B-BACK-214 every backup read failure maps to its settings problem`() {
        assertEquals(BackupProblem.NotABackup, AndroidBackupMapping.problemOf(BackupReadFailure.Missing))
        assertEquals(BackupProblem.NotABackup, AndroidBackupMapping.problemOf(BackupReadFailure.NotABackup))
        assertEquals(BackupProblem.V1Rejected, AndroidBackupMapping.problemOf(BackupReadFailure.V1Rejected))
        assertEquals(BackupProblem.TooNew, AndroidBackupMapping.problemOf(BackupReadFailure.TooNew))
        assertEquals(BackupProblem.Damaged, AndroidBackupMapping.problemOf(BackupReadFailure.Damaged))
        assertEquals(BackupProblem.Empty, AndroidBackupMapping.problemOf(BackupReadFailure.Empty))
    }

    @Test
    fun `B-BACK-215 export request fields map to BackupExportOptions with injected time`() {
        val request =
            BackupExportRequest(
                days = 7,
                textOnly = true,
                includeSecrets = false,
                includeChat = true,
                includeServerFiles = true,
            )
        val options = AndroidBackupMapping.exportOptions(request, nowEpochMillis = 1_800_000_000_000L)
        assertEquals(7, options.days)
        assertTrue(options.textOnly)
        assertFalse(options.includeSecrets)
        assertTrue(options.includeChat)
        assertTrue(options.includeServerFiles)
        assertEquals(1_800_000_000_000L, options.nowEpochMillis)

        val now = options.nowEpochMillis
        val dayMillis = 86_400_000L
        val plan =
            BackupExportPlanner.plan(
                options,
                listOf(
                    BackupChatInput(id = "old", updatedEpochMillis = now - 8 * dayMillis),
                    BackupChatInput(id = "new", updatedEpochMillis = now - dayMillis),
                ),
            )
        assertEquals(1, plan.selectedChats)
        assertTrue(plan.chats.single().content.contains("\"new\""))
    }

    @Test
    fun `B-BACK-216 restore choices map to per-group conflict decisions`() {
        val choices =
            BackupRestoreChoices(
                settings = mapOf("a" to BackupConflictChoice.KEEP_LOCAL, "b" to BackupConflictChoice.USE_ARCHIVE),
                secrets = mapOf("s" to BackupConflictChoice.SKIP),
                useArchiveForServerConflicts = true,
            )
        val decisions = AndroidBackupMapping.restoreDecisions(choices)
        assertEquals(ConflictDecision.KEEP_LOCAL, decisions.settings["a"])
        assertEquals(ConflictDecision.USE_ARCHIVE, decisions.settings["b"])
        assertEquals(ConflictDecision.SKIP, decisions.secrets["s"])
        assertTrue(decisions.useArchiveForServerConflicts)
        assertEquals(ConflictDecision.SKIP, AndroidBackupMapping.conflictChoice(BackupConflictChoice.SKIP))
    }

    private fun preflightArchive(): BackupArchiveData =
        BackupArchiveData(
            manifest = BackupManifest(createdAt = "2027-01-15T00:00:00Z", app = "5.0.0+2000000"),
            settings =
                mapOf(
                    "theme" to "dark",
                    "lang" to "zh",
                    "oc.providerKeys.v1.p1.openai" to """{"keys":[]}""",
                ),
            secrets = mapOf("token" to "archive-secret-1234"),
            chats =
                listOf(
                    RestoredBackupChat(
                        "a.json",
                        """{"id":"s1","messages":[{"role":"user","text":"a"},""" +
                            """{"role":"assistant","text":"b"}]}""",
                    ),
                    RestoredBackupChat("b.json", """{"id":"s2","messages":[{"role":"user","text":"c"}]}"""),
                ),
            serverFiles =
                listOf(
                    BackupServerFile(
                        ".oc-opencode2/config/opencode/opencode.json",
                        bytes("""{"providers":{"providerA":{"k":1},"providerB":{"k":2}}}"""),
                    ),
                ),
        )

    private fun localServerTarget(): BackupServerFileTarget =
        FakeServerTarget(
            mutableMapOf(
                ".oc-opencode2/config/opencode/opencode.json" to
                    bytes("""{"providers":{"providerA":{"k":1},"providerB":{"k":9}}}"""),
            ),
        )

    @Test
    fun `B-BACK-217 preflight excludes legacy key-ring JSON and masks setting and secret conflicts`() {
        val info =
            AndroidBackupMapping.preflightInfo(
                preflightArchive(),
                "backup.zip",
                mapOf("theme" to "light", "lang" to "zh"),
                mapOf("token" to "local-secret-9999"),
                localServerTarget(),
            )
        assertEquals("backup.zip", info.displayName)
        assertEquals("2027-01-15T00:00:00Z", info.createdAt)
        assertEquals("5.0.0+2000000", info.app)
        assertEquals(2, info.settings)
        assertEquals(1, info.secrets)
        assertEquals(2, info.sessions)
        assertEquals(3, info.messages)
        assertEquals(1, info.serverFiles)
        assertEquals(1, info.serverProviderConflicts)
        assertEquals(listOf("theme"), info.settingConflicts.map { it.key })
        assertEquals(listOf("token"), info.secretConflicts.map { it.key })
        val setting = info.settingConflicts.single()
        assertFalse(setting.localPreview.contains("light"))
        assertFalse(setting.archivePreview.contains("dark"))
        val secret = info.secretConflicts.single()
        assertFalse(secret.localPreview.contains("local-secret-9999"))
        assertFalse(secret.archivePreview.contains("archive-secret-1234"))
        assertFalse(info.toString().contains("archive-secret-1234"))
        assertFalse(info.toString().contains("local-secret-9999"))
    }

    @Test
    fun `B-BACK-218 restore report maps to receipt with shelf and legacy counts`() {
        val report =
            BackupRestoreReport(
                appliedSettings = 1,
                appliedSecrets = 2,
                unchangedSettings = 3,
                unchangedSecrets = 4,
                keptLocalSettings = 5,
                keptLocalSecrets = 6,
                skippedSettings = 7,
                skippedSecrets = 8,
                failedVerification = 9,
                failed = 10,
                serverFilesApplied = 11,
                serverProviderConflicts = 12,
                serverConflictsKept = 13,
                damagedChats = 14,
            )
        val receipt = AndroidBackupMapping.receiptOf(report, shelfChats = 15, legacyMigrated = 16)
        assertEquals(1, receipt.appliedSettings)
        assertEquals(2, receipt.appliedSecrets)
        assertEquals(3, receipt.unchangedSettings)
        assertEquals(4, receipt.unchangedSecrets)
        assertEquals(5, receipt.keptLocalSettings)
        assertEquals(6, receipt.keptLocalSecrets)
        assertEquals(7, receipt.skippedSettings)
        assertEquals(8, receipt.skippedSecrets)
        assertEquals(9, receipt.failedVerification)
        assertEquals(10, receipt.failed)
        assertEquals(11, receipt.serverFilesApplied)
        assertEquals(12, receipt.serverProviderConflicts)
        assertEquals(13, receipt.serverConflictsKept)
        assertEquals(14, receipt.damagedChats)
        assertEquals(15, receipt.shelfChats)
        assertEquals(16, receipt.legacyMigrated)
    }

    @Test
    fun `B-BACK-219 export result maps to receipt with manifest counts and byte totals`() {
        val manifest =
            BackupManifest(
                createdAt = "2027-01-15T00:00:00Z",
                counts = BackupCounts(settings = 2, secrets = 1, sessions = 3, messages = 4, serverFiles = 5),
                truncated = true,
            )
        val result = BackupExportResult(manifest, entries = 9, compressedBytes = 111L, uncompressedBytes = 222L)
        val receipt = AndroidBackupMapping.exportReceipt(result)
        assertEquals(9, receipt.entries)
        assertEquals(3, receipt.sessions)
        assertEquals(4, receipt.messages)
        assertEquals(2, receipt.settings)
        assertEquals(1, receipt.secrets)
        assertEquals(5, receipt.serverFiles)
        assertTrue(receipt.truncated)
        assertEquals(111L, receipt.compressedBytes)
        assertEquals(222L, receipt.uncompressedBytes)
    }

    @Test
    fun `B-BACK-220 preference codec round-trips typed values and refuses mismatched writes`() {
        assertEquals("dark", BackupPrefCodec.encodePref(PrefValue.Str("dark")))
        assertEquals("true", BackupPrefCodec.encodePref(PrefValue.Bool(true)))
        assertEquals("42", BackupPrefCodec.encodePref(PrefValue.Int64(42)))
        assertEquals("1.5", BackupPrefCodec.encodePref(PrefValue.Dbl(1.5)))
        assertEquals("[\"a\",\"b\"]", BackupPrefCodec.encodePref(PrefValue.StrList(listOf("a", "b"))))
        assertNull(BackupPrefCodec.encodePref(undecodable()))

        val boolEdit = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(boolEdit, "flag", "false", PrefValue.Bool(true)))
        assertEquals(listOf("bool:flag=false"), boolEdit.ops)
        val badBool = RecordingEdit()
        assertFalse(BackupPrefCodec.putPref(badBool, "flag", "not-bool", PrefValue.Bool(true)))
        assertTrue(badBool.ops.isEmpty())

        val listEdit = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(listEdit, "list", "[\"a\",\"b\"]", PrefValue.StrList(emptyList())))
        assertEquals(listOf("list:list=a,b"), listEdit.ops)
        val badList = RecordingEdit()
        assertFalse(BackupPrefCodec.putPref(badList, "list", "plain", PrefValue.StrList(emptyList())))
        assertTrue(badList.ops.isEmpty())

        val longEdit = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(longEdit, "count", "30", null))
        assertEquals(listOf("long:count=30"), longEdit.ops)
        val boolInfer = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(boolInfer, "flag", "true", null))
        assertEquals(listOf("bool:flag=true"), boolInfer.ops)
        val doubleInfer = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(doubleInfer, "ratio", "1.5", null))
        assertEquals(listOf("dbl:ratio=1.5"), doubleInfer.ops)
        val strInfer = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(strInfer, "id", "007", null))
        assertEquals(listOf("str:id=007"), strInfer.ops)
        val keepStr = RecordingEdit()
        assertTrue(BackupPrefCodec.putPref(keepStr, "id", "true", PrefValue.Str("old")))
        assertEquals(listOf("str:id=true"), keepStr.ops)
        val undecodableEdit = RecordingEdit()
        assertFalse(BackupPrefCodec.putPref(undecodableEdit, "x", "1", undecodable()))
        assertTrue(undecodableEdit.ops.isEmpty())
    }

    @Test
    fun `B-BACK-221 legacy key ring and gateway preferences map to profile targets and gateway bindings`() {
        assertEquals(
            "profile-1" to "openai",
            LegacyBackupMapping.splitLegacySuffix("profile-1.openai", listOf("profile-1")),
        )
        assertEquals(
            "my.profile" to "openai",
            LegacyBackupMapping.splitLegacySuffix("my.profile.openai", listOf("my.profile")),
        )
        assertEquals("unknown" to "provider", LegacyBackupMapping.splitLegacySuffix("unknown.provider", emptyList()))
        assertNull(LegacyBackupMapping.splitLegacySuffix("nobody", emptyList()))
        assertNull(LegacyBackupMapping.splitLegacySuffix(".openai", emptyList()))

        val legacyKey = LegacyBackupMapping.LEGACY_KEY_RING_PREFIX + "p1.openai"
        assertTrue(LegacyBackupMapping.isLegacyKeyRingKey(legacyKey))
        assertEquals(
            mapOf("theme" to "dark"),
            LegacyBackupMapping.normalSettings(mapOf(legacyKey to "{}", "theme" to "dark")),
        )
        assertEquals(
            listOf(Triple("p1", "openai", "{\"keys\":[]}")),
            LegacyBackupMapping.legacyKeyRingTargets(
                mapOf(legacyKey to "{\"keys\":[]}", "theme" to "dark"),
                listOf("p1"),
            ),
        )

        val raw =
            """
            {
              "providerBaseUrl": "https://gateway.example.test",
              "baseUrl": "https://gateway.example.test/v2",
              "auth": "bearer",
              "model": "m1",
              "opus": "m2",
              "sonnet": "m3",
              "haiku": "m4",
              "discovery": true,
              "disableAttribution": false,
              "nativeAnthropic": false
            }
            """.trimIndent()
        val binding = assertNotNull(LegacyBackupMapping.gatewayBinding("openai", raw))
        assertEquals(ClaudeUpstreamProtocol.ChatCompletions, binding.protocol)
        assertEquals("https://gateway.example.test", binding.baseUrl)
        assertEquals("m3", binding.model)
        assertEquals(ClaudeGatewayAuth.Bearer, binding.auth)
        val nativeRaw = raw.replace("\"nativeAnthropic\": false", "\"nativeAnthropic\": true")
        val native = assertNotNull(LegacyBackupMapping.gatewayBinding("openai", nativeRaw))
        assertEquals(ClaudeUpstreamProtocol.AnthropicMessages, native.protocol)
        assertNull(LegacyBackupMapping.gatewayBinding("openai", "not json"))
    }

    @Test
    fun `B-BACK-222 shelf chat JSON extracts message counts, text bubbles and roles`() {
        val chat =
            """
            {
              "id": "s1",
              "title": "Chat",
              "messages": [
                {"role": "user", "parts": [{"type": "text", "text": "hi"}, {"type": "tool", "text": "ignored"}]},
                {"role": "assistant", "content": "hello"},
                {"role": "system", "text": "   "},
                {"type": "tool", "text": "run"},
                {"role": "user", "content": [{"type": "text", "text": "block"}]}
              ]
            }
            """.trimIndent()
        assertEquals(5, ShelfJsonCodec.messageCountOf(chat))
        assertEquals(
            listOf("user" to "hi", "assistant" to "hello", "tool" to "run", "user" to "block"),
            ShelfJsonCodec.shelfMessages(chat),
        )
        assertEquals(1, ShelfJsonCodec.messageCountOf("""{"data":{"messages":[{"role":"user","text":"x"}]}}"""))
        assertEquals(0, ShelfJsonCodec.messageCountOf("not json"))
        assertTrue(ShelfJsonCodec.shelfMessages("not json").isEmpty())
    }

    @Test
    fun `B-BACK-223 export window selection filters by days and caps at 500 chats with full matched count`() {
        val now = 1_800_000_000_000L
        val dayMillis = 86_400_000L
        val options = BackupExportOptions(days = 7, nowEpochMillis = now)
        val chats =
            listOf(
                BackupChatInput(id = "recent-old", updatedEpochMillis = now - 8 * dayMillis),
                BackupChatInput(id = "undated"),
            ) +
                (0 until 505).map { index ->
                    BackupChatInput(id = "c$index", updatedEpochMillis = now - index * 1000L)
                }
        val (chosen, matched) = ExportWindowSupport.selectChats(options, chats)
        assertEquals(500, chosen.size)
        assertEquals(506, matched)
        assertEquals("c0", chosen.first().id)
        assertTrue(chosen.none { it.id == "recent-old" })
        assertTrue(chosen.none { it.id == "undated" })
        val all = ExportWindowSupport.selectChats(BackupExportOptions(days = 0, nowEpochMillis = now), chats)
        assertEquals(500, all.first.size)
        assertEquals(507, all.second)
    }

    @Test
    fun `B-BACK-224 archive without manifest is refused as NotABackup and empty v2 archive is detected`() {
        val staging = temp.newFolder("staging")
        val noManifest = zipFile("no-manifest.zip", "config/settings.json" to bytes("{}"))
        val missing = readBackupArchive(noManifest, staging)
        assertEquals(BackupProblem.NotABackup, (missing as? BackupPortResult.Refused)?.problem)

        val v1Manifest = """{"format":"opencode-plus-backup","formatVersion":1}"""
        val v1 = zipFile("v1.zip", "manifest.json" to bytes(v1Manifest))
        val v1Result = readBackupArchive(v1, staging)
        assertEquals(BackupProblem.V1Rejected, (v1Result as? BackupPortResult.Refused)?.problem)

        val emptyManifest =
            """
            {
              "format": "opencode-plus-backup",
              "formatVersion": 2,
              "counts": {},
              "selection": {}
            }
            """.trimIndent()
        val emptyV2 =
            zipFile(
                "empty-v2.zip",
                "manifest.json" to bytes(emptyManifest),
                "config/settings.json" to bytes("{}"),
            )
        val ok = readBackupArchive(emptyV2, staging)
        val archive = (ok as? BackupPortResult.Ok)?.value
        assertNotNull(archive)
        assertEquals(BackupFormat.VERSION, archive.manifest.formatVersion)
        assertTrue(AndroidBackupMapping.isEmpty(archive))
    }

    @Test
    fun `B-BACK-225 server file target reads and writes only allowlisted paths inside its root`() {
        val root = temp.newFolder("root")
        val target = AndroidServerFileTarget(root)
        val configPath = ".config/opencode/opencode.json"
        val configBytes = bytes("""{"providers":{}}""")
        target.write(configPath, configBytes)
        assertEquals(configBytes.toString(Charsets.UTF_8), target.read(configPath)?.toString(Charsets.UTF_8))
        val keyPath = ".secrets/opencode-plus/openai/default.key"
        target.write(keyPath, bytes("sk-test-key"))
        assertEquals("sk-test-key", target.read(keyPath)?.toString(Charsets.UTF_8))
        val allowed = target.readAllAllowed().map { it.path }.toSet()
        assertEquals(setOf(configPath, keyPath), allowed)

        assertNull(target.read("../escape.json"))
        assertNull(target.read(".config/opencode/other.json"))
        var refused = false
        try {
            target.write("../escape.json", bytes("x"))
        } catch (_: IOException) {
            refused = true
        }
        assertTrue(refused)
        assertFalse(File(root.parentFile, "escape.json").exists())
    }
}
