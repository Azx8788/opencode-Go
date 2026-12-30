package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.storage.InternalStoragePort
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Phase 3.4: everything the kit-only private-storage access page draws. */
public data class InternalStorageUi(
    public val confirmOpen: Boolean = false,
    public val busy: Boolean = false,
    public val failed: Boolean = false,
)

/** State holder for the system file picker entry to the app's private storage (warning first, always). */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class InternalStorageViewModel(
    private val port: InternalStoragePort,
    private val nav: AppNavigator,
) : ViewModel() {
    private val mutable = MutableStateFlow(InternalStorageUi())
    public val state: StateFlow<InternalStorageUi> = mutable.asStateFlow()

    public fun back(): Unit = nav.back()

    public fun ask(): Unit = mutable.update { it.copy(confirmOpen = true, failed = false) }

    public fun dismiss(): Unit = mutable.update { it.copy(confirmOpen = false) }

    public fun confirm() {
        if (mutable.value.busy) return
        mutable.update { it.copy(confirmOpen = false, busy = true, failed = false) }
        viewModelScope.launch {
            val result = port.openPicker()
            mutable.update { it.copy(busy = false, failed = result !is Outcome.Ok) }
        }
    }
}
