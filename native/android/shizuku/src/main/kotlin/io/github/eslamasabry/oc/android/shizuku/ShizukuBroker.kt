package io.github.eslamasabry.oc.android.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.provider.Settings
import kotlinx.coroutines.CompletableDeferred
import org.json.JSONException
import org.json.JSONObject
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuProvider
import rikka.sui.Sui
import java.io.IOException
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Orchestrates the broker parts; every part shares [ShizukuShared] and serializes on its control executor. */
internal class ShizukuBroker {
    private val shared = ShizukuShared()
    private val status = ShizukuStatusPart(shared)
    private val permission = ShizukuPermissionPart(shared)
    private val binder = ShizukuBinderPart(shared, status)
    private val confirm = ShizukuConfirmPart(shared)
    private val execution = ShizukuExecutionPart(shared, binder, confirm)
    private val bridge = ShizukuBridgePart(shared, status, binder, execution)

    init {
        status.binder = binder
        status.permission = permission
        binder.execution = execution
        confirm.execution = execution
    }

    val updates get() = shared.updates

    fun initialize(context: Context) = status.initialize(context)
    fun refresh() = status.refresh()
    fun runtimeStarted() = status.runtimeStarted()
    fun stopRuntime() {
        shared.control.execute {
            for (op in shared.operations.values.toList()) {
                if (op.owner.source == "opencode_tool") platformCall { execution.cancelOperation(op.id, op.owner) }
            }
        }
    }

    fun stopAll() {
        shared.control.execute {
            shared.stoppedByUser = true
            shared.permission.interrupt("user_stopped")
            binder.invalidate("user_stopped")
            status.refreshNow(false)
        }
    }

    fun bridge(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) =
        bridge.handle(request, runtimeId, complete)

    suspend fun update(enabled: Boolean? = null, request: Boolean = false) =
        status.update(enabled, request)
}

/** Status snapshots, binder listeners and the public update command. */
internal class ShizukuStatusPart(private val shared: ShizukuShared) {
    var binder: ShizukuBinderPart? = null
    var permission: ShizukuPermissionPart? = null

    private fun binderPart() = requireNotNull(binder)
    private fun permissionPart() = requireNotNull(permission)

    private val received =
        Shizuku.OnBinderReceivedListener {
            shared.control.execute {
                // A provider replacement can keep the same UID. It still invalidates the old endpoint.
                shared.permission.interrupt("binder_replaced")
                binderPart().invalidate("binder_replaced")
                refreshNow(true)
            }
        }
    private val died =
        Shizuku.OnBinderDeadListener {
            shared.control.execute {
                shared.permission.interrupt("binder_died")
                binderPart().invalidate("binder_died")
                refreshNow(true)
            }
        }
    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { code, value ->
            shared.control.execute {
                if (shared.permission.deliver(code, value == PackageManager.PERMISSION_GRANTED)) refreshNow(true)
            }
        }

    fun initialize(context: Context) {
        if (shared.initialized.compareAndSet(false, true)) {
            shared.app = context.applicationContext
            Shizuku.addBinderReceivedListenerSticky(received)
            Shizuku.addBinderDeadListener(died)
            Shizuku.addRequestPermissionResultListener(permissionListener)
        }
    }

    fun refresh() { shared.control.execute { refreshNow(true) } }

    fun runtimeStarted() {
        shared.control.execute {
            shared.stoppedByUser = false
            refreshNow(true)
        }
    }

    fun refreshNow(retry: Boolean) {
        val context = shared.app ?: return
        val alive = platformCall { Shizuku.pingBinder() }.getOrDefault(false)
        val check = if (alive) permissionPart().serverPermissionGranted() else null
        val granted = check == true
        val uid = if (granted) platformCall { Shizuku.getUid() }.getOrNull() else null
        val version = if (alive) platformCall { Shizuku.getVersion() }.getOrNull() else null
        val sui = alive && platformCall { Sui.isSui() }.getOrDefault(false)
        val registrationValid = permissionPart().shizukuRegistrationValid(context)
        val providerValid = permissionPart().shizukuProviderValid(context)
        val enabled = permissionPart().enabled()
        check?.let(shared.permission::sync)
        val request = shared.permission.snapshot()
        val input =
            ShizukuStatusSnapshot.Inputs(
                shared, context, alive, sui, registrationValid, providerValid, check, granted,
                uid, version, request.state, request.reason, enabled,
            )
        val unavailable = ShizukuStatusSnapshot.availabilityReason(input)
        shared.status = ShizukuStatusSnapshot.statusMap(input)
        if (unavailable != null && shared.binding.snapshot().phase != "disconnected") {
            binderPart().invalidate(unavailable)
        } else if (shared.binding.snapshot().ready?.uid?.let { it != uid } == true) {
            binderPart().invalidate("identity_changed")
        }
        if (unavailable == null && retry) binderPart().bind()
        publish()
    }

