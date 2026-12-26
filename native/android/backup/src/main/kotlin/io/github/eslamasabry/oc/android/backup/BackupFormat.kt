package io.github.eslamasabry.oc.android.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/** Constants and manifest codec for the v2 whole-device backup archive. */
public object BackupFormat {
    /** Root `manifest.json` `format` value. */
    public const val FORMAT: String = "opencode-plus-backup"

    /** Only v2 is supported; v1 is refused explicitly. */
    public const val VERSION: Int = 2

    private const val DAYS_WEEK = 7
    private const val DAYS_MONTH = 30
    private const val DAYS_QUARTER = 90
    private const val DAYS_ALL = 0

    /** Offered conversation windows in days; 0 means everything. */
    public val DAY_CHOICES: List<Int> = listOf(DAYS_WEEK, DAYS_MONTH, DAYS_QUARTER, DAYS_ALL)

    /** Maximum conversations written in one export. */
    public const val MAX_CHATS: Int = 500

    /** Maximum entry count in one archive (export and import). */
    public const val MAX_ENTRIES: Int = 20_000

    /** Maximum compressed archive size (512 MiB). */
    public const val MAX_ZIP_BYTES: Long = 512L * 1024 * 1024

    /** Maximum total uncompressed bytes (512 MiB, guards against zip bombs). */
    public const val MAX_UNCOMPRESSED_BYTES: Long = 512L * 1024 * 1024

    /** Maximum bytes of one entry (8 MiB, matches the legacy server-file cap). */
    public const val MAX_ENTRY_BYTES: Long = 8L * 1024 * 1024
}

/** Why an archive was refused, in terms the settings screen can explain. */
public enum class BackupReadFailure {
    /** No root `manifest.json`: a photo, a project export or some other zip. */
    Missing,

    /** A manifest, but not this app's backup. */
    NotABackup,

    /** An old v1 archive; no partial compatibility is attempted. */
    V1Rejected,

    /** Written by a newer app with a format this build cannot read. */
    TooNew,

    /** A truncated, CRC-broken or malformed archive. */
    Damaged,

    /** Nothing to restore. */
    Empty,
}

/** One key's decision when a conflict is presented (settings and secrets are decided separately). */
public enum class ConflictDecision {
    /** Keep the value already on this device. */
    KEEP_LOCAL,

    /** Write the archived value. */
    USE_ARCHIVE,

    /** Confirm skipping this key without writing. */
    SKIP,
}

/** Counts recorded in `manifest.json` and shown in the result summary. */
public data class BackupCounts(
    public val settings: Int = 0,
    public val secrets: Int = 0,
    public val sessions: Int = 0,
    public val messages: Int = 0,
    public val serverFiles: Int = 0,
)

/** The export window and options recorded in `manifest.json`. */
public data class BackupSelection(
    public val days: Int = 30,
    public val textOnly: Boolean = false,
    public val secrets: Boolean = true,
    public val chat: Boolean = true,
    public val serverFiles: Boolean = false,
    public val selectedChats: Int = 0,
    public val exportedChats: Int = 0,
)

/** The `manifest.json` document of a v2 archive. */
public data class BackupManifest(
    public val format: String = BackupFormat.FORMAT,
    public val formatVersion: Int = BackupFormat.VERSION,
    public val createdAt: String? = null,
    public val app: String? = null,
    public val server: String? = null,
    public val selection: BackupSelection = BackupSelection(),
    public val counts: BackupCounts = BackupCounts(),
    /** True when [BackupFormat.MAX_CHATS] truncated the requested conversation set. */
    public val truncated: Boolean = false,
) {
    /** Stable JSON with sorted keys so two backups differ only where their content differs. */
    public fun encode(): String =
        buildJsonObject {
            put("format", format)
            put("formatVersion", formatVersion)
            createdAt?.let { put("createdAt", it) }
            app?.let { put("app", it) }
            server?.let { put("server", it) }
            put(
                "selection",
                buildJsonObject {
                    put("days", selection.days)
                    put("secrets", selection.secrets)
                    put("chat", selection.chat)
                    put("textOnly", selection.textOnly)
                    put("serverFiles", selection.serverFiles)
                    put("selectedChats", selection.selectedChats)
                    put("exportedChats", selection.exportedChats)
                },
            )
            put(
                "counts",
                buildJsonObject {
                    put("settings", counts.settings)
                    put("secrets", counts.secrets)
                    put("sessions", counts.sessions)
                    put("messages", counts.messages)
                    put("serverFiles", counts.serverFiles)
                },
            )
            if (truncated) put("truncated", true)
        }.toString()

    public companion object {
        /** Parses a manifest or returns null when its shape is invalid. */
        public fun decode(raw: String): BackupManifest? {
            val root = parse(raw) ?: return null
            val format = root.string("format")
            val version = root.int("formatVersion")
            return if (format == null || version == null) {
                null
            } else {
                BackupManifest(
                    format = format,
                    formatVersion = version,
                    createdAt = root.string("createdAt"),
                    app = root.string("app"),
                    server = root.string("server"),
                    selection = decodeSelection(root["selection"] as? JsonObject),
                    counts = decodeCounts(root["counts"] as? JsonObject),
                    truncated = root.bool("truncated") ?: false,
                )
            }
        }

        private fun decodeSelection(selection: JsonObject?): BackupSelection =
            BackupSelection(
                days = selection?.int("days") ?: 0,
                textOnly = selection?.bool("textOnly") ?: false,
                secrets = selection?.bool("secrets") ?: false,
                chat = selection?.bool("chat") ?: false,
                serverFiles = selection?.bool("serverFiles") ?: false,
                selectedChats = selection?.int("selectedChats") ?: 0,
                exportedChats = selection?.int("exportedChats") ?: 0,
            )

        private fun decodeCounts(counts: JsonObject?): BackupCounts =
            BackupCounts(
                settings = counts?.int("settings") ?: 0,
                secrets = counts?.int("secrets") ?: 0,
                sessions = counts?.int("sessions") ?: 0,
                messages = counts?.int("messages") ?: 0,
                serverFiles = counts?.int("serverFiles") ?: 0,
            )

        /** Classifies a manifest: null means valid, otherwise the refusal reason. */
        public fun problem(manifest: BackupManifest?): BackupReadFailure? =
            when {
                manifest == null -> BackupReadFailure.Damaged
                manifest.formatVersion < BackupFormat.VERSION -> BackupReadFailure.V1Rejected
                manifest.formatVersion > BackupFormat.VERSION -> BackupReadFailure.TooNew
                manifest.format != BackupFormat.FORMAT -> BackupReadFailure.NotABackup
                else -> null
            }

        private fun parse(raw: String): JsonObject? =
            try {
                Json.parseToJsonElement(raw) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }

        private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

        private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    }
}
