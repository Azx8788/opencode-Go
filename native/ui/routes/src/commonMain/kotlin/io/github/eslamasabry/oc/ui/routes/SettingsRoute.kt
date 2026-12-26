package io.github.eslamasabry.oc.ui.routes

import kotlinx.serialization.Serializable

/**
 * App preferences (plan 07 §5 I). The hub and its pages share one route: the pages are the settings
 * module's own stack.
 */
@Serializable
public sealed interface SettingsRoute : AppRoute {
    @Serializable public data object Home : SettingsRoute

    @Serializable public data object ReportProblem : SettingsRoute

    /**
     * A stable settings row identifier; the settings feature resolves its page and scroll target.
     */
    @Serializable
    public data class Target(
        val rowTag: String,
        /** Help › Tips "Show me": run the page's guide (Appearance's "Make it yours") as the page opens. */
        val guide: Boolean = false,
    ) : SettingsRoute

    @Serializable
    public data class ModelDefaults(
        val profile: io.github.eslamasabry.oc.core.common.ids.ProfileId? = null
    ) : SettingsRoute
    @Serializable public data object WhatsNew : SettingsRoute

    @Serializable
    public data class Permissions(val profile: io.github.eslamasabry.oc.core.common.ids.ProfileId) :
        SettingsRoute

    @Serializable public data object Notifications : SettingsRoute

    /** s28: the keyboard shortcut list (Ctrl/⌘ + /, F: shortcuts.dart `ShowShortcutsHelpIntent`). */
    @Serializable public data object KeyboardShortcuts : SettingsRoute

    /** Phase 2.1: named provider keys, balance, TLS pin, compatibility, context window and custom headers. */
    @Serializable
    public data class ProviderAdvanced(
        val profileId: String,
        val providerId: String = "openai",
    ) : SettingsRoute

    /** Phase 2.3: whole-device backup v2 export and import. */
    @Serializable public data object Backup : SettingsRoute

    /** Phase 2.3: read-only shelf of conversations kept by a v2 restore without server import. */
    @Serializable public data object BackupShelf : SettingsRoute
}
