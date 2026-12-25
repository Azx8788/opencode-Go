package io.github.eslamasabry.oc.android.migration

import io.github.eslamasabry.oc.android.migration.readers.xml.RawPref
import io.github.eslamasabry.oc.android.migration.steps.SecretKind
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Phase 1 §1.5 (seeded migration run on the JVM harness; device install-over is replaced by backup v2 because the
 * owner-chosen applicationId `com.azx8788.opencode.go` differs from `com.azx8788.opencode.mini`):
 *
 *  - every local secure key is explicitly `SecretKind.Deferred` (never `Other`), copied under the same key by M2, never
 *    flagged for re-entry and never overwriting a newer native value;
 *  - seeded local DEFERRED prefs stay untouched by the runner (deferred rows keep legacy data as is);
 *  - rootfs `files/linux/ubuntu`, `files/projects`, OpenCode DB and agent homes stay byte-for-byte identical.
 */
class LocalSecretsAndSeedMigrationTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun TestScope.io() = StandardTestDispatcher(testScheduler)

    private val localSecrets = mapOf(
        "oc.telegramBot.token.bot-1" to "fixture-telegram-token-123456",
        "oc.channels.manager.apiKey" to "fixture-manager-api-key-abcdef",
        "oc.channels.qqOfficial.clientSecret" to "fixture-qq-client-secret-xyz",
        "oc.channels.onebot11.accessToken" to "fixture-onebot-access-token-xyz",
        "oc.longTermMemory.v1" to """{"entries":[{"text":"fixture memory","scope":"global"}]}""",
        "oc.providerKeys.v1.p1.openai" to "fixture-provider-key-ring-secret",
    )

    private val localDeferredPrefs = mapOf(
        "oc.appFonts" to RawPref.Str("""{"fonts":["font_a.ttf"]}"""),
        "oc.chatFont" to RawPref.Str("font_a.ttf"),
        "oc.applicationTheme" to RawPref.Str("lucent"),
        "oc.longTermMemory.present.v1" to RawPref.Bool(true),
        "oc.providerKeys.v1.1735000000000001.openai" to RawPref.Str("""{"keys":[{"id":"k1"}],"activeID":"k1"}"""),
        "oc.channels.manager.config" to RawPref.Str("""{"enabled":false}"""),
        "oc.channels.outbox" to RawPref.Str("""[]"""),
        "oc.compactionBackups.v1.ses_1" to RawPref.Str("""{"session":"ses_1"}"""),
    )

    private val keptFiles = mapOf(
        "linux/ubuntu/root/projects/my-app/main.py" to "print('local fixture')",
        "linux/ubuntu/root/projects/my-app/.git/HEAD" to "ref: refs/heads/main",
        "linux/ubuntu/root/.local/share/opencode/storage/session/ses_local.json" to """{"id":"ses_local"}""",
        "linux/ubuntu/root/.local/share/opencode/auth.json" to """{"fixture":"auth"}""",
        "linux/ubuntu/usr/bin/opencode" to "#!/bin/sh",
        "linux/ubuntu/root/.claude/settings.json" to """{"model":"fixture"}""",
        "linux/ubuntu/root/.codex/config.toml" to "model = \"fixture\"",
        "linux/ubuntu.ready" to "",
        "linux/setup.json" to """{"state":"done"}""",
        "projects/my-app/README.md" to "# project kept outside rootfs path too",
        "agent_homes/claude/.claude.json" to """{"agent":"fixture"}""",
        "agent_homes/codex/auth.json" to """{"token":"fixture-agent-auth"}""",
        "chat_fonts/font_a.ttf" to "fake-ttf-bytes-font_a",
        "logs/legacy-app.log" to "legacy log line kept",
    )

    @Test
    fun `B-MIGR-102 SecretKind registers every local secure prefix explicitly as Deferred`() {
        for (name in localSecrets.keys + "oc.channels.futureSecret") {
            val (kind, id) = SecretKind.of(name, emptySet())
            assertEquals(SecretKind.Deferred, kind, name)
            assertNull(id, name)
            assertNull(kind.reentry, name)
            assertNull(kind.flagName, name)
        }
    }

    @Test
    fun `B-MIGR-101 B-MIGR-102 seeded local migration copies secrets, keeps deferred prefs and preserves rootfs DB and homes`() = runTest {
        val w = World(tmp.newFolder())
        w.seedPrefs(Seed.prefs + localDeferredPrefs)
        w.seedSecrets(Seed.secrets + localSecrets)
        for ((path, text) in keptFiles) File(w.paths.files, path).apply { parentFile?.mkdirs() }.writeText(text)
        File(w.paths.files, "linux/ubuntu/root/.local/share/opencode/opencode.db").apply { parentFile?.mkdirs() }
            .writeBytes(ByteArray(4096) { (it * 17).toByte() })

        // A newer value already in the Native secret store must win over the migrated value.
        w.secrets.write("oc.telegramBot.token.bot-native", "native-already-set")
        val extraSecure = mapOf("oc.telegramBot.token.bot-native" to "legacy-should-not-overwrite")
        w.seedSecrets(Seed.secrets + localSecrets + extraSecure)

        val beforeKept = snapshotFiles(w.paths.dataDir).filterKeys {
            !it.startsWith("files/native/") && !it.startsWith("files/migration/") && !it.startsWith("shared_prefs/")
        }
        assertTrue(beforeKept.keys.any { it.startsWith("files/linux/ubuntu/") })
        assertTrue(beforeKept.keys.any { it.startsWith("files/projects/") })
        assertTrue(beforeKept.keys.any { it.endsWith("opencode.db") })
        assertTrue(beforeKept.keys.any { it.startsWith("files/agent_homes/") })

        val open = assertIs<RunnerState.Open>(w.runner(io()).run())

        // Secrets: copied under the same key; pre-existing native value kept.
        for ((name, value) in localSecrets) {
            assertEquals(value, w.secrets.values[name], name)
        }
        assertEquals("native-already-set", w.secrets.values["oc.telegramBot.token.bot-native"])
        assertTrue(open.notices.reenter.isEmpty(), "local secrets must never produce re-entry notices")
        assertTrue(w.logical().keys.none { it.startsWith("oc.secretReentry.") })

        // Deferred local prefs remain in prefs byte-for-byte (kept untouched until their port reads them).
        val logical = w.logical()
        for ((k, v) in localDeferredPrefs) {
            assertEquals(v, logical[k], "deferred local pref changed: $k")
        }

        // Rootfs, projects, OpenCode DB and agent homes are byte-identical.
        val afterKept = snapshotFiles(w.paths.dataDir).filterKeys {
            !it.startsWith("files/native/") && !it.startsWith("files/migration/") && !it.startsWith("shared_prefs/")
        }
        assertEquals(beforeKept, afterKept, "kept files/rootfs/projects/DB/homes changed")
        assertTrue(File(w.paths.files, "linux/ubuntu/root/.local/share/opencode/opencode.db").length() == 4096L)
    }
}