    fun snapshot(): Map<String, Any?> {
        val bound = shared.binding.snapshot()
        return shared.status +
            mapOf(
                "binding" to bound.phase,
                "bindingReason" to bound.reason,
                "serviceInstance" to bound.ready?.instance,
                "uid" to bound.ready?.uid,
                "backend" to ShizukuProtocol.backend(bound.ready?.uid),
                "executionReady" to ShizukuStatusSnapshot.executionReady(shared, permissionPart(), bound.ready),
                "operationStorageReady" to shared.journal.available(),
                "operationHistoryFull" to shared.journal.full(),
                "environment" to "android",
                "fallback" to false,
                "aiBridgeReady" to ShizukuNativeBridge.available,
                "aiBridgeReason" to ShizukuNativeBridge.reason,
            )
    }

    private fun publish() {
        val request = shared.permission.snapshot()
        shared.status +=
            mapOf(
                "statusRevision" to ++shared.statusRevision,
                "permissionRequestState" to request.state,
                "permissionRequestReason" to request.reason,
                "permissionResult" to if (shared.status["permissionCheckAvailable"] != true) null else
                    request.granted?.let {
                        if (it) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
                    },
            )
        shared.updates.value = snapshot()
    }

    suspend fun update(enabled: Boolean? = null, request: Boolean = false) {
        val result = CompletableDeferred<Unit>()
        shared.control.execute {
            try {
                if (enabled != null) {
                    check(
                        requireNotNull(shared.app).getSharedPreferences(ShizukuShared.PREFS, Context.MODE_PRIVATE)
                            .edit().putBoolean(ShizukuShared.ENABLED, enabled).commit(),
                    )
                    if (!enabled) shared.permission.interrupt("feature_disabled")
                    shared.stoppedByUser = false
                }
                refreshNow(true)
                if (ShizukuStatusSnapshot.requestNeeded(shared, permissionPart(), request)) {
                    permissionPart().requestPermissionFromUser()
                }
                result.complete(Unit)
            } catch (error: IllegalStateException) {
                ShizukuStatusSnapshot.failed(shared, result, error)
            } catch (error: IOException) {
                ShizukuStatusSnapshot.failed(shared, result, error)
            } catch (error: JSONException) {
                ShizukuStatusSnapshot.failed(shared, result, error)
            } catch (error: IllegalArgumentException) {
                ShizukuStatusSnapshot.failed(shared, result, error)
            }
        }
        result.await()
    }
}

/** Live Binder permission checks and the explicit user permission request. */
internal class ShizukuPermissionPart(private val shared: ShizukuShared) {
    /** Bypass Shizuku.checkSelfPermission's process-local cache; query the live server every time. */
    fun serverPermissionGranted(): Boolean? = ShizukuPermissionReader.read(Shizuku.getBinder())

    fun enabled(): Boolean =
        shared.app?.getSharedPreferences(ShizukuShared.PREFS, Context.MODE_PRIVATE)
            ?.getBoolean(ShizukuShared.ENABLED, false) == true

    /** These are the exact manifest fields Shizuku's manager uses to enumerate an app. */
    fun shizukuRegistrationValid(context: Context): Boolean = platformCall {
        val flags = PackageManager.GET_PERMISSIONS or PackageManager.GET_META_DATA
        val info = context.packageManager.getPackageInfo(context.packageName, flags)
        val requestsApi = info.requestedPermissions?.contains(ShizukuProvider.PERMISSION) == true
        val supportsV3 = info.applicationInfo?.metaData?.getBoolean("moe.shizuku.client.V3_SUPPORT", false) == true
        requestsApi && supportsV3
    }.getOrDefault(false)

    /** The official provider must match Shizuku's app-scoped Binder discovery contract. */
    fun shizukuProviderValid(context: Context): Boolean = platformCall {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PROVIDERS)
        val provider = info.providers.orEmpty().firstOrNull {
            it.name == ShizukuProvider::class.java.name &&
                it.authority == "${context.packageName}.shizuku" && it.exported && !it.multiprocess &&
                it.readPermission == "android.permission.INTERACT_ACROSS_USERS_FULL" &&
                it.writePermission == "android.permission.INTERACT_ACROSS_USERS_FULL"
        }
        provider != null
    }.getOrDefault(false)

    /** Only explicit user actions call this. A cached GRANTED value never skips registration/consent. */
    fun requestPermissionFromUser() {
        if (shared.permission.snapshot().state == "requesting") return
        val why = preflightFailure()
        if (why != null) {
            shared.permission.unavailable(why)
            error(why)
        }
        val requestCode = shared.nextPermissionRequestCode
        shared.nextPermissionRequestCode =
            if (requestCode == Int.MAX_VALUE) ShizukuShared.REQUEST_CODE else requestCode + 1
        val epoch = shared.permission.begin(requestCode) ?: return
        // The confirmation is another app's foreground activity and the SDK delivers
        // its result on the main looper, so the call itself is issued there too.
        shared.main.post {
            if (shared.permission.snapshot().epoch != epoch ||
                shared.permission.snapshot().state != "requesting"
            ) return@post
            try {
                Shizuku.requestPermission(requestCode)
            } catch (_: Exception) {
                shared.control.execute {
                    if (shared.permission.failed(epoch, requestCode, "permission_request_failed")) {
                        ShizukuStatusPart(shared).refreshNow(false)
                    }
                }
            }
        }
        // This reports a missing callback, not denial and not a fabricated grant.
        shared.control.schedule(
            {
                val serverGranted = platformCall { serverPermissionGranted() == true }.getOrDefault(false)
                if (shared.permission.expire(epoch, serverGranted)) ShizukuStatusPart(shared).refreshNow(true)
            },
            shared.permission.timeoutMs, TimeUnit.MILLISECONDS,
        )
    }

    private fun preflightFailure(): String? =
        when {
            !platformCall { Shizuku.pingBinder() }.getOrDefault(false) -> "shizuku_not_running"
            platformCall { Sui.isSui() }.getOrDefault(false) -> null
            !shizukuRegistrationValid(requireNotNull(shared.app)) -> "shizuku_app_not_listable"
            // Shizuku-API guide: pre-v11 has no self-implemented permission to request.
            platformCall { Shizuku.isPreV11() }.getOrDefault(false) -> "unsupported_server_version"
            else -> null
        }
}

