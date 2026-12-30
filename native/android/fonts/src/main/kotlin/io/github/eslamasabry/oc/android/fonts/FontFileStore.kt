package io.github.eslamasabry.oc.android.fonts

import android.graphics.Typeface
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import io.github.eslamasabry.oc.engine.settings.prefs.FontTableCheck
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Phase 3.2: the imported font files in `filesDir/chat_fonts/<id>.font` (same folder and file naming as the Flutter
 * app). Copies are bounded at [AppFontsState.MAX_BYTES], validated by the cheap SFNT bounds check and Android's real
 * font parser before being kept, and never replace a good file on failure.
 */
class FontFileStore(
    filesDir: File,
    private val validateFont: (File) -> Boolean = ::androidFontValid,
) {
    val directory: File = File(filesDir, "chat_fonts")

    fun fileFor(id: String): File = File(directory, "$id.font")

    fun exists(id: String): Boolean {
        if (!AppFontsState.validId(id)) return false
        val file = fileFor(id)
        return file.isFile && file.length() in 1L..AppFontsState.MAX_BYTES
    }

    fun isValid(id: String): Boolean {
        if (!exists(id)) return false
        return try {
            validateFont(fileFor(id))
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Copies [input] to `chat_fonts/<id>.font` while counting bytes, refusing empty or larger-than-32 MiB files,
     * then validates the copy and deletes it when invalid. Returns null on success or the failure reason.
     */
    fun store(id: String, input: InputStream): AppFontFailure? {
        if (!AppFontsState.validId(id)) return AppFontFailure.InvalidFile
        val target = fileFor(id)
        val temp = File(directory, "$id.tmp")
        return try {
            if (!directory.exists() && !directory.mkdirs()) return AppFontFailure.ImportFailed
            var total = 0L
            val buffer = ByteArray(64 * 1024)
            FileOutputStream(temp).use { out ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    total += read
                    if (total > AppFontsState.MAX_BYTES) {
                        temp.delete()
                        return AppFontFailure.TooLarge
                    }
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
            if (total <= 0L) {
                temp.delete()
                return AppFontFailure.InvalidFile
            }
            if (!validateFont(temp)) {
                temp.delete()
                return AppFontFailure.InvalidFile
            }
            if (target.exists()) {
                temp.delete()
                return AppFontFailure.ImportFailed
            }
            if (!temp.renameTo(target)) {
                temp.delete()
                return AppFontFailure.ImportFailed
            }
            null
        } catch (_: IOException) {
            temp.delete()
            AppFontFailure.ImportFailed
        } catch (_: SecurityException) {
            temp.delete()
            AppFontFailure.ImportFailed
        } finally {
            try {
                input.close()
            } catch (_: Throwable) {
                // closing the caller's stream is best-effort
            }
        }
    }

    fun delete(id: String): Boolean {
        if (!AppFontsState.validId(id)) return false
        return try {
            val file = fileFor(id)
            !file.exists() || file.delete()
        } catch (_: SecurityException) {
            false
        }
    }

    companion object {
        /** Android's real font parser plus the SFNT table check (a malformed file never enters the library). */
        fun androidFontValid(file: File): Boolean {
            if (!file.isFile || file.length() !in 1L..AppFontsState.MAX_BYTES) return false
            val bytes =
                try {
                    file.readBytes()
                } catch (_: Throwable) {
                    return false
                }
            if (!FontTableCheck.hasFontTables(bytes)) return false
            return try {
                Typeface.Builder(file).build() != null
            } catch (_: Throwable) {
                false
            }
        }
    }
}

// AppFontFailure lives with the port in :engine:settings; aliased here so the module's callers keep one import.
typealias AppFontFailure = io.github.eslamasabry.oc.engine.settings.fonts.AppFontFailure
