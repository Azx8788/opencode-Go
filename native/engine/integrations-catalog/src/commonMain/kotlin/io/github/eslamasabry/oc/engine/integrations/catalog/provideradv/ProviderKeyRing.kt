package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.failed
import io.github.eslamasabry.oc.core.common.ok
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlin.time.Clock

/** Storage keys of the Native provider key ring. */
public object ProviderKeyRingKeys {
    /** Metadata pref prefix: `oc.providerRing.v1.<profileId>.<providerId>`. */
    public const val META_PREFIX: String = "oc.providerRing.v1."

    /** Secret name prefix: `oc.providerRingKey.<profileId>.<entryId>` (values live only in SecretStore). */
    public const val SECRET_PREFIX: String = "oc.providerRingKey."

    /** Metadata pref key of one profile + provider ring. */
    public fun meta(profileId: String, providerId: String): String = "$META_PREFIX$profileId.$providerId"

    /** Secret-store name of one ring entry. */
    public fun secret(profileId: String, entryId: String): String = "$SECRET_PREFIX$profileId.$entryId"
}

/** Why a key-ring label or key value is refused before any write. */
public enum class ProviderKeyRingProblem {
    /** The display name is empty after trimming. */
    LabelMissing,

    /** The display name is longer than 80 characters or contains control characters. */
    LabelTooLong,

    /** The key is empty, longer than 4096 characters, or contains control characters. */
    KeyInvalid,

    /** Stored ring metadata could not be decoded. */
    CorruptMetadata,
}

/** Pure validation rules for key-ring entries. */
public object ProviderKeyRingRules {
    private const val MAX_LABEL_LENGTH = 80
    private const val MAX_KEY_LENGTH = 4096
    private const val MAX_ID_LENGTH = 48
    private val ENTRY_ID = Regex("^[a-zA-Z0-9_-]{1,$MAX_ID_LENGTH}$")

    /** The first problem with [label]/[rawKey], or null when they can be saved. */
    public fun problem(label: String, rawKey: String): ProviderKeyRingProblem? {
        val name = label.trim()
        val key = normalizeProviderKey(rawKey)
        return when {
            name.isEmpty() -> ProviderKeyRingProblem.LabelMissing
            name.length > MAX_LABEL_LENGTH || name.any { it.isISOControl() } -> ProviderKeyRingProblem.LabelTooLong
            key.isEmpty() || key.length > MAX_KEY_LENGTH || key.any { it.isISOControl() } ->
                ProviderKeyRingProblem.KeyInvalid
            else -> null
        }
    }

    /** True when [id] is a valid ring entry id. */
    public fun validEntryId(id: String): Boolean = ENTRY_ID.matches(id)
}

/** One named provider key entry; metadata only (the key value lives in SecretStore and is never a field here). */
public data class ProviderKeyEntry(
    /** Stable entry id. */
    public val id: String,
    /** Display name (1..80 characters). */
    public val label: String,
    /** Secret-store name holding the key value. */
    public val secretName: String,
    /** Masked preview such as `sk-…1234`; never the full key. */
    public val preview: String,
    /** Creation timestamp in epoch milliseconds. */
    public val createdAtMs: Long,
    /** Last update timestamp in epoch milliseconds. */
    public val updatedAtMs: Long,
    /** Last test outcome (`"ok"` or `"failed"`), or null when never tested. */
    public val lastStatus: String? = null,
)

/** The key ring of one profile + provider: ordered entries and the active entry id. */
public data class ProviderKeyRing(
    /** Active entry id; null exactly when [keys] is empty. */
    public val activeId: String?,
    /** Entries in insertion order. */
    public val keys: List<ProviderKeyEntry>,
) {
    /** True when the invariant "non-empty ring has exactly one existing active id" holds. */
    public val invariantOk: Boolean
        get() = if (keys.isEmpty()) activeId == null else keys.any { it.id == activeId }
}

/** Result of removing one entry, telling the caller whether the active key changed. */
public data class RemoveKeyResult(
    /** Id that was removed. */
    public val removedId: String,
    /** New active id after removal (null when the ring became empty). */
    public val newActiveId: String?,
    /** True when the removed entry was the active one. */
    public val activeChanged: Boolean,
)

