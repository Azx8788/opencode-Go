package io.github.eslamasabry.oc.feature.settings.presentation

import io.github.eslamasabry.oc.engine.settings.prefs.AppearanceChoice
import io.github.eslamasabry.oc.engine.settings.prefs.ApplicationThemeBrightness as StoredThemeBrightness
import io.github.eslamasabry.oc.engine.settings.prefs.ApplicationThemeChoice as StoredTheme
import io.github.eslamasabry.oc.engine.settings.prefs.ApplicationThemeSettings
import io.github.eslamasabry.oc.engine.settings.prefs.ApplicationVisualMode
import io.github.eslamasabry.oc.engine.settings.prefs.Corners as StoredCorners
import io.github.eslamasabry.oc.engine.settings.prefs.Density as StoredDensity
import io.github.eslamasabry.oc.engine.settings.prefs.DevicePreferences
import io.github.eslamasabry.oc.engine.settings.prefs.Effects
import io.github.eslamasabry.oc.engine.settings.prefs.GlassLookChoice as StoredLook
import io.github.eslamasabry.oc.engine.settings.prefs.LiveIntensity as StoredIntensity
import io.github.eslamasabry.oc.engine.settings.prefs.LocaleChoice
import io.github.eslamasabry.oc.engine.settings.prefs.MotionLevel as StoredMotion
import io.github.eslamasabry.oc.engine.settings.prefs.PreferenceChange
import io.github.eslamasabry.oc.engine.settings.prefs.SurfaceStyle as StoredStyle
import io.github.eslamasabry.oc.engine.settings.prefs.TextSize
import io.github.eslamasabry.oc.engine.settings.prefs.ThemePack
import io.github.eslamasabry.oc.engine.settings.prefs.WaitMarksChoice
import io.github.eslamasabry.oc.ui.design.color.AppTheme

/** The [PersonalChange] → [PreferenceChange] mapping, split out of [PreferenceMapping] to keep both small. */
internal object PreferenceChangeMapping {
    fun change(change: PersonalChange, current: DevicePreferences): PreferenceChange =
        when (change) {
            is PersonalChange.Mode,
            is PersonalChange.Pack,
            is PersonalChange.Style,
            is PersonalChange.Look,
            is PersonalChange.Accent,
            is PersonalChange.WaitMarks,
            is PersonalChange.Reasoning,
            is PersonalChange.Timestamps,
            is PersonalChange.TextSize,
            is PersonalChange.Language,
            is PersonalChange.ApplicationTheme -> changeDirect(change, current)
            else -> changeEffects(change, current)
        }

    private fun changeEffects(
        change: PersonalChange,
        current: DevicePreferences,
    ): PreferenceChange =
        when (change) {
            is PersonalChange.LiveLook -> {
                val on = change.id != null
                val held = if (on == current.effects.liveBackground) current.effects.liveHeldByStyle else false
                PreferenceChange.SetEffects(
                    current.effects.copy(
                        liveBackground = on,
                        liveHeldByStyle = held,
                        liveStyle = change.id ?: current.effects.liveStyle,
                    )
                )
            }
            is PersonalChange.LiveIntensity ->
                PreferenceChange.SetEffects(
                    current.effects.copy(
                        liveIntensity = StoredIntensity.entries.first { it.name == change.strength.name }
                    )
                )
            is PersonalChange.Motion ->
                PreferenceChange.SetEffects(
                    current.effects.copy(motion = StoredMotion.entries.first { it.name == change.motion.name })
                )
            is PersonalChange.Corner ->
                PreferenceChange.SetEffects(
                    current.effects.copy(
                        fineTune =
                            current.effects.fineTune.copy(
                                corners =
                                    change.corners?.let { c ->
                                        StoredCorners.entries.first { it.name == c.name }
                                    },
                            ),
                    ),
                )
            is PersonalChange.Spacing ->
                PreferenceChange.SetEffects(
                    current.effects.copy(
                        fineTune =
                            current.effects.fineTune.copy(
                                density =
                                    change.spacing?.let { d ->
                                        StoredDensity.entries.first { it.name == d.name }
                                    },
                            ),
                    ),
                )
            else -> changeDirect(change, current)
        }

    private fun changeDirect(
        change: PersonalChange,
        current: DevicePreferences,
    ): PreferenceChange =
        when (change) {
            is PersonalChange.Mode ->
                PreferenceChange.Appearance(
                    AppearanceChoice.entries.first { it.name == change.mode.name }
                )
            is PersonalChange.Pack ->
                PreferenceChange.Theme(
                    ThemePack.entries.firstOrNull { it.wire == change.pack.storageName }
                        ?: ThemePack.OpenCode
                )
            // B-KIT-040: a new style starts at its own Fine-tune defaults; it may also move the background.
            is PersonalChange.Style ->
                PreferenceChange.SetEffects(
                    PreferenceMapping.chooseStyle(
                        current.effects,
                        StoredStyle.entries.first { it.name == change.style.name },
                    )
                )
            is PersonalChange.Look -> PreferenceChange.Look(StoredLook.entries.first { it.name == change.look.name })
            is PersonalChange.Accent -> PreferenceChange.Accent(change.id)
            is PersonalChange.WaitMarks ->
                PreferenceChange.WaitMarks(if (change.colour) WaitMarksChoice.Colour else WaitMarksChoice.Ink)
            else -> changeSimple(change)
        }

    private fun changeSimple(change: PersonalChange): PreferenceChange =
        when (change) {
            is PersonalChange.Reasoning -> PreferenceChange.ReasoningExpanded(change.on)
            is PersonalChange.Timestamps -> PreferenceChange.TimestampsVisible(change.on)
            is PersonalChange.TextSize ->
                PreferenceChange.Text(
                    TextSize.entries.firstOrNull { it.wire == change.size.storageName }
                        ?: TextSize.Normal
                )
            is PersonalChange.Language ->
                PreferenceChange.Locale(LocaleChoice.of(change.language.tag) ?: LocaleChoice.System)
            is PersonalChange.ApplicationTheme -> applicationThemeChange(change)
            else -> throw IllegalArgumentException("Unexpected preference change: $change")
        }

    private fun applicationThemeChange(change: PersonalChange.ApplicationTheme): PreferenceChange =
        PreferenceChange.ApplicationTheme(
            ApplicationThemeSettings(
                mode =
                    if (change.mode == ApplicationThemeMode.Theme) ApplicationVisualMode.ApplicationTheme
                    else ApplicationVisualMode.Appearance,
                theme = if (change.theme == AppTheme.Lucent) StoredTheme.Lucent else StoredTheme.Claude,
                brightness = PreferenceMapping.storedThemeBrightness(change.brightness),
                textSize =
                    TextSize.entries.firstOrNull { it.wire == change.textSize.storageName }
                        ?: TextSize.Normal,
                motion =
                    StoredMotion.entries.firstOrNull { it.name == change.motion.name }
                        ?: StoredMotion.Calm,
                haptics = change.haptics,
            )
        )
}
