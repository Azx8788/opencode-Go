package io.github.eslamasabry.oc.engine.settings.prefs

import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.core.data.lane.WriterLane
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** Phase 3.3: the legacy `oc.applicationTheme` record decodes atomically and round-trips through Preferences. */
class ApplicationThemeTest {
    private val app = WriterLane("app")

    @Test
    fun `B-THEME-301 the legacy JSON record round-trips and defaults match the Flutter app`() {
        val defaults = ApplicationThemeSettings.Defaults
        assertEquals(ApplicationVisualMode.Appearance, defaults.mode)
        assertEquals(ApplicationThemeChoice.Claude, defaults.theme)
        assertEquals(ApplicationThemeBrightness.Light, defaults.brightness)
        assertEquals(TextSize.Normal, defaults.textSize)
        assertEquals(MotionLevel.Calm, defaults.motion)
        assertEquals(true, defaults.haptics)
        assertEquals(defaults, ApplicationThemeSettings.decode(null))
        assertEquals(defaults, ApplicationThemeSettings.decode(""))
        assertEquals(defaults, ApplicationThemeSettings.decode("lucent"))

        val enabled =
            ApplicationThemeSettings(
                mode = ApplicationVisualMode.ApplicationTheme,
                theme = ApplicationThemeChoice.Lucent,
                brightness = ApplicationThemeBrightness.Dark,
                textSize = TextSize.Large,
                motion = MotionLevel.Off,
                haptics = false,
            )
        val encoded = enabled.encode()
        assertEquals(
                    "{\"mode\":\"applicationTheme\",\"theme\":\"lucent\"," +
            "\"brightness\":\"dark\",\"textSize\":\"large\",\"motion\":\"off\",\"haptics\":false}",
            encoded,
        )
        assertEquals(enabled, ApplicationThemeSettings.decode(encoded))
    }

    @Test
    fun `B-THEME-302 an invalid or partial record falls back to the defaults atomically`() {
        val defaults = ApplicationThemeSettings.Defaults
        val bad =
            listOf(
                "{}",
                """{"mode":"applicationTheme"}""",
                """{"mode":"applicationTheme","theme":"lucent",""" +
                    """"brightness":"dark","textSize":"large","motion":"off","haptics":"yes"}""",
                """{"mode":"applicationTheme","theme":"unknown",""" +
                    """"brightness":"dark","textSize":"large","motion":"off","haptics":true}""",
                """{"mode":"applicationTheme","theme":"lucent",""" +
                    """"brightness":"dark","textSize":"huge","motion":"off","haptics":true}""",
                "not json",
                "x".repeat(ApplicationThemeSettings.MAX_CHARS + 1),
            )
        for (raw in bad) assertEquals(defaults, ApplicationThemeSettings.decode(raw), "raw=$raw")
    }

    @Test
    fun `B-THEME-303 Preferences stores oc_applicationTheme and returns to Appearance default`() = runTest {
        val disk = TestDisk()
        val store = storeOver(disk, StandardTestDispatcher(testScheduler))
        val owner = Preferences(store, app, backgroundScope)
        val settings =
            ApplicationThemeSettings(
                mode = ApplicationVisualMode.ApplicationTheme,
                theme = ApplicationThemeChoice.Lucent,
                brightness = ApplicationThemeBrightness.System,
                textSize = TextSize.Small,
                motion = MotionLevel.Calm,
                haptics = true,
            )
        assertIs<Outcome.Ok<*>>(owner.set(PreferenceChange.ApplicationTheme(settings)))
        assertEquals(settings, owner.value.value.applicationTheme)
        val stored = store.get(DevicePreferenceKeys.APPLICATION_THEME) as? PrefValue.Str
        assertEquals(settings.encode(), stored?.value)
        assertIs<Outcome.Ok<*>>(owner.set(PreferenceChange.ApplicationTheme(ApplicationThemeSettings.Defaults)))
        assertEquals(ApplicationThemeSettings.Defaults, owner.value.value.applicationTheme)
        assertNull(store.get(DevicePreferenceKeys.APPLICATION_THEME), "the default record removes the key")
    }
}
