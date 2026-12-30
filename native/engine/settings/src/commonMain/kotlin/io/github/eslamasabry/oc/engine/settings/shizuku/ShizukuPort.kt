package io.github.eslamasabry.oc.engine.settings.shizuku

import io.github.eslamasabry.oc.core.common.Outcome
import kotlinx.coroutines.flow.StateFlow

public enum class ShizukuAccess { Unknown, Offline, Waiting, Granted, Denied, Unconfirmed }

public data class ShizukuStatus(
    val enabled: Boolean = false,
    val access: ShizukuAccess = ShizukuAccess.Unknown,
    val overlayAllowed: Boolean = false,
)

public interface ShizukuPort {
    public val status: StateFlow<ShizukuStatus>
    public suspend fun refresh(): Outcome<Unit>
    public suspend fun enable(enabled: Boolean): Outcome<Unit>
    public suspend fun request(): Outcome<Unit>
}
