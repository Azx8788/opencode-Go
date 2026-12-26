package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.android.backup.BackupArchiveData
import io.github.eslamasabry.oc.android.backup.BackupChatInput
import io.github.eslamasabry.oc.android.backup.BackupFormat
import io.github.eslamasabry.oc.android.backup.BackupConflicts
import io.github.eslamasabry.oc.android.backup.BackupConflictItem
import io.github.eslamasabry.oc.android.backup.BackupExportOptions
import io.github.eslamasabry.oc.android.backup.BackupLimitExceeded
import io.github.eslamasabry.oc.android.backup.BackupZipReader
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.android.backup.BackupExportResult
import io.github.eslamasabry.oc.android.backup.BackupReadFailure
import io.github.eslamasabry.oc.android.backup.BackupRestoreReport
import io.github.eslamasabry.oc.android.backup.BackupServerConfigMerge
import io.github.eslamasabry.oc.android.backup.BackupServerFile
import io.github.eslamasabry.oc.android.backup.BackupServerFileTarget
import io.github.eslamasabry.oc.android.backup.ConflictDecision
import io.github.eslamasabry.oc.android.backup.RestoreDecisions
import io.github.eslamasabry.oc.core.data.kv.PrefEdit
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayBinding
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayPreferenceCodec
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeUpstreamProtocol
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.BuiltinProviderTemplates
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderWireProtocol
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictChoice
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictPreview
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportReceipt
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportRequest
import io.github.eslamasabry.oc.engine.settings.backup.BackupPreflightInfo
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreChoices
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreReceipt
import java.io.File
import java.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Pure mapping layer between the engine settings backup port models and `:android:backup` / app stores. */
internal object AndroidBackupMapping {
    fun problemOf(failure: BackupReadFailure): BackupProblem =
        when (failure) {
            BackupReadFailure.Missing,
            BackupReadFailure.NotABackup -> BackupProblem.NotABackup
            BackupReadFailure.V1Rejected -> BackupProblem.V1Rejected
            BackupReadFailure.TooNew -> BackupProblem.TooNew
            BackupReadFailure.Damaged -> BackupProblem.Damaged
            BackupReadFailure.Empty -> BackupProblem.Empty
        }

    fun exportOptions(request: BackupExportRequest, nowEpochMillis: Long): BackupExportOptions =
        BackupExportOptions(
            days = request.days,
            textOnly = request.textOnly,
            includeSecrets = request.includeSecrets,
            includeChat = request.includeChat,
            includeServerFiles = request.includeServerFiles,
            nowEpochMillis = nowEpochMillis,
        )

    fun conflictChoice(choice: BackupConflictChoice): ConflictDecision =
        when (choice) {
            BackupConflictChoice.KEEP_LOCAL -> ConflictDecision.KEEP_LOCAL
            BackupConflictChoice.USE_ARCHIVE -> ConflictDecision.USE_ARCHIVE
            BackupConflictChoice.SKIP -> ConflictDecision.SKIP
        }

    fun restoreDecisions(choices: BackupRestoreChoices): RestoreDecisions =
        RestoreDecisions(
            settings = choices.settings.mapValues { (_, value) -> conflictChoice(value) },
            secrets = choices.secrets.mapValues { (_, value) -> conflictChoice(value) },
            useArchiveForServerConflicts = choices.useArchiveForServerConflicts,
        )

    fun preflightInfo(
        archive: BackupArchiveData,
        displayName: String,
        localSettings: Map<String, String>,
        localSecrets: Map<String, String>,
        serverTarget: BackupServerFileTarget?,
    ): BackupPreflightInfo = PreflightSupport.build(archive, displayName, localSettings, localSecrets, serverTarget)

    fun isEmpty(archive: BackupArchiveData): Boolean =
        archive.settings.isEmpty() &&
            archive.secrets.isEmpty() &&
            archive.chats.isEmpty() &&
            archive.serverFiles.isEmpty()

