package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Why a legacy `oc.providerKeys.v1.` value could not be parsed. */
public enum class LegacyKeyRingProblem {
    /** The stored value is not valid JSON or not a JSON object. */
    CorruptJson,

    /** The JSON object has no `keys` array. */
    MissingKeysArray,
}

/** One validated legacy key-ring item (metadata only; [inlineKey] is never printed by [toString]). */
public data class LegacyKeyRingItem(
    /** Legacy entry id (`[a-zA-Z0-9_-]{1,48}`). */
    public val id: String,
    /** Trimmed display name (1..80 characters). */
    public val label: String,
    /** Absolute server key-file path the legacy entry points at. */
    public val path: String,
    /** Optional inline key value found in the JSON (never printed). */
    public val inlineKey: String? = null,
) {
    /** Prints metadata only; never the inline key. */
    override fun toString(): String =
        "LegacyKeyRingItem(id=$id, label=$label, path=$path, hasInlineKey=${inlineKey != null})"
}

/** Result of parsing a legacy `oc.providerKeys.v1.<profileId>.<providerId>` preference value. */
public sealed interface LegacyKeyRingParse {
    /** Valid items in legacy order, the valid active id (or null) and how many raw items were skipped. */
    public data class Ok(
        /** Validated entries in legacy order. */
        public val items: List<LegacyKeyRingItem>,
        /** Active entry id when it names an imported item. */
        public val activeId: String?,
        /** Count of raw entries dropped for invalid or duplicate fields. */
        public val skipped: Int,
    ) : LegacyKeyRingParse

    /** The value could not be parsed at all. */
    public data class Failed(public val problem: LegacyKeyRingProblem) : LegacyKeyRingParse
}

/**
 * Pure parser for the legacy Flutter key-ring preference (`lib/builtin/provider_key_ring_store.dart`):
 * `oc.providerKeys.v1.<profileId>.<providerId>` holds `{"keys":[{"id","name","path"}],"active":"<id>"}`.
 * Invalid items are skipped like the Dart store; corrupt JSON or a missing `keys` array fails without partial state.
 */
public object LegacyProviderKeyRingReader {
    private const val MAX_ID_LENGTH = 48
    private const val MAX_LABEL_LENGTH = 80
    private const val MAX_PATH_LENGTH = 512
    private const val MAX_KEY_LENGTH = 4096
    private const val MIN_PATH_LENGTH = 2
    private const val FORBIDDEN_PATH_CHAR_LOW = 0x20
    private const val FORBIDDEN_PATH_CHAR_DEL = 0x7f
    private val ENTRY_ID = Regex("^[a-zA-Z0-9_-]{1,$MAX_ID_LENGTH}$")

    /** Parses [raw] without touching storage or secrets. */
    public fun parse(raw: String): LegacyKeyRingParse {
        val root = decodeObject(raw)
        val keys = root?.get("keys") as? JsonArray
        return when {
            root == null -> LegacyKeyRingParse.Failed(LegacyKeyRingProblem.CorruptJson)
            keys == null -> LegacyKeyRingParse.Failed(LegacyKeyRingProblem.MissingKeysArray)
            else -> {
                val seenIds = mutableSetOf<String>()
                val seenPaths = mutableSetOf<String>()
                val items = keys.mapNotNull { parseItem(it, seenIds, seenPaths) }
                val active = activeOf(root, items)
                LegacyKeyRingParse.Ok(items, active, keys.size - items.size)
            }
        }
    }

    /** True when [path] is a safe absolute server key path (no traversal, no control characters or braces). */
    public fun validProviderKeyPath(path: String): Boolean {
        val safeChars =
            path.none {
                it.code < FORBIDDEN_PATH_CHAR_LOW || it.code == FORBIDDEN_PATH_CHAR_DEL || it == '{' || it == '}'
            }
        return path.startsWith("/") && path.length in MIN_PATH_LENGTH..MAX_PATH_LENGTH && safeChars &&
            path.split('/').none { it == "." || it == ".." }
    }

    /** True when [id] matches the legacy key-ring entry id grammar. */
    public fun validEntryId(id: String): Boolean = ENTRY_ID.matches(id)

    /** True when [label] is a valid trimmed display name (1..80 characters, no control characters). */
    public fun validLabel(label: String): Boolean =
        label.isNotEmpty() && label.length <= MAX_LABEL_LENGTH && label.none { it.isISOControl() }

    private fun decodeObject(raw: String): JsonObject? =
        try {
            Json.parseToJsonElement(raw) as? JsonObject
        } catch (_: IllegalArgumentException) {
            null
        }

    private fun parseItem(
        element: JsonElement,
        seenIds: MutableSet<String>,
        seenPaths: MutableSet<String>,
    ): LegacyKeyRingItem? {
        val obj = element as? JsonObject
        val id = obj?.stringField("id")
        val label = obj?.stringField("name")?.trim()
        val path = obj?.stringField("path")
        val valid =
            id != null && validEntryId(id) && label != null && validLabel(label) &&
                path != null && validProviderKeyPath(path) && seenIds.add(id) && seenPaths.add(path)
        return if (valid) {
            val inline =
                obj?.stringField("key")
                    ?.let(::normalizeProviderKey)
                    ?.takeIf { it.isNotEmpty() && it.length <= MAX_KEY_LENGTH }
            LegacyKeyRingItem(id, label.orEmpty(), path.orEmpty(), inline)
        } else {
            null
        }
    }

    private fun activeOf(root: JsonObject, items: List<LegacyKeyRingItem>): String? {
        val raw = root.stringField("active") ?: root.stringField("activeID")
        return raw?.takeIf { candidate -> items.any { it.id == candidate } }
    }

    private fun JsonObject.stringField(name: String): String? =
        (this[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