/** Result of importing a legacy key ring; contains metadata only, never key values. */
public data class LegacyRingImportResult(
    /** Newly imported entries. */
    public val imported: List<ProviderKeyEntry>,
    /** Active id after the import. */
    public val activeId: String?,
    /** Raw legacy items skipped by the parser. */
    public val skippedCount: Int,
    /** Legacy item ids whose key value could not be resolved (nothing was written for them). */
    public val missingKeyIds: List<String>,
)

/** JSON codec for ring metadata (no key values are ever encoded here). */
public object ProviderKeyRingCodec {
    private const val FIELD_ACTIVE = "activeId"
    private const val FIELD_KEYS = "keys"
    private const val FIELD_ID = "id"
    private const val FIELD_LABEL = "label"
    private const val FIELD_SECRET = "secretName"
    private const val FIELD_PREVIEW = "preview"
    private const val FIELD_CREATED = "createdAtMs"
    private const val FIELD_UPDATED = "updatedAtMs"
    private const val FIELD_STATUS = "lastStatus"

    /** Encodes [ring] to JSON. */
    public fun encode(ring: ProviderKeyRing): String =
        buildJsonObject {
            ring.activeId?.let { put(FIELD_ACTIVE, it) }
            put(
                FIELD_KEYS,
                buildJsonArray {
                    for (entry in ring.keys) {
                        add(
                            buildJsonObject {
                                put(FIELD_ID, entry.id)
                                put(FIELD_LABEL, entry.label)
                                put(FIELD_SECRET, entry.secretName)
                                put(FIELD_PREVIEW, entry.preview)
                                put(FIELD_CREATED, entry.createdAtMs)
                                put(FIELD_UPDATED, entry.updatedAtMs)
                                entry.lastStatus?.let { put(FIELD_STATUS, it) }
                            },
                        )
                    }
                },
            )
        }.toString()

