package io.github.eslamasabry.opencode_mobile.graph

import android.app.Application
import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.ContributesBinding
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import dev.zacsweers.metro.binding
import io.github.eslamasabry.oc.android.shizuku.AndroidShizuku
import io.github.eslamasabry.oc.core.common.AppCoroutineScope
import io.github.eslamasabry.oc.engine.settings.shizuku.ShizukuPort

@SingleIn(AppScope::class)
@ContributesBinding(AppScope::class, binding = binding<ShizukuPort>())
@Inject
class ShizukuWiring(app: Application, scope: AppCoroutineScope) : ShizukuPort by AndroidShizuku(app, scope)
