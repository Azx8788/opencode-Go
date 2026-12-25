package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProviderHeadersTest {
    @Test
    fun `B-PROV-160 sanitize drops pseudo headers and hop-by-hop and framing headers`() {
        val raw =
            linkedMapOf(
                ":method" to "POST",
                ":authority" to "evil.example",
                ":path" to "/x",
                ":scheme" to "https",
                "Host" to "evil.example",
                "content-length" to "10",
                "Connection" to "keep-alive",
                "Transfer-Encoding" to "chunked",
                "Keep-Alive" to "timeout=5",
                "Upgrade" to "h2c",
                "Proxy-Connection" to "keep-alive",
                "TE" to "trailers",
                "Trailer" to "X-Foo",
                "HTTP2-Settings" to "AAMAAABkAAQAAP__",
                "X-Custom" to "kept",
            )
        val sanitized = ProviderHeaderRules.sanitizeForSend(raw)
        assertEquals(mapOf("X-Custom" to "kept"), sanitized.headers)
        assertEquals(14, sanitized.dropped.size)
    }

    @Test
    fun `B-PROV-161 sanitize keeps normal headers and last duplicate case-insensitively wins`() {
        val sanitized =
            ProviderHeaderRules.sanitizeForSend(
                linkedMapOf(
                    "X-Title" to "first",
                    "x-title" to "second",
                    "HTTP-Referer" to "https://example.com",
                    "X-Trace" to "t1",
                ),
            )
        assertEquals("second", sanitized.headers["x-title"])
        assertEquals(1, sanitized.headers.keys.count { it.equals("x-title", ignoreCase = true) })
        assertEquals("https://example.com", sanitized.headers["HTTP-Referer"])
        assertEquals("t1", sanitized.headers["X-Trace"])
        assertTrue(sanitized.dropped.isEmpty())
    }

    @Test
    fun `B-PROV-162 restricted headers can still be saved and read back raw without failing`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderHeaderStore(prefs)
        val headers =
            listOf(
                ProviderHeader(":method", "POST"),
                ProviderHeader("Host", "evil.example"),
                ProviderHeader("X-Custom", "v"),
            )
        assertIs<Outcome.Ok<Unit>>(store.save("p1", "openai", headers))
        assertEquals(headers, store.load("p1", "openai"))
        val sanitized = store.sanitizedForSend("p1", "openai")
        assertEquals(mapOf("X-Custom" to "v"), sanitized.headers)
        assertEquals(listOf(":method", "Host"), sanitized.dropped)
    }

    @Test
    fun `B-PROV-163 header toString masks values and sensitive names detected`() {
        val header = ProviderHeader("Authorization", "Bearer sk-secret-123456")
        assertFalse(header.toString().contains("sk-secret-123456"))
        assertTrue(header.toString().contains("***"))
        val set = ProviderHeaderSet(listOf(header, ProviderHeader("X-Api-Key", "abc")))
        assertFalse(set.toString().contains("sk-secret-123456"))
        assertFalse(set.toString().contains("abc"))
        assertTrue(ProviderHeaderRules.isSensitiveName("Authorization"))
        assertTrue(ProviderHeaderRules.isSensitiveName("x-api-key"))
        assertTrue(ProviderHeaderRules.isSensitiveName("X-Session-Token"))
        assertTrue(ProviderHeaderRules.isSensitiveName("X-Client-Secret"))
        assertTrue(ProviderHeaderRules.isSensitiveName("Cookie"))
        assertFalse(ProviderHeaderRules.isSensitiveName("X-Title"))
        assertFalse(ProviderHeaderRules.isSensitiveName("HTTP-Referer"))
    }

    @Test
    fun `B-PROV-164 invalid header names and CRLF values are dropped at send time`() {
        val sanitized =
            ProviderHeaderRules.sanitizeForSend(
                linkedMapOf(
                    "Bad Name" to "v",
                    "X-Good" to "ok",
                    "X-Inject" to "a\r\nX-Evil: 1",
                    "" to "ignored",
                ),
            )
        assertEquals(mapOf("X-Good" to "ok"), sanitized.headers)
        assertEquals(setOf("Bad Name", "X-Inject", ""), sanitized.dropped.toSet())
    }

    @Test
    fun `B-PROV-165 header store round-trips per profile provider and preserves raw text`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderHeaderStore(prefs)
        val headers = listOf(ProviderHeader("X-Title", "  OpenCode Plus  "), ProviderHeader("X-Custom", "raw value"))
        store.save("p1", "tokenrouter", headers)
        assertEquals(headers, store.load("p1", "tokenrouter"))
        assertTrue(store.load("p1", "openai").isEmpty())
        assertTrue(store.load("p2", "tokenrouter").isEmpty())
        assertFalse(prefs.strings.values.any { it.contains("raw value").not() })
        store.save("p1", "tokenrouter", emptyList())
        assertTrue(store.load("p1", "tokenrouter").isEmpty())
        assertTrue(prefs.strings.isEmpty())
    }
}