/** Binds the user service, handles Binder death and hands out ready endpoints. */
internal class ShizukuBinderPart(
    private val shared: ShizukuShared,
    private val status: ShizukuStatusPart,
) {
    var execution: ShizukuExecutionPart? = null
    private fun executionPart() = requireNotNull(execution)

    fun bind() {
        val epoch = shared.binding.begin() ?: return
        val conn = connection(epoch)
        // Set before calling SDK: a fast callback must not race this assignment.
        shared.connections.install(epoch, conn)
        scheduleBindingExpiry(epoch, conn)
        ShizukuIpc.bindingIpc(shared, {
            if (shared.connections.isCurrent(epoch, conn)) Shizuku.bindUserService(shared.serviceArgs, conn)
        }) { error -> if (error != null) bindFailed(epoch, "bind_threw") }
    }

    private fun connection(epoch: Long): ServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            shared.control.execute {
                if (!shared.connections.isCurrent(epoch, this)) return@execute
                if (!shared.binding.verifying(epoch)) {
                    if (shared.binding.snapshot().phase == "failed") {
                        detachConnection(epoch, this, false)
                        ShizukuIpc.resolveWaiters(shared, null, shared.binding.snapshot().reason)
                        status.snapshot()
                    }
                    return@execute
                }
                if (service == null || !service.pingBinder()) {
                    bindFailed(epoch, "binding_died")
                    return@execute
                }
                handshake(epoch, this, service)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            shared.control.execute { bindFailed(epoch, "binding_died") }
        }

        override fun onBindingDied(name: ComponentName?) {
            shared.control.execute { bindFailed(epoch, "binding_died") }
        }

        override fun onNullBinding(name: ComponentName?) {
            shared.control.execute { bindFailed(epoch, "binding_null") }
        }
    }

    private fun handshake(epoch: Long, conn: ServiceConnection, service: IBinder) {
        ShizukuIpc.ipc(shared, {
            val api = IShizukuCommandService.Stub.asInterface(service)
            val identity = JSONObject(api.status())
            check(identity.getInt("protocolVersion") == ShizukuProtocol.VERSION)
            check(identity.getInt("serviceVersion") == ShizukuProtocol.SERVICE_VERSION)
            val actualUid = identity.getInt("uid")
            check(actualUid in ShizukuShared.ALLOWED_UIDS && actualUid == Shizuku.getUid())
            ShizukuBindingState.Ready(api, identity.getString("serviceInstance"), actualUid)
        }) { ready, error ->
            if (error != null || ready == null) {
                bindFailed(epoch, "handshake_failed")
            } else if (ShizukuOperationSetup.enabled(shared) &&
                shared.binding.connected(epoch, ready.service, ready.instance, ready.uid)
            ) {
                platformCall {
                    service.linkToDeath({ shared.control.execute { bindFailed(epoch, "service_died") } }, 0)
                }
                ShizukuIpc.resolveWaiters(shared, ready, null)
                status.snapshot()
            } else if (shared.connections.isCurrent(epoch, conn) &&
                shared.binding.snapshot().phase != "connected"
            ) {
                detachConnection(epoch, conn, false)
                ShizukuIpc.resolveWaiters(shared, null, shared.binding.snapshot().reason ?: "instance_changed")
                status.snapshot()
            }
        }
    }

    private fun scheduleBindingExpiry(epoch: Long, conn: ServiceConnection) {
        val remaining = shared.binding.remainingMs(epoch) ?: return
        shared.control.schedule(
            {
                if (shared.binding.expire(epoch)) {
                    detachConnection(epoch, conn, false)
                    ShizukuIpc.resolveWaiters(shared, null, shared.binding.snapshot().reason)
                    status.snapshot()
                } else if (shared.binding.snapshot().epoch == epoch) {
                    scheduleBindingExpiry(epoch, conn)
                }
            },
            remaining, TimeUnit.MILLISECONDS,
        )
    }

    fun bindFailed(epoch: Long, reason: String) {
        val old = shared.binding.snapshot().ready
        if (!shared.binding.fail(epoch, reason)) return
        shared.connections.take(epoch)?.let { unbindConnection(it.connection, false) }
        executionPart().interruptOperations(old, reason)
        ShizukuIpc.resolveWaiters(shared, null, reason)
        status.snapshot()
    }

    private fun detachConnection(epoch: Long, conn: ServiceConnection, remove: Boolean) {
        if (shared.connections.take(epoch, conn) != null) unbindConnection(conn, remove)
    }

    private fun unbindConnection(conn: ServiceConnection, remove: Boolean) {
        ShizukuIpc.bindingIpc(shared, { Shizuku.unbindUserService(shared.serviceArgs, conn, remove) }) { }
    }

    fun invalidate(reason: String) {
        val old = shared.binding.snapshot().ready
        shared.binding.reset(reason)
        shared.connections.takeCurrent()?.let {
            unbindConnection(it.connection, reason in setOf("feature_disabled", "user_stopped"))
        }
        executionPart().interruptOperations(old, reason)
        ShizukuIpc.resolveWaiters(shared, null, reason)
    }

    fun acquire(complete: (ShizukuBindingState.Ready<IShizukuCommandService>?, String?) -> Unit) {
        val refusal = ShizukuStatusSnapshot.acquireRefusal(shared) { status.refreshNow(false) }
        if (refusal != null) {
            complete(null, refusal)
        } else {
            val ready = shared.binding.snapshot().ready
            if (ready != null) complete(ready, null) else {
                shared.waiters.add(complete)
                bind()
            }
        }
    }
}