    fun receiptOf(
        report: BackupRestoreReport,
        shelfChats: Int,
        legacyMigrated: Int,
    ): BackupRestoreReceipt =
        BackupRestoreReceipt(
            appliedSettings = report.appliedSettings,
            appliedSecrets = report.appliedSecrets,
            unchangedSettings = report.unchangedSettings,
            unchangedSecrets = report.unchangedSecrets,
            keptLocalSettings = report.keptLocalSettings,
            keptLocalSecrets = report.keptLocalSecrets,
            skippedSettings = report.skippedSettings,
            skippedSecrets = report.skippedSecrets,
            failedVerification = report.failedVerification,
            failed = report.failed,
            serverFilesApplied = report.serverFilesApplied,
            serverProviderConflicts = report.serverProviderConflicts,
            serverConflictsKept = report.serverConflictsKept,
            damagedChats = report.damagedChats,
            shelfChats = shelfChats,
            legacyMigrated = legacyMigrated,
        )

    fun exportReceipt(result: BackupExportResult): BackupExportReceipt =
        BackupExportReceipt(
            entries = result.entries,
            sessions = result.manifest.counts.sessions,
            messages = result.manifest.counts.messages,
            settings = result.manifest.counts.settings,
            secrets = result.manifest.counts.secrets,
            serverFiles = result.manifest.counts.serverFiles,
            truncated = result.manifest.truncated,
            compressedBytes = result.compressedBytes,
            uncompressedBytes = result.uncompressedBytes,
        )
}

/** Helpers for preflight summaries; legacy key-ring JSON never appears in settings conflicts. */
internal object PreflightSupport {
    fun build(
        archive: BackupArchiveData,
        displayName: String,
        localSettings: Map<String, String>,
        localSecrets: Map<String, String>,
        serverTarget: BackupServerFileTarget?,
    ): BackupPreflightInfo {
        val plainSettings = LegacyBackupMapping.normalSettings(archive.settings)
        return BackupPreflightInfo(
            displayName = displayName,
            createdAt = archive.manifest.createdAt,
            app = archive.manifest.app,
            settings = plainSettings.size,
            secrets = archive.secrets.size,
            sessions = archive.chats.size,
            messages = archive.chats.sumOf { ShelfJsonCodec.messageCountOf(it.content) },
            serverFiles = archive.serverFiles.size,
            settingConflicts = settingConflicts(plainSettings, localSettings),
            secretConflicts = BackupConflicts.detect(localSecrets, archive.secrets).map(::preview),
            serverProviderConflicts = serverConflicts(archive.serverFiles, serverTarget),
        )
    }

    private fun settingConflicts(plain: Map<String, String>, local: Map<String, String>): List<BackupConflictPreview> =
        BackupConflicts.detect(LegacyBackupMapping.normalSettings(local), plain).map(::preview)

    private fun preview(item: BackupConflictItem): BackupConflictPreview =
        BackupConflictPreview(item.key, item.localPreview, item.archivePreview)

    private fun serverConflicts(files: List<BackupServerFile>, target: BackupServerFileTarget?): Int {
        if (target == null) return 0
        var count = 0
        for (file in files) {
            val local = readLocal(target, file.path)
            if (local != null) {
                val merged = BackupServerConfigMerge.merge(local, file.bytes, useArchiveForConflicts = false)
                count += merged?.conflicts ?: 0
            }
        }
        return count
    }

    private fun readLocal(target: BackupServerFileTarget, path: String): ByteArray? =
        try {
            target.read(path)
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
}

/** Legacy preference key conversion (`oc.providerKeys.v1.*` and `oc.claudeGateway.v1.*`). */
internal object LegacyBackupMapping {
    const val LEGACY_KEY_RING_PREFIX: String = "oc.providerKeys.v1."
    const val LEGACY_GATEWAY_PREFIX: String = "oc.claudeGateway.v1."
    private const val SEPARATOR_DOT = "."

