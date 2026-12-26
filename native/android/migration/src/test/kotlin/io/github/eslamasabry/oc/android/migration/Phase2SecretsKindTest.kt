package io.github.eslamasabry.oc.android.migration

import io.github.eslamasabry.oc.android.migration.steps.SecretKind
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class Phase2SecretsKindTest {
    @Test
    fun `B-MIGR-103 Phase 2 provider ring keys and gateway tokens are never flagged for re-entry`() {
        val (ringKind, ringId) = SecretKind.of("oc.providerRingKey.p1.entry-1", emptySet())
        assertEquals(SecretKind.Deferred, ringKind)
        assertNull(ringId)
        assertNull(ringKind.reentry)

        val (tokenKind, tokenId) = SecretKind.of("oc.claudeGatewayToken.p1", emptySet())
        assertEquals(SecretKind.AppMade, tokenKind)
        assertNull(tokenKind.reentry)
        assertEquals("p1", tokenId)
    }
}
