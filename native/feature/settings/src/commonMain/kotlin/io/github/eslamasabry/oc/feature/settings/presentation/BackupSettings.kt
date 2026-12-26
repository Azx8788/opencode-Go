package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.engine.settings.backup.BackupConflictChoice
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportReceipt
import io.github.eslamasabry.oc.engine.settings.backup.BackupPort
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupPreflightInfo
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreChoices
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreReceipt
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import io.github.eslamasabry.oc.ui.routes.SettingsRoute
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One action on the Backup page; grouped so the view model stays small. */
public sealed interface BackupEvent {
    public sealed interface Export : BackupEvent {
        public data class Window(val days: Int) : Export
        public data class TextOnly(val on: Boolean) : Export
        public data class Secrets(val on: Boolean) : Export
        public data class Chat(val on: Boolean) : Export
        public data class ServerFiles(val on: Boolean) : Export
        public data object Ask : Export
        public data object Confirm : Export
        public data object Dismiss : Export
    }

    public sealed interface Restore : BackupEvent {
        public data object Choose : Restore
        public data class SettingChoice(val key: String, val choice: BackupConflictChoice) : Restore
        public data class SecretChoice(val key: String, val choice: BackupConflictChoice) : Restore
        public data class ServerConflict(val useArchive: Boolean) : Restore
        public data class BulkSettings(val choice: BackupConflictChoice) : Restore
        public data class BulkSecrets(val choice: BackupConflictChoice) : Restore
        public data object Confirm : Restore
        public data object Cancel : Restore
    }

    public data object OpenShelf : BackupEvent

    public data object ClearNotice : BackupEvent
}

/** Notice shown after a backup operation; never carries a secret value. */
public sealed interface BackupNotice {
    public data class Refused(val problem: BackupProblem) : BackupNotice
    public data object Exported : BackupNotice
    public data object Restored : BackupNotice
}

/** Everything the kit-only Backup page draws. */
public data class BackupUi(
    public val days: Int = 30,
    public val textOnly: Boolean = false,
    public val includeSecrets: Boolean = true,
    public val includeChat: Boolean = true,
    public val includeServerFiles: Boolean = false,
    public val busy: Boolean = false,
    public val exportWarningOpen: Boolean = false,
    public val preflight: BackupPreflightInfo? = null,
    public val settingChoices: Map<String, BackupConflictChoice> = emptyMap(),
    public val secretChoices: Map<String, BackupConflictChoice> = emptyMap(),
    public val useArchiveForServerConflicts: Boolean = false,
    public val notice: BackupNotice? = null,
    public val exportReceipt: BackupExportReceipt? = null,
    public val restoreReceipt: BackupRestoreReceipt? = null,
)

