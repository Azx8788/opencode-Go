package io.github.eslamasabry.oc.android.diagnostics

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/**
 * Phase 3.5: Android's "All files access" gate for the public log mirror. The private log always writes; the public
 * mirror is best-effort and only writes when this is granted (API 30+) or the legacy storage permission is held.
 */
object AllFilesAccess {
    /** The shared-storage folder the public log mirror writes to (same location as the Flutter app). */
    fun publicLogDir(): File = File(Environment.getExternalStorageDirectory(), "OpenCodePlus/logs")

    fun granted(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
        }

    /** The system settings page for All files access; fallback to the list page when the app page is missing. */
    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
            .takeIf { it.resolveActivity(context.packageManager) != null }
            ?: Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
}