    fun isLegacyKeyRingKey(key: String): Boolean = key.startsWith(LEGACY_KEY_RING_PREFIX)

    fun normalSettings(settings: Map<String, String>): Map<String, String> =
        settings.filterKeys { !isLegacyKeyRingKey(it) }

    /** Splits `<profileId>.<providerId>` preferring the longest saved profile id so dotted ids never mis-split. */
    fun splitLegacySuffix(suffix: String, knownProfileIds: Collection<String>): Pair<String, String>? {
        val known =
            knownProfileIds
                .filter { id -> id.isNotEmpty() && suffix.startsWith(id + SEPARATOR_DOT) }
                .maxByOrNull { it.length }
        if (known != null) {
            val provider = suffix.substring(known.length + 1)
            return if (provider.isNotEmpty()) known to provider else null
        }
        val dot = suffix.indexOf('.')
        return if (dot > 0) {
            val profile = suffix.substring(0, dot)
            val provider = suffix.substring(dot + 1)
            if (provider.isNotEmpty()) profile to provider else null
        } else {
            null
        }
    }

    /** Legacy `oc.providerKeys.v1` triples `(profileId, providerId, rawJson)` sorted by preference key. */
    fun legacyKeyRingTargets(
        settings: Map<String, String>,
        knownProfileIds: Collection<String>,
    ): List<Triple<String, String, String>> =
        settings.toSortedMap().mapNotNull { (key, value) ->
            if (!isLegacyKeyRingKey(key)) {
                null
            } else {
                val suffix = key.removePrefix(LEGACY_KEY_RING_PREFIX)
                splitLegacySuffix(suffix, knownProfileIds)?.let { (profileId, providerId) ->
                    Triple(profileId, providerId, value)
                }
            }
        }

    /** Builds the Native gateway binding metadata of a legacy `oc.claudeGateway.v1` preference (never holds keys). */
    fun gatewayBinding(providerId: String, raw: String?): ClaudeGatewayBinding? {
        val pref = ClaudeGatewayPreferenceCodec.parse(raw) ?: return null
        val template = BuiltinProviderTemplates.byId(providerId)?.protocol
        val protocol =
            when {
                pref.useNativeAnthropic == true -> ClaudeUpstreamProtocol.AnthropicMessages
                template != null -> upstreamProtocol(template)
                pref.providerBaseUrl.contains("anthropic", ignoreCase = true) ->
                    ClaudeUpstreamProtocol.AnthropicMessages
                else -> ClaudeUpstreamProtocol.ChatCompletions
            }
        val model = pref.sonnetModel.ifBlank { pref.opusModel.ifBlank { pref.haikuModel } }
        val base = pref.providerBaseUrl.ifBlank { pref.baseUrl }
        return if (base.isBlank()) {
            null
        } else {
            ClaudeGatewayBinding(
                protocol = protocol,
                baseUrl = base,
                model = model,
                auth = pref.auth,
                nativeAnthropicBase = pref.baseUrl.takeIf { it != base },
            )
        }
    }

    private fun upstreamProtocol(protocol: ProviderWireProtocol): ClaudeUpstreamProtocol =
        when (protocol) {
            ProviderWireProtocol.ChatCompletions -> ClaudeUpstreamProtocol.ChatCompletions
            ProviderWireProtocol.Responses -> ClaudeUpstreamProtocol.Responses
            ProviderWireProtocol.Anthropic -> ClaudeUpstreamProtocol.AnthropicMessages
            ProviderWireProtocol.Google -> ClaudeUpstreamProtocol.ChatCompletions
        }
}

/** Canonical string encoding of Native preferences shared by conflict comparison and read-after-write checks. */
internal object BackupPrefCodec {
    fun encodePref(pref: PrefValue): String? =
        when (pref) {
            is PrefValue.Str -> pref.value
            is PrefValue.Bool -> pref.value.toString()
            is PrefValue.Int64 -> pref.value.toString()
            is PrefValue.Dbl -> pref.value.toString()
            is PrefValue.StrList -> JsonArray(pref.value.map(::JsonPrimitive)).toString()
            is PrefValue.Undecodable -> null
        }

