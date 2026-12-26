package io.github.eslamasabry.opencode_mobile.graph

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.engine.connection.ConnectionRegistry
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportReceipt
import io.github.eslamasabry.oc.engine.settings.backup.BackupExportRequest
import io.github.eslamasabry.oc.engine.settings.backup.BackupPort
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupPreflightInfo
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreChoices
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreReceipt
import java.util.WeakHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

/**
 * Device-side `BackupPort` over `:android:backup` for BackupViewModel (Settings > Local data > Backup and restore).
 * SAF launchers follow the same attach/activate/detach pattern as `AndroidProjectExport`; pending preflights live
 * only in a private cache file until applied or cancelled (`cancel()` also clears them on page close).
 */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<BackupPort>())
@Inject
class AndroidBackupPort(
    private val services: BackupHostServices,
    private val stores: PreviewStores,
    private val connections: ConnectionRegistry,
    private val dispatchers: AppDispatchers,
) : BackupPort {
    private val saf = BackupSafHost(dispatchers)
    private val slot = PendingBackupSlot()
    private val builtin = BuiltinServerBackupBridge(services, stores, connections)
    private val chats = BackupChatTransfer(services, connections, stores)
    private val exporter = BackupExporter(services, stores, builtin, chats, saf, dispatchers)
    private val preflightRunner = BackupPreflightRunner(services, stores, builtin, saf, slot, dispatchers)
    private val applyRunner = BackupApplyRunner(services, stores, builtin, chats, slot, dispatchers)
    private val lane = Mutex()

    fun attach(activity: ComponentActivity) = saf.attach(activity)

    fun activate(activity: ComponentActivity) = saf.activate(activity)

    fun detach(activity: ComponentActivity) = saf.detach(activity)

    override suspend fun export(request: BackupExportRequest): BackupPortResult<BackupExportReceipt> {
        lane.lock()
        return try {
            exporter.run(request)
        } finally {
            lane.unlock()
        }
    }

    override suspend fun preflight(): BackupPortResult<BackupPreflightInfo> {
        lane.lock()
        return try {
            preflightRunner.run()
        } finally {
            lane.unlock()
        }
    }

    override suspend fun apply(choices: BackupRestoreChoices): BackupPortResult<BackupRestoreReceipt> {
        lane.lock()
        return try {
            applyRunner.run(choices)
        } finally {
            lane.unlock()
        }
    }

    override fun cancel() {
        slot.clear()
    }
}

/** Registers SAF zip create/open launchers on the foreground activity and awaits picker results as `Uri?`. */
internal class BackupSafHost(private val dispatchers: AppDispatchers) {
    private val hosts = WeakHashMap<ComponentActivity, SafHostState>()
    private var active: SafHostState? = null

    fun attach(activity: ComponentActivity) {
        val existing = hosts[activity]
        if (existing != null) {
            active = existing
            return
        }
        var holder: SafHostState? = null
        val create =
            activity.registerForActivityResult(ActivityResultContracts.CreateDocument(MIME_ZIP)) { uri ->
                holder?.let { state ->
                    val target = state.result
                    state.result = null
                    target?.complete(uri)
                }
            }
        val open =
            activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
                holder?.let { state ->
                    val target = state.result
                    state.result = null
                    target?.complete(uri)
                }
            }
        val created = SafHostState(create, open)
        holder = created
        hosts[activity] = created
        active = created
    }

    fun activate(activity: ComponentActivity) {
        active = hosts[activity]
    }

    fun detach(activity: ComponentActivity) {
        hosts.remove(activity)?.let { host ->
            if (active === host) active = null
            host.close()
        }
    }

    suspend fun pickCreate(suggestedName: String): Outcome<Uri?> =
        awaitUri { state -> state.create.launch(suggestedName) }

    suspend fun pickOpen(): Outcome<Uri?> =
        awaitUri { state -> state.open.launch(OPEN_MIME_TYPES) }

    private suspend fun awaitUri(launch: (SafHostState) -> Unit): Outcome<Uri?> =
        withContext(dispatchers.main) {
            val host = active
            if (host == null || host.result != null) {
                Outcome.Failed(Failure.Device())
            } else {
                val answer = CompletableDeferred<Uri?>()
                host.result = answer
                try {
                    val launched = attempt({ Failure.Device() }) { launch(host) }
                    if (launched is Outcome.Failed) Outcome.Failed(Failure.Device()) else Outcome.Ok(answer.await())
                } finally {
                    if (host.result === answer) host.result = null
                }
            }
        }

    private class SafHostState(
        val create: ActivityResultLauncher<String>,
        val open: ActivityResultLauncher<Array<String>>,
    ) {
        var result: CompletableDeferred<Uri?>? = null

        fun close() {
            result?.complete(null)
            result = null
        }
    }

    private companion object {
        const val MIME_ZIP = "application/zip"
        val OPEN_MIME_TYPES = arrayOf(MIME_ZIP, "application/x-zip-compressed", "application/octet-stream")
    }
}
