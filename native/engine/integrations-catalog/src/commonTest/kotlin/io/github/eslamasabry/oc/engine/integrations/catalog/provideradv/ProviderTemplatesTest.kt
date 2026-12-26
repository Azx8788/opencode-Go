package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderTemplatesTest {
    @Test
    fun `B-PROV-170 tokenrouter template has official base url chat protocol and no key headers`() {
        val tokenrouter = BuiltinProviderTemplates.byId("tokenrouter")
        assertNotNull(tokenrouter)
        assertEquals("TokenRouter", tokenrouter.name)
        assertEquals("https://api.tokenrouter.com/v1", tokenrouter.baseUrl)
        assertEquals(ProviderWireProtocol.ChatCompletions, tokenrouter.protocol)
        assertEquals(ProviderTemplateKind.Gateway, tokenrouter.kind)
        assertTrue(tokenrouter.defaultHeaders.isEmpty())
    }

    @Test
    fun `B-PROV-171 retired templates aihubmix vercel 302 are not in the catalog`() {
        val retired = setOf("aihubmix", "vercel", "302ai", "302.ai", "302")
        for (id in retired) {
            assertNull(BuiltinProviderTemplates.byId(id), "retired template $id must stay absent")
        }
        assertTrue(BuiltinProviderTemplates.all.none { template ->
            val text = (template.id + " " + template.name).lowercase()
            "aihubmix" in text || "vercel" in text || "302.ai" in text
        })
        assertEquals(BuiltinProviderTemplates.all.size, BuiltinProviderTemplates.all.map { it.id }.distinct().size)
    }

    @Test
    fun `B-PROV-172 all templates use https and have no hardcoded authorization or api key`() {
        assertTrue(BuiltinProviderTemplates.all.isNotEmpty())
        for (template in BuiltinProviderTemplates.all) {
            assertTrue(template.baseUrl.startsWith("https://"), "${template.id} must use https")
            assertTrue(template.defaultHeaders.isEmpty(), "${template.id} must not ship headers")
            assertFalse(template.id == "custom", "the custom form entry is not a builtin template")
        }
        assertEquals("openai", BuiltinProviderTemplates.byId("openai")?.id)
        assertEquals(ProviderWireProtocol.Anthropic, BuiltinProviderTemplates.byId("minimax")?.protocol)
    }
}
