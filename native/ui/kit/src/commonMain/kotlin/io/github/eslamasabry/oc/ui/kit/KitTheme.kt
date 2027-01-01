package io.github.eslamasabry.oc.ui.kit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.text.font.FontFamily
import io.github.eslamasabry.oc.ui.design.effects.KitAppearance
import io.github.eslamasabry.oc.ui.kit.platform.KitPlatform
import io.github.eslamasabry.oc.ui.kit.platform.KitSystemSignals
import io.github.eslamasabry.oc.ui.kit.platform.LocalKitPlatform

/**
 * The theme root (plan 06 §5.1). It resolves motion from the system signals, resolves the roles
 * (the pack — Material You from the platform's tones — then the Accent swatch as partner, then
 * Saver), builds colours, Geist typography and tokens, sets the layout direction from [localeTag],
 * applies the root text density (in-app Text size × system, cap 2.5×), measures the window, sets
 * the system bars, and wraps the M3 parts the kit uses in the bridged `MaterialTheme`. Nothing else
 * in the app does any of this.
 *
 * Slice 0 keeps it in the `…ui.kit` package (the shell imports it there); plan 06's `…ui.kit.theme`
 * move rides with the contract freeze.
 */
@Composable
public fun KitTheme(
    appearance: KitAppearance = KitAppearance.Default,
    platform: KitPlatform = LocalKitPlatform.current,
    localeTag: String = defaultLocaleTag(),
    stillFrame: Boolean = false,
    content: @Composable () -> Unit,
) {
    val signals = collectPlatformSignals(platform)
    val identity = KitThemeIdentity(platform, signals, localeTag)
    val resolved = kitThemeResolved(appearance, identity)
    val visuals = kitThemeVisuals(identity, resolved, stillFrame)
    val state = kitThemeState(identity, resolved, visuals)
    KitThemeProviders(state, content)
}

/**
 * Binds [platform] and its collected signals for a subtree inside an active [KitTheme] so callers never override
 * [LocalKitPlatform] while leaving [LocalKitSignals] pointing at the outer theme.
 */
@Composable
public fun KitPlatformScope(platform: KitPlatform, content: @Composable () -> Unit) {
    val signals = collectPlatformSignals(platform)
    val window = io.github.eslamasabry.oc.ui.kit.theme.LocalKitWindow.current
    if (window.finePointer == signals.finePointer) {
        CompositionLocalProvider(
            LocalKitPlatform provides platform,
            io.github.eslamasabry.oc.ui.kit.theme.LocalKitSignals provides signals,
            content = content,
        )
    } else {
        val scopedWindow =
            remember(window, signals.finePointer) { window.copy(finePointer = signals.finePointer) }
        CompositionLocalProvider(
            LocalKitPlatform provides platform,
            io.github.eslamasabry.oc.ui.kit.theme.LocalKitSignals provides signals,
            io.github.eslamasabry.oc.ui.kit.theme.LocalKitWindow provides scopedWindow,
            content = content,
        )
    }
}

@Composable
private fun collectPlatformSignals(platform: KitPlatform): KitSystemSignals =
    platform.signals.collectAsState().value

/**
 * The default when the caller passes no tag: the platform locale. CMP has no snapshot-backed common
 * replacement for `Locale.current`; `:ui:shell` passes the resolved app locale (`oc.appLocale`, P6)
 * instead of relying on this.
 */
@Suppress("DEPRECATION") private fun defaultLocaleTag(): String = Locale.current.toLanguageTag()

private val rtlLanguages = setOf("ar", "fa", "he", "iw", "ur", "ps", "ckb", "yi")

internal fun languageOf(tag: String): String =
    tag.substringBefore('-').substringBefore('_').lowercase()

internal fun isRtl(tag: String): Boolean = languageOf(tag) in rtlLanguages

internal fun isArabic(tag: String): Boolean = languageOf(tag) == "ar"
