package io.github.eslamasabry.oc.ui.kit

import androidx.compose.foundation.Indication
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density as UiDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import io.github.eslamasabry.oc.ui.design.color.AppTheme
import io.github.eslamasabry.oc.ui.design.color.AppThemeBrightness
import io.github.eslamasabry.oc.ui.design.color.AppThemes
import io.github.eslamasabry.oc.ui.design.color.DynamicSource
import io.github.eslamasabry.oc.ui.design.color.PackId
import io.github.eslamasabry.oc.ui.design.color.Roles
import io.github.eslamasabry.oc.ui.design.color.ThemeResolver
import io.github.eslamasabry.oc.ui.design.effects.AppearanceMode
import io.github.eslamasabry.oc.ui.design.effects.GlassTuning
import io.github.eslamasabry.oc.ui.design.effects.KitAppearance
import io.github.eslamasabry.oc.ui.design.motion.MotionLevel
import io.github.eslamasabry.oc.ui.design.motion.MotionSignals
import io.github.eslamasabry.oc.ui.design.motion.resolveMotion
import io.github.eslamasabry.oc.ui.design.style.Style
import io.github.eslamasabry.oc.ui.design.style.StyleResolver
import io.github.eslamasabry.oc.ui.design.tokens.Alphas
import io.github.eslamasabry.oc.ui.design.tokens.Density
import io.github.eslamasabry.oc.ui.design.tokens.Tokens
import io.github.eslamasabry.oc.ui.kit.effects.LocalKitGlassTuning
import io.github.eslamasabry.oc.ui.kit.foundation.KitClipboardMode
import io.github.eslamasabry.oc.ui.kit.foundation.KitLayerCycles
import io.github.eslamasabry.oc.ui.kit.foundation.rememberAppTextDensity
import io.github.eslamasabry.oc.ui.kit.icon.KitIconFamilies
import io.github.eslamasabry.oc.ui.kit.icon.LocalKitIconFamilies
import io.github.eslamasabry.oc.ui.kit.icon.rememberKitIconFamilies
import io.github.eslamasabry.oc.ui.kit.live.KitLiveShare
import io.github.eslamasabry.oc.ui.kit.live.LocalKitLiveShare
import io.github.eslamasabry.oc.ui.kit.live.rememberKitLiveShare
import io.github.eslamasabry.oc.ui.kit.motion.KitMotionScheme
import io.github.eslamasabry.oc.ui.kit.motion.KitMotionState
import io.github.eslamasabry.oc.ui.kit.platform.KitPlatform
import io.github.eslamasabry.oc.ui.kit.platform.KitSystemSignals
import io.github.eslamasabry.oc.ui.kit.platform.LocalKitPlatform
import io.github.eslamasabry.oc.ui.kit.teaching.KitTipPresence
import io.github.eslamasabry.oc.ui.kit.teaching.LocalKitTipPresence
import io.github.eslamasabry.oc.ui.kit.theme.KitColors
import io.github.eslamasabry.oc.ui.kit.theme.KitStyleState
import io.github.eslamasabry.oc.ui.kit.theme.KitThemeCover
import io.github.eslamasabry.oc.ui.kit.theme.KitThemeFadeFrame
import io.github.eslamasabry.oc.ui.kit.theme.KitTypography
import io.github.eslamasabry.oc.ui.kit.theme.KitWindowInfo
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitAppDensity
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitAppearance
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitColors
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitLocaleTag
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitMotion
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitRoles
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitSignals
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitStyle
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitThemeCover
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitTokens
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitTypography
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitWindow
import io.github.eslamasabry.oc.ui.kit.theme.kitThemeCover
import io.github.eslamasabry.oc.ui.kit.theme.rememberKitFonts
import io.github.eslamasabry.oc.ui.kit.theme.MaterialBridge
import io.github.eslamasabry.oc.ui.kit.theme.rememberKitThemeFade
import io.github.eslamasabry.oc.ui.kit.theme.rememberSettledScheme
import io.github.eslamasabry.oc.ui.kit.theme.toKitColors
import io.github.eslamasabry.oc.ui.kit.wait.KitWaitMode
import io.github.eslamasabry.oc.ui.kit.wait.LocalKitWaitMode

