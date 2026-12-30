package io.github.eslamasabry.oc.engine.settings.fonts

import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import kotlinx.coroutines.flow.StateFlow

/** Phase 3.2: why a font import was refused (plain values, never exception text). */
public enum class AppFontFailure {
    InvalidFile,
    TooLarge,
    LibraryFull,
    ImportFailed,
    Unavailable,
    SaveFailed,
}

/** The outcome of one import batch: how many files joined the library and each refused file's reason. */
public data class AppFontImportResult(
    val added: Int,
    val failures: List<AppFontFailure>,
)

/**
 * Phase 3.2: the device font library (files under `filesDir/chat_fonts`, at most 16 files of 32 MiB each) and its two
 * selections: the global app font and the chat-only font (message body). The acknowledged library lives in
 * `DevicePreferences.appFonts` (`oc.appFonts`); this port owns the file picker, validation and file copies.
 */
public interface AppFontsPort {
    /** Imported ids whose files are missing or cannot be decoded; they fall back to the default font. */
    public val unavailable: StateFlow<Set<String>>

    /** Opens the system document picker (multiple files) and imports every valid font in one batch. */
    public suspend fun pickAndImport(): Outcome<AppFontImportResult>

    /** Chooses the global app font: a preset (`defaultFont`, `serif`, `monospace`) or an imported id. */
    public suspend fun selectApp(choice: String): Outcome<Unit>

    /** Chooses the chat-only font: [AppFontsState.CHAT_SAME_AS_APP], a preset or an imported id. */
    public suspend fun selectChat(choice: String): Outcome<Unit>

    /** Removes an imported font; the active selection falls back to the default (or same as app) when it was removed. */
    public suspend fun remove(id: String): Outcome<Unit>
}