/** Bounded Binder executors and waiter resolution; shared by the broker parts. */
internal object ShizukuIpc {
    fun resolveWaiters(
        shared: ShizukuShared,
        ready: ShizukuBindingState.Ready<IShizukuCommandService>?,
        why: String?,
    ) {
        val values = shared.waiters.toList()
        shared.waiters.clear()
        values.forEach { it(ready, why) }
    }

    fun bindingIpc(shared: ShizukuShared, work: () -> Unit, complete: (Throwable?) -> Unit) {
        try {
            shared.bindingRpc.execute {
                val error = platformCall(work).exceptionOrNull()
                shared.control.execute { complete(error) }
            }
        } catch (error: RejectedExecutionException) {
            complete(error)
        }
    }

    /** Bounded workers; a stuck Binder call never allocates an unbounded series of threads. */
    fun <T> ipc(shared: ShizukuShared, work: () -> T, complete: (T?, Throwable?) -> Unit) {
        try {
            shared.rpc.execute {
                val value = platformCall(work)
                shared.control.execute { complete(value.getOrNull(), value.exceptionOrNull()) }
            }
        } catch (error: RejectedExecutionException) {
            complete(null, error)
        }
    }
}

/** Settings and operation preparation helpers. */
internal object ShizukuOperationSetup {
    fun enabled(shared: ShizukuShared): Boolean =
        shared.app?.getSharedPreferences(ShizukuShared.PREFS, Context.MODE_PRIVATE)
            ?.getBoolean(ShizukuShared.ENABLED, false) == true

    fun preparedOperation(
        shared: ShizukuShared,
        request: ShizukuNewOperation,
        expected: ShizukuBindingState.Ready<IShizukuCommandService>?,
        unavailable: String,
        current: (ShizukuBindingState.Ready<IShizukuCommandService>) -> Boolean,
    ): ShizukuOperation? =
        when {
            expected == null || !current(expected) -> failBeforeDispatch(shared, request, unavailable)
            shared.operations.isNotEmpty() -> failBeforeDispatch(shared, request, "busy")
            else -> newOperation(shared, request, expected)
        }

    private fun failBeforeDispatch(
        shared: ShizukuShared,
        request: ShizukuNewOperation,
        why: String,
    ): ShizukuOperation? {
        shared.journal.mutations.failBeforeDispatch(request.id, why)
        return null
    }

    private fun newOperation(
        shared: ShizukuShared,
        request: ShizukuNewOperation,
        expected: ShizukuBindingState.Ready<IShizukuCommandService>,
    ): ShizukuOperation {
        val settings = readSettings(shared)
        val timeout = request.timeout ?: (settings[ShizukuShared.COMMAND_TIMEOUT_SECONDS] as Int) *
            ShizukuShared.MS_PER_SECOND
        val limit = (settings[ShizukuShared.MAX_OUTPUT_KIB_KEY] as Int) * ShizukuShared.KIB
        return ShizukuOperation(request.id, request.owner, request.command, timeout, limit, expected)
    }