internal class KitThemeIdentity(
    val platform: KitPlatform,
    val signals: KitSystemSignals,
    val localeTag: String,
)

internal class KitThemeResolved(
    val host: KitAppearance,
    val effective: KitAppearance,
    val style: KitStyleState,
    val roles: Roles,
    val colors: KitColors,
    val level: MotionLevel,
)

internal class KitThemeVisuals(
    val fade: KitThemeFadeFrame,
    val scheme: ColorScheme,
    val motion: KitMotionState,
)

internal class KitThemeIdentityLocals(
    val iconFamilies: KitIconFamilies,
    val live: KitLiveShare,
    val direction: LayoutDirection,
)

internal class KitThemeLookLocals(
    val appearance: KitAppearance,
    val glassTuning: GlassTuning?,
    val colors: KitColors,
    val roles: Roles,
    val cover: KitThemeCover,
)

internal class KitThemeFrameLocals(
    val typography: KitTypography,
    val tokens: Tokens,
    val tipPresence: KitTipPresence,
    val window: KitWindowInfo,
    val density: UiDensity,
)

internal class KitThemeMaterialLocals(
    val indication: Indication,
    val ripple: RippleConfiguration,
    val selection: TextSelectionColors,
    val waitColour: Boolean,
)

internal data class KitThemeState(
    val identity: KitThemeIdentity,
    val resolved: KitThemeResolved,
    val visuals: KitThemeVisuals,
    val id: KitThemeIdentityLocals,
    val look: KitThemeLookLocals,
    val frame: KitThemeFrameLocals,
    val material: KitThemeMaterialLocals,
)

@Composable
internal fun kitThemeResolved(appearance: KitAppearance, identity: KitThemeIdentity): KitThemeResolved {
    val signals = identity.signals
    val dark = kitThemeDark(appearance)
    val effective = kitThemeAppearance(appearance, dark)
    val appTheme = appearance.applicationTheme
    val dynamic =
        if (appearance.pack == PackId.Dynamic) {
            remember(identity.platform, dark) { identity.platform.dynamicSource() }
        } else {
            null
        }
    val styleState =
        remember(effective.style, effective.fineTune, effective.density, effective.saver, signals.highContrast) {
            kitStyleState(effective, signals.highContrast)
        }
    val roles =
        remember(appTheme, dark, effective.pack, effective.accent, effective.saver, dynamic, styleState.style) {
            kitThemeRoles(appTheme, dark, effective, dynamic, styleState.style)
        }
    val colors = remember(roles) { roles.toKitColors() }
    val level =
        resolveMotion(
            MotionSignals(signals.animatorScale, signals.powerSave, signals.severeHeat),
            effective.motion,
            effective.saver,
        )
    return KitThemeResolved(appearance, effective, styleState, roles, colors, level)
}

@Composable
internal fun kitThemeVisuals(
    identity: KitThemeIdentity,
    resolved: KitThemeResolved,
    stillFrame: Boolean,
): KitThemeVisuals {
    // P-029, M-019: a theme change fades the old screen's picture out over the new colours in 200 ms; the parts'
    // own moves keep running underneath.
    val fades = resolved.level != MotionLevel.Off && !stillFrame
    val fade =
        rememberKitThemeFade(
            resolved.colors, resolved.roles,
            fades = fades,
            captureWindow = identity.platform::captureWindow,
        )
    // P-116: Material keeps its colours in a static local holding an identity-compared ColorScheme, so swapping it
    // recomposes everything under the theme. The kit's own colours (dynamic locals) change at once; Material's scheme
    // settles after a theme switch's motion has finished ([rememberSettledScheme]), so its one full recomposition
    // never lands on a frame that moves.
    val scheme = rememberSettledScheme(resolved.roles, defers = fades)
    val motion = remember(resolved.level, stillFrame) { KitMotionState(resolved.level, stillFrame) }
    return KitThemeVisuals(fade, scheme, motion)
}

