package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Hidden built-in provider template storage (`oc.hiddenProviderTemplates.v1.<profileId>`, legacy string list). */
public object ProviderVisibilityRules {
    private const val MAX_TEMPLATE_ID_LENGTH = 48
    private val TEMPLATE_ID = Regex("^[a-zA-Z0-9._-]{1,$MAX_TEMPLATE_ID_LENGTH}$")

    /** True when [id] is a valid built-in template id. */
    public fun validTemplateId(id: String): Boolean = TEMPLATE_ID.matches(id)

    /** Normalizes hidden ids: trimmed, valid, de-duplicated, sorted (legacy stores a sorted set). */
    public fun normalizeHidden(ids: Iterable<String>): List<String> =
        ids.map { it.trim() }.filter(::validTemplateId).distinct().sorted()

    /**
     * Maps the legacy preference value (a string list, or a JSON array string written by older builds) to the
     * sorted valid hidden template ids.
     */
    public fun mapLegacy(rawList: List<String>?, rawString: String?): List<String> {
        if (rawList != null) return normalizeHidden(rawList)
        val parsed =
            try {
                (Json.parseToJsonElement(rawString.orEmpty()) as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.contentOrNull }
                    .orEmpty()
            } catch (_: IllegalArgumentException) {
                emptyList()
            }
        return normalizeHidden(parsed)
    }
}

/** Reads and writes the hidden built-in provider templates of one profile in Native prefs. */
public class ProviderVisibilityStore(private val prefs: ProviderPrefs) {

    /** Returns the hidden template ids of [profileId] (valid ids only). */
    public fun hidden(profileId: String): Set<String> {
        val key = hiddenKey(profileId)
        return ProviderVisibilityRules.mapLegacy(prefs.stringList(key), prefs.string(key)).toSet()
    }

    /** True when [templateId] is visible for [profileId]. */
    public fun isVisible(profileId: String, templateId: String): Boolean = templateId !in hidden(profileId)

    /** Replaces the hidden set of [profileId] (normalized, sorted, stored as a string list). */
    public suspend fun setHidden(profileId: String, ids: Set<String>): Outcome<Unit> {
        val normalized = ProviderVisibilityRules.normalizeHidden(ids)
        val key = hiddenKey(profileId)
        return if (normalized.isEmpty()) {
            prefs.commit { remove(key) }
        } else {
            prefs.commit { putStringList(key, normalized) }
        }
    }

    /** Hides one template id for [profileId]. */
    public suspend fun hide(profileId: String, templateId: String): Outcome<Unit> =
        setHidden(profileId, hidden(profileId) + templateId)

    /** Restores every hidden template for [profileId]. */
    public suspend fun restoreAll(profileId: String): Outcome<Unit> = setHidden(profileId, emptySet())

    private fun hiddenKey(profileId: String): String = PREFIX + profileId

    /** Pref key prefix. */
    public companion object {
        /** Pref key prefix `oc.hiddenProviderTemplates.v1.<profileId>`. */
        public const val PREFIX: String = "oc.hiddenProviderTemplates.v1."
    }
}
