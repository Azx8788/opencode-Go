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
        if (uris.isEmpty()) return Outcome.Ok(AppFontImportResult(0, emptyList()))

        return writes.withLock { withContext(dispatchers.io) {
            val prefs = preferences.preferences() ?: return@withContext Outcome.Failed(Failure.StorageRefused())
            val initial = prefs.value.value.appFonts
            val imported = mutableListOf<AppFontEntry>()
            val failures = mutableListOf<AppFontFailure>()
            var count = initial.fonts.size
            for (uri in uris) {
                if (count >= AppFontsState.MAX_FONTS) {
                    failures += AppFontFailure.LibraryFull
                    continue
                }
                val name = displayName(application.contentResolver, uri)
                val extension = name.substringAfterLast('.', "").lowercase()
                if (name.isBlank() || extension !in AppFontsState.EXTENSIONS) {
                    failures += AppFontFailure.InvalidFile
                    continue
                }
                val stream =
                    try {
                        application.contentResolver.openInputStream(uri)
                    } catch (_: Throwable) {
                        null
                    }
                if (stream == null) {
                    failures += AppFontFailure.ImportFailed
                    continue
                }
                val id = UUID.randomUUID().toString().replace("-", "").lowercase()
                when (val result = files.store(id, stream)) {
                    null -> {
                        imported += AppFontEntry(id, name.take(255))
                        count++
                    }
                    else -> failures += result
                }
            }
            if (imported.isEmpty()) return@withContext Outcome.Ok(AppFontImportResult(0, failures))

            val next =
                initial.copy(
                    selected = imported.first().id,
                    fonts = (initial.fonts + imported).take(AppFontsState.MAX_FONTS),
                )
            val saved = prefs.set(PreferenceChange.AppFonts(next))
            if (saved !is Outcome.Ok) {
                imported.forEach { files.delete(it.id) }
                return@withContext Outcome.Failed(Failure.StorageRefused())
            }
            Outcome.Ok(AppFontImportResult(imported.size, failures))
        } }
    }

    override suspend fun selectApp(choice: String): Outcome<Unit> = update { state ->
        if (!validChoice(choice, state)) return@update null
        state.copy(selected = choice)
    }

    override suspend fun selectChat(choice: String): Outcome<Unit> = update { state ->
        if (choice != AppFontsState.CHAT_SAME_AS_APP && !validChoice(choice, state)) return@update null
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

    private fun validChoice(choice: String, state: AppFontsState): Boolean =
        choice in AppFontsState.PRESETS ||
            (state.fonts.any { it.id == choice } && files.isValid(choice))

    private fun updateFamilies(state: AppFontsState) {
        val bad = state.fonts.filterNot { files.isValid(it.id) }.mapTo(linkedSetOf()) { it.id }
        mutableUnavailable.value = bad
        val app = familyFor(state.selected, state, bad)
        val chat =
            if (state.chatSelected == AppFontsState.CHAT_SAME_AS_APP) app
            else familyFor(state.chatSelected, state, bad)
        mutableAppFamily.value = app
        mutableChatFamily.value = chat
    }

    private fun familyFor(choice: String, state: AppFontsState, bad: Set<String>): FontFamily? =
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

    private fun displayName(resolver: ContentResolver, uri: Uri): String =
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
