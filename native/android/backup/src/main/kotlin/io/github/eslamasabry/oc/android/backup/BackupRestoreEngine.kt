package io.github.eslamasabry.oc.android.backup

import java.io.File
import java.io.IOException
import java.io.InputStream

/** Target key/value store for one restore pass; [write] must throw on failure so partial success is reported. */
public interface BackupKeyValueStore {
    public fun readAll(): Map<String, String>

    @Throws(Exception::class)
    public fun write(key: String, value: String)
}

/** Built-in server home file target; null means remote server and disables server-file restore. */
public interface BackupServerFileTarget {
    public fun read(path: String): ByteArray?

    @Throws(Exception::class)
    public fun write(path: String, bytes: ByteArray)
}

/** Per-key and per-file decisions chosen by the person on the restore page. */
public data class RestoreDecisions(
    public val settings: Map<String, ConflictDecision> = emptyMap(),
    public val secrets: Map<String, ConflictDecision> = emptyMap(),
    /** For colliding server provider IDs: true = archived definition wins, false = keep local. */
    public val useArchiveForServerConflicts: Boolean = false,
)

/** Stores and display name of one restore pass. */
public data class BackupRestoreTargets(
    public val settings: BackupKeyValueStore,
    public val secrets: BackupKeyValueStore,
    public val serverFiles: BackupServerFileTarget? = null,
    public val displayName: String? = null,
)

/** Counts of one restore application (never contains secret values). */
public data class BackupRestoreReport(
    public val appliedSettings: Int = 0,
    public val appliedSecrets: Int = 0,
    public val unchangedSettings: Int = 0,
    public val unchangedSecrets: Int = 0,
    public val keptLocalSettings: Int = 0,
    public val keptLocalSecrets: Int = 0,
    public val skippedSettings: Int = 0,
    public val skippedSecrets: Int = 0,
    public val failedVerification: Int = 0,
    public val failed: Int = 0,
    public val serverFilesApplied: Int = 0,
    public val serverProviderConflicts: Int = 0,
    public val serverConflictsKept: Int = 0,
    public val damagedChats: Int = 0,
) {
    /** True when any write failed or read back differently from the intended value. */
    public val hasFailures: Boolean get() = failed > 0 || failedVerification > 0
}

/** Result of a restore attempt: either a format refusal or a (possibly partial) completion report. */
public sealed interface BackupRestoreOutcome {
    /** Preflight rejected the archive before any key was applied. */
    public data class Rejected(val failure: BackupReadFailure) : BackupRestoreOutcome

    /** Restore ran; [report] records partial success and read-after-write verification. */
    public data class Completed(val report: BackupRestoreReport) : BackupRestoreOutcome
}

/**
 * One v2 restore session: preflight in [staging], per-key conflict decisions, read-after-write verification,
 * server-file merge by provider ID, and `finally` cleanup of [staging] on every path (including exceptions and
 * cancellation).
 */
public object BackupRestoreSession {
    private val V1_NAME = Regex("(?i)(^|[^a-z0-9])v1([^a-z0-9]|$)")

    /** Rejects an archive by name when it clearly advertises legacy v1. */
    public fun nameProblem(displayName: String?): BackupReadFailure? =
        if (displayName != null && V1_NAME.containsMatchIn(displayName)) BackupReadFailure.V1Rejected else null

    /** Runs preflight and application over a stream, then deletes [staging] in `finally`. */
    public fun run(
        input: InputStream,
        staging: File,
        targets: BackupRestoreTargets,
        decisions: RestoreDecisions,
    ): BackupRestoreOutcome =
        execute(staging, targets, decisions) { BackupZipReader.read(input, staging) }

    /** Runs preflight with central-directory symlink auditing, then deletes [staging] in `finally`. */
    public fun run(
        file: File,
        staging: File,
        targets: BackupRestoreTargets,
        decisions: RestoreDecisions,
    ): BackupRestoreOutcome =
        execute(staging, targets, decisions) { BackupZipReader.read(file, staging) }

    private sealed interface Preflight {
        data class Data(val archive: BackupArchiveData) : Preflight
        data class Refused(val failure: BackupReadFailure) : Preflight
    }

    private fun readArchive(displayName: String?, read: () -> BackupArchiveData): Preflight {
        nameProblem(displayName)?.let { return Preflight.Refused(it) }
        return try {
            Preflight.Data(read())
        } catch (e: BackupZipReader.BackupFormatRejected) {
            Preflight.Refused(e.failure)
        } catch (_: BackupLimitExceeded) {
            Preflight.Refused(BackupReadFailure.Damaged)
        } catch (_: IOException) {
            Preflight.Refused(BackupReadFailure.Damaged)
        }
    }

