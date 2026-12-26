package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderKeyRingTest {
    private val profile = "p1"
    private val provider = "openai"
    private val secretKey = "sk-test-SECRET-abcdef123456"

    private fun store(
        prefs: FakeProviderPrefs,
        secrets: FakeProviderSecrets,
        ids: List<String> = listOf("key_1", "key_2", "key_3"),
        register: (String) -> Unit = {},
        fallback: suspend (String, String) -> String? = { _, _ -> null },
    ): ProviderKeyRingStore {
        val iterator = ids.iterator()
        return ProviderKeyRingStore(prefs, secrets, FakeClock(), { iterator.next() }, register, fallback)
    }

    @Test
    fun `B-PROV-101 named key ring add select rename remove stores values only in secret store`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val registered = mutableListOf<String>()
        val ring = store(prefs, secrets, register = { registered += it })
        val first = ring.add(profile, provider, "Work", "  $secretKey  ")
        val entry1 = (first as Outcome.Ok).value
        assertEquals("key_1", entry1.id)
        assertEquals("Work", entry1.label)
        assertEquals("sk-…3456", entry1.preview)
        assertEquals("key_1", ring.ring(profile, provider).let { (it as Outcome.Ok).value?.activeId })
        assertTrue(secretKey in registered, "secret is registered with the redactor")
        assertEquals(secretKey, secrets.values["oc.providerRingKey.p1.key_1"])
        assertFalse(prefs.strings.values.any { it.contains(secretKey) }, "no raw key in prefs")

        val second = ring.add(profile, provider, "Personal", "sk-second-key-9999")
        assertEquals("key_2", (second as Outcome.Ok).value.id)
        val afterSecond = (ring.ring(profile, provider) as Outcome.Ok).value
        assertEquals("key_1", afterSecond?.activeId, "adding keeps active")

        val selected = ring.select(profile, provider, "key_2")
        assertIs<Outcome.Ok<Unit>>(selected)
        assertEquals("key_2", ring.ring(profile, provider).let { (it as Outcome.Ok).value?.activeId })

        val renamed = ring.rename(profile, provider, "key_2", "Team")
        assertIs<Outcome.Ok<Unit>>(renamed)
        assertEquals("Team", ring.ring(profile, provider).let { (it as Outcome.Ok).value?.keys?.last()?.label })

        val removed = ring.remove(profile, provider, "key_2")
        val result = (removed as Outcome.Ok).value
        assertEquals("key_2", result.removedId)
        assertTrue(result.activeChanged)
        assertEquals("key_1", result.newActiveId)
        assertNull(secrets.values["oc.providerRingKey.p1.key_2"])
        assertEquals(secretKey, ring.activeKey(profile, provider).let { (it as Outcome.Ok).value })
    }

    @Test
    fun `B-PROV-102 switching active key never changes model selection or other preferences`() = runTest {
        val prefs = FakeProviderPrefs()
        prefs.strings["oc.providerModel.p1.openai"] = "gpt-5.2"
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("key_1", "key_2"))
        ring.add(profile, provider, "A", "sk-aaaa-1111")
        ring.add(profile, provider, "B", "sk-bbbb-2222")
        ring.select(profile, provider, "key_2")
        assertEquals("gpt-5.2", prefs.strings["oc.providerModel.p1.openai"])
        assertEquals("sk-bbbb-2222", ring.activeKey(profile, provider).let { (it as Outcome.Ok).value })
    }

    @Test
    fun `B-PROV-103 removing the last active key leaves empty ring and null active`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("key_1"))
        ring.add(profile, provider, "Only", "sk-only-1234")
        val removed = (ring.remove(profile, provider, "key_1") as Outcome.Ok).value
        assertTrue(removed.activeChanged)
        assertNull(removed.newActiveId)
        val current = (ring.ring(profile, provider) as Outcome.Ok).value
        assertEquals(ProviderKeyRing(null, emptyList()), current)
        assertNull((ring.activeKey(profile, provider) as Outcome.Ok).value)
    }

    @Test
    fun `B-PROV-104 invalid label and key are refused before any write`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets)
        assertEquals(ProviderKeyRingProblem.LabelMissing, ProviderKeyRingRules.problem("   ", "sk-1234"))
        assertEquals(ProviderKeyRingProblem.LabelTooLong, ProviderKeyRingRules.problem("x".repeat(81), "sk-1234"))
        assertEquals(ProviderKeyRingProblem.KeyInvalid, ProviderKeyRingRules.problem("A", "   "))
        assertEquals(ProviderKeyRingProblem.KeyInvalid, ProviderKeyRingRules.problem("A", "sk-\u0001bad"))
        assertIs<Outcome.Failed>(ring.add(profile, provider, "", "sk-1234"))
        assertIs<Outcome.Failed>(ring.add(profile, provider, "A", " "))
        assertTrue(secrets.writes.isEmpty())
        assertEquals(0, prefs.commits)
    }

    @Test
    fun `B-PROV-105 legacy single key fallback applies only while no ring exists`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("key_1"), fallback = { _, _ -> "sk-legacy-0000" })
        assertEquals("sk-legacy-0000", (ring.activeKey(profile, provider) as Outcome.Ok).value)
        ring.add(profile, provider, "New", "sk-new-1111")
        assertEquals("sk-new-1111", (ring.activeKey(profile, provider) as Outcome.Ok).value)
        secrets.values.remove("oc.providerRingKey.p1.key_1")
        assertIs<Outcome.Failed>(ring.activeKey(profile, provider), "ring exists so legacy is not used")
    }

    @Test
    fun `B-PROV-106 legacy oc providerKeys v1 parser maps real json shape and skips invalid items`() {
        val raw =
            """{"keys":[
              {"id":"legacy","name":"Default","path":"/root/.secrets/opencode-plus/openai/legacy.key"},
              {"id":"work","name":"Work","path":"/root/.secrets/opencode-plus/openai/work.key"},
              {"id":"bad id","name":"Bad","path":"/root/.secrets/opencode-plus/openai/bad.key"},
              {"id":"dup","name":"Dup","path":"/root/.secrets/opencode-plus/openai/legacy.key"},
              {"id":"trav","name":"Trav","path":"/root/../etc/passwd"}
            ],"active":"work"}"""
        val parsed = LegacyProviderKeyRingReader.parse(raw)
        val ok = assertIs<LegacyKeyRingParse.Ok>(parsed)
        assertEquals(listOf("legacy", "work"), ok.items.map { it.id })
        assertEquals("work", ok.activeId)
        assertEquals(3, ok.skipped)
        assertEquals("Default", ok.items.first().label)
    }

    @Test
    fun `B-PROV-107 legacy parser rejects corrupt json and missing keys array`() {
        assertIs<LegacyKeyRingParse.Failed>(LegacyProviderKeyRingReader.parse("{not json"))
        assertEquals(
            LegacyKeyRingProblem.CorruptJson,
            (LegacyProviderKeyRingReader.parse("[1,2]") as LegacyKeyRingParse.Failed).problem,
        )
        assertEquals(
            LegacyKeyRingProblem.MissingKeysArray,
            (LegacyProviderKeyRingReader.parse("{\"active\":\"a\"}") as LegacyKeyRingParse.Failed).problem,
        )
        assertFalse(LegacyProviderKeyRingReader.validProviderKeyPath("/root/../x"))
        assertFalse(LegacyProviderKeyRingReader.validProviderKeyPath("relative/key"))
        assertFalse(LegacyProviderKeyRingReader.validProviderKeyPath("/root/{x}"))
    }

    @Test
    fun `B-PROV-108 legacy import writes secrets then metadata and resolves key files`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("unused"))
        val raw =
            """{"keys":[
              {"id":"legacy","name":"Default","path":"/root/.secrets/opencode-plus/openai/legacy.key"},
              {"id":"work","name":"Work","path":"/root/.secrets/opencode-plus/openai/work.key"}
            ],"active":"work"}"""
        val files = mapOf(
            "/root/.secrets/opencode-plus/openai/legacy.key" to "sk-legacy-file-1111",
            "/root/.secrets/opencode-plus/openai/work.key" to "sk-work-file-2222",
        )
        val result = ring.importLegacy(profile, provider, raw) { path -> files[path] }
        val imported = (result as Outcome.Ok).value
        assertEquals(listOf("legacy", "work"), imported.imported.map { it.id })
        assertEquals("work", imported.activeId)
        assertEquals("sk-work-file-2222", secrets.values["oc.providerRingKey.p1.work"])
        assertEquals("sk-work-file-2222", (ring.activeKey(profile, provider) as Outcome.Ok).value)
        assertEquals(1, prefs.commits, "one atomic metadata commit")
        assertFalse(prefs.strings.values.any { it.contains("sk-work-file-2222") })
    }

    @Test
    fun `B-PROV-109 legacy import records missing key files without half-writing metadata`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("unused"))
        val raw =
            """{"keys":[
              {"id":"ok","name":"OK","path":"/root/.secrets/opencode-plus/openai/ok.key"},
              {"id":"missing","name":"Missing","path":"/root/.secrets/opencode-plus/openai/missing.key"}
            ],"active":"missing"}"""
        val imported =
            ring.importLegacy(profile, provider, raw) { path ->
                if (path.endsWith("ok.key")) "sk-ok-9999" else null
            }
        val result = (imported as Outcome.Ok).value
        assertEquals(listOf("ok"), result.imported.map { it.id })
        assertEquals(listOf("missing"), result.missingKeyIds)
        assertEquals("ok", result.activeId)
        assertEquals(setOf("oc.providerRingKey.p1.ok"), secrets.values.keys)
    }

    @Test
    fun `B-PROV-110 failed secret write during legacy import rolls back earlier secrets`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("unused"))
        secrets.failWriteOn = "oc.providerRingKey.p1.second"
        val raw =
            """{"keys":[
              {"id":"first","name":"First","path":"/root/.secrets/opencode-plus/openai/first.key"},
              {"id":"second","name":"Second","path":"/root/.secrets/opencode-plus/openai/second.key"}
            ],"active":"first"}"""
        val result = ring.importLegacy(profile, provider, raw) { "sk-val-1234" }
        assertIs<Outcome.Failed>(result)
        assertNull(prefs.strings[ProviderKeyRingKeys.meta(profile, provider)])
        assertTrue(secrets.values.isEmpty(), "first secret was rolled back")
        assertEquals(0, prefs.commits)
    }

    @Test
    fun `B-PROV-111 metadata commit failure during import rolls back newly written secrets`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("unused"))
        prefs.failCommit = true
        val raw =
            """{"keys":[{"id":"one","name":"One",""" +
                """"path":"/root/.secrets/opencode-plus/openai/one.key"}],"active":"one"}"""
        val result = ring.importLegacy(profile, provider, raw) { "sk-val-1234" }
        assertIs<Outcome.Failed>(result)
        assertTrue(secrets.values.isEmpty())
        assertNull(prefs.strings[ProviderKeyRingKeys.meta(profile, provider)])
    }

    @Test
    fun `B-PROV-112 recordTestResult stores only non-sensitive status and no toString leaks`() = runTest {
        val prefs = FakeProviderPrefs()
        val secrets = FakeProviderSecrets()
        val ring = store(prefs, secrets, ids = listOf("key_1"))
        ring.add(profile, provider, "Work", secretKey)
        ring.recordTestResult(profile, provider, "key_1", ok = false)
        val entry = (ring.ring(profile, provider) as Outcome.Ok).value!!.keys.single()
        assertEquals("failed", entry.lastStatus)
        assertFalse(entry.toString().contains(secretKey))
        assertFalse(entry.toString().contains("SECRET"))
        assertFalse(prefs.strings.values.any { it.contains(secretKey) })
    }
}
