package io.github.eslamasabry.opencode_mobile.graph

import android.net.Uri
import android.provider.OpenableColumns
import io.github.eslamasabry.oc.android.backup.BackupFormat
import io.github.eslamasabry.oc.android.backup.BackupRestoreSession
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupPreflightInfo
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Holds one preflighted SAF archive cached in app-private cache until apply or cancel (single slot). */
internal class PendingBackupSlot {
    @Volatile private var file: File? = null
    @Volatile private var displayName: String? = null

    fun set(pending: File, name: String) {
        file = pending
        displayName = name
    }

    fun current(): Pair<File, String>? {
        val f = file
        val name = displayName
        return if (f != null && name != null && f.isFile) f to name else null
    }

    fun clear() {
        val old = file
        file = null
        displayName = null
        if (old != null) {
            try {
                old.delete()
            } catch (_: SecurityException) {
                // Private cache file could not be deleted immediately; cleared on next start by cache cleanup.
            }
        }
    }
}

/** Copies a SAF v2 archive into private cache, runs format/safety preflight and builds the conflict summary. */
internal class BackupPreflightRunner(
    private val services: BackupHostServices,
    private val stores: PreviewStores,
    private val builtin: BuiltinServerBackupBridge,
    private val saf: BackupSafHost,
    private val slot: PendingBackupSlot,
    private val dispatchers: AppDispatchers,
) {
    private val prefStore = BackupPrefsStore(stores)
    private val secretsStore = BackupSecretsStore(stores, services.redactor)

    suspend fun run(): BackupPortResult<BackupPreflightInfo> {
        val uri = (saf.pickOpen() as? Outcome.Ok)?.value
        if (uri == null) return BackupPortResult.Refused(BackupProblem.Device)
        slot.clear()
        val pendingFile = File(services.app.cacheDir, PENDING_FILE_NAME)
        val displayName =
            (attempt({ Failure.Device() }) { queryDisplayName(uri) } as? Outcome.Ok)?.value
                ?: uri.lastPathSegment
                ?: DEFAULT_DISPLAY_NAME
        val copyProblem = copyToCache(uri, pendingFile)
        slot.set(pendingFile, displayName)
        return if (copyProblem != null) {
            slot.clear()
            BackupPortResult.Refused(copyProblem)
        } else {
            inspectPending(pendingFile, displayName)
        }
    }

    private suspend fun inspectPending(
        file: File,
        displayName: String,
    ): BackupPortResult<BackupPreflightInfo> {
        val nameFailure = BackupRestoreSession.nameProblem(displayName)
        if (nameFailure != null) {
            slot.clear()
            return BackupPortResult.Refused(AndroidBackupMapping.problemOf(nameFailure))
        }
        val staging = File(file.parentFile, "preflight-staging-${services.clock.now().toEpochMilliseconds()}")
        try {
            val parsed = withContext(dispatchers.io) { readBackupArchive(file, staging) }
            val serverTarget = builtin.serverTarget()
            val localSettings = withContext(dispatchers.io) { prefStore.readAll() }
            val localSecrets = secretsStore.readAll()
            return when (parsed) {
                is BackupPortResult.Refused -> {
                    slot.clear()
                    BackupPortResult.Refused(parsed.problem)
                }
                BackupPortResult.Cancelled -> {
                    slot.clear()
                    BackupPortResult.Cancelled
                }
                is BackupPortResult.Ok -> {
                    val archive = parsed.value
                    if (AndroidBackupMapping.isEmpty(archive)) {
                        slot.clear()
                        BackupPortResult.Refused(BackupProblem.Empty)
                    } else {
                        BackupPortResult.Ok(
                            AndroidBackupMapping.preflightInfo(
                            archive,
                            displayName,
                            localSettings,
                            localSecrets,
                            serverTarget,
                        ),
                        )
                    }
                }
            }
        } finally {
            withContext(NonCancellable + dispatchers.io) { staging.deleteRecursively() }
        }
    }

    private suspend fun copyToCache(uri: Uri, target: File): BackupProblem? =
        withContext(dispatchers.io) {
            try {
                val input = services.app.contentResolver.openInputStream(uri)
                    ?: return@withContext BackupProblem.Device
                input.use { source ->
                    target.outputStream().buffered().use { out ->
                        val buffer = ByteArray(COPY_BUFFER)
                        var total = 0L
                        var overLimit = false
                        while (true) {
                            val count = source.read(buffer)
                            if (count < 0 || overLimit) break
                            total += count
                            if (total > BackupFormat.MAX_ZIP_BYTES) overLimit = true else out.write(buffer, 0, count)
                        }
                        if (overLimit) return@withContext BackupProblem.Damaged
                    }
                }
                null
            } catch (_: SecurityException) {
                BackupProblem.Device
            } catch (_: FileNotFoundException) {
                BackupProblem.Device
            } catch (_: IOException) {
                BackupProblem.Storage
            }
        }

    private fun queryDisplayName(uri: Uri): String? {
        val cursor = services.app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
        cursor?.use { c ->
            if (c.moveToFirst()) {
                val index = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && !c.isNull(index)) return c.getString(index)
            }
        }
        return null
    }

    private companion object {
        const val PENDING_FILE_NAME = "backup-pending.zip"
        const val DEFAULT_DISPLAY_NAME = "backup.zip"
        const val COPY_BUFFER = 64 * 1024
    }
}
