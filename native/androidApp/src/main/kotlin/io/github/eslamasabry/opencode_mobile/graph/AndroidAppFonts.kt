package io.github.eslamasabry.opencode_mobile.graph

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.android.fonts.FontFileStore
import io.github.eslamasabry.oc.core.common.AppCoroutineScope
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontFailure
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontImportResult
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontsPort
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontEntry
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import io.github.eslamasabry.oc.engine.settings.prefs.Preferences
import io.github.eslamasabry.oc.engine.settings.prefs.PreferenceChange
import java.util.UUID
import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext

/** Phase 3.2: SAF font import, private file validation, acknowledged preferences and Compose font families. */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<AppFontsPort>())
@Inject
class AndroidAppFonts(
    private val application: Application,
    private val preferences: AppPreferences,
    private val dispatchers: AppDispatchers,
    appScope: AppCoroutineScope,
) : AppFontsPort {
    private val files = FontFileStore(application.filesDir)
    private val writes = Mutex()
    private val picker = FontPicker(dispatchers)
    private val scope = CoroutineScope(appScope.coroutineContext)
    private val mutableUnavailable = MutableStateFlow<Set<String>>(emptySet())
    override val unavailable: StateFlow<Set<String>> = mutableUnavailable.asStateFlow()
    private val mutableAppFamily = MutableStateFlow<FontFamily?>(null)
    private val mutableChatFamily = MutableStateFlow<FontFamily?>(null)
    val appFontFamily: StateFlow<FontFamily?> = mutableAppFamily.asStateFlow()
    val chatFontFamily: StateFlow<FontFamily?> = mutableChatFamily.asStateFlow()

    init {
        scope.launch {
            preferences.value.map { it.appFonts }.distinctUntilChanged().collect { library ->
                withContext(dispatchers.io) { updateFamilies(library) }
            }
        }
    }

    fun attach(activity: ComponentActivity) = picker.attach(activity)

    fun activate(activity: ComponentActivity) = picker.activate(activity)

    fun detach(activity: ComponentActivity) = picker.detach(activity)

    override suspend fun pickAndImport(): Outcome<AppFontImportResult> {
        val picked = picker.pick()
        if (picked is Outcome.Failed) return Outcome.Failed(Failure.Device())
        val uris = (picked as Outcome.Ok).value.orEmpty()
        return if (uris.isEmpty()) {
            Outcome.Ok(AppFontImportResult(0, emptyList()))
        } else {
            writes.withLock { withContext(dispatchers.io) { importLocked(uris) } }
        }
    }

    private suspend fun importLocked(uris: List<Uri>): Outcome<AppFontImportResult> {
        val prefs = preferences.preferences()
        return if (prefs == null) {
            Outcome.Failed(Failure.StorageRefused())
        } else {
            FontImportRun(files, application.contentResolver).run(uris, prefs)
        }
    }

    override suspend fun selectApp(choice: String): Outcome<Unit> = update { state ->
        if (!FontFamilies.validChoice(choice, state, files)) return@update null
        state.copy(selected = choice)
    }

    override suspend fun selectChat(choice: String): Outcome<Unit> = update { state ->
        val valid = choice == AppFontsState.CHAT_SAME_AS_APP || FontFamilies.validChoice(choice, state, files)
        if (!valid) return@update null
        state.copy(chatSelected = choice)
    }

    override suspend fun remove(id: String): Outcome<Unit> = update { state ->
        if (!AppFontsState.validId(id) || state.fonts.none { it.id == id }) return@update null
        state.copy(
            selected = if (state.selected == id) AppFontsState.DEFAULT_SELECTED else state.selected,
            chatSelected = if (state.chatSelected == id) AppFontsState.CHAT_SAME_AS_APP else state.chatSelected,
            fonts = state.fonts.filterNot { it.id == id },
        )
    }.also { result ->
        if (result is Outcome.Ok) withContext(dispatchers.io) { files.delete(id) }
    }

    private suspend fun update(transform: (AppFontsState) -> AppFontsState?): Outcome<Unit> =
        writes.withLock { withContext(dispatchers.io) {
            val prefs = preferences.preferences() ?: return@withContext Outcome.Failed(Failure.StorageRefused())
            val current = prefs.value.value.appFonts
            val next = transform(current) ?: return@withContext Outcome.Failed(Failure.StorageRefused())
            val stored = prefs.set(PreferenceChange.AppFonts(next))
            if (stored is Outcome.Ok) Outcome.Ok(Unit) else Outcome.Failed(Failure.StorageRefused())
        } }

    private fun updateFamilies(state: AppFontsState) {
        val bad = state.fonts.filterNot { files.isValid(it.id) }.mapTo(linkedSetOf()) { it.id }
        mutableUnavailable.value = bad
        val app = FontFamilies.familyFor(state.selected, state, bad, files)
        val chat =
            if (state.chatSelected == AppFontsState.CHAT_SAME_AS_APP) app
            else FontFamilies.familyFor(state.chatSelected, state, bad, files)
        mutableAppFamily.value = app
        mutableChatFamily.value = chat
    }
}

/** Choice validation and Compose font-family mapping for the stored font library. */
internal object FontFamilies {
    fun validChoice(choice: String, state: AppFontsState, files: FontFileStore): Boolean =
        choice in AppFontsState.PRESETS ||
            (state.fonts.any { it.id == choice } && files.isValid(choice))

