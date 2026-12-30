package io.github.eslamasabry.oc.feature.settings.presentation

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.flow.StateFlow

/** Phase 3.5: where the app's private and public log files live and whether the public mirror is on. */
public data class AppLogMirrorFacts(
    public val privatePath: String? = null,
    public val publicPath: String = "",
    public val publicEnabled: Boolean = false,
    public val allFilesGranted: Boolean = false,
)

/** Report a problem › Log files: the paths and the All files access entry. */
public interface AppLogMirrorSetting {
    public val facts: StateFlow<AppLogMirrorFacts>

    public fun refresh()

    public suspend fun requestAllFilesAccess(): Outcome<Unit>
}
