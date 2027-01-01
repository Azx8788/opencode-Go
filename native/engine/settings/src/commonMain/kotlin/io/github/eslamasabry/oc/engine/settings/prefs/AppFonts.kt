package io.github.eslamasabry.oc.engine.settings.prefs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
        private const val MAX_NAME_CHARS = 255
        private val ID = Regex("^[a-f0-9]{32}$")

        public fun validId(id: String): Boolean = ID.matches(id)

        public fun validName(name: String): Boolean {
            val trimmed = name.trim()
            return trimmed.isNotEmpty() && name.length <= MAX_NAME_CHARS
        }

        public fun validEntry(id: String?, name: String?): AppFontEntry? =
            when {
                id == null || name == null -> null
                validId(id) && validName(name) -> AppFontEntry(id, name)
                else -> null
            }

        public fun decode(raw: String?, legacyChatFont: String? = null): AppFontsState =
            AppFontsCodec.decode(raw, legacyChatFont)
    }
}

/** Reading the stored `oc.appFonts` / legacy `oc.chatFont` JSON records. */
internal object AppFontsCodec {
    fun decode(raw: String?, legacyChatFont: String?): AppFontsState =
        when (raw) {
            null -> decodeLegacy(legacyChatFont)
            else -> parseObject(raw, AppFontsState.MAX_RECORD_CHARS)?.let(::decodeCurrent) ?: AppFontsState()
        }

    private fun decodeCurrent(data: JsonObject): AppFontsState {
        val fonts = readFonts(data["fonts"] as? JsonArray)
        val known = fonts.mapTo(HashSet()) { it.id }
        return AppFontsState(
            selected = selection(data, "selected", known, AppFontsState.DEFAULT_SELECTED),
            fonts = fonts,
            chatSelected = selection(data, "chatSelected", known, AppFontsState.CHAT_SAME_AS_APP),
        )
    }

    private fun readFonts(list: JsonArray?): List<AppFontEntry> {
        val seen = LinkedHashSet<String>()
        val fonts = mutableListOf<AppFontEntry>()
        list?.forEach { item ->
            if (fonts.size < AppFontsState.MAX_FONTS) {
                val entry = readFont(item)
                if (entry != null && seen.add(entry.id)) fonts += entry
            }
        }
        return fonts
    }

    private fun readFont(item: JsonElement): AppFontEntry? {
        val record = item as? JsonObject ?: return null
        return AppFontsState.validEntry(stringField(record, "id"), stringField(record, "name"))
    }

