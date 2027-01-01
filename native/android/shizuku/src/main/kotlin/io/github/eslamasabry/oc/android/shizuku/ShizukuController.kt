package io.github.eslamasabry.oc.android.shizuku

import android.content.Context
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

/** One app-owned broker for both settings and AI. State and durable admission are serialized. */
internal object ShizukuController {
    private val broker = ShizukuBroker()

    val updates: StateFlow<Map<String, Any?>> get() = broker.updates

    fun initialize(context: Context) = broker.initialize(context)
    fun refresh() = broker.refresh()
    fun runtimeStarted() = broker.runtimeStarted()
    fun stopRuntime() = broker.stopRuntime()
    fun stopAll() = broker.stopAll()
    fun bridge(request: JSONObject, runtimeId: String, complete: (JSONObject) -> Unit) =
        broker.bridge(request, runtimeId, complete)
    suspend fun update(enabled: Boolean? = null, request: Boolean = false) =
        broker.update(enabled, request)
}
