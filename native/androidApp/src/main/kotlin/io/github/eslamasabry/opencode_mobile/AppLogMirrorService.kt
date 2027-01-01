package io.github.eslamasabry.opencode_mobile

import android.app.Application
import io.github.eslamasabry.oc.android.diagnostics.AllFilesAccess
import io.github.eslamasabry.oc.android.diagnostics.LogFileMirror
import io.github.eslamasabry.oc.core.common.LogEntry
import io.github.eslamasabry.oc.core.common.LogSink
import java.io.File
import java.util.UUID
import java.util.WeakHashMap
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import kotlin.time.Clock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Phase 3.5: the app's daily log file sink and public mirror service. The private file under `filesDir/logs` always
 * writes through the redacting root; the public mirror under `OpenCodePlus/logs` is best-effort and only while All
 * files access is granted. One instance per Application so OcApplication's early log install and the Settings graph
 * share it.
 */
class AppLogMirrorService(
    private val application: Application,
    clock: Clock,
) : LogSink {
    private val executor =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "oc-log-mirror").apply { isDaemon = true }
        }
    private val runId = UUID.randomUUID().toString().replace("-", "").take(RUN_ID_CHARS)
    private val mirror =
        LogFileMirror(
            privateDir = File(application.filesDir, "logs"),
            public =
                LogFileMirror.PublicMirror(
                    dir = { if (AllFilesAccess.granted(application)) AllFilesAccess.publicLogDir() else null },
                    pathLabel = AllFilesAccess.publicLogDir().absolutePath,
                    granted = { AllFilesAccess.granted(application) },
                ),
            clock = clock,
            runId = runId,
        )
    private val mutable = MutableStateFlow(mirror.status())
    val status: StateFlow<LogFileMirror.Status> = mutable.asStateFlow()

    init {
        refresh()
    }

    override fun write(entry: LogEntry) {
        submit {
            mirror.write(entry)
            publish()
        }
    }

    fun refresh() {
        submit {
            mirror.refreshPublic()
            publish()
        }
    }

    fun currentStatus(): LogFileMirror.Status = mirror.status()

    private fun publish() {
        mutable.value = mirror.status()
    }

    private fun submit(block: () -> Unit) {
        try {
            executor.execute {
                try {
                    block()
                } catch (_: Throwable) {
                    // Logging and mirroring never throw into the app.
                }
            }
        } catch (_: RejectedExecutionException) {
            // The process is shutting down; nothing to do.
        }
    }

    companion object {
        private const val RUN_ID_CHARS = 16
        private val instances = WeakHashMap<Application, AppLogMirrorService>()

        @Synchronized
        fun of(application: Application, clock: Clock): AppLogMirrorService =
            instances.getOrPut(application) { AppLogMirrorService(application, clock) }
    }
}
