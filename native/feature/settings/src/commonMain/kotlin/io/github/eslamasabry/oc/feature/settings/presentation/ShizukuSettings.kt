package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuPort
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuStatus
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

public data class ShizukuUi(val status: ShizukuStatus, val failed: Boolean = false)

public interface ShizukuActions {
    public fun back()
    public fun refresh()
    public fun enable(enabled: Boolean)
    public fun request()
}

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class ShizukuViewModel(
    private val port: ShizukuPort,
    private val nav: AppNavigator,
) : ViewModel(), ShizukuActions {
    private val failed = MutableStateFlow(false)
    public val state: StateFlow<ShizukuUi> = combine(port.status, failed, ::ShizukuUi)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), ShizukuUi(port.status.value))

    override fun back(): Unit = nav.back()
    override fun refresh(): Unit = submit { port.refresh() }
    override fun enable(enabled: Boolean): Unit = submit { port.enable(enabled) }
    override fun request(): Unit = submit { port.request() }

    private fun submit(action: suspend () -> Outcome<Unit>) {
        viewModelScope.launch { failed.value = action() is Outcome.Failed }
    }
}
