package io.github.eslamasabry.oc.feature.settings.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.binding
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.ui.design.color.AppTheme
import io.github.eslamasabry.oc.ui.design.color.AppThemeBrightness
import io.github.eslamasabry.oc.ui.design.motion.MotionLevel
import io.github.eslamasabry.oc.ui.design.text.AppTextSize
import io.github.eslamasabry.oc.ui.routes.AppNavigator
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Phase 3.3: everything the kit-only App theme page draws. */
public data class AppThemeUi(
    public val mode: ApplicationThemeMode = ApplicationThemeMode.Appearance,
    public val theme: AppTheme = AppTheme.Claude,
    public val brightness: AppThemeBrightness = AppThemeBrightness.Light,
    public val textSize: AppTextSize = AppTextSize.Normal,
    public val motion: MotionLevel = MotionLevel.Calm,
    public val haptics: Boolean = true,
    public val failed: Boolean = false,
) {
    public val enabled: Boolean get() = mode == ApplicationThemeMode.Theme
}

/** Phase 3.3: the Lucent/Claude application theme owner and its independent comfort controls. */
@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class, binding = binding<ViewModel>())
public class AppThemeViewModel(
    private val host: SettingsHost,
    private val nav: AppNavigator,
) : ViewModel() {
    private val failed = MutableStateFlow(false)

    public val state: StateFlow<AppThemeUi> =
        combine(host.choices.value, failed) { p, bad ->
            AppThemeUi(
                mode = p.applicationThemeMode,
                theme = p.applicationTheme,
                brightness = p.applicationThemeBrightness,
                textSize = p.applicationThemeTextSize,
                motion = p.applicationThemeMotion,
                haptics = p.applicationThemeHaptics,
                failed = bad,
            )
        }.stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            AppThemeUi().let { initial ->
                val p = host.choices.value.value
                initial.copy(
                    mode = p.applicationThemeMode,
                    theme = p.applicationTheme,
                    brightness = p.applicationThemeBrightness,
                    textSize = p.applicationThemeTextSize,
                    motion = p.applicationThemeMotion,
                    haptics = p.applicationThemeHaptics,
                )
            },
        )

    public fun back(): Unit = nav.back()

    public fun onMode(mode: ApplicationThemeMode): Unit = save { it.copy(mode = mode) }

    public fun onTheme(theme: AppTheme): Unit = save { it.copy(mode = ApplicationThemeMode.Theme, theme = theme) }

    public fun onBrightness(brightness: AppThemeBrightness): Unit = save { it.copy(brightness = brightness) }

    public fun onTextSize(size: AppTextSize): Unit = save { it.copy(textSize = size) }

    public fun onMotion(motion: MotionLevel): Unit = save { it.copy(motion = motion) }

    public fun onHaptics(on: Boolean): Unit = save { it.copy(haptics = on) }

    private fun save(change: (AppThemeUi) -> AppThemeUi) {
        val before = state.value
        val next = change(before)
        if (next == before) return
        failed.value = false
        viewModelScope.launch {
            val result =
                host.choices.set(
                    PersonalChange.ApplicationTheme(
                        mode = next.mode,
                        theme = next.theme,
                        brightness = next.brightness,
                        textSize = next.textSize,
                        motion = next.motion,
                        haptics = next.haptics,
                    )
                )
            failed.value = result is Outcome.Failed
        }
    }
}