    private fun execute(
        staging: File,
        targets: BackupRestoreTargets,
        decisions: RestoreDecisions,
        read: () -> BackupArchiveData,
    ): BackupRestoreOutcome {
        try {
            return when (val preflight = readArchive(targets.displayName, read)) {
                is Preflight.Refused -> BackupRestoreOutcome.Rejected(preflight.failure)
                is Preflight.Data ->
                    BackupRestoreOutcome.Completed(
                        apply(preflight.archive, targets.settings, targets.secrets, decisions, targets.serverFiles),
                    )
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Applies the parsed archive to the target stores, verifying each write by reading it back. */
    public fun apply(
        archive: BackupArchiveData,
        settingsStore: BackupKeyValueStore,
        secretsStore: BackupKeyValueStore,
        decisions: RestoreDecisions,
        serverFileTarget: BackupServerFileTarget?,
    ): BackupRestoreReport {
        val settings = applyKeys(settingsStore, archive.settings, decisions.settings)
        val secrets = applyKeys(secretsStore, archive.secrets, decisions.secrets)
        val server = serverFileTarget?.let { applyServerFiles(it, archive.serverFiles, decisions) }
        val verification = settings.failedVerification + secrets.failedVerification + (server?.failedVerification ?: 0)
        return BackupRestoreReport(
            appliedSettings = settings.applied,
            appliedSecrets = secrets.applied,
            unchangedSettings = settings.merged.unchanged,
            unchangedSecrets = secrets.merged.unchanged,
            keptLocalSettings = settings.merged.keptLocal,
            keptLocalSecrets = secrets.merged.keptLocal,
            skippedSettings = settings.merged.skipped + archive.skippedSettings,
            skippedSecrets = secrets.merged.skipped,
            failedVerification = verification,
            failed = settings.failed + secrets.failed + (server?.failed ?: 0),
            serverFilesApplied = server?.applied ?: 0,
            serverProviderConflicts = server?.conflicts ?: 0,
            serverConflictsKept = server?.keptConflicts ?: 0,
            damagedChats = archive.damagedChats,
        )
    }

    private data class KeyResult(
        val merged: BackupMergeResult,
        val applied: Int,
        val failedVerification: Int,
        val failed: Int,
    )

    private fun applyKeys(
        store: BackupKeyValueStore,
        incoming: Map<String, String>,
        decisions: Map<String, ConflictDecision>,
    ): KeyResult {
        val current = store.readAll()
        val merged = BackupKeyValueMerge.merge(current, incoming, decisions)
        var applied = 0
        var failedVerification = 0
        var failed = 0
        for ((key, value) in merged.write) {
            try {
                store.write(key, value)
                if (store.readAll()[key] == value) applied++ else failedVerification++
            } catch (_: Exception) {
                failed++
            }
        }
        return KeyResult(merged, applied, failedVerification, failed)
    }

    private data class ServerResult(
        val applied: Int,
        val failedVerification: Int,
        val failed: Int,
        val conflicts: Int,
        val keptConflicts: Int,
    )

    private data class ServerMerge(
        val bytes: ByteArray,
        val conflicts: Int = 0,
        val keptConflicts: Int = 0,
    )

    private fun mergeServerBytes(
        current: ByteArray?,
        file: BackupServerFile,
        useArchiveForConflicts: Boolean,
    ): ServerMerge =
        if (file.path.endsWith(".json") && current != null) {
            val merged = BackupServerConfigMerge.merge(current, file.bytes, useArchiveForConflicts)
            if (merged == null) {
                ServerMerge(if (useArchiveForConflicts) file.bytes else current)
            } else {
                ServerMerge(merged.bytes, merged.conflicts, merged.keptConflicts)
            }
        } else {
            ServerMerge(file.bytes)
        }

    private fun applyServerFiles(
        target: BackupServerFileTarget,
        files: List<BackupServerFile>,
        decisions: RestoreDecisions,
    ): ServerResult {
        var applied = 0
        var failedVerification = 0
        var failed = 0
        var conflicts = 0
        var keptConflicts = 0
        for (file in files) {
            try {
                val current = target.read(file.path)
                val merged = mergeServerBytes(current, file, decisions.useArchiveForServerConflicts)
                conflicts += merged.conflicts
                keptConflicts += merged.keptConflicts
                if (merged.bytes.contentEquals(current)) continue
                target.write(file.path, merged.bytes)
                val readBack = target.read(file.path)
                if (readBack != null && readBack.contentEquals(merged.bytes)) applied++ else failedVerification++
            } catch (_: Exception) {
                failed++
            }
        }
        return ServerResult(applied, failedVerification, failed, conflicts, keptConflicts)
    }
}
