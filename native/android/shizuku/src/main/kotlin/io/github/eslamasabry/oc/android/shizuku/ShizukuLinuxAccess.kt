package io.github.eslamasabry.oc.android.shizuku

import android.content.Context
import java.io.File

/** Native Linux runtime boundary: the Shizuku module owns the private Unix-socket endpoint. */
public object ShizukuLinuxAccess {
    @Volatile private var active = false

    private const val MARKER_BYTES = 32

    /**
     * Mirrors the phone server lifecycle without making :android:linux depend on :android:shizuku.
     * The old runtime blocks the guest socket when the selected sandbox tier is Landlock.
     */
    @Synchronized
    public fun sync(context: Context, rootfs: File, confined: Boolean, running: Boolean) {
        if (!running) {
            if (active) {
                ShizukuNativeBridge.stop()
                active = false
            }
            return
        }
        if (active) return
        val blocked = if (confined && landlockBoundary(context)) "android_bridge_unavailable" else null
        ShizukuNativeBridge.start(context.applicationContext, rootfs, blocked)
        active = true
    }

    @Synchronized
    public fun stop() {
        if (active || ShizukuNativeBridge.available) {
            ShizukuNativeBridge.stop()
        }
        active = false
    }

    private fun landlockBoundary(context: Context): Boolean {
        val marker = File(context.filesDir, "oc.teamEngine.protection-required")
        if (!marker.exists()) return false
        val text =
            try {
                marker.inputStream().use { input ->
                    val bytes = ByteArray(MARKER_BYTES)
                    val read = input.read(bytes)
                    if (read > 0) String(bytes, 0, read, Charsets.US_ASCII) else ""
                }
            } catch (_: Exception) {
                "landlock"
            }
        return text != "required-proot-v1"
    }
}
