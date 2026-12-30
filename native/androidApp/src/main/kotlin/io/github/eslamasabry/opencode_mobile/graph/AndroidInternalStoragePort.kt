package io.github.eslamasabry.opencode_mobile.graph

import androidx.activity.ComponentActivity
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.android.storage.InternalStorageAccess
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.engine.settings.storage.InternalStoragePort
import java.lang.ref.WeakReference
import kotlinx.coroutines.withContext

/** Phase 3.4: opens the system tree picker at [io.github.eslamasabry.oc.android.storage.InternalStorageProvider]. */
@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<InternalStoragePort>())
@Inject
class AndroidInternalStoragePort(
    private val dispatchers: AppDispatchers,
) : InternalStoragePort {
    private var active: WeakReference<ComponentActivity>? = null

    fun attach(activity: ComponentActivity) {
        active = WeakReference(activity)
    }

    fun activate(activity: ComponentActivity) {
        active = WeakReference(activity)
    }

    fun detach(activity: ComponentActivity) {
        if (active?.get() === activity) active = null
    }

    override suspend fun openPicker(): Outcome<Unit> =
        withContext(dispatchers.main) {
            val activity = active?.get()
            if (activity == null) {
                Outcome.Failed(Failure.Device())
            } else {
                attempt({ Failure.Device() }) {
                    activity.startActivity(InternalStorageAccess.openTreeIntent(activity))
                }
            }
        }
}
