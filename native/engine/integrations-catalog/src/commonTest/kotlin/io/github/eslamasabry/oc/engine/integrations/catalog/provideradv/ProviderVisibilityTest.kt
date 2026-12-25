package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderVisibilityTest {
    @Test
    fun `B-PROV-120 hidden templates store uses profile-suffixed legacy key and normalizes`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderVisibilityStore(prefs)
        assertTrue(store.isVisible("p1", "tokenrouter"))
        assertIs<Outcome.Ok<Unit>>(store.setHidden("p1", setOf("z-id", "tokenrouter", "bad id", "tokenrouter")))
        assertEquals(listOf("tokenrouter", "z-id"), prefs.lists["oc.hiddenProviderTemplates.v1.p1"])
        assertEquals(setOf("tokenrouter", "z-id"), store.hidden("p1"))
        assertFalse(store.isVisible("p1", "tokenrouter"))
        assertTrue(store.isVisible("p2", "tokenrouter"), "other profile is isolated")
    }

    @Test
    fun `B-PROV-121 legacy string list and json array map to sorted valid ids`() {
        assertEquals(listOf("a", "b"), ProviderVisibilityRules.mapLegacy(listOf("b", "bad id", "a"), null))
        val jsonArray = """["tokenrouter","openai"]"""
        assertEquals(listOf("openai", "tokenrouter"), ProviderVisibilityRules.mapLegacy(null, jsonArray))
        assertEquals(emptyList(), ProviderVisibilityRules.mapLegacy(null, "not json"))
        assertFalse(ProviderVisibilityRules.validTemplateId("bad/id"))
        assertFalse(ProviderVisibilityRules.validTemplateId(""))
    }

    @Test
    fun `B-PROV-122 hide and restoreAll round-trip`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderVisibilityStore(prefs)
        store.hide("p1", "openai")
        store.hide("p1", "tokenrouter")
        assertEquals(setOf("openai", "tokenrouter"), store.hidden("p1"))
        store.restoreAll("p1")
        assertEquals(emptySet(), store.hidden("p1"))
        assertNull(prefs.lists["oc.hiddenProviderTemplates.v1.p1"])
        assertNull(prefs.strings["oc.hiddenProviderTemplates.v1.p1"])
    }
}