@Composable
internal fun kitThemeState(
    identity: KitThemeIdentity,
    resolved: KitThemeResolved,
    visuals: KitThemeVisuals,
): KitThemeState {
    val fonts = LocalKitThemeFonts.current
    val arabic = isArabic(identity.localeTag)
    val activeAppFont = fonts.app.takeUnless { resolved.host.applicationTheme != null }
    val activeChatFont = fonts.chat.takeUnless { resolved.host.applicationTheme != null }
    val families = rememberKitFonts(arabic, activeAppFont)
    val iconFamilies = rememberKitIconFamilies()
    val typography =
        remember(families, arabic, resolved.host.applicationTheme, activeChatFont) {
            KitTypography(families, arabic, resolved.host.applicationTheme, activeChatFont)
        }
    val tokens = Tokens.of(resolved.style.knobs.density)
    val direction = if (isRtl(identity.localeTag)) LayoutDirection.Rtl else LayoutDirection.Ltr
    val ripple = remember { kitRippleConfiguration() }
    val selection =
        remember(visuals.fade.colors) {
            TextSelectionColors(visuals.fade.colors.accent, visuals.fade.colors.accent.copy(alpha = 0.30f))
        }
    val appDensity = rememberAppTextDensity(resolved.effective.textSize)
    val container = LocalWindowInfo.current.containerSize
    val window =
        remember(container, appDensity.density, identity.signals.finePointer) {
            kitWindowInfo(container, appDensity.density, identity.signals.finePointer)
        }
    identity.platform.SystemBars(darkContent = !visuals.fade.colors.dark, ground = visuals.fade.colors.ground)
    // A layer drawn inside its own recording throws where rules throw (debug, test, preview), else is left out.
    SideEffect { KitLayerCycles.strict = identity.platform.isDebug }
    // One live background for every page under this root (smoothness round 2): one clock, one picture per page size.
    val live = rememberKitLiveShare()
    return KitThemeState(
        identity = identity,
        resolved = resolved,
        visuals = visuals,
        id = KitThemeIdentityLocals(iconFamilies, live, direction),
        look =
            KitThemeLookLocals(
                resolved.effective.copy(style = resolved.style.style),
                resolved.host.glassTuning?.takeIf { it.inApp },
                visuals.fade.colors, visuals.fade.roles, visuals.fade.cover,
            ),
        frame = KitThemeFrameLocals(typography, tokens, remember { KitTipPresence() }, window, appDensity),
        material =
            KitThemeMaterialLocals(
                remember(identity.platform) { identity.platform.pressIndication(Color.Unspecified) },
                ripple, selection, resolved.host.colourWaitMarks,
            ),
    )
}

@Composable
private fun kitThemeDark(appearance: KitAppearance): Boolean {
    val appTheme = appearance.applicationTheme
    if (appTheme != null) {
        return when (appearance.applicationThemeBrightness) {
            AppThemeBrightness.System -> isSystemInDarkTheme()
            AppThemeBrightness.Light -> false
            AppThemeBrightness.Dark -> true
        }
    }
    return when (appearance.mode) {
        AppearanceMode.System -> isSystemInDarkTheme()
        AppearanceMode.Light -> false
        AppearanceMode.Dark,
        AppearanceMode.Saver -> true
    }
}

/** An application theme owns brightness, text size, motion and haptics; Appearance's pack, accent and fonts pause. */
private fun kitThemeAppearance(appearance: KitAppearance, dark: Boolean): KitAppearance {
    if (appearance.applicationTheme == null) return appearance
    return appearance.copy(
        mode = if (dark) AppearanceMode.Dark else AppearanceMode.Light,
        textSize = appearance.applicationThemeTextSize,
        motion = appearance.applicationThemeMotion,
        haptics = appearance.applicationThemeHaptics,
        liveBackground = false,
        liveHeldByStyle = false,
    )
}

/** Called once per composition of the theme, and only for Material You (plan 06 §5.5). */
private fun kitStyleState(appearance: KitAppearance, highContrast: Boolean): KitStyleState {
    val style = StyleResolver.effectiveStyle(appearance.style, highContrast, appearance.saver)
    // The older `density` field is a Fine-tune Spacing choice too.
    val tune =
        if (appearance.fineTune.density == null && appearance.density != Density.Comfortable) {
            appearance.fineTune.copy(density = appearance.density)
        } else {
            appearance.fineTune
        }
    return KitStyleState(
        style,
        StyleResolver.spec(style),
        StyleResolver.knobsFor(appearance.style, tune, highContrast, appearance.saver),
    )
}

