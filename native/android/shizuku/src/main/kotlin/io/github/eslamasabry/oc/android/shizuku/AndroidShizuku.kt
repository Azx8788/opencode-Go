package io.github.eslamasabry.oc.android.shizuku

import android.app.Application
import android.content.pm.PackageManager
import android.os.RemoteException
import io.github.eslamasabry.oc.core.common.AppCoroutineScope
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuAccess
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuPort
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** Only for synchronous Binder and OS callbacks on the controller executors. */
internal inline fun <T> platformCall(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (refused: SecurityException) {
    Result.failure(refused)
} catch (denied: IllegalArgumentException) {
    Result.failure(denied)
} catch (state: IllegalStateException) {
    Result.failure(state)
} catch (remote: RemoteException) {
    Result.failure(remote)
} catch (missing: PackageManager.NameNotFoundException) {
    Result.failure(missing)
} catch (unsupported: UnsupportedOperationException) {
    Result.failure(unsupported)
}

public class AndroidShizuku(app: Application, appScope: AppCoroutineScope) : ShizukuPort {
    init { ShizukuController.initialize(app) }

    override val status: StateFlow<ShizukuStatus> = ShizukuController.updates.map(::shizukuStatus)
        .stateIn(CoroutineScope(appScope.coroutineContext), SharingStarted.Eagerly, ShizukuStatus())

    override suspend fun refresh(): Outcome<Unit> = update(Failure.Device()) { ShizukuController.update() }
    override suspend fun enable(enabled: Boolean): Outcome<Unit> = update(Failure.StorageRefused()) {
        ShizukuController.update(enabled = enabled)
    }
    override suspend fun request(): Outcome<Unit> = update(Failure.Device()) {
        ShizukuController.update(request = true)
    }

    private suspend fun update(failure: Failure, action: suspend () -> Unit): Outcome<Unit> = try {
        action()
        Outcome.Ok(Unit)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Outcome.Failed(failure)
    }
}

internal fun shizukuStatus(value: Map<String, Any?>): ShizukuStatus {
    val access = when {
        value["binderAlive"] == false -> ShizukuAccess.Offline
        value["permissionCheckAvailable"] != true -> ShizukuAccess.Unknown
        value["permission"] == "granted" -> ShizukuAccess.Granted
        value["permissionRequestState"] == "requesting" -> ShizukuAccess.Waiting
        value["permissionRequestState"] == "unconfirmed" -> ShizukuAccess.Unconfirmed
        else -> ShizukuAccess.Denied
    }
    return ShizukuStatus(value["enabled"] == true, access, value["overlayAllowed"] == true)
}
