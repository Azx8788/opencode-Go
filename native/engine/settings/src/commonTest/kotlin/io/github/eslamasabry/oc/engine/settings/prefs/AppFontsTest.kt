package io.github.eslamasabry.oc.engine.settings.prefs

import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.core.data.lane.WriterLane
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Phase 3.2: app/chat font preferences migrate safely and SFNT table bounds reject malformed input. */
class AppFontsTest {
    private val id = "0123456789abcdef0123456789abcdef"

    @Test
    fun `B-FONT-201 app and chat font selections round-trip and legacy chatFont remains chat-only`() {
        val state = AppFontsState(selected = id, fonts = listOf(AppFontEntry(id, "Local font")), chatSelected = "serif")
        assertEquals(state, AppFontsState.decode(state.encode()))
        val legacy = "{\"mode\":\"custom\",\"id\":\"$id\",\"name\":\"Old chat font\"}"
        assertEquals(
            AppFontsState(
                selected = AppFontsState.DEFAULT_SELECTED,
                fonts = listOf(AppFontEntry(id, "Old chat font")),
                chatSelected = id,
            ),
            AppFontsState.decode(null, legacy),
        )
        assertEquals(AppFontsState(chatSelected = "monospace"), AppFontsState.decode(null, "{\"mode\":\"monospace\"}"))
        assertEquals(AppFontsState(), AppFontsState.decode("broken"))
    }

    @Test
    fun `B-FONT-202 font record bounds count entries and reject dangling selections`() {
        val many = (0..AppFontsState.MAX_FONTS).map { index ->
            AppFontEntry(index.toString(16).padStart(32, '0'), "Font $index")
        }
        val raw = AppFontsState(selected = many.last().id, fonts = many).encode()
        val decoded = AppFontsState.decode(raw)
        assertEquals(AppFontsState.MAX_FONTS, decoded.fonts.size)
        assertEquals(AppFontsState.DEFAULT_SELECTED, decoded.selected, "selection beyond the capped list falls back")
        assertEquals(AppFontsState(), AppFontsState.decode("x".repeat(AppFontsState.MAX_RECORD_CHARS + 1)))
    }

    @Test
    fun `B-FONT-203 SFNT check accepts bounded head cmap maxp and refuses malformed tables`() {
        val valid = validSfnt()
        assertTrue(FontTableCheck.hasFontTables(valid))
        assertFalse(FontTableCheck.hasFontTables(valid.copyOf(70)))
        val badMagic = valid.copyOf().apply { this[72] = 0 }
        assertFalse(FontTableCheck.hasFontTables(badMagic))
        val badOffset = valid.copyOf().apply { this[12 + 8] = 0x7F }
        assertFalse(FontTableCheck.hasFontTables(badOffset))
    }

    @Test
    fun `B-FONT-204 Preferences stores the library in oc_appFonts`() = runTest {
        val disk = TestDisk()
        val store = storeOver(disk, StandardTestDispatcher(testScheduler))
        val owner = Preferences(store, WriterLane("app"), backgroundScope)
        val state = AppFontsState("serif", listOf(AppFontEntry(id, "Local font")), id)
        assertIs<Outcome.Ok<*>>(owner.set(PreferenceChange.AppFonts(state)))
        assertEquals(state, owner.value.value.appFonts)
        assertEquals(state.encode(), (store.get(DevicePreferenceKeys.APP_FONTS) as? PrefValue.Str)?.value)
    }

    private fun validSfnt(): ByteArray {
        val bytes = ByteArray(124)
        bytes[0] = 0
        bytes[1] = 1
        bytes[2] = 0
        bytes[3] = 0
        bytes[4] = 0
        bytes[5] = 3
        table(bytes, 12, "head", 60, 54)
        table(bytes, 28, "cmap", 114, 4)
        table(bytes, 44, "maxp", 118, 6)
        bytes[72] = 0x5F
        bytes[73] = 0x0F
        bytes[74] = 0x3C
        bytes[75] = 0xF5.toByte()
        return bytes
    }

    private fun table(bytes: ByteArray, entry: Int, tag: String, offset: Int, length: Int) {
        tag.encodeToByteArray().copyInto(bytes, entry)
        put32(bytes, entry + 8, offset)
        put32(bytes, entry + 12, length)
    }

    private fun put32(bytes: ByteArray, offset: Int, value: Int) {
        bytes[offset] = (value ushr 24).toByte()
        bytes[offset + 1] = (value ushr 16).toByte()
        bytes[offset + 2] = (value ushr 8).toByte()
        bytes[offset + 3] = value.toByte()
    }
}