private fun kitThemeRoles(
    appTheme: AppTheme?,
    dark: Boolean,
    appearance: KitAppearance,
    dynamic: DynamicSource?,
    style: Style,
): Roles {
    val base =
        if (appTheme != null) AppThemes.roles(appTheme, dark)
        else ThemeResolver.roles(appearance.pack, appearance.accent, dark, appearance.saver, dynamic)
    // The style's own role adjustment (Signal's signal-box palette among them; hook H6).
    return StyleResolver.adjust(base, style)
}

private fun kitWindowInfo(container: IntSize, density: Float, finePointer: Boolean): KitWindowInfo =
    if (container.width == 0) {
        KitWindowInfo.Phone.copy(finePointer = finePointer)
    } else {
        KitWindowInfo(container.width / density, container.height / density, finePointer)
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun KitThemeProviders(state: KitThemeState, content: @Composable () -> Unit) {
    val i = state.identity
    val l = state.look
    val t = state.frame
    val n = state.material
    CompositionLocalProvider(
        LocalKitLiveShare provides state.id.live,
        LocalKitPlatform provides i.platform,
        LocalKitSignals provides i.signals,
        LocalKitIconFamilies provides state.id.iconFamilies,
        LocalKitAppearance provides l.appearance,
        // The person's Colours › Waiting marks choice, once for the whole app.
        LocalKitWaitMode provides if (n.waitColour) KitWaitMode.Colour else KitWaitMode.Ink,
        LocalKitStyle provides state.resolved.style,
        // The Glass lab's tuning, while its "Use in the whole app" switch is on (null: the shipped glass).
        LocalKitGlassTuning provides l.glassTuning,
        LocalKitRoles provides l.roles,
        LocalKitLocaleTag provides i.localeTag,
        LocalKitColors provides l.colors,
        LocalKitThemeCover provides l.cover,
        LocalKitTypography provides t.typography,
        LocalKitTokens provides t.tokens,
        LocalKitTipPresence provides t.tipPresence,
        LocalKitMotion provides state.visuals.motion,
        LocalKitWindow provides t.window,
        LocalLayoutDirection provides state.id.direction,
        LocalDensity provides t.density,
        LocalKitAppDensity provides t.density,
        // Material's theme provides its own ripple under this one; a value that changed with the colours only cost
        // a full recomposition (static local), so it is made once per platform.
        LocalIndication provides n.indication,
        LocalRippleConfiguration provides n.ripple,
        LocalTextSelectionColors provides n.selection,
    ) {
        // One motion scheme for kit and M3 parts alike (motion lead 2026-11-07): springs, snapping under Off.
        val motionScheme = remember(state.visuals.motion) { KitMotionScheme(state.visuals.motion) }
        MaterialTheme(
            colorScheme = state.visuals.scheme,
            motionScheme = motionScheme,
            shapes = MaterialBridge.shapes,
            typography = remember(t.typography) { MaterialBridge.typography(t.typography) },
        ) {
            Box(Modifier.kitThemeCover(l.cover), propagateMinConstraints = true) {
                i.platform.ClipboardBoundary(KitClipboardMode.Public) { content() }
            }
        }
    }
}

/**
 * Dart `KitInk.alpha`: the ripple is the part's ink at 12 % (M3's own default is 10 %). M3 1.5
 * deprecates the per-state alphas with no replacement that sets them, so the deprecated constructor
 * is kept on purpose (P7 report, D-list).
 */
@Suppress("DEPRECATION")
@OptIn(ExperimentalMaterial3Api::class)
internal fun kitRippleConfiguration(): RippleConfiguration =
    RippleConfiguration(
        rippleAlpha =
            RippleAlpha(
                draggedAlpha = 0.16f,
                focusedAlpha = Alphas.FOCUSED,
                hoveredAlpha = Alphas.HOVERED,
                pressedAlpha = Alphas.PRESSED,
            )
    )
