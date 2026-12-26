package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderTlsPinTest {
    private val fp = "6ef379e5e8f4356f2c8f3e0c21290692be6d94bfbc4b34d3bdf54ff089a7effc"
    private val fpColon =
        "6E:F3:79:E5:E8:F4:35:6F:2C:8F:3E:0C:21:29:06:92:BE:" +
            "6D:94:BF:BC:4B:34:D3:BD:F5:4F:F0:89:A7:EF:FC"

    @Test
    fun `B-PROV-140 provider origin normalizes scheme host default port ipv6 and rejects credentials`() {
        assertEquals("https://api.example.com:443", ProviderOrigins.originOf("HTTPS://API.Example.com/v1/chat"))
        assertEquals("https://api.example.com:443", ProviderOrigins.originOf("https://api.example.com:443"))
        assertEquals("http://localhost:80", ProviderOrigins.originOf("http://localhost/health"))
        assertEquals("https://api.example.com:8443", ProviderOrigins.originOf("https://api.example.com:8443/x?y=1"))
        assertEquals("https://[::1]:8443", ProviderOrigins.originOf("https://[::1]:8443/v1"))
        assertNull(ProviderOrigins.originOf("https://user:pass@api.example.com/v1"))
        assertNull(ProviderOrigins.originOf("ftp://api.example.com/v1"))
        assertNull(ProviderOrigins.originOf("api.example.com/v1"))
        assertNull(ProviderOrigins.originOf("https://api.example.com:99999/v1"))
        assertNull(ProviderOrigins.originOf("https://api.example.com:/v1".takeIf { false } ?: "https://host:abc/v1"))
    }

    @Test
    fun `B-PROV-141 fingerprint normalization accepts colons and case and rejects malformed`() {
        assertEquals(fp, ProviderOrigins.normalizeFingerprint(fpColon))
        assertEquals(fp, ProviderOrigins.normalizeFingerprint("  ${fp.uppercase()} "))
        assertNull(ProviderOrigins.normalizeFingerprint("abc"))
        assertNull(ProviderOrigins.normalizeFingerprint("zz".repeat(32)))
        assertEquals("6E:F3:79:E5", ProviderOrigins.colonHex("6ef379e5" + "00".repeat(28)).take(11))
        assertEquals("", ProviderOrigins.colonHex("bad"))
    }

    @Test
    fun `B-PROV-142 pin requires explicit user confirmation and stores normalized fingerprint`() = runTest {
        val prefs = FakeProviderPrefs()
        val clock = FakeClock(1234L)
        val store = ProviderTlsPinStore(prefs, clock)
        assertIs<Outcome.Failed>(store.confirmPin("p1", "https://api.example.com/v1", fpColon, userConfirmed = false))
        assertNull(prefs.strings["oc.providerTlsPin.v1.p1"])
        assertIs<Outcome.Failed>(store.confirmPin("p1", "https://api.example.com/v1", "bad", userConfirmed = true))
        assertIs<Outcome.Failed>(store.confirmPin("p1", "not-a-url", fpColon, userConfirmed = true))
        val saved = store.confirmPin("p1", "https://api.example.com/v1", fpColon, userConfirmed = true)
        val pin = assertIs<Outcome.Ok<ProviderTlsPin>>(saved).value
        assertEquals(fp, pin.fingerprintSha256)
        assertEquals("https://api.example.com:443", pin.origin)
        assertEquals(1234L, pin.confirmedAtMs)
        assertEquals(fp, store.pinnedLeafHexFor("p1", "https://api.example.com/other/path"))
    }

    @Test
    fun `B-PROV-143 evaluate fails closed on mismatch or invalid certificate and never auto-replaces pin`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderTlsPinStore(prefs, FakeClock())
        store.confirmPin("p1", "https://api.example.com/v1", fpColon, userConfirmed = true)
        assertEquals(TlsPinDecision.AllowUnpinned, store.evaluate("p1", "https://other.example.com", fp))
        val allowed = assertIs<TlsPinDecision.AllowPinned>(store.evaluate("p1", "https://api.example.com/x", fp))
        assertEquals(fp, allowed.pin.fingerprintSha256)

        val changed = "11".repeat(32)
        val rejected = assertIs<TlsPinDecision.RejectMismatch>(
            store.evaluate("p1", "https://api.example.com/v1", changed),
        )
        assertEquals(fp, rejected.expected)
        assertEquals(changed, rejected.presented)
        assertEquals("https://api.example.com:443", rejected.origin)
        assertEquals(fp, store.pinFor("p1", "https://api.example.com/v1")?.fingerprintSha256, "pin is unchanged")

        val expired = store.evaluate("p1", "https://api.example.com/v1", fp, validityOk = false)
        assertIs<TlsPinDecision.RejectMismatch>(expired)
        assertIs<TlsPinDecision.RejectMismatch>(store.evaluate("p1", "https://api.example.com/v1", null))
        assertIs<TlsPinDecision.RejectMismatch>(store.evaluate("p1", "https://api.example.com/v1", "not-hex"))
    }

    @Test
    fun `B-PROV-144 pins isolate by origin and by profile`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderTlsPinStore(prefs, FakeClock())
        store.confirmPin("p1", "https://api.example.com/v1", fp, userConfirmed = true)
        store.confirmPin("p2", "https://api.example.com/v1", "22".repeat(32), userConfirmed = true)
        assertEquals(fp, store.pinFor("p1", "https://api.example.com:443")?.fingerprintSha256)
        assertEquals("22".repeat(32), store.pinFor("p2", "https://api.example.com")?.fingerprintSha256)
        assertNull(store.pinFor("p1", "https://api.example.com:8443"))
        assertNull(store.pinFor("p1", "http://api.example.com"))
        assertEquals(TlsPinDecision.AllowUnpinned, store.evaluate("p3", "https://api.example.com", fp))
    }

    @Test
    fun `B-PROV-145 removePin and clearProfile remove stored pins`() = runTest {
        val prefs = FakeProviderPrefs()
        val store = ProviderTlsPinStore(prefs, FakeClock())
        store.confirmPin("p1", "https://a.example.com", fp, userConfirmed = true)
        store.confirmPin("p1", "https://b.example.com", fp, userConfirmed = true)
        store.removePin("p1", "https://a.example.com")
        assertNull(store.pinFor("p1", "https://a.example.com"))
        assertEquals(fp, store.pinFor("p1", "https://b.example.com")?.fingerprintSha256)
        store.clearProfile("p1")
        assertTrue(store.pins("p1").isEmpty())
        assertNull(prefs.strings["oc.providerTlsPin.v1.p1"])
    }

    @Test
    fun `B-PROV-146 hexToBytes round-trips and colonHex formats for security warning`() {
        val bytes = ProviderOrigins.hexToBytes(fpColon)
        assertEquals(ProviderOrigins.FINGERPRINT_BYTES, bytes?.size)
        assertEquals(fp, bytes?.let(ProviderOrigins::bytesToHex))
        assertNull(ProviderOrigins.hexToBytes("bad"))
        assertEquals(fpColon, ProviderOrigins.colonHex(fp))
    }
}