    fun familyFor(choice: String, state: AppFontsState, bad: Set<String>, files: FontFileStore): FontFamily? =
        when (choice) {
            AppFontsState.DEFAULT_SELECTED -> null
            "serif" -> FontFamily.Serif
            "monospace" -> FontFamily.Monospace
            else -> {
                state.fonts.firstOrNull { it.id == choice && it.id !in bad }?.let { entry ->
                    val file = files.fileFor(entry.id)
                    if (!file.isFile) null else FontFamily(Font(file, FontWeight.Normal, FontStyle.Normal))
                }
            }
        }
}

/** One SAF import batch: per-URI validation, bounded library growth and all-or-nothing persistence. */
internal class FontImportRun(
    private val files: FontFileStore,
    private val resolver: ContentResolver,
) {
    private val imported = mutableListOf<AppFontEntry>()
    private val failures = mutableListOf<AppFontFailure>()
    private var count = 0

    suspend fun run(uris: List<Uri>, preferences: Preferences): Outcome<AppFontImportResult> {
        val initial = preferences.value.value.appFonts
        count = initial.fonts.size
        uris.forEach(::add)
        return if (imported.isEmpty()) {
            Outcome.Ok(AppFontImportResult(0, failures))
        } else {
            save(preferences, initial)
        }
    }

    private suspend fun save(preferences: Preferences, initial: AppFontsState): Outcome<AppFontImportResult> {
        val next =
            initial.copy(
                selected = imported.first().id,
                fonts = (initial.fonts + imported).take(AppFontsState.MAX_FONTS),
            )
        val stored = preferences.set(PreferenceChange.AppFonts(next))
        if (stored !is Outcome.Ok) imported.forEach { files.delete(it.id) }
        return if (stored is Outcome.Ok) {
            Outcome.Ok(AppFontImportResult(imported.size, failures))
        } else {
            Outcome.Failed(Failure.StorageRefused())
        }
    }

    private fun add(uri: Uri) {
        val failure = importOne(uri)
        if (failure != null) failures += failure
    }

    private fun importOne(uri: Uri): AppFontFailure? {
        val name = FontDocuments.displayName(resolver, uri)
        return when {
            count >= AppFontsState.MAX_FONTS -> AppFontFailure.LibraryFull
            !acceptable(name) -> AppFontFailure.InvalidFile
            else -> store(uri, name)
        }
    }

    private fun acceptable(name: String): Boolean =
        name.isNotBlank() && name.substringAfterLast('.', "").lowercase() in AppFontsState.EXTENSIONS

    private fun store(uri: Uri, name: String): AppFontFailure? {
        val stream =
            try {
                resolver.openInputStream(uri)
            } catch (_: Throwable) {
                null
            }
        if (stream == null) return AppFontFailure.ImportFailed
        val id = UUID.randomUUID().toString().replace("-", "").lowercase()
        val result = files.store(id, stream)
        if (result == null) {
            imported += AppFontEntry(id, name.take(FontDocuments.MAX_NAME_CHARS))
            count++
        }
        return result
    }
}

/** Reading the display name of a SAF font document, with a path-segment fallback. */
internal object FontDocuments {
    const val MAX_NAME_CHARS = 255

    fun displayName(resolver: ContentResolver, uri: Uri): String =
        try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                else uri.lastPathSegment.orEmpty()
            } ?: uri.lastPathSegment.orEmpty()
        } catch (_: Throwable) {
            uri.lastPathSegment.orEmpty()
        }
}

/** Activity-result host for multiple SAF font documents; attachment mirrors the backup import flow. */
internal class FontPicker(private val dispatchers: AppDispatchers) {
    private val hosts = WeakHashMap<ComponentActivity, FontPickerState>()
    private var active: FontPickerState? = null

    fun attach(activity: ComponentActivity) {
        hosts[activity]?.let {
            active = it
            return
        }
        var holder: FontPickerState? = null
        val launcher =
            activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
                holder?.let { state ->
                    val target = state.result
                    state.result = null
                    target?.complete(uris)
                }
            }
        val created = FontPickerState(launcher)
        holder = created
        hosts[activity] = created
        active = created
    }

    fun activate(activity: ComponentActivity) {
        active = hosts[activity]
    }

    fun detach(activity: ComponentActivity) {
        hosts.remove(activity)?.let { state ->
            if (active === state) active = null
            state.result?.complete(emptyList())
            state.result = null
        }
    }

    suspend fun pick(): Outcome<List<Uri>?> =
        withContext(dispatchers.main) {
            val state = active ?: return@withContext Outcome.Failed(Failure.Device())
            if (state.result != null) return@withContext Outcome.Failed(Failure.Device())
            val result = CompletableDeferred<List<Uri>?>()
            state.result = result
            try {
                state.launcher.launch(arrayOf("*/*"))
                Outcome.Ok(result.await())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Outcome.Failed(Failure.Device())
            } finally {
                if (state.result === result) state.result = null
            }
        }

    private class FontPickerState(val launcher: ActivityResultLauncher<Array<String>>) {
        var result: CompletableDeferred<List<Uri>?>? = null
    }
}
