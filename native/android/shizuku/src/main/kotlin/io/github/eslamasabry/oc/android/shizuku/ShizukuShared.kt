package io.github.eslamasabry.oc.android.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject
import rikka.shizuku.Shizuku
import java.io.File
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** One durable operation in flight; state and admission are serialized on [ShizukuShared.control]. */
internal class ShizukuOperation(
    val id: String,
    val owner: ShizukuProtocol.Owner,
    val command: String,
    val timeout: Int,
    val limit: Int,
    val ready: ShizukuBindingState.Ready<IShizukuCommandService>,
) {
    val cancelled = AtomicBoolean(false)
}

/** The arguments of a new operation, grouped so the submit path stays readable. */
internal data class ShizukuNewOperation(
    val id: String,
    val owner: ShizukuProtocol.Owner,
    val command: String,
    val timeout: Int?,
)

/** All mutable broker state, shared by the parts; every access happens inside [control]. */
internal class ShizukuShared {
    var app: Context? = null
    val updates = MutableStateFlow<Map<String, Any?>>(emptyMap())
    var status: Map<String, Any?> = emptyMap()
    var statusRevision = 0L
    var stoppedByUser = false
    val initialized = AtomicBoolean(false)
    val brokerInstance = UUID.randomUUID().toString()
    val permission = ShizukuPermissionRequest()
    val binding = ShizukuBindingState<IShizukuCommandService>(SystemClock::elapsedRealtime)
    val connections = ShizukuConnectionRegistry<ServiceConnection>()
    val operations = mutableMapOf<String, ShizukuOperation>()
    val nativeResults = mutableMapOf<String, MutableList<(JSONObject) -> Unit>>()
    val waiters = mutableListOf<(ShizukuBindingState.Ready<IShizukuCommandService>?, String?) -> Unit>()
    var nextPermissionRequestCode = REQUEST_CODE

    val main = Handler(Looper.getMainLooper())
    val control =
        ScheduledThreadPoolExecutor(1) { task -> Thread(task, "shizuku-state").apply { isDaemon = true } }
            .apply { removeOnCancelPolicy = true }
    val rpc =
        ThreadPoolExecutor(
            RPC_THREADS, RPC_THREADS, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(RPC_QUEUE),
            { task -> Thread(task, "shizuku-ipc").apply { isDaemon = true } },
        )
    val bindingRpc =
        ThreadPoolExecutor(
            1, 1, 0, TimeUnit.MILLISECONDS, ArrayBlockingQueue(RPC_QUEUE),
            { task -> Thread(task, "shizuku-binding-ipc").apply { isDaemon = true } },
        )
    val journal by lazy {
        ShizukuOperationJournal(File(requireNotNull(app).filesDir, "shizuku-operations"), System::currentTimeMillis)
    }
    val serviceArgs by lazy {
        Shizuku.UserServiceArgs(ComponentName(requireNotNull(app), ShizukuCommandService::class.java))
            .daemon(false)
            .version(ShizukuProtocol.SERVICE_VERSION)
            .tag("${requireNotNull(app).packageName}-${android.os.Process.myUid() / UID_DIVISOR}-shizuku")
            .processNameSuffix("shizuku")
    }

    companion object {
        const val REQUEST_CODE = 7412
        const val UID_DIVISOR = 100_000
        const val UID_SHELL = 2000
        const val MIN_SHIZUKU_VERSION = 11
        const val RPC_THREADS = 3
        const val RPC_QUEUE = 16
        const val WAITER_LIMIT = 4
        const val MS_PER_SECOND = 1000
        const val KIB = 1024
        const val DISPATCH_GRACE_MS = 5000L
        const val RECONCILE_WATCHDOG_MS = 2000L
        const val DEFAULT_ALLOW_DELAY = 10
        const val DEFAULT_OVERLAY_TIMEOUT = 30
        const val DEFAULT_COMMAND_TIMEOUT = 30
        const val DEFAULT_MAX_OUTPUT_KIB = 64
        const val MAX_ALLOW_DELAY = 60
        const val MIN_OVERLAY_TIMEOUT = 10
        const val MAX_OVERLAY_TIMEOUT = 120
        const val MIN_COMMAND_TIMEOUT = 1
        const val MAX_COMMAND_TIMEOUT = 120
        const val MIN_OUTPUT_KIB = 4
        const val MAX_OUTPUT_KIB = 256
        const val PREFS = "shizuku_settings"
        const val ENABLED = "enabled"
        const val DIRECT_READ_ONLY = "direct_read_only"
        const val ADVANCED_MODE = "advanced_mode"
        const val ALLOW_DELAY_SECONDS = "allow_delay_seconds"
        const val OVERLAY_TIMEOUT_SECONDS = "overlay_timeout_seconds"
        const val COMMAND_TIMEOUT_SECONDS = "command_timeout_seconds"
        const val MAX_OUTPUT_KIB_KEY = "max_output_kib"
        val ALLOWED_UIDS = setOf(0, UID_SHELL)
        val FINISHED_STATES = setOf("succeeded", "failed", "cancelled", "unknown")
    }
}
