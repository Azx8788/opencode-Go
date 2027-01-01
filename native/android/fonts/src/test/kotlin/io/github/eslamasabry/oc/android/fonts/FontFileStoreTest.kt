package io.github.eslamasabry.oc.android.fonts

import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.rules.TemporaryFolder

/** Phase 3.2: bounded font copies, validation rejection, deletion and the 32 MiB cap. */
class FontFileStoreTest {
    @get:Rule val temp = TemporaryFolder()

    private val id = "0123456789abcdef0123456789abcdef"
    private val other = "fedcba9876543210fedcba9876543210"

    private fun stream(size: Int, first: Byte = 1): InputStream = ByteArrayInputStream(ByteArray(size) { first })

    @Test
    fun `B-FONT-301 a valid font is copied under chat_fonts with the legacy font suffix and can be deleted`() {
        val store =
        FontFileStore(File(temp.root, "files")) { it.length() == 4L && it.readBytes().all { b -> b.toInt() == 1 } }
        assertNull(store.store(id, stream(4)))
        val file = File(File(temp.root, "files/chat_fonts"), "$id.font")
        assertTrue(file.isFile)
        assertEquals(4L, file.length())
        assertTrue(store.exists(id))
        assertTrue(store.isValid(id))
        assertTrue(store.delete(id))
        assertFalse(file.exists())
    }

    @Test
    fun `B-FONT-302 an invalid font is rejected and never left behind`() {
        val store = FontFileStore(File(temp.root, "files")) { false }
        assertEquals(AppFontFailure.InvalidFile, store.store(id, stream(4)))
        assertFalse(File(File(temp.root, "files/chat_fonts"), "$id.font").exists())
        assertFalse(File(File(temp.root, "files/chat_fonts"), "$id.tmp").exists())
        assertEquals(AppFontFailure.InvalidFile, store.store(id, stream(0)))
        assertEquals(AppFontFailure.InvalidFile, store.store("not-an-id", stream(4)))
    }

    @Test
    fun `B-FONT-303 a file over 32 MiB is refused with TooLarge and the copy is removed`() {
        val store = FontFileStore(File(temp.root, "files")) { true }
        val over = AppFontsState.MAX_BYTES + 1
        val input = object : InputStream() {
            private var left = over
            override fun read(): Int = if (left-- > 0) 0x41 else -1
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left <= 0) return -1
                val n = minOf(len.toLong(), left).toInt()
                java.util.Arrays.fill(b, off, off + n, 0x41)
                left -= n
                return n
            }
        }
        assertEquals(AppFontFailure.TooLarge, store.store(id, input))
        assertFalse(File(File(temp.root, "files/chat_fonts"), "$id.font").exists())
        assertFalse(File(File(temp.root, "files/chat_fonts"), "$id.tmp").exists())
    }

    @Test
    fun `B-FONT-304 a valid store replaces nothing until validated and a failed second import keeps the first`() {
        var accept = true
        val store = FontFileStore(File(temp.root, "files")) { accept }
        assertNull(store.store(id, stream(4)))
        assertTrue(store.exists(id))
        accept = false
        assertEquals(AppFontFailure.InvalidFile, store.store(other, stream(4)))
        assertTrue(store.exists(id))
        assertFalse(store.exists(other))
        assertNotNull(store.fileFor(id).takeIf { it.isFile })
    }
}
