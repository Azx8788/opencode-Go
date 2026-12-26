package io.github.eslamasabry.oc.android.backup

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** One conflicting key, with masked previews only (full secret values stay out of UI state). */
public data class BackupConflictItem(
    public val key: String,
    public val localPreview: String,
    public val archivePreview: String,
)

/** Which keys on this device differ from the archive (settings and secrets are separate groups). */
public object BackupConflicts {
    /** Returns the sorted conflicting keys between [current] and [incoming]. */
    public fun detect(
        current: Map<String, String>,
        incoming: Map<String, String>,
    ): List<BackupConflictItem> =
        current.keys.intersect(incoming.keys)
            .filter { current[it] != incoming[it] }
            .sorted()
            .map { BackupConflictItem(it, mask(current.getValue(it)), mask(incoming.getValue(it))) }

    /** Masks a value so conflict state never carries a full secret or long setting. */
    public fun mask(value: String, visibleTail: Int = 4): String =
        if (value.length <= visibleTail) "••••"
        else "••••" + value.takeLast(visibleTail)
}

/** Result of applying per-key conflict decisions. */
public data class BackupMergeResult(
    public val write: Map<String, String>,
    public val added: Int = 0,
    public val unchanged: Int = 0,
    public val appliedArchive: Int = 0,
    public val keptLocal: Int = 0,
    public val skipped: Int = 0,
)

/** Applies `KEEP_LOCAL` / `USE_ARCHIVE` / `SKIP` per key; settings and secrets use the same rules independently. */
public object BackupKeyValueMerge {
    /** Computes the values that must be written, without touching any store. */
    public fun merge(
        current: Map<String, String>,
        incoming: Map<String, String>,
        decisions: Map<String, ConflictDecision>,
    ): BackupMergeResult {
        val write = linkedMapOf<String, String>()
        var added = 0
        var unchanged = 0
        var appliedArchive = 0
        var keptLocal = 0
        var skipped = 0
        incoming.toSortedMap().forEach { (key, value) ->
            val local = current[key]
            when {
                local == null -> {
                    write[key] = value
                    added++
                }
                local == value -> unchanged++
                else ->
                    when (decisions[key] ?: ConflictDecision.KEEP_LOCAL) {
                        ConflictDecision.USE_ARCHIVE -> {
                            write[key] = value
                            appliedArchive++
                        }
                        ConflictDecision.KEEP_LOCAL -> keptLocal++
                        ConflictDecision.SKIP -> skipped++
                    }
            }
        }
        return BackupMergeResult(write, added, unchanged, appliedArchive, keptLocal, skipped)
    }
}

/** Result of merging an archived `opencode.json` provider map into the local one. */
public data class BackupServerMergeResult(
    public val bytes: ByteArray,
    public val changed: Boolean,
    public val conflicts: Int,
    public val keptConflicts: Int,
)

/** Merges provider definitions by provider ID, preserving non-provider local config untouched. */
public object BackupServerConfigMerge {
    /**
     * Returns null for JSONC, malformed JSON, mixed `provider`/`providers` keys or an unsupported shape, so the caller
     * falls back to a file-level decision instead of guessing.
     */
    public fun merge(
        current: ByteArray,
        incoming: ByteArray,
        useArchiveForConflicts: Boolean,
    ): BackupServerMergeResult? {
        val local = parse(current)
        val archive = parse(incoming)
        val key = if (local == null || archive == null) null else commonKey(local, archive)
        return if (local == null || archive == null || key == null) {
            null
        } else {
            mergeProviders(local, archive, key, useArchiveForConflicts, current)
        }
    }

    private fun commonKey(local: JsonObject, archive: JsonObject): String? {
        val localKey = providerKey(local)
        val archiveKey = providerKey(archive)
        return localKey?.takeIf { it == archiveKey }
    }

    private fun mergeProviders(
        local: JsonObject,
        archive: JsonObject,
        key: String,
        useArchiveForConflicts: Boolean,
        current: ByteArray,
    ): BackupServerMergeResult {
        val localProviders = local[key] as? JsonObject ?: JsonObject(emptyMap())
        val archiveProviders = archive[key] as? JsonObject ?: JsonObject(emptyMap())
        val merged = localProviders.toMutableMap()
        var conflicts = 0
        var keptConflicts = 0
        for ((id, definition) in archiveProviders) {
            val existing = merged[id]
            if (existing == null) {
                merged[id] = definition
            } else if (existing != definition) {
                conflicts++
                if (useArchiveForConflicts) merged[id] = definition else keptConflicts++
            }
        }
        val result = buildJsonObject {
            for ((field, value) in local) {
                if (field == key) put(key, JsonObject(merged.toSortedMap())) else put(field, value)
            }
            if (key !in local) put(key, JsonObject(merged.toSortedMap()))
        }.toString().toByteArray(Charsets.UTF_8)
        return BackupServerMergeResult(
            bytes = result,
            changed = !result.contentEquals(current),
            conflicts = conflicts,
            keptConflicts = keptConflicts,
        )
    }

    /** Counts provider IDs in one server config document (for preflight summaries). */
    public fun providerIds(bytes: ByteArray): Set<String> {
        val root = parse(bytes)
        val key = root?.let(::providerKey)
        return if (root == null || key == null) emptySet()
        else (root[key] as? JsonObject)?.keys.orEmpty()
    }

    private fun parse(bytes: ByteArray): JsonObject? =
        try {
            Json.parseToJsonElement(bytes.toString(Charsets.UTF_8)) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun providerKey(root: JsonObject): String? =
        when {
            "providers" in root && "provider" in root -> null
            "providers" in root -> "providers"
            "provider" in root -> "provider"
            else -> "providers"
        }
}

private fun JsonObject.toSortedMap(): Map<String, JsonElement> = toMap().toSortedMap()