    /** Decodes ring metadata, returning null when the JSON is malformed or breaks the active-id invariant. */
    public fun decode(raw: String): ProviderKeyRing? {
        val root = parseObject(raw)
        val array = root?.get(FIELD_KEYS) as? JsonArray
        val keys = array?.mapNotNull(::parseEntry)
        val active = (root?.get(FIELD_ACTIVE) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
        return if (array != null && keys != null && keys.size == array.size) {
            ProviderKeyRing(active, keys).takeIf { it.invariantOk }
        } else {
            null
        }
    }

    private fun parseObject(raw: String): JsonObject? =
        try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun parseEntry(element: JsonElement): ProviderKeyEntry? {
        val obj = element as? JsonObject ?: return null
        val id = obj.stringField(FIELD_ID)
        val label = obj.stringField(FIELD_LABEL)
        val secret = obj.stringField(FIELD_SECRET)
        val preview = obj.stringField(FIELD_PREVIEW)
        val created = obj.longField(FIELD_CREATED)
        val updated = obj.longField(FIELD_UPDATED)
        val present = listOf(id, label, secret, preview, created, updated).all { it != null }
        return if (id != null && present && ProviderKeyRingRules.validEntryId(id)) {
            ProviderKeyEntry(
                id = id,
                label = label.orEmpty(),
                secretName = secret.orEmpty(),
                preview = preview.orEmpty(),
                createdAtMs = created ?: 0L,
                updatedAtMs = updated ?: 0L,
                lastStatus = obj.stringField(FIELD_STATUS),
            )
        } else {
            null
        }
    }

    private fun JsonObject.stringField(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.longField(name: String): Long? =
        (this[name] as? JsonPrimitive)?.content?.trim()?.toLongOrNull()
}

/**
 * Native named provider key ring: keys live only in [ProviderSecrets] (`oc.providerRingKey.<profileId>.<entryId>`),
 * metadata (labels, masked previews, active id) lives in prefs (`oc.providerRing.v1.<profileId>.<providerId>`).
 * Switching the active key never touches model selection or any other preference.
 */
public class ProviderKeyRingStore(
    private val prefs: ProviderPrefs,
    private val secrets: ProviderSecrets,
    private val clock: Clock,
    private val newId: () -> String,
    private val registerSecret: (String) -> Unit,
    private val legacyKeyFallback: suspend (profileId: String, providerId: String) -> String? = { _, _ -> null },
) {
    private val lane = Mutex()

    /** Reads the ring metadata of [profileId] + [providerId]; null when no ring was created yet. */
    public suspend fun ring(profileId: String, providerId: String): Outcome<ProviderKeyRing?> {
        val raw = prefs.string(ProviderKeyRingKeys.meta(profileId, providerId))
        val decoded = raw?.let(ProviderKeyRingCodec::decode)
        return when {
            raw == null -> null.ok()
            decoded == null -> Failure.StorageRefused().failed()
            else -> decoded.ok()
        }
    }

    /** Adds a named key: validates, registers and writes the secret first, then commits metadata atomically. */
    public suspend fun add(
        profileId: String,
        providerId: String,
        label: String,
        rawKey: String,
    ): Outcome<ProviderKeyEntry> =
        lane.withLock {
            if (ProviderKeyRingRules.problem(label, rawKey) != null) return@withLock Failure.StorageRefused().failed()
            val existing = when (val read = ring(profileId, providerId)) {
                is Outcome.Failed -> return@withLock read
                is Outcome.Ok -> read.value ?: ProviderKeyRing(null, emptyList())
            }
            val id = newId()
            if (!ProviderKeyRingRules.validEntryId(id) || existing.keys.any { it.id == id }) {
                return@withLock Failure.StorageRefused().failed()
            }
            val key = normalizeProviderKey(rawKey)
            val secretName = ProviderKeyRingKeys.secret(profileId, id)
            registerSecret(key)
            val written = secrets.write(secretName, key)
            if (written is Outcome.Failed) return@withLock written
            val now = clock.now().toEpochMilliseconds()
            val entry =
                ProviderKeyEntry(
                    id = id,
                    label = label.trim(),
                    secretName = secretName,
                    preview = maskProviderKey(key),
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            val updated = existing.copy(activeId = existing.activeId ?: id, keys = existing.keys + entry)
            val committed = writeRingMetadata(prefs, profileId, providerId, updated)
            if (committed is Outcome.Failed) {
                secrets.delete(secretName)
                return@withLock committed
            }
            entry.ok()
        }

    /** Renames one entry without touching its secret or active id. */
    public suspend fun rename(profileId: String, providerId: String, entryId: String, newLabel: String): Outcome<Unit> =
        lane.withLock {
            val name = newLabel.trim()
            if (name.isEmpty() || name.length > MAX_LABEL_LENGTH || name.any { it.isISOControl() }) {
                return@withLock Failure.StorageRefused().failed()
            }
            mutate(profileId, providerId) { ring ->
                if (ring.keys.none { it.id == entryId }) return@mutate null
                val now = clock.now().toEpochMilliseconds()
                ring.copy(
                    keys =
                        ring.keys.map {
                            if (it.id == entryId) it.copy(label = name, updatedAtMs = now) else it
                        },
                )
            }
        }

    /** Selects [entryId] as the active key; model selection and other preferences are untouched. */
    public suspend fun select(profileId: String, providerId: String, entryId: String): Outcome<Unit> =
        lane.withLock {
            mutate(profileId, providerId) { ring ->
                if (ring.keys.none { it.id == entryId }) null else ring.copy(activeId = entryId)
            }
        }

    /** Removes [entryId]; if it was active, the next entry (or null) becomes active and the result reports it. */
    public suspend fun remove(profileId: String, providerId: String, entryId: String): Outcome<RemoveKeyResult> =
        lane.withLock {
            val existing = when (val read = ring(profileId, providerId)) {
                is Outcome.Failed -> return@withLock read
                is Outcome.Ok -> read.value
            }
            val target = existing?.keys?.firstOrNull { it.id == entryId }
            if (existing == null || target == null) return@withLock Failure.StorageRefused().failed()
            val remaining = existing.keys.filter { it.id != entryId }
            val wasActive = existing.activeId == entryId
            val newActive = if (wasActive) remaining.firstOrNull()?.id else existing.activeId
            val updated = ProviderKeyRing(newActive, remaining)
            val committed = writeRingMetadata(prefs, profileId, providerId, updated)
            if (committed is Outcome.Failed) return@withLock committed
            val deleted = secrets.delete(target.secretName)
            if (deleted is Outcome.Failed) return@withLock deleted
            RemoveKeyResult(entryId, newActive, wasActive).ok()
        }

    /** Records a non-sensitive test status (`"ok"` / `"failed"`) for [entryId]. */
    public suspend fun recordTestResult(
        profileId: String,
        providerId: String,
        entryId: String,
        ok: Boolean,
    ): Outcome<Unit> =
        lane.withLock {
            mutate(profileId, providerId) { ring ->
                if (ring.keys.none { it.id == entryId }) return@mutate null
                val now = clock.now().toEpochMilliseconds()
                val status = if (ok) STATUS_OK else STATUS_FAILED
                ring.copy(
                    keys =
                        ring.keys.map {
                            if (it.id == entryId) it.copy(lastStatus = status, updatedAtMs = now) else it
                        },
                )
            }
        }

    /**
     * Returns the active key value of [profileId] + [providerId]. When no ring exists the legacy single-key fallback
     * is consulted; once a ring exists its active entry is authoritative and a missing secret fails instead of
     * falling back silently.
     */
    public suspend fun activeKey(profileId: String, providerId: String): Outcome<String?> {
        val read = ring(profileId, providerId)
        if (read is Outcome.Failed) return read
        val current = (read as Outcome.Ok).value
        return when {
            current == null -> {
                val legacy = legacyKeyFallback(profileId, providerId)
                if (legacy != null) registerSecret(legacy)
                legacy.ok()
            }
            current.keys.isEmpty() -> null.ok()
            else -> {
                val active = current.keys.firstOrNull { it.id == current.activeId }
                if (active == null) Failure.StorageRefused().failed()
                else readRingSecret(secrets, active.secretName, registerSecret)
            }
        }
    }

    /** Reads the key value of a specific [entryId] from the secret store. */
    public suspend fun keyValue(profileId: String, providerId: String, entryId: String): Outcome<String?> {
        val read = ring(profileId, providerId)
        if (read is Outcome.Failed) return read
        val entry = (read as Outcome.Ok).value?.keys?.firstOrNull { it.id == entryId }
        return if (entry == null) {
            Failure.StorageRefused().failed()
        } else {
            readRingSecret(secrets, entry.secretName, registerSecret)
        }
    }

    /**
     * Imports a legacy `oc.providerKeys.v1.<profileId>.<providerId>` JSON value: parses and validates everything
     * first, resolves each key value through the inline field or [keyFileReader], writes every secret before one
     * atomic metadata commit, and rolls back newly written secrets on failure. No half-written ring is left behind.
     */
    public suspend fun importLegacy(
        profileId: String,
        providerId: String,
        rawLegacyJson: String,
        keyFileReader: suspend (path: String) -> String? = { null },
    ): Outcome<LegacyRingImportResult> =
        lane.withLock {
            val parsed = LegacyProviderKeyRingReader.parse(rawLegacyJson)
            val read = ring(profileId, providerId)
            if (parsed !is LegacyKeyRingParse.Ok) return@withLock Failure.StorageRefused().failed()
            if (read is Outcome.Failed) return@withLock read
            val existing = (read as Outcome.Ok).value ?: ProviderKeyRing(null, emptyList())
            val now = clock.now().toEpochMilliseconds()
            val resolved = resolveLegacyPending(profileId, existing.keys, parsed.items, now, keyFileReader)
            val pending = resolved.first
            val writtenNames = mutableListOf<String>()
            val written = writeLegacySecrets(pending, registerSecret, secrets, writtenNames)
            if (written is Outcome.Failed) {
                rollbackSecrets(secrets, writtenNames)
                return@withLock written
            }
            val newKeys = existing.keys + pending.map { it.first }
            val legacyActive = parsed.activeId?.takeIf { candidate -> newKeys.any { it.id == candidate } }
            val updated = ProviderKeyRing(existing.activeId ?: legacyActive ?: newKeys.firstOrNull()?.id, newKeys)
            val committed = writeRingMetadata(prefs, profileId, providerId, updated)
            if (committed is Outcome.Failed) {
                rollbackSecrets(secrets, writtenNames)
                return@withLock committed
            }
            LegacyRingImportResult(pending.map { it.first }, updated.activeId, parsed.skipped, resolved.second).ok()
        }

    private suspend fun mutate(
        profileId: String,
        providerId: String,
        transform: (ProviderKeyRing) -> ProviderKeyRing?,
    ): Outcome<Unit> {
        val read = ring(profileId, providerId)
        return when (read) {
            is Outcome.Failed -> read
            is Outcome.Ok -> {
                val next = read.value?.let(transform)
                if (next == null) Failure.StorageRefused().failed()
                else writeRingMetadata(prefs, profileId, providerId, next)
            }
        }
    }

    private companion object {
        private const val MAX_LABEL_LENGTH = 80
        private const val MAX_KEY_LENGTH = 4096
        private const val STATUS_OK = "ok"
        private const val STATUS_FAILED = "failed"
    }
}

private suspend fun readRingSecret(
    secrets: ProviderSecrets,
    secretName: String,
    registerSecret: (String) -> Unit,
): Outcome<String?> {
    val read = secrets.read(secretName)
    return when (read) {
        is Outcome.Failed -> read
        is Outcome.Ok -> {
            val value = read.value
            if (value == null) {
                Failure.SecretUnavailable().failed()
            } else {
                registerSecret(value)
                value.ok()
            }
        }
    }
}

private suspend fun writeRingMetadata(
    prefs: ProviderPrefs,
    profileId: String,
    providerId: String,
    ring: ProviderKeyRing,
): Outcome<Unit> =
    prefs.commit { putString(ProviderKeyRingKeys.meta(profileId, providerId), ProviderKeyRingCodec.encode(ring)) }

private suspend fun resolveLegacyPending(
    profileId: String,
    existingKeys: List<ProviderKeyEntry>,
    items: List<LegacyKeyRingItem>,
    now: Long,
    keyFileReader: suspend (path: String) -> String?,
): Pair<List<Pair<ProviderKeyEntry, String>>, List<String>> {
    val missing = mutableListOf<String>()
    val pending = mutableListOf<Pair<ProviderKeyEntry, String>>()
    for (item in items) {
        if (existingKeys.any { it.id == item.id }) continue
        val rawKey = item.inlineKey ?: keyFileReader(item.path)?.let(::normalizeProviderKey)
        val key =
            rawKey?.takeIf {
                it.isNotEmpty() && it.length <= MAX_IMPORT_KEY_LENGTH && it.none { c -> c.isISOControl() }
            }
        if (key == null) {
            missing += item.id
        } else {
            val entry =
                ProviderKeyEntry(
                    id = item.id,
                    label = item.label,
                    secretName = ProviderKeyRingKeys.secret(profileId, item.id),
                    preview = maskProviderKey(key),
                    createdAtMs = now,
                    updatedAtMs = now,
                )
            pending += entry to key
        }
    }
    return pending to missing
}

private suspend fun writeLegacySecrets(
    pending: List<Pair<ProviderKeyEntry, String>>,
    registerSecret: (String) -> Unit,
    secrets: ProviderSecrets,
    writtenNames: MutableList<String>,
): Outcome<Unit> {
    for ((entry, key) in pending) {
        registerSecret(key)
        val write = secrets.write(entry.secretName, key)
        if (write is Outcome.Failed) return write
        writtenNames += entry.secretName
    }
    return Unit.ok()
}

private suspend fun rollbackSecrets(secrets: ProviderSecrets, names: List<String>) {
    for (name in names) secrets.delete(name)
}

private const val MAX_IMPORT_KEY_LENGTH = 4096
