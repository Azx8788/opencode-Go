package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.core.common.ids.ProfileId
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import io.github.eslamasabry.oc.core.data.migration.MigrationOnly
import io.github.eslamasabry.oc.engine.connection.ConnectionGraph
import io.github.eslamasabry.oc.engine.connection.ConnectionRegistry
import io.github.eslamasabry.opencode_mobile.BuiltinLinux

/** Picks the active live connection graph: the active profile first, else the first live connection. */
internal fun activeConnectionGraph(
    connections: ConnectionRegistry,
    stores: PreviewStores,
): ConnectionGraph? {
    val live = connections.live.value
    val activeId = stores.profiles.activeId.value
    return (if (activeId != null) live[activeId] else null) ?: live.values.firstOrNull()
}

/** Decides when server files and owner-fenced restarts apply (built-in server on this phone only). */
internal class BuiltinServerBackupBridge(
    private val services: BackupHostServices,
    private val stores: PreviewStores,
    private val connections: ConnectionRegistry,
) {
    fun serverTarget(): AndroidServerFileTarget? =
        if (isBuiltinActive()) AndroidServerFileTarget(BuiltinLinux.get(services.app)) else null

    fun isBuiltinActive(): Boolean {
        val owner = builtinOwner()
        val live = activeConnectionGraph(connections, stores)
        val loaded = owner?.let { stores.profiles.profile(it) }
        val liveMatches = live == null || live.profile.id.raw == owner?.raw
        return BuiltinLinux.get(services.app).installed &&
            owner != null && liveMatches && loaded?.managedOnPhone == true
    }

    /** Restarts the built-in server through `BuiltinRuntime.restartOwned` only for its managed phone owner. */
    suspend fun restartOwnedIfManaged() {
        val owner = builtinOwner()
        val loaded = owner?.let { stores.profiles.profile(it) }
        if (owner != null && loaded?.managedOnPhone == true && BuiltinLinux.get(services.app).installed) {
            attempt({ Failure.StorageRefused() }) {
                services.runtime.value.restartOwned(owner)
            }
        }
    }

    @OptIn(MigrationOnly::class)
    private fun builtinOwner(): ProfileId? {
        val raw = (stores.prefs.migrationReader().get(KEY_BUILTIN_OWNER) as? PrefValue.Str)?.value
        return raw?.takeIf { it.isNotEmpty() }?.let(::ProfileId)
    }

    private companion object {
        const val KEY_BUILTIN_OWNER = "oc.builtinServerOwner"
    }
}