    fun readSettings(shared: ShizukuShared): Map<String, Any> {
        val prefs = requireNotNull(shared.app).getSharedPreferences(ShizukuShared.PREFS, Context.MODE_PRIVATE)
        return mapOf(
            ShizukuShared.DIRECT_READ_ONLY to prefs.getBoolean(ShizukuShared.DIRECT_READ_ONLY, true),
            ShizukuShared.ADVANCED_MODE to prefs.getBoolean(ShizukuShared.ADVANCED_MODE, false),
            ShizukuShared.ALLOW_DELAY_SECONDS to prefs.getInt(
                ShizukuShared.ALLOW_DELAY_SECONDS, ShizukuShared.DEFAULT_ALLOW_DELAY,
            ).coerceIn(0, ShizukuShared.MAX_ALLOW_DELAY),
            ShizukuShared.OVERLAY_TIMEOUT_SECONDS to prefs.getInt(
                ShizukuShared.OVERLAY_TIMEOUT_SECONDS, ShizukuShared.DEFAULT_OVERLAY_TIMEOUT,
            ).coerceIn(ShizukuShared.MIN_OVERLAY_TIMEOUT, ShizukuShared.MAX_OVERLAY_TIMEOUT),
            ShizukuShared.COMMAND_TIMEOUT_SECONDS to prefs.getInt(
                ShizukuShared.COMMAND_TIMEOUT_SECONDS, ShizukuShared.DEFAULT_COMMAND_TIMEOUT,
            ).coerceIn(ShizukuShared.MIN_COMMAND_TIMEOUT, ShizukuShared.MAX_COMMAND_TIMEOUT),
            ShizukuShared.MAX_OUTPUT_KIB_KEY to prefs.getInt(
                ShizukuShared.MAX_OUTPUT_KIB_KEY, ShizukuShared.DEFAULT_MAX_OUTPUT_KIB,
            ).coerceIn(ShizukuShared.MIN_OUTPUT_KIB, ShizukuShared.MAX_OUTPUT_KIB),
        )
    }
}

/** Start, dispatch, cancel and reconcile operations. */
internal class ShizukuExecutionPart(
    private val shared: ShizukuShared,
    private val binder: ShizukuBinderPart,
    private val confirm: ShizukuConfirmPart,
) {
    fun startOperation(
        request: ShizukuNewOperation,
        expected: ShizukuBindingState.Ready<IShizukuCommandService>?,
        unavailable: String,
    ) {
        require(ShizukuProtocol.idPattern.matches(request.id))
        val op =
            if (shared.journal.admit(
                request.id, request.owner, ShizukuProtocol.fingerprint(request.command, request.timeout),
            )
            ) {
                ShizukuOperationSetup.preparedOperation(shared, request, expected, unavailable, ::current)
            } else null
        if (op != null) {
            shared.operations[op.id] = op
            val settings = ShizukuOperationSetup.readSettings(shared)
            val admission = confirm.admissionFor(request.command, settings)
            if (admission.automatic) {
                dispatch(op)
            } else {
                confirm.showOverlay(op, request.command, admission, settings)
            }
        }
    }

    fun current(expected: ShizukuBindingState.Ready<IShizukuCommandService>): Boolean {
        val ready = shared.binding.snapshot().ready
        return ShizukuOperationSetup.enabled(shared) && !shared.stoppedByUser && ready != null &&
            ready.service === expected.service && ready.instance == expected.instance && ready.uid == expected.uid
    }

    fun deny(op: ShizukuOperation, why: String) {
        shared.journal.mutations.failBeforeDispatch(op.id, why)
        shared.operations.remove(op.id, op)
        deliverNative(op.id, op.owner)
        ShizukuStatusPart(shared).snapshot()
    }

    fun dispatch(op: ShizukuOperation) {
        ShizukuStatusPart(shared).refreshNow(false) // Recheck permission and actual server UID after the wait.
        if (shared.operations[op.id] !== op) return
        if (op.cancelled.get() || !current(op.ready)) {
            deny(op, "instance_changed")
        } else if (shared.journal.dispatch(op.id, op.ready.instance, op.ready.uid)) {
            dispatchService(op)
        } else {
            shared.operations.remove(op.id, op)
            deliverNative(op.id, op.owner)
        }
    }

    private fun dispatchService(op: ShizukuOperation) {
        val deadline =
            shared.control.schedule(
                {
                    if (shared.operations[op.id] !== op) return@schedule
                    shared.journal.mutations.uncertain(op.id, "service_call_timeout")
                    op.cancelled.set(true)
                    ShizukuIpc.ipc(shared, { op.ready.service.cancel(op.id) }) { _, _ -> }
                    shared.operations.remove(op.id, op)
                    deliverNative(op.id, op.owner)
                    binder.invalidate("service_call_timeout")
                    ShizukuStatusPart(shared).snapshot()
                },
                op.timeout.toLong() + ShizukuShared.DISPATCH_GRACE_MS, TimeUnit.MILLISECONDS,
            )
        ShizukuIpc.ipc(shared, {
            if (op.cancelled.get()) {
                JSONObject()
                    .put("operationId", op.id)
                    .put("serviceInstance", op.ready.instance)
                    .put("uid", op.ready.uid)
                    .put("state", "cancelled")
                    .put("reason", "cancelled_before_service_call")
                    .put("termination", "confirmed")
                    .put("stdout", "")
                    .put("stderr", "")
                    .put("truncated", false)
            } else {
                JSONObject(
                    op.ready.service.execute(
                        op.id, op.ready.instance, op.ready.uid, op.command, op.timeout, op.limit,
                    ),
                )
            }
        }) { response, error ->
            deadline.cancel(false)
            try {
                if (error != null || response == null) {
                    shared.journal.mutations.uncertain(op.id, "execution_result_unconfirmed")
                } else {
                    shared.journal.finish(op.id, op.ready.instance, op.ready.uid, response)
                }
            } catch (_: Exception) {
                platformCall { shared.journal.mutations.uncertain(op.id, "invalid_execution_result") }
            }
            shared.operations.remove(op.id, op)
            deliverNative(op.id, op.owner)
            ShizukuStatusPart(shared).snapshot()
        }
    }

    fun cancelOperation(id: String, owner: ShizukuProtocol.Owner) {
        // Commit before dismissing or sending Binder cancellation.
        val value = shared.journal.cancel(id, owner)
        val op = shared.operations[id]
        op?.cancelled?.set(true)
        ShizukuSafetyOverlay.cancel(id)
        if (value.getString("state") == "cancelled") {
            if (op != null) shared.operations.remove(id, op)
            deliverNative(id, owner)
        } else if (op != null) {
            ShizukuIpc.ipc(shared, { op.ready.service.cancel(id) }) { _, _ -> }
        } else {
            shared.binding.snapshot().ready?.takeIf { value.optString("serviceInstance") == it.instance }?.let {
                // Reconnected operations are inspected/cancelled, never re-launched.
                ShizukuIpc.ipc(shared, { it.service.cancel(id) }) { _, _ -> }
            }
        }
    }

    fun interruptOperations(old: ShizukuBindingState.Ready<IShizukuCommandService>?, why: String) {
        for (op in shared.operations.values.toList()) {
            if (old != null && op.ready.service !== old.service) continue
            op.cancelled.set(true)
            ShizukuSafetyOverlay.cancel(op.id)
            platformCall {
                shared.journal.mutations.failBeforeDispatch(op.id, why)
                shared.journal.mutations.uncertain(op.id, why)
            }
            ShizukuIpc.ipc(shared, { op.ready.service.cancel(op.id) }) { _, _ -> }
            shared.operations.remove(op.id, op)
            deliverNative(op.id, op.owner)
        }
    }

    private fun deliverNative(id: String, owner: ShizukuProtocol.Owner) {
        val callbacks = shared.nativeResults.remove(id) ?: return
        val value = platformCall { shared.journal.get(id, owner, true) }.getOrNull()
            ?: ShizukuProtocol.error("operation_storage_unavailable")
        callbacks.forEach { it(value) }
    }
}

