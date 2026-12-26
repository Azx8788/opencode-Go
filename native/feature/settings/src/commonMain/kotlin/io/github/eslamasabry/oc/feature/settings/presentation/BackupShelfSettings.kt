package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfItem
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfMessage
import io.github.eslamasabry.oc.engine.settings.backup.BackupShelfPort
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Everything the kit-only read-only shelf page draws. */
public data class BackupShelfUi(
    public val items: List<BackupShelfItem> = emptyList(),
    public val loading: Boolean = true,
    public val openChatId: String? = null,
    public val openTitle: String? = null,
    public val messages: List<BackupShelfMessage> = emptyList(),
    public val loadingMessages: Boolean = false,
)

/** State holder for the read-only shelf of conversations restored from backup v2 archives. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class BackupShelfViewModel(
    private val shelf: BackupShelfPort,
    private val nav: AppNavigator,
) : ViewModel() {
    private val mutable = MutableStateFlow(BackupShelfUi())
    public val state: StateFlow<BackupShelfUi> = mutable.asStateFlow()

    init {
        refresh()
    }

    /** Back from a chat returns to the shelf list; back from the list pops the page. */
    public fun back(): Unit {
        if (mutable.value.openChatId != null) closeChat() else nav.back()
    }

    public fun refresh() {
        mutable.update { it.copy(loading = true) }
        viewModelScope.launch {
            try {
                val items = shelf.items()
                mutable.update { it.copy(items = items, loading = false) }
            } finally {
                mutable.update { if (it.loading) it.copy(loading = false) else it }
            }
        }
    }

    public fun open(chatId: String) {
        val title = mutable.value.items.firstOrNull { it.id == chatId }?.title
        mutable.update {
            it.copy(openChatId = chatId, openTitle = title, messages = emptyList(), loadingMessages = true)
        }
        viewModelScope.launch {
            try {
                val loaded = shelf.messages(chatId)
                mutable.update { current ->
                    if (current.openChatId == chatId) {
                        current.copy(messages = loaded, loadingMessages = false)
                    } else {
                        current
                    }
                }
            } finally {
                mutable.update { current ->
                    if (current.openChatId == chatId && current.loadingMessages) {
                        current.copy(loadingMessages = false)
                    } else {
                        current
                    }
                }
            }
        }
    }

    public fun closeChat() {
        mutable.update { it.copy(openChatId = null, openTitle = null, messages = emptyList(), loadingMessages = false) }
    }
}
