package io.github.eslamasabry.oc.ui.kit

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.font.FontFamily

/** Font families supplied by the host for the application and the chat transcript; null uses the theme's own. */
public data class KitThemeFonts(
    public val app: FontFamily? = null,
    public val chat: FontFamily? = null,
)

/** Lets a host pass custom fonts to [KitTheme] without widening its parameter list. */
public val LocalKitThemeFonts: ProvidableCompositionLocal<KitThemeFonts> =
    staticCompositionLocalOf { KitThemeFonts() }
