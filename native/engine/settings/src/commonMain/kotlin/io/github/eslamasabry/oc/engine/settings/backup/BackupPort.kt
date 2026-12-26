package io.github.eslamasabry.oc.engine.settings.backup

/** One decision for a conflicting settings or credentials key. */
public enum class BackupConflictChoice {
    KEEP_LOCAL,
    USE_ARCHIVE,
    SKIP,
}

/** Why a backup operation could not complete, in terms the Settings page can explain. */
public enum class BackupProblem {
    /** No manifest, or a foreign archive. */
    NotABackup,

    /** Legacy v1 archive: no partial compatibility is attempted. */
    V1Rejected,

    /** Written by a newer app. */
    TooNew,

    /** Truncated, CRC-broken, path traversal, symlink or over a hard archive limit. */
    Damaged,

    /** Nothing to export or import. */
    Empty,

    /** No activity, storage permission or SAF document available. */
    Device,

    /** The device store refused a write. */
    Storage,
}

/** Export options chosen on the Backup page. */
public data class BackupExportRequest(
    public val days: Int = 30,
    public val textOnly: Boolean = false,
    public val includeSecrets: Boolean = true,
    public val includeChat: Boolean = true,
    public val includeServerFiles: Boolean = false,
)

/** Counts of a completed export; never carries any secret value. */
public data class BackupExportReceipt(
    public val entries: Int,
    public val sessions: Int,
    public val messages: Int,
    public val settings: Int,
    public val secrets: Int,
    public val serverFiles: Int,
    public val truncated: Boolean,
    public val compressedBytes: Long,
    public val uncompressedBytes: Long = 0L,
)

/** Masked preview of one conflicting key (full values never reach UI state). */
public data class BackupConflictPreview(
    public val key: String,
    public val localPreview: String,
    public val archivePreview: String,
)

/** Preflight summary of a chosen v2 archive, shown before anything is written. */
public data class BackupPreflightInfo(
    public val displayName: String,
    public val createdAt: String?,
    public val app: String?,
    public val settings: Int,
    public val secrets: Int,
    public val sessions: Int,
    public val messages: Int,
    public val serverFiles: Int,
    public val settingConflicts: List<BackupConflictPreview> = emptyList(),
    public val secretConflicts: List<BackupConflictPreview> = emptyList(),
    public val serverProviderConflicts: Int = 0,
)

/** Conflict choices for one preflight; settings and credentials are decided separately. */
public data class BackupRestoreChoices(
    public val settings: Map<String, BackupConflictChoice> = emptyMap(),
    public val secrets: Map<String, BackupConflictChoice> = emptyMap(),
    public val useArchiveForServerConflicts: Boolean = false,
)

/** Counts of a completed restore, including read-after-write verification and partial failures. */
public data class BackupRestoreReceipt(
    public val appliedSettings: Int,
    public val appliedSecrets: Int,
    public val unchangedSettings: Int,
    public val unchangedSecrets: Int,
    public val keptLocalSettings: Int,
    public val keptLocalSecrets: Int,
    public val skippedSettings: Int,
    public val skippedSecrets: Int,
    public val failedVerification: Int,
    public val failed: Int,
    public val serverFilesApplied: Int,
    public val serverProviderConflicts: Int,
    public val serverConflictsKept: Int,
    public val damagedChats: Int,
    public val shelfChats: Int,
    public val legacyMigrated: Int,
)

/** Result of one backup operation; [Cancelled] means the person dismissed the SAF picker. */
public sealed interface BackupPortResult<out T> {
    public data class Ok<T>(val value: T) : BackupPortResult<T>
    public data class Refused(val problem: BackupProblem) : BackupPortResult<Nothing>
    public data object Cancelled : BackupPortResult<Nothing>
}

/** Device-side backup v2 bridge. Implemented in `androidApp` over `:android:backup`; no `Uri` in common code. */
public interface BackupPort {
    public suspend fun export(request: BackupExportRequest): BackupPortResult<BackupExportReceipt>

    /** Opens the archive picker and preflights it without writing anything. */
    public suspend fun preflight(): BackupPortResult<BackupPreflightInfo>

    /** Applies the last preflighted archive with the person's conflict choices. */
    public suspend fun apply(choices: BackupRestoreChoices): BackupPortResult<BackupRestoreReceipt>

    /** Drops the pending preflight (called on leaving the page). */
    public fun cancel()
}