    private fun stringField(data: JsonObject, key: String): String? =
        (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun selection(data: JsonObject, key: String, known: Set<String>, fallback: String): String {
        val value = stringField(data, key)
        return if (value != null && admissible(value, key, known)) value else fallback
    }

    private fun admissible(value: String, key: String, known: Set<String>): Boolean =
        value in AppFontsState.PRESETS || value in known ||
            (key == "chatSelected" && value == AppFontsState.CHAT_SAME_AS_APP)

    private fun decodeLegacy(raw: String?): AppFontsState =
        raw?.let { parseObject(it, AppFontsState.MAX_RECORD_CHARS) }?.let { data ->
            val mode = stringField(data, "mode")
            when {
                mode == "custom" -> legacyCustom(data)
                mode != null && mode in AppFontsState.PRESETS -> AppFontsState(chatSelected = mode)
                else -> AppFontsState()
            }
        } ?: AppFontsState()

    private fun legacyCustom(data: JsonObject): AppFontsState {
        val entry =
            AppFontsState.validEntry(stringField(data, "id"), stringField(data, "name"))
        // The old single chat font becomes the chat-only selection; the app font stays default.
        return if (entry == null) {
            AppFontsState()
        } else {
            AppFontsState(
                selected = AppFontsState.DEFAULT_SELECTED,
                fonts = listOf(entry),
                chatSelected = entry.id,
            )
        }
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

/** Phase 3.2: cheap SFNT bounds check (port of legacy `_hasFontTables`) before a renderer sees the bytes. */
public object FontTableCheck {
    private const val HEADER_BYTES = 12L
    private const val U16_BYTES = 2L
    private const val U32_BYTES = 4L
    private const val TABLE_ENTRY_BYTES = 16L
    private const val TABLE_OFFSET_FIELD = 8L
    private const val TABLE_SIZE_FIELD = 12L
    private const val HEAD_MAGIC_OFFSET = 12L
    private const val BYTE_BITS = 8
    private const val SHIFT_TWO_BYTES = BYTE_BITS * 2
    private const val SHIFT_THREE_BYTES = BYTE_BITS * 3
    private const val BYTE_MASK = 0xFF
    private const val BYTE_MASK_LONG = 0xFFL
    private const val FOURTH_BYTE = 3
    private const val TTCF = 0x74746366L
    private const val HEAD = 0x68656164L
    private const val CMAP = 0x636d6170L
    private const val MAXP = 0x6d617870L
    private const val SFNT_V1 = 0x00010000L
    private const val SFNT_OTTO = 0x4F54544FL
    private const val SFNT_TRUE = 0x74727565L
    private const val HEAD_SIZE = 54L
    private const val HEAD_MAGIC = 0x5F0F3CF5L
    private const val CMAP_SIZE = 4L
    private const val MAXP_SIZE = 6L

    public fun hasFontTables(bytes: ByteArray): Boolean {
        val length = bytes.size.toLong()
        val face = if (length < HEADER_BYTES) null else faceOffset(bytes, length)
        return face != null && validFace(bytes, length, face)
    }

    private fun validFace(bytes: ByteArray, length: Long, face: Long): Boolean {
        val tag = u32(bytes, face)
        if (tag != SFNT_V1 && tag != SFNT_OTTO && tag != SFNT_TRUE) return false
        val tables = u16(bytes, face + U16_BYTES * 2)
        return tables >= 0 && tablesInBounds(bytes, length, face + HEADER_BYTES, tables)
    }

    /** Where the first font face starts: byte 0 for a single font, the TTC header's first offset otherwise. */
    private fun faceOffset(bytes: ByteArray, length: Long): Long? {
        if (u32(bytes, 0) != TTCF) return 0L
        val count = u32(bytes, U32_BYTES * 2)
        val face = u32(bytes, HEADER_BYTES)
        val minimum = HEADER_BYTES + count * U32_BYTES
        val validCount = count in 1..(length - HEADER_BYTES) / U32_BYTES
        val validFace = face >= minimum && face <= length - HEADER_BYTES
        return if (validCount && validFace) face else null
    }

    private fun tablesInBounds(bytes: ByteArray, length: Long, start: Long, tables: Int): Boolean {
        if (tables > (length - start) / TABLE_ENTRY_BYTES) return false
        val flags = TableFlags()
        var ok = true
        for (index in 0 until tables) {
            val entry = start + TABLE_ENTRY_BYTES * index
            val offset = u32(bytes, entry + TABLE_OFFSET_FIELD)
            val size = u32(bytes, entry + TABLE_SIZE_FIELD)
            if (inBounds(offset, size, length)) {
                mark(flags, bytes, entry, offset, size)
            } else {
                ok = false
            }
        }
        return ok && flags.complete()
    }

    private fun mark(flags: TableFlags, bytes: ByteArray, entry: Long, offset: Long, size: Long) {
        when (u32(bytes, entry)) {
            HEAD -> flags.head = size >= HEAD_SIZE && u32(bytes, offset + HEAD_MAGIC_OFFSET) == HEAD_MAGIC
            CMAP -> flags.cmap = size >= CMAP_SIZE
            MAXP -> flags.maxp = size >= MAXP_SIZE
        }
    }

    private fun inBounds(offset: Long, size: Long, length: Long): Boolean {
        if (offset < 0 || size < 0) return false
        return offset <= length && size <= length - offset
    }

    private fun u16(bytes: ByteArray, offset: Long): Int {
        if (offset < 0 || offset + U16_BYTES > bytes.size.toLong()) return -1
        val at = offset.toInt()
        val high = (bytes[at].toInt() and BYTE_MASK) shl BYTE_BITS
        return high or (bytes[at + 1].toInt() and BYTE_MASK)
    }

    private fun u32(bytes: ByteArray, offset: Long): Long {
        if (offset < 0 || offset + U32_BYTES > bytes.size.toLong()) return -1
        val at = offset.toInt()
        return ((bytes[at].toLong() and BYTE_MASK_LONG) shl SHIFT_THREE_BYTES) or
            ((bytes[at + 1].toLong() and BYTE_MASK_LONG) shl SHIFT_TWO_BYTES) or
            ((bytes[at + 2].toLong() and BYTE_MASK_LONG) shl BYTE_BITS) or
            (bytes[at + FOURTH_BYTE].toLong() and BYTE_MASK_LONG)
    }

    private class TableFlags {
        var head = false
        var cmap = false
        var maxp = false

        fun complete(): Boolean = head && cmap && maxp
    }
}