/** Bounded confirmation overlay for non-automatic commands. */
internal class ShizukuConfirmPart(private val shared: ShizukuShared) {
    var execution: ShizukuExecutionPart? = null
    private fun executionPart() = requireNotNull(execution)

    fun admissionFor(command: String, settings: Map<String, Any>): ShizukuCommandPolicy.Admission {
        val decision = ShizukuCommandPolicy.inspect(command)
        return ShizukuCommandPolicy.admission(
            decision,
            settings[ShizukuShared.DIRECT_READ_ONLY] == true,
            settings[ShizukuShared.ADVANCED_MODE] == true,
            settings[ShizukuShared.ALLOW_DELAY_SECONDS] as Int,
        )
    }

    fun showOverlay(
        op: ShizukuOperation,
        command: String,
        admission: ShizukuCommandPolicy.Admission,
        settings: Map<String, Any>,
    ) {
        val context = requireNotNull(shared.app)
        if (!Settings.canDrawOverlays(context)) {
            executionPart().deny(op, "overlay_permission_missing")
            return
        }
        shared.journal.waiting(op.id)
        val decision = ShizukuCommandPolicy.inspect(command)
        val request =
            ShizukuSafetyOverlay.Request(
                context = context,
                command = command,
                decision = decision,
                allowDelaySeconds = admission.allowDelaySeconds,
                timeoutSeconds = settings[ShizukuShared.OVERLAY_TIMEOUT_SECONDS] as Int,
                operationId = op.id,
                requestSource = op.owner.source,
            ) { outcome ->
                shared.control.execute {
                    if (op.cancelled.get() || shared.operations[op.id] !== op) return@execute
                    when (outcome) {
                        ShizukuConfirmationOutcome.CANCELLED ->
                            executionPart().cancelOperation(op.id, op.owner)
                        ShizukuConfirmationOutcome.ALLOWED ->
                            if (!executionPart().current(op.ready)) executionPart().deny(op, "instance_changed")
                            else executionPart().dispatch(op)
                        else -> executionPart().deny(op, checkNotNull(outcome.reason))
                    }
                }
            }
        ShizukuSafetyOverlay.confirm(request)
    }
}

