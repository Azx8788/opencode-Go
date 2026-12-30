package io.github.eslamasabry.oc.engine.settings.prefs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Phase 3.2: one imported font file (id is 32 lowercase hex characters; name is the original display name). */
public data class AppFontEntry(val id: String, val name: String)

/**
 * The stored `oc.appFonts` record (legacy Flutter `AppFontStore._read`/`_save`):
 * `{"selected":"defaultFont|serif|monospace|<id>","fonts":[{"id":"<32 hex>","name":"..."}]}`.
 *
 * When `oc.appFonts` is absent, the older single-font `oc.chatFont` record is read as the fallback:
 * `{"mode":"custom","id":"...","name":"..."}` or a preset mode. Unknown, malformed or partial records read as the
 * default selection with no fonts; font files stay untouched.
 */
public data class AppFontsState(
    val selected: String = DEFAULT_SELECTED,
    val fonts: List<AppFontEntry> = emptyList(),
    /** The chat-only font (message body); [CHAT_SAME_AS_APP] follows [selected]. */
    val chatSelected: String = CHAT_SAME_AS_APP,
) {
    public val selectedEntry: AppFontEntry? get() = fonts.firstOrNull { it.id == selected }
    public val selectedIsCustom: Boolean get() = fonts.any { it.id == selected }
    public val chatEntry: AppFontEntry? get() = fonts.firstOrNull { it.id == chatSelected }

    public fun encode(): String =
        buildJsonObject {
            put("selected", selected)
            put(
                "fonts",
                buildJsonArray {
                    fonts.forEach { font ->
                        add(
                            buildJsonObject {
                                put("id", font.id)
                                put("name", font.name)
                            }
                        )
                    }
                },
            )
            if (chatSelected != CHAT_SAME_AS_APP) put("chatSelected", chatSelected)
        }.toString()

    public companion object {
        public const val KEY: String = "oc.appFonts"
        public const val LEGACY_KEY: String = "oc.chatFont"
        public const val MAX_FONTS: Int = 16
        public const val MAX_BYTES: Long = 32L * 1024 * 1024
        public const val MAX_RECORD_CHARS: Int = 32768
        public const val DEFAULT_SELECTED: String = "defaultFont"
        public const val CHAT_SAME_AS_APP: String = "app"
        public val PRESETS: Set<String> = setOf("defaultFont", "serif", "monospace")
        public val EXTENSIONS: Set<String> = setOf("ttf", "otf", "ttc")
        private val ID = Regex("^[a-f0-9]{32}$")

        public fun validId(id: String): Boolean = ID.matches(id)

        public fun validName(name: String): Boolean {
            val trimmed = name.trim()
            return trimmed.isNotEmpty() && name.length <= 255
        }

        public fun validEntry(id: String?, name: String?): AppFontEntry? =
            if (id != null && name != null && validId(id) && validName(name)) AppFontEntry(id, name) else null

        public fun decode(raw: String?, legacyChatFont: String? = null): AppFontsState {
            if (raw == null) return decodeLegacy(legacyChatFont)
            val data = parseObject(raw, MAX_RECORD_CHARS) ?: return AppFontsState()
            val seen = LinkedHashSet<String>()
            val fonts = mutableListOf<AppFontEntry>()
            val list = data["fonts"] as? JsonArray
            if (list != null) {
                for (item in list) {
                    val record = item as? JsonObject ?: continue
                    val id = (record["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                    val name = (record["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                    val entry = validEntry(id, name) ?: continue
                    if (seen.add(entry.id)) fonts += entry
                    if (fonts.size == MAX_FONTS) break
                }
            }
            val selectedRaw = (data["selected"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val selected =
                if (selectedRaw != null && (selectedRaw in PRESETS || selectedRaw in seen)) selectedRaw
                else DEFAULT_SELECTED
            val chatRaw = (data["chatSelected"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val chatSelected =
                if (chatRaw != null && (chatRaw == CHAT_SAME_AS_APP || chatRaw in PRESETS || chatRaw in seen)) chatRaw
                else CHAT_SAME_AS_APP
            return AppFontsState(selected, fonts.toList(), chatSelected)
        }

        private fun decodeLegacy(raw: String?): AppFontsState {
            if (raw == null) return AppFontsState()
            val data = parseObject(raw, MAX_RECORD_CHARS) ?: return AppFontsState()
            val mode = (data["mode"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            if (mode == "custom") {
                val id = (data["id"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                val name = (data["name"] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
                val entry = validEntry(id, name) ?: return AppFontsState()
                // The old single chat font becomes the chat-only selection; the app font stays default.
                return AppFontsState(selected = DEFAULT_SELECTED, fonts = listOf(entry), chatSelected = entry.id)
            }
            return if (mode != null && mode in PRESETS) AppFontsState(chatSelected = mode) else AppFontsState()
        }

        private fun parseObject(raw: String, maxChars: Int): JsonObject? {
            if (raw.isEmpty() || raw.length > maxChars) return null
            return try {
                Json.parseToJsonElement(raw) as? JsonObject
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }
}

/** Phase 3.2: cheap SFNT bounds check (port of legacy `_hasFontTables`) before a renderer sees the bytes. */
public object FontTableCheck {
    private const val TTCF = 0x74746366L
    private const val HEAD = 0x68656164L
    private const val CMAP = 0x636d6170L
    private const val MAXP = 0x6d617870L

    public fun hasFontTables(bytes: ByteArray): Boolean {
        val length = bytes.size.toLong()
        if (length < 12) return false
        fun u16(offset: Int): Int {
            val at = offset.toLong()
            if (at < 0 || at + 2 > length) return -1
            return ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)
        }
        fun u32(offset: Long): Long {
            if (offset < 0 || offset + 4 > length) return -1
            val i = offset.toInt()
            return ((bytes[i].toLong() and 0xFF) shl 24) or
                ((bytes[i + 1].toLong() and 0xFF) shl 16) or
                ((bytes[i + 2].toLong() and 0xFF) shl 8) or
                (bytes[i + 3].toLong() and 0xFF)
        }
        var face = 0L
        if (u32(0) == TTCF) {
            val count = u32(8)
            if (count <= 0 || count > (length - 12) / 4) return false
            face = u32(12)
            if (face < 12 + count * 4 || face > length - 12) return false
        }
        val tag = u32(face)
        if (tag != 0x00010000L && tag != 0x4F54544FL && tag != 0x74727565L) return false
        val tables = u16((face + 4).toInt())
        if (tables < 0) return false
        val start = face + 12
        if (tables > (length - start) / 16) return false
        var head = false
        var cmap = false
        var maxp = false
        for (i in 0 until tables) {
            val entry = start + 16L * i
            val offset = u32(entry + 8)
            val size = u32(entry + 12)
            if (offset < 0 || size < 0 || offset > length || size > length - offset) return false
            when (u32(entry)) {
                HEAD -> head = size >= 54 && u32(offset + 12) == 0x5F0F3CF5L
                CMAP -> cmap = size >= 4
                MAXP -> maxp = size >= 6
            }
        }
        return head && cmap && maxp
    }
}