/** State holder for the v2 backup/restore page. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class BackupViewModel(private val port: BackupPort, private val nav: AppNavigator) : ViewModel() {
    private val mutable = MutableStateFlow(BackupUi())
    public val state: StateFlow<BackupUi> = mutable.asStateFlow()

    public fun back(): Unit = nav.back()

    public fun on(event: BackupEvent) {
        when (event) {
            is BackupEvent.Export -> onExport(event)
            is BackupEvent.Restore -> onRestore(event)
            BackupEvent.OpenShelf -> nav.open(SettingsRoute.BackupShelf)
            BackupEvent.ClearNotice -> mutable.update { it.copy(notice = null) }
        }
    }

    private fun onExport(event: BackupEvent.Export) {
        when (event) {
            BackupEvent.Export.Ask -> mutable.update { it.copy(exportWarningOpen = true) }
            BackupEvent.Export.Dismiss -> mutable.update { it.copy(exportWarningOpen = false) }
            BackupEvent.Export.Confirm -> runExport()
            is BackupEvent.Export.Window -> mutable.update { it.copy(days = event.days) }
            is BackupEvent.Export.TextOnly -> mutable.update { it.copy(textOnly = event.on) }
            is BackupEvent.Export.Secrets -> mutable.update { it.copy(includeSecrets = event.on) }
            is BackupEvent.Export.Chat -> mutable.update { it.copy(includeChat = event.on) }
            is BackupEvent.Export.ServerFiles -> mutable.update { it.copy(includeServerFiles = event.on) }
        }
    }

    private fun onRestore(event: BackupEvent.Restore) {
        when (event) {
            BackupEvent.Restore.Choose -> runPreflight()
            BackupEvent.Restore.Confirm -> runRestore()
            BackupEvent.Restore.Cancel -> {
                port.cancel()
                mutable.update { it.copy(preflight = null, settingChoices = emptyMap(), secretChoices = emptyMap()) }
            }
            is BackupEvent.Restore.SettingChoice ->
                mutable.update { it.copy(settingChoices = it.settingChoices + (event.key to event.choice)) }
            is BackupEvent.Restore.SecretChoice ->
                mutable.update { it.copy(secretChoices = it.secretChoices + (event.key to event.choice)) }
            is BackupEvent.Restore.ServerConflict ->
                mutable.update { it.copy(useArchiveForServerConflicts = event.useArchive) }
            is BackupEvent.Restore.BulkSettings ->
                mutable.update { state ->
                    state.copy(
                        settingChoices =
                            state.preflight?.settingConflicts.orEmpty().associate { it.key to event.choice },
                    )
                }
            is BackupEvent.Restore.BulkSecrets ->
                mutable.update { state ->
                    state.copy(
                        secretChoices =
                            state.preflight?.secretConflicts.orEmpty().associate { it.key to event.choice },
                    )
                }
        }
    }

    private fun runExport() {
        val ui = mutable.value
        mutable.update { it.copy(busy = true, exportWarningOpen = false, notice = null) }
        viewModelScope.launch {
            val result =
                port.export(
                    io.github.eslamasabry.oc.engine.settings.backup.BackupExportRequest(
                        days = ui.days,
                        textOnly = ui.textOnly,
                        includeSecrets = ui.includeSecrets,
                        includeChat = ui.includeChat,
                        includeServerFiles = ui.includeServerFiles,
                    ),
                )
            mutable.update { state ->
                when (result) {
                    is BackupPortResult.Ok ->
                        state.copy(
                            busy = false,
                            notice = BackupNotice.Exported,
                            exportReceipt = result.value,
                        )
                    is BackupPortResult.Refused ->
                        state.copy(busy = false, notice = BackupNotice.Refused(result.problem))
                    BackupPortResult.Cancelled -> state.copy(busy = false)
                }
            }
        }
    }

    private fun runPreflight() {
        mutable.update { it.copy(busy = true, notice = null, preflight = null) }
        viewModelScope.launch {
            val result = port.preflight()
            mutable.update { state ->
                when (result) {
                    is BackupPortResult.Ok ->
                        state.copy(
                            busy = false,
                            preflight = result.value,
                            settingChoices = emptyMap(),
                            secretChoices = emptyMap(),
                            useArchiveForServerConflicts = false,
                        )
                    is BackupPortResult.Refused ->
                        state.copy(busy = false, notice = BackupNotice.Refused(result.problem))
                    BackupPortResult.Cancelled -> state.copy(busy = false)
                }
            }
        }
    }

    private fun runRestore() {
        val ui = mutable.value
        mutable.update { it.copy(busy = true, notice = null) }
        viewModelScope.launch {
            val result =
                port.apply(
                    BackupRestoreChoices(
                        settings = ui.settingChoices,
                        secrets = ui.secretChoices,
                        useArchiveForServerConflicts = ui.useArchiveForServerConflicts,
                    ),
                )
            mutable.update { state ->
                when (result) {
                    is BackupPortResult.Ok ->
                        state.copy(
                            busy = false,
                            preflight = null,
                            notice = BackupNotice.Restored,
                            restoreReceipt = result.value,
                            settingChoices = emptyMap(),
                            secretChoices = emptyMap(),
                        )
                    is BackupPortResult.Refused ->
                        state.copy(busy = false, notice = BackupNotice.Refused(result.problem))
                    BackupPortResult.Cancelled -> state.copy(busy = false)
                }
            }
        }
    }

    override fun onCleared() {
        port.cancel()
        super.onCleared()
    }
}