    /**
     * Stages one typed preference write. Returns false without touching [edit] when [value] cannot be represented
     * in the existing type (or when an undecodable value would be overwritten), so callers count a clean failure.
     */
    fun putPref(edit: PrefEdit, key: String, value: String, existing: PrefValue?): Boolean =
        when (existing) {
            is PrefValue.Bool -> putTypedBool(edit, key, value)
            is PrefValue.Int64 -> putTypedLong(edit, key, value)
            is PrefValue.Dbl -> putTypedDouble(edit, key, value)
            is PrefValue.StrList -> putTypedList(edit, key, value)
            is PrefValue.Undecodable -> false
            is PrefValue.Str -> {
                edit.putString(key, value)
                true
            }
            null -> putInferred(edit, key, value)
        }

    private fun putTypedBool(edit: PrefEdit, key: String, value: String): Boolean {
        val parsed = value.toBooleanStrictOrNull()
        if (parsed != null) edit.putBool(key, parsed)
        return parsed != null
    }

    private fun putTypedLong(edit: PrefEdit, key: String, value: String): Boolean {
        val parsed = value.toLongOrNull()
        if (parsed != null) edit.putLong(key, parsed)
        return parsed != null
    }

    private fun putTypedDouble(edit: PrefEdit, key: String, value: String): Boolean {
        val parsed = value.toDoubleOrNull()?.takeIf { it.isFinite() }
        if (parsed != null) edit.putDouble(key, parsed)
        return parsed != null
    }

    private fun putTypedList(edit: PrefEdit, key: String, value: String): Boolean {
        val parsed = parseStringList(value)
        if (parsed != null) edit.putStringList(key, parsed)
        return parsed != null
    }

    private fun putInferred(edit: PrefEdit, key: String, value: String): Boolean {
        val boolValue = value.toBooleanStrictOrNull()
        val longValue = value.toLongOrNull()?.takeIf { it.toString() == value }
        val doubleValue =
            value.toDoubleOrNull()?.takeIf {
                it.isFinite() && it.toString() == value && value.any { c -> c == '.' || c == 'e' || c == 'E' }
            }
        val listValue = if (value.startsWith("[")) parseStringList(value) else null
        return when {
            boolValue != null -> {
                edit.putBool(key, boolValue)
                true
            }
            longValue != null -> {
                edit.putLong(key, longValue)
                true
            }
            doubleValue != null -> {
                edit.putDouble(key, doubleValue)
                true
            }
            listValue != null -> {
                edit.putStringList(key, listValue)
                true
            }
            else -> {
                edit.putString(key, value)
                true
            }
        }
    }

    private fun parseStringList(raw: String): List<String>? {
        val array = parseJsonElement(raw) as? JsonArray ?: return null
        val strings = array.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
        return if (strings.size == array.size) strings else null
    }
}

/** Pure extraction of read-only message counts and text bubbles from chat JSON. */
internal object ShelfJsonCodec {
    private const val FIELD_MESSAGES = "messages"
    private const val FIELD_DATA = "data"
    private const val FIELD_TEXT = "text"
    private const val FIELD_TYPE = "type"
    private const val FIELD_CONTENT = "content"
    private const val FIELD_PARTS = "parts"
    private const val FIELD_ROLE = "role"
    private const val ROLE_USER = "user"
    private const val ROLE_ASSISTANT = "assistant"
    private const val ROLE_SYSTEM = "system"
    private const val ROLE_TOOL = "tool"
    private const val ROLE_OTHER = "other"

    fun messageCountOf(content: String): Int = messagesArray(content)?.size ?: 0

    /** Extracts `(role, text)` pairs from one shelf chat JSON without loading binary parts. */
    fun shelfMessages(content: String): List<Pair<String, String>> =
        messagesArray(content).orEmpty().mapNotNull(::shelfMessageOf)

