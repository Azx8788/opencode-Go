package io.github.eslamasabry.opencode_mobile.graph

import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import io.github.eslamasabry.oc.android.backup.BackupExportInput
import io.github.eslamasabry.oc.android.backup.BackupExportResult
import io.github.eslamasabry.oc.android.backup.BackupFormat
import io.github.eslamasabry.oc.android.backup.BackupLimitExceeded
import io.github.eslamasabry.oc.android.backup.BackupZipReader
import io.github.eslamasabry.oc.android.backup.BackupZipWriter
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportReceipt
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportRequest
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import java.io.File
import java.io.IOException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Exports one v2 archive: builds it and verifies it in app-private staging first, then streams it into the SAF
 * document chosen by the person and removes partial documents on failure. Staging is always removed in `finally`.
 */
internal class BackupExporter(
    private val services: BackupHostServices,
    private val stores: PreviewStores,
    private val builtin: BuiltinServerBackupBridge,
    private val chats: BackupChatTransfer,
    private val saf: BackupSafHost,
    private val dispatchers: AppDispatchers,
) {
    private val prefStore = BackupPrefsStore(stores)
    private val secretsStore = BackupSecretsStore(stores, services.redactor)

    suspend fun run(request: BackupExportRequest): BackupPortResult<BackupExportReceipt> {
        val now = services.clock.now()
        val builtinActive = builtin.isBuiltinActive()
        val effective = if (builtinActive) request else request.copy(includeServerFiles = false)
        val options = AndroidBackupMapping.exportOptions(effective, now.toEpochMilliseconds())
        val settings = LegacyBackupMapping.normalSettings(withContext(dispatchers.io) { prefStore.readAll() })
        val secrets = if (effective.includeSecrets) secretsStore.readAll() else emptyMap()
        val serverTarget = builtin.serverTarget()
        val serverFiles =
            if (effective.includeServerFiles && effective.includeSecrets && serverTarget != null) {
                withContext(dispatchers.io) { serverTarget.readAllAllowed() }
            } else {
                emptyList()
            }
        val chatBatch = chats.readChatsForExport(options)
        val input =
            BackupExportInput(
                settings = settings,
                secrets = secrets,
                chats = chatBatch.chats,
                serverFiles = serverFiles,
                options = options,
                createdAt = now.toString(),
                appVersion = services.build.versionName,
                server = chatBatch.serverLabel,
                selectedChats = chatBatch.selectedChats,
                truncated = chatBatch.truncated,
            )
        val nothingToExport =
            input.settings.isEmpty() && input.secrets.isEmpty() && input.chats.isEmpty() && input.serverFiles.isEmpty()
        if (nothingToExport) return BackupPortResult.Refused(BackupProblem.Empty)
        val suggested = "opencode-plus-backup-${now.toString().take(DAY_LABEL_LENGTH)}.zip"
        val uri = (saf.pickCreate(suggested) as? Outcome.Ok)?.value
        return if (uri == null) {
            BackupPortResult.Refused(BackupProblem.Device)
        } else {
            writeToSaf(uri, input)
        }
    }

    private suspend fun writeToSaf(
        uri: Uri,
        input: BackupExportInput,
    ): BackupPortResult<BackupExportReceipt> {
        val staging = File(services.app.cacheDir, "backup-export-${services.clock.now().toEpochMilliseconds()}")
        val stagedZip = File(staging, "archive.zip")
        val verifyDir = File(staging, "verify")
        try {
            staging.mkdirs()
            val built = withContext(dispatchers.io) { writeStaged(stagedZip, input) }
            return when (built) {
                is BackupPortResult.Refused -> BackupPortResult.Refused(built.problem)
                BackupPortResult.Cancelled -> BackupPortResult.Refused(BackupProblem.Storage)
                is BackupPortResult.Ok -> {
                    val ok = withContext(dispatchers.io) { verifyStaged(stagedZip, verifyDir) }
                    if (ok) {
                        writeSafCopy(uri, stagedZip, built.value)
                    } else {
                        BackupPortResult.Refused(BackupProblem.Storage)
                    }
                }
            }
        } finally {
            withContext(NonCancellable + dispatchers.io) { staging.deleteRecursively() }
        }
    }

    private fun writeStaged(stagedZip: File, input: BackupExportInput): BackupPortResult<BackupExportResult> =
        try {
            val result = stagedZip.outputStream().buffered().use { out -> BackupZipWriter.write(out, input) }
            BackupPortResult.Ok(result)
        } catch (_: BackupLimitExceeded) {
            BackupPortResult.Refused(BackupProblem.Damaged)
        } catch (_: IOException) {
            BackupPortResult.Refused(BackupProblem.Storage)
        } catch (_: SecurityException) {
            BackupPortResult.Refused(BackupProblem.Storage)
        }

    private fun verifyStaged(stagedZip: File, verifyDir: File): Boolean =
        try {
            val archive = BackupZipReader.read(stagedZip, verifyDir)
            archive.manifest.format == BackupFormat.FORMAT && archive.manifest.formatVersion == BackupFormat.VERSION
        } catch (_: IOException) {
            false
        }

    private suspend fun writeSafCopy(
        uri: Uri,
        stagedZip: File,
        built: BackupExportResult,
    ): BackupPortResult<BackupExportReceipt> {
        val written =
            withContext(dispatchers.io) {
                try {
                    val out = services.app.contentResolver.openOutputStream(uri, "w") ?: throw IOException("no output")
                    out.use { output -> stagedZip.inputStream().use { input -> input.copyTo(output) } }
                    true
                } catch (_: IOException) {
                    false
                } catch (_: SecurityException) {
                    false
                }
            }
        return if (written) {
            BackupPortResult.Ok(AndroidBackupMapping.exportReceipt(built))
        } else {
            discard(uri)
            BackupPortResult.Refused(BackupProblem.Storage)
        }
    }

    private suspend fun discard(uri: Uri) {
        withContext(NonCancellable + dispatchers.io) {
            try {
                DocumentsContract.deleteDocument(services.app.contentResolver, uri)
            } catch (_: IOException) {
                truncate(uri)
            } catch (_: SecurityException) {
                truncate(uri)
            }
        }
    }

    private fun truncate(uri: Uri) {
        try {
            services.app.contentResolver.openFileDescriptor(uri, "rwt")?.use { descriptor ->
                ParcelFileDescriptor.AutoCloseOutputStream(descriptor).use {}
            }
        } catch (_: IOException) {
            // Provider refused cleanup; partial document could not be removed.
        } catch (_: SecurityException) {
            // Permission on the document was revoked.
        }
    }

    private companion object {
        const val DAY_LABEL_LENGTH = 10
    }
}