/** The app-owned wire protocol the private Unix-socket bridge calls. */
internal class ShizukuBridgePart(
    private val shared: ShizukuShared,
    private val status: ShizukuStatusPart,
    private val binder: ShizukuBinderPart,
    private val execution: ShizukuExecutionPart,
) {
    fun handle(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        shared.control.execute {
            try {
                require(request.getInt("protocolVersion") == ShizukuProtocol.VERSION)
                if (!ShizukuNativeBridge.isCurrent(runtimeId, request.getString("bridgeInstance"))) {
                    complete(ShizukuProtocol.error("bridge_instance_changed"))
                    return@execute
                }
                when (request.getString("method")) {
                    "status" -> {
                        status.refreshNow(true)
                        complete(JSONObject(status.snapshot()))
                    }
                    "prepare" -> prepare(request, runtimeId, complete)
                    "submit" -> submit(request, runtimeId, complete)
                    "lookup" -> lookup(request, runtimeId, complete)
                    "result" -> result(request, runtimeId, complete)
                    "cancel" -> cancel(request, runtimeId, complete)
                    else -> complete(ShizukuProtocol.error("unknown_method"))
                }
            } catch (error: JSONException) {
                complete(errorReply(request, error))
            } catch (error: IllegalArgumentException) {
                complete(errorReply(request, error))
            } catch (error: IllegalStateException) {
                complete(errorReply(request, error))
            } catch (error: IOException) {
                complete(errorReply(request, error))
            }
        }
    }

    private fun errorReply(request: JSONObject, error: Throwable): JSONObject {
        val failure = ShizukuProtocol.error(errorCode(error))
        if (request.optString("method") == "result") failure.put("state", "unknown")
        return failure
    }

    private fun prepare(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        ShizukuProtocol.owner(request, runtimeId)
        val command = request.getString("command")
        val timeout = optionalInt(request, "timeoutMs")
        ShizukuProtocol.validateCommand(command, timeout)
        binder.acquire { ready, why ->
            if (ready == null) {
                complete(ShizukuProtocol.error(why ?: "shizuku_not_ready"))
            } else {
                val settings = ShizukuOperationSetup.readSettings(shared)
                val decision = ShizukuCommandPolicy.inspect(command)
                val admission = ShizukuCommandPolicy.admission(
                    decision,
                    settings[ShizukuShared.DIRECT_READ_ONLY] == true,
                    settings[ShizukuShared.ADVANCED_MODE] == true,
                    settings[ShizukuShared.ALLOW_DELAY_SECONDS] as Int,
                )
                complete(
                    JSONObject(status.snapshot())
                        .put("risk", decision.risk.name.lowercase())
                        .put("operationType", decision.kind)
                        .put("automatic", admission.automatic)
                        .put(
                            "timeoutMs",
                            timeout ?: (settings[ShizukuShared.COMMAND_TIMEOUT_SECONDS] as Int) *
                                ShizukuShared.MS_PER_SECOND,
                        ),
                )
            }
        }
    }

    private fun submit(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        val owner = ShizukuProtocol.owner(request, runtimeId)
        val id = request.getString("operationId")
        val command = request.getString("command")
        val timeout = optionalInt(request, "timeoutMs")
        ShizukuProtocol.validateCommand(command, timeout)
        val expected = shared.binding.snapshot().ready
        val current =
            request.getString("brokerInstance") == shared.brokerInstance && expected != null &&
                request.getString("serviceInstance") == expected.instance && request.getInt("uid") == expected.uid
        execution.startOperation(
            ShizukuNewOperation(id, owner, command, timeout),
            if (current) expected else null,
            "instance_changed",
        )
        complete(checkNotNull(shared.journal.get(id, owner, true)))
    }

    private fun lookup(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        val owner = ShizukuProtocol.owner(request, runtimeId)
        val command = request.getString("command")
        val timeout = optionalInt(request, "timeoutMs")
        ShizukuProtocol.validateCommand(command, timeout)
        val id = request.getString("operationId")
        require(ShizukuProtocol.idPattern.matches(id))
        complete(
            shared.journal.lookup(id, owner, ShizukuProtocol.fingerprint(command, timeout))
                ?: ShizukuProtocol.error("operation_not_found"),
        )
    }

    private fun result(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        val owner = ShizukuProtocol.owner(request, runtimeId)
        val id = request.getString("operationId")
        require(ShizukuProtocol.idPattern.matches(id))
        reconcile(id, owner, complete)
    }

    private fun cancel(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) {
        val owner = ShizukuProtocol.owner(request, runtimeId)
        val id = request.getString("operationId")
        execution.cancelOperation(id, owner)
        complete(checkNotNull(shared.journal.get(id, owner, true)))
    }

    /** Never re-launch an unconfirmed operation: inspect the live service, with a bounded watchdog. */
    private fun reconcile(id: String, owner: ShizukuProtocol.Owner, complete: (JSONObject) -> Unit) {
        val row = shared.journal.get(id, owner) ?: run {
            complete(ShizukuProtocol.error("operation_not_found"))
            return
        }
        val ready = shared.binding.snapshot().ready
        if (row.getString("state") != "unknown" || ready == null ||
            row.optString("serviceInstance") != ready.instance
        ) {
            complete(row)
            return
        }
        val delivered = AtomicBoolean(false)
        val watchdog =
            shared.control.schedule(
                { if (delivered.compareAndSet(false, true)) complete(row) },
                ShizukuShared.RECONCILE_WATCHDOG_MS, TimeUnit.MILLISECONDS,
            )
        ShizukuIpc.ipc(shared, { JSONObject(ready.service.result(id)) }) { value, error ->
            if (error == null && resultFinished(value)) {
                platformCall { shared.journal.finish(id, ready.instance, ready.uid, checkNotNull(value)) }
            }
            if (delivered.compareAndSet(false, true)) {
                watchdog.cancel(false)
                val running = error == null && knownRunning(value, id, ready)
                val reply =
                    if (running) {
                        JSONObject(row.toString())
                            .put("state", "running")
                            .put("reason", "reconnected_running")
                    } else {
                        platformCall { shared.journal.get(id, owner) }.getOrNull() ?: row
                    }
                complete(reply)
            }
        }
    }

    private companion object {
        val KNOWN_ERRORS =
            setOf(
                "operation_conflict", "operation_history_full", "operation_storage_unavailable",
                "invalid_settings", "shizuku_not_running", "permission_request_failed",
                "unsupported_server_version", "shizuku_app_not_listable",
            )

        fun resultFinished(value: JSONObject?): Boolean =
            value != null && value.optString("state") in ShizukuShared.FINISHED_STATES && value.has("stdout")

        fun knownRunning(
            value: JSONObject?,
            id: String,
            ready: ShizukuBindingState.Ready<IShizukuCommandService>,
        ): Boolean =
            value != null && value.optString("state") == "running" &&
                value.optString("operationId") == id &&
                value.optString("serviceInstance") == ready.instance && value.optInt("uid", -1) == ready.uid

        fun optionalInt(value: JSONObject, key: String): Int? =
            if (!value.has(key) || value.isNull(key)) null else {
                val raw = value.get(key)
                require(raw is Number && raw.toDouble() == raw.toInt().toDouble())
                raw.toInt()
            }

        fun errorCode(error: Throwable): String =
            error.message?.takeIf { it in KNOWN_ERRORS } ?: "invalid_request"
    }
}