    private fun shelfMessageOf(element: JsonElement): Pair<String, String>? {
        val obj = element as? JsonObject ?: return null
        val text = messageText(obj)?.trim()
        return if (text.isNullOrEmpty()) null else roleOf(obj) to text
    }

    private fun roleOf(obj: JsonObject): String {
        val raw = (obj[FIELD_ROLE] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            ?: obj.string(FIELD_TYPE)
            ?: ROLE_OTHER
        return when (raw.lowercase()) {
            ROLE_USER -> ROLE_USER
            ROLE_ASSISTANT -> ROLE_ASSISTANT
            ROLE_SYSTEM -> ROLE_SYSTEM
            ROLE_TOOL -> ROLE_TOOL
            else -> ROLE_OTHER
        }
    }

    private fun messageText(obj: JsonObject): String? =
        obj.string(FIELD_TEXT)?.takeIf { it.isNotBlank() }
            ?: (obj[FIELD_PARTS] as? JsonArray)?.let(::textFromParts)
            ?: textFromContent(obj[FIELD_CONTENT])

    private fun textFromParts(parts: JsonArray): String? =
        parts
            .mapNotNull { item ->
                val obj = item as? JsonObject
                if (obj?.string(FIELD_TYPE) == FIELD_TEXT || obj?.get(FIELD_TYPE) == null) {
                    obj?.string(FIELD_TEXT)
                } else {
                    null
                }
            }
            .joinToString("\n\n")
            .takeIf { it.isNotBlank() }

    private fun textFromContent(content: JsonElement?): String? =
        when (content) {
            is JsonPrimitive -> content.contentOrNull
            is JsonArray -> textFromParts(content)
            else -> null
        }

    private fun messagesArray(content: String): JsonArray? {
        val root = parseJsonElement(content) as? JsonObject ?: return null
        return (root[FIELD_MESSAGES] as? JsonArray)
            ?: (root[FIELD_DATA] as? JsonObject)?.get(FIELD_MESSAGES) as? JsonArray
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}


/** Window and 500-cap selection of metadata summaries before fetching full session transfers from the server. */
internal object ExportWindowSupport {
    private const val DAY_MILLIS = 86_400_000L

    fun selectChats(options: BackupExportOptions, chats: List<BackupChatInput>): Pair<List<BackupChatInput>, Int> {
        val cutoff = if (options.days > 0) options.nowEpochMillis - options.days * DAY_MILLIS else null
        val selected =
            chats.filter { chat ->
                val activity = chat.activity()
                activity == null || cutoff == null || activity >= cutoff
            }
        val capped =
            selected
                .sortedWith(compareByDescending<BackupChatInput> { it.activity() ?: Long.MIN_VALUE }.thenBy { it.id })
                .take(BackupFormat.MAX_CHATS)
        return capped to selected.size
    }
}

internal fun parseJsonElement(raw: String): JsonElement? =
    try {
        Json.parseToJsonElement(raw)
    } catch (_: IllegalArgumentException) {
        null
    }

internal fun chatMessagesOf(content: String): List<JsonObject> {
    val root = parseJsonElement(content) as? JsonObject ?: return emptyList()
    val array = (root["messages"] as? JsonArray) ?: (root["data"] as? JsonObject)?.get("messages") as? JsonArray
    return array?.filterIsInstance<JsonObject>().orEmpty()
}

internal fun readBackupArchive(file: File, staging: File): BackupPortResult<BackupArchiveData> =
    try {
        BackupPortResult.Ok(BackupZipReader.read(file, staging))
    } catch (rejected: BackupZipReader.BackupFormatRejected) {
        BackupPortResult.Refused(AndroidBackupMapping.problemOf(rejected.failure))
    } catch (_: BackupLimitExceeded) {
        BackupPortResult.Refused(BackupProblem.Damaged)
    } catch (_: IOException) {
        BackupPortResult.Refused(BackupProblem.Damaged)
    }
