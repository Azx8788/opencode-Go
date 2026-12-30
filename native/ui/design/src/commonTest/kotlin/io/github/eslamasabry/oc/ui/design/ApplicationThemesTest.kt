package io.github.eslamasabry.oc.ui.design

import io.github.eslamasabry.oc.ui.design.color.AppTheme
import io.github.eslamasabry.oc.ui.design.color.AppThemeBrightness
import io.github.eslamasabry.oc.ui.design.color.AppThemes
import io.github.eslamasabry.oc.ui.design.color.argb
import io.github.eslamasabry.oc.ui.design.effects.AppearanceMode
import io.github.eslamasabry.oc.ui.design.effects.KitAppearance
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase 3.3: the Lucent and Claude palettes are Native design tokens and the application theme pauses Appearance. */
class ApplicationThemesTest {
    @Test
    fun `B-THEME-311 Claude and Lucent light and dark roles match the legacy palettes`() {
        val claudeLight = AppThemes.roles(AppTheme.Claude, dark = false)
        assertEquals(argb(0xFFFAF9F5), claudeLight.ground)
        assertEquals(argb(0xFF141413), claudeLight.text1)
        assertEquals(argb(0xFFE6E3DA), claudeLight.hairline)
        assertFalse(claudeLight.dark)
        val claudeDark = AppThemes.roles(AppTheme.Claude, dark = true)
        assertEquals(argb(0xFF201F1C), claudeDark.ground)
        assertEquals(argb(0xFFFAF9F5), claudeDark.text1)
        assertTrue(claudeDark.dark)
        val lucentLight = AppThemes.roles(AppTheme.Lucent, dark = false)
        assertEquals(argb(0xFFF3F4F6), lucentLight.ground)
        assertEquals(argb(0xFF09664B), lucentLight.success)
        val lucentDark = AppThemes.roles(AppTheme.Lucent, dark = true)
        assertEquals(argb(0xFF14161A), lucentDark.ground)
        assertEquals(argb(0xFF75D8B3), lucentDark.success)
        assertTrue(lucentDark.dark)
    }

    @Test
    fun `B-THEME-312 an application theme pauses Appearance saver and records its own comfort controls`() {
        val plain = KitAppearance(mode = AppearanceMode.Saver, liveBackground = true)
        assertTrue(plain.saver)
        val themed =
            KitAppearance(
                mode = AppearanceMode.Saver,
                liveBackground = true,
                applicationTheme = AppTheme.Claude,
                applicationThemeBrightness = AppThemeBrightness.Dark,
                applicationThemeHaptics = false,
            )
        assertTrue(themed.applicationThemeActive)
        assertFalse(themed.saver, "Saver is an Appearance mode and is paused under an application theme")
        assertNotNull(themed.applicationTheme)
        assertNull(KitAppearance().applicationTheme)
        assertEquals(AppThemeBrightness.Dark, themed.applicationThemeBrightness)
        assertFalse(themed.applicationThemeHaptics)
    }
}