/** Pure projections of the live status map, grouped so their inputs stay readable. */
internal object ShizukuStatusSnapshot {
    data class Inputs(
        val shared: ShizukuShared,
        val context: Context,
        val alive: Boolean,
        val sui: Boolean,
        val registrationValid: Boolean,
        val providerValid: Boolean,
        val check: Boolean?,
        val granted: Boolean,
        val uid: Int?,
        val version: Int?,
        val requestState: String,
        val requestReason: String?,
        val enabled: Boolean,
    )

    fun executionReady(
        shared: ShizukuShared,
        permission: ShizukuPermissionPart,
        ready: ShizukuBindingState.Ready<IShizukuCommandService>?,
    ): Boolean =
        ready != null && permission.enabled() && !shared.stoppedByUser &&
            shared.journal.available() && !shared.journal.full()

    fun availabilityReason(input: Inputs): String? =
        when {
            !input.enabled -> "feature_disabled"
            input.shared.stoppedByUser -> "user_stopped"
            !input.alive -> "shizuku_not_running"
            !input.sui && !input.registrationValid -> "shizuku_app_not_listable"
            input.requestState == "requesting" -> "permission_request_pending"
            input.check == null -> "shizuku_permission_unverified"
            !input.granted -> "shizuku_permission_missing"
            input.uid !in ShizukuShared.ALLOWED_UIDS -> "unsupported_identity"
            input.version == null || input.version < ShizukuShared.MIN_SHIZUKU_VERSION ->
                "unsupported_server_version"
            else -> null
        }

    fun statusMap(input: Inputs): Map<String, Any?> {
        val shared = input.shared
        val context = input.context
        val request = shared.permission.snapshot()
        val permissionValue =
            when {
                !input.alive -> "unknown"
                !input.sui && !input.registrationValid -> "not_registered"
                input.check == null -> "unknown"
                input.granted -> "granted"
                request.granted == false -> "denied"
                else -> "requestable"
            }
        return mapOf(
            "protocolVersion" to ShizukuProtocol.VERSION,
            "brokerInstance" to shared.brokerInstance,
            "managerInstalled" to platformCall {
                context.packageManager.getPackageInfo("moe.shizuku.privileged.api", 0)
            }.isSuccess,
            "applicationId" to context.packageName,
            "shizukuRegistrationValid" to input.registrationValid,
            "shizukuProviderValid" to input.providerValid,
            "binderAlive" to input.alive,
            "overlayAllowed" to Settings.canDrawOverlays(context),
            "provider" to if (!input.alive) "unknown" else if (input.sui) "sui" else "shizuku",
            "permission" to permissionValue,
            "serverUid" to input.uid,
            "serverVersion" to input.version,
            "selinuxContext" to if (input.granted) platformCall { Shizuku.getSELinuxContext() }.getOrNull() else null,
            "permissionResult" to input.check?.let {
                if (it) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
            },
            "permissionCheckAvailable" to (input.check != null),
            "availabilityReason" to availabilityReason(input),
            "permissionRequestState" to input.requestState,
            "permissionRequestReason" to input.requestReason,
            "enabled" to input.enabled,
        )
    }

    fun acquireRefusal(shared: ShizukuShared, refresh: () -> Unit): String? {
        refresh()
        val why = shared.status["availabilityReason"] as? String
        return when {
            why != null -> why
            !shared.journal.available() -> "operation_storage_unavailable"
            shared.journal.full() -> "operation_history_full"
            shared.waiters.size >= ShizukuShared.WAITER_LIMIT -> "bridge_busy"
            else -> null
        }
    }

    fun requestNeeded(shared: ShizukuShared, permission: ShizukuPermissionPart, request: Boolean): Boolean =
        request && permission.enabled() &&
            shared.status["permissionCheckAvailable"] == true &&
            shared.status["permission"] != "granted" &&
            shared.permission.snapshot().state != "requesting"

    fun failed(shared: ShizukuShared, result: CompletableDeferred<Unit>, error: Throwable) {
        shared.updates.value = emptyMap()
        result.completeExceptionally(error)
    }
}
