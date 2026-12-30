package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontFailure
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontImportResult
import io.github.eslamasabry.oc.engine.settings.fonts.AppFontsPort
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontEntry
import io.github.eslamasabry.oc.engine.settings.prefs.AppFontsState
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A completed import batch, kept as plain values so the UI never displays exception text. */
public data class AppFontImportNotice(
    public val added: Int,
    public val failures: List<AppFontFailure>,
)

/** Everything the kit-only font library page draws. */
public data class AppFontsUi(
    public val library: AppFontsState = AppFontsState(),
    public val unavailable: Set<String> = emptySet(),
    public val paused: Boolean = false,
    public val busy: Boolean = false,
    public val notice: AppFontImportNotice? = null,
    public val failed: AppFontFailure? = null,
    public val deleteCandidate: AppFontEntry? = null,
)

/** State holder for the app-wide and chat-only font selections and their imported files. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class AppFontsViewModel(
    private val host: SettingsHost,
    private val port: AppFontsPort,
    private val nav: AppNavigator,
) : ViewModel() {
    private val local = MutableStateFlow(AppFontsUi())
    public val state: StateFlow<AppFontsUi> =
        combine(host.choices.value, port.unavailable, local) { choices, unavailable, ui ->
            ui.copy(
                library = choices.appFonts,
                unavailable = unavailable,
                paused = choices.applicationThemeMode == ApplicationThemeMode.Theme,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            local.value.copy(
                library = host.choices.value.value.appFonts,
                unavailable = port.unavailable.value,
                paused = host.choices.value.value.applicationThemeMode == ApplicationThemeMode.Theme,
            ),
        )

    public fun back(): Unit = nav.back()

    public fun clearNotice() {
        local.value = local.value.copy(notice = null, failed = null)
    }

    public fun importFonts() {
        if (local.value.busy) return
        local.value = local.value.copy(busy = true, notice = null, failed = null)
        viewModelScope.launch {
            when (val result = port.pickAndImport()) {
                is Outcome.Ok ->
                    local.value =
                        local.value.copy(
                            busy = false,
                            notice = result.value.toNotice(),
                            failed = result.value.failures.firstOrNull(),
                        )
                is Outcome.Failed -> local.value = local.value.copy(busy = false, failed = AppFontFailure.ImportFailed)
            }
        }
    }

    public fun selectApp(choice: String) = select(choice, chat = false)

    public fun selectChat(choice: String) = select(choice, chat = true)

    private fun select(choice: String, chat: Boolean) {
        if (local.value.busy) return
        local.value = local.value.copy(busy = true, failed = null, notice = null)
        viewModelScope.launch {
            val result = if (chat) port.selectChat(choice) else port.selectApp(choice)
            local.value =
                local.value.copy(
                    busy = false,
                    failed = if (result is Outcome.Failed) AppFontFailure.SaveFailed else null,
                )
        }
    }

    public fun askDelete(entry: AppFontEntry) {
        if (!local.value.busy) local.value = local.value.copy(deleteCandidate = entry)
    }

    public fun cancelDelete() {
        local.value = local.value.copy(deleteCandidate = null)
    }

    public fun confirmDelete() {
        val entry = local.value.deleteCandidate ?: return
        local.value = local.value.copy(busy = true, deleteCandidate = null, failed = null, notice = null)
        viewModelScope.launch {
            val result = port.remove(entry.id)
            local.value =
                local.value.copy(
                    busy = false,
                    failed = if (result is Outcome.Failed) AppFontFailure.SaveFailed else null,
                )
        }
    }

    private fun AppFontImportResult.toNotice(): AppFontImportNotice =
        AppFontImportNotice(added = added, failures = failures)
}
