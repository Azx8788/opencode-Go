package io.github.eslamasabry.oc.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import io.github.eslamasabry.oc.ui.routes.AppRoute
import io.github.eslamasabry.oc.ui.shell.nav.ShellDestination
import io.github.eslamasabry.oc.ui.shell.nav.ShellRailFrame
import io.github.eslamasabry.oc.ui.shell.nav.ShellShortcut
import io.github.eslamasabry.oc.ui.shell.nav.ShellShortcuts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import dev.zacsweers.metrox.viewmodel.LocalMetroViewModelFactory
import dev.zacsweers.metrox.viewmodel.MetroViewModelFactory
import io.github.eslamasabry.oc.ui.design.effects.KitAppearance
import io.github.eslamasabry.oc.ui.kit.KitTheme
import io.github.eslamasabry.oc.ui.kit.KitThemeFonts
import io.github.eslamasabry.oc.ui.kit.LocalKitThemeFonts
import io.github.eslamasabry.oc.ui.kit.modal.KitSheetHost
import io.github.eslamasabry.oc.ui.kit.modal.KitToastHost
import io.github.eslamasabry.oc.ui.kit.modal.KitToastState
import io.github.eslamasabry.oc.ui.kit.modal.LocalKitToasts
import io.github.eslamasabry.oc.ui.kit.platform.KitPlatform
import io.github.eslamasabry.oc.ui.kit.platform.LocalKitPlatform
import io.github.eslamasabry.oc.ui.kit.status.KitStatusScope
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitWindow
import io.github.eslamasabry.oc.ui.routes.ChatRoute
import io.github.eslamasabry.oc.ui.routes.ChatsRoute
import io.github.eslamasabry.oc.ui.routes.RouteSaving
import io.github.eslamasabry.oc.ui.shell.nav.RowTransformGate
import io.github.eslamasabry.oc.ui.shell.nav.ShellKeyPark
import io.github.eslamasabry.oc.ui.shell.nav.ShellNavDisplay
import io.github.eslamasabry.oc.ui.shell.nav.LocalShellPanes
import io.github.eslamasabry.oc.ui.shell.nav.ShellPanes
import io.github.eslamasabry.oc.ui.shell.nav.ShellPanesState
import io.github.eslamasabry.oc.ui.shell.nav.motionLevelOf

/** The person's stored display choices (Settings › Appearance, Language), applied live by [App]. */
/** The chosen font families; null falls back to the theme's default. */
public data class ShellFonts(
    public val app: FontFamily? = null,
    public val chat: FontFamily? = null,
)

/**
 * What the root reads from the host's stored preferences: appearance, language and the chosen
 * application/chat font families. A host that passes no locale tag gets the platform's, and
 * passes a tag always or never.
 */
public data class ShellDisplay(
    public val appearance: KitAppearance = KitAppearance.Default,
    public val localeTag: String? = null,
    public val fonts: ShellFonts = ShellFonts(),
)

/**
 * The root both apps call (plan 03 §21.1). Boot/migration gate and safe mode join with
 * :engine:entry (slice 2). [display] carries the person's stored appearance and language choices,
 * so every screen follows them live, along with the chosen application and chat font families.
 */
@Composable
public fun App(
    deps: ShellDependencies,
    platform: KitPlatform,
    viewModels: MetroViewModelFactory,
    display: ShellDisplay = ShellDisplay(),
    windowContent: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    val fonts = display.fonts
    CompositionLocalProvider(
        LocalKitPlatform provides platform,
        LocalMetroViewModelFactory provides viewModels,
        LocalKitThemeFonts provides KitThemeFonts(fonts.app, fonts.chat),
    ) {
        if (display.localeTag == null) {
            KitTheme(appearance = display.appearance) {
                windowContent { NavShell(start = ChatsRoute.Home, deps = deps) }
            }
        } else {
            KitTheme(appearance = display.appearance, localeTag = display.localeTag) {
                windowContent { NavShell(start = ChatsRoute.Home, deps = deps) }
            }
        }
    }
}

/**
 * Nav3 with a user-owned back stack, per-entry ViewModel stores and contributed entry installers
 * (plan 03 §15.4), route motion and predictive back with the row → chat transform, option A (P2;
 * plan 07 §3.2, plan 08 §5.4).
 */
