package io.github.eslamasabry.opencode_mobile.graph

import android.app.Application
import dev.zacsweers.metro.Inject
import io.github.eslamasabry.oc.core.common.AppBuildInfo
import io.github.eslamasabry.oc.core.security.Redactor
import kotlin.time.Clock

/** Injected Android host services used by the v2 backup bridge (keeps constructors compact). */
@Inject
class BackupHostServices(
    val app: Application,
    val redactor: Redactor,
    val clock: Clock,
    val build: AppBuildInfo,
    val runtime: Lazy<BuiltinRuntime>,
)
