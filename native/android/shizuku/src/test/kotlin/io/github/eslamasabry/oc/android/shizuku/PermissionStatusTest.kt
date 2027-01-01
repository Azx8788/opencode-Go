package io.github.eslamasabry.oc.android.shizuku

import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuAccess
import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionStatusTest {
    @Test
    fun `B-SHIZUKU-301 a stale callback cannot override a failed live query`() {
        val grant = mapOf("binderAlive" to true, "permissionCheckAvailable" to true, "permission" to "granted")
        assertEquals(ShizukuAccess.Granted, shizukuStatus(grant).access)
        assertEquals(ShizukuAccess.Unknown, shizukuStatus(grant + ("permissionCheckAvailable" to false)).access)
        assertEquals(ShizukuAccess.Offline, shizukuStatus(grant + ("binderAlive" to false)).access)
    }

    @Test
    fun `B-SHIZUKU-302 missing callbacks differ from a denial`() {
        val reply = mapOf("binderAlive" to true, "permissionCheckAvailable" to true, "permission" to "denied")
        assertEquals(ShizukuAccess.Denied, shizukuStatus(reply).access)
        val state = shizukuStatus(reply + ("permissionRequestState" to "unconfirmed"))
        assertEquals(ShizukuAccess.Unconfirmed, state.access)
    }
}