@Composable
public fun NavShell(
    start: AppRoute,
    deps: ShellDependencies,
    gate: RowTransformGate = remember { RowTransformGate() },
) {
    val backStack = rememberNavBackStack(RouteSaving.configuration, start)
    DisposableEffect(backStack, gate) {
        deps.navigator.attach(backStack)
        deps.navigator.gateListener = gate::on
        onDispose {
            deps.navigator.gateListener = null
            deps.navigator.detach(backStack)
        }
    }
    LaunchedEffect(backStack) {
        snapshotFlow { backStack.toList() }.collect { deps.navigator.publish() }
    }
    val provider =
        remember(deps.installers) {
            entryProvider<NavKey> { deps.installers.forEach { with(it) { install() } } }
        }
    val scale by deps.motion.animatorScale.collectAsState()
    // From 840 dp and not short, a list stands beside the page opened from it (big screens, slice 3).
    val beside = ShellPanes.beside(LocalKitWindow.current)
    SideEffect { deps.navigator.beside = beside }
    val panes = remember(beside, deps.navigator) { ShellPanesState(beside, deps.navigator.restPages) }
    val conditions = deps.statusSources.mapNotNull { it.status() }
    // One toast slot for the window: every page's `LocalKitToasts.current?.show(...)` lands here (it was provided
    // nowhere, so every toast was silent).
    val toasts = remember { KitToastState() }
    CompositionLocalProvider(LocalKitToasts provides toasts, LocalShellPanes provides panes) {
    KitStatusScope(conditions) {
        // N-55: a hardware key nothing on the page used never presses a button or turns into Back.
        // s28: the shell's Ctrl/⌘ shortcuts (F: shortcuts.dart), with or without a field focused; outside the
        // focus park so a parked focus still reaches them.
        Box(
            Modifier.fillMaxSize().onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val shortcut =
                    ShellShortcuts.of(
                        event.key,
                        event.isCtrlPressed,
                        event.isMetaPressed,
                        event.isAltPressed,
                        event.isShiftPressed,
                    ) ?: return@onPreviewKeyEvent false
                val top = backStack.lastOrNull() as? AppRoute
                if (!ShellShortcuts.claims(shortcut, top)) return@onPreviewKeyEvent false
                ShellShortcuts.perform(shortcut, deps.navigator, top)
                true
            }
        ) {
            ShellKeyPark(onChat = { backStack.lastOrNull() is ChatRoute }) {
                // App-wide questions get their own modal host above every route (each KitScreen hosts
                // its own modals inside); with none contributed the tree is unchanged.
                if (deps.overlays.isEmpty()) {
                    ShellWide(backStack, deps, beside) { ShellNav(backStack, gate, scale, deps, provider) }
                    ShellPageLights(backStack, deps)
                } else {
                    KitSheetHost(Modifier.fillMaxSize()) {
                        ShellWide(backStack, deps, beside) { ShellNav(backStack, gate, scale, deps, provider) }
                        ShellPageLights(backStack, deps)
                        deps.overlays.forEach { it.Content() }
                    }
                }
            }
            KitToastHost(toasts)
        }
    }
    }
}

/**
 * The edge light on a conversation's Files, Changes and Git pages, above the page and under every app-wide overlay.
 * Outside the rail's frame: the rail shows only on Home and Settings, which carry no light, so a wide window changes
 * nothing for it.
 */
@Composable
private fun ShellPageLights(backStack: List<NavKey>, deps: ShellDependencies) {
    if (deps.pageLights.isEmpty()) return
    val top = backStack.lastOrNull() as? AppRoute
    deps.pageLights.forEach { it.Content(top) }
}

/**
 * s28: from medium, the rail beside the shell's destinations (Conversations, Settings); a phone is unchanged. A list
 * standing beside its page is the navigation there, so no rail joins it.
 */
@Composable
private fun ShellWide(
    backStack: List<NavKey>,
    deps: ShellDependencies,
    beside: Boolean,
    content: @Composable () -> Unit,
) {
    val top = backStack.lastOrNull() as? AppRoute
    // Only a list with a resting page (Home) is the navigation itself; Settings beside its pages keeps its rail place.
    val panes = beside && ShellPanes.layoutOf(backStack)?.pair?.rest != null
    ShellRailFrame(
        top = if (panes) null else top,
        onSelect = { destination ->
            when (destination) {
                ShellDestination.Chats -> ShellShortcuts.perform(ShellShortcut.Chats, deps.navigator, top)
                ShellDestination.Settings -> ShellShortcuts.openSettings(deps.navigator, top)
            }
        },
        content = content,
    )
}

@Composable
private fun ShellNav(
    backStack: List<NavKey>,
    gate: RowTransformGate,
    scale: Float,
    deps: ShellDependencies,
    provider: (NavKey) -> NavEntry<NavKey>,
) {
    ShellNavDisplay(
        backStack = backStack,
        gate = gate,
        level = motionLevelOf(scale),
        onSystemBack = deps.navigator::systemBack,
        baseDecorators =
            listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
        entryProvider = provider,
    )
}
