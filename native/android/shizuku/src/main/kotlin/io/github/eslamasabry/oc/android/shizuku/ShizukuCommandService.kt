package io.github.eslamasabry.oc.android.shizuku

import android.os.SystemClock
import android.system.Os
import android.system.OsConstants
import org.json.JSONObject
import java.io.IOException
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Bounded UserService execution. Android has no supported Process.pid() API. */
class ShizukuCommandService : IShizukuCommandService.Stub() {
    internal class Running(val process: Process, val startedAt: Long, val grouped: Boolean) {
        val pid = AtomicInteger(0)
        var cancelRequested = false
        var terminationConfirmed = false
        var finished = false
    }

    /** What [startProcess] did: a process, a cancel that won the race, or a launch failure. */
    private sealed class Start {
        class Started(val owner: Running) : Start()
        object Cancelled : Start()
        object Failed : Start()
    }

    /** One finished command's fields, grouped so the JSON builder stays readable. */
    private data class Outcome(
        val id: String,
        val state: String,
        val reason: String?,
        val exit: Int?,
        val output: ShizukuCommandOutput.Snapshot,
        val started: Long?,
        val startedAt: Long?,
        val termination: String,
    )

    private val active = ConcurrentHashMap<String, Running>()
    private val gate = ShizukuServiceGate()
    private val launchLock = Any()
    private val completed = linkedMapOf<String, String>()
    private val killer = ProcessKiller()

    override fun status(): String = JSONObject()
        .put("protocolVersion", ShizukuProtocol.VERSION)
        .put("serviceVersion", ShizukuProtocol.SERVICE_VERSION)
        .put("uid", Os.getuid())
        .put("backend", ShizukuProtocol.backend(Os.getuid()))
        .put("serviceInstance", instance)
        .toString()

    override fun execute(
        operationId: String,
        expectedInstance: String,
        expectedUid: Int,
        command: String,
        timeoutMs: Int,
        outputLimitBytes: Int,
    ): String {
        require(operationId.matches(ShizukuProtocol.idPattern))
        check(expectedInstance == instance && expectedUid == Os.getuid() && expectedUid in ALLOWED_UIDS) {
            "identity_changed"
        }
        val bytes = command.toByteArray(Charsets.UTF_8).size
        require(command.isNotBlank() && '\u0000' !in command && bytes <= COMMAND_MAX_BYTES)
        require(timeoutMs in TIMEOUT_MIN_MS..TIMEOUT_MAX_MS)
        require(outputLimitBytes in KIB..MAX_OUTPUT_BYTES)
        val rejected = gate.claim(operationId)
        if (rejected != null) return noExecution(operationId, rejected, instance)
        return runCommand(operationId, command, timeoutMs, outputLimitBytes)
    }

    private fun runCommand(operationId: String, command: String, timeoutMs: Int, outputLimitBytes: Int): String =
        when (val started = startProcess(operationId, command)) {
            is Start.Cancelled -> noExecution(operationId, "cancelled_before_start", instance)
            is Start.Failed -> noExecution(operationId, "process_start_failed", instance)
            is Start.Started -> collectWithCleanup(operationId, started.owner, timeoutMs, outputLimitBytes)
        }

    private fun collectWithCleanup(
        operationId: String,
        owner: Running,
        timeoutMs: Int,
        outputLimitBytes: Int,
    ): String =
        try {
            collectResult(operationId, owner, timeoutMs, outputLimitBytes)
        } catch (_: IOException) {
            synchronized(owner) { owner.terminationConfirmed = killer.terminate(owner) }
            json(
                Outcome(
                    operationId, "unknown", "process_io_failed", null,
                    ShizukuCommandOutput.Snapshot("", "", true), owner.startedAt, null,
                    if (owner.terminationConfirmed) "confirmed" else "unconfirmed",
                ),
                instance,
            )
        } finally {
            active.remove(operationId, owner)
            platformCall { owner.process.inputStream.close() }
            platformCall { owner.process.errorStream.close() }
            gate.finish(operationId)
        }

    private fun startProcess(operationId: String, command: String): Start = synchronized(launchLock) {
        // Only this wrapper emits the first stderr line. The command is a positional argument,
        // never interpolated into the wrapper script.
        try {
            if (gate.cancelled(operationId)) {
                Start.Cancelled
            } else {
                // Never fall back to a shell without a process group: timeout/cancel
                // could kill only the shell while leaving command descendants running.
                val argv = listOf("/system/bin/setsid", "/system/bin/sh", "-c", WRAPPER, "oc-shizuku", command)
                val owner = Running(launch(argv), SystemClock.elapsedRealtime(), grouped = true)
                active[operationId] = owner
                Start.Started(owner)
            }
        } catch (_: IOException) {
            Start.Failed
        }
    }

    private fun collectResult(operationId: String, owner: Running, timeoutMs: Int, outputLimitBytes: Int): String {
        val startedAt = System.currentTimeMillis()
        owner.process.outputStream.close() // stdin is not an interactive terminal
        val output = ShizukuCommandOutput(outputLimitBytes)
        val outThread = thread(isDaemon = true, name = "shizuku-stdout") {
            try {
                output.drainStdout(owner.process.inputStream)
            } catch (_: IOException) {
                output.markIncomplete()
            }
        }
        val errThread = thread(isDaemon = true, name = "shizuku-stderr") {
            try {
                output.drainStderr(owner.process.errorStream) { owner.pid.set(it) }
            } catch (_: IOException) {
                output.markIncomplete()
            }
        }
        var timedOut = false
        try {
            if (!owner.process.waitFor(timeoutMs.toLong(), TimeUnit.MILLISECONDS)) {
                timedOut = true
                synchronized(owner) { owner.terminationConfirmed = killer.terminate(owner) }
            }
        } catch (_: InterruptedException) {
            synchronized(owner) {
                owner.cancelRequested = true
                owner.terminationConfirmed = killer.terminate(owner)
            }
            Thread.currentThread().interrupt()
        }
        platformCall { outThread.join(JOIN_MS); errThread.join(JOIN_MS) }
        if (outThread.isAlive || errThread.isAlive) output.markIncomplete()
        return synchronized(owner) {
            owner.finished = true
            val exit = if (owner.process.isAlive) null else owner.process.exitValue()
            val (state, reason) = stateOf(owner, timedOut, exit)
            val value =
                json(
                    Outcome(
                        operationId, state, reason, exit, output.snapshot(), owner.startedAt,
                        startedAt, terminationOf(owner, timedOut),
                    ),
                    instance,
                )
            synchronized(completed) {
                completed[operationId] = value
                while (completed.size > COMPLETED_CACHE) completed.remove(completed.keys.first())
            }
            value
        }
    }

    override fun cancel(operationId: String): Boolean {
        require(ShizukuProtocol.idPattern.matches(operationId))
        val claimed: Boolean
        val owner: Running?
        synchronized(launchLock) {
            claimed = gate.cancel(operationId)
            owner = active[operationId]
        }
        if (!claimed) return false
        return when {
            owner == null -> synchronized(completed) { !completed.containsKey(operationId) }
            else -> synchronized(owner) { !owner.finished && killer.requestCancel(owner) }
        }
    }

    override fun destroy() {
        synchronized(launchLock) { gate.stop() }
        active.keys.toList().forEach { cancel(it) }
        System.exit(0)
    }

    override fun result(operationId: String): String {
        require(ShizukuProtocol.idPattern.matches(operationId))
        val cached = synchronized(completed) { completed[operationId] }
        if (cached != null) return cached
        return JSONObject()
            .put("operationId", operationId)
            .put("serviceInstance", instance)
            .put("uid", Os.getuid())
            .put("state", if (active.containsKey(operationId)) "running" else "unknown")
            .toString()
    }

    /** Confirms that the process group is gone; ESRCH alone proves absence. */
    private class ProcessKiller {
        private fun groupExists(group: Int): Boolean = try {
            Os.kill(group, 0)
            true
        } catch (error: android.system.ErrnoException) {
            error.errno != OsConstants.ESRCH
        }

        fun terminate(owner: Running): Boolean {
            val process = owner.process
            if (owner.grouped) {
                val deadline = SystemClock.elapsedRealtime() + KILL_DEADLINE_MS
                while (owner.pid.get() <= 1 && SystemClock.elapsedRealtime() < deadline) {
                    try {
                        Thread.sleep(KILL_POLL_MS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                        break
                    }
                }
                val pid = owner.pid.get()
                if (pid > 1) {
                    val group = -pid
                    platformCall { Os.kill(group, OsConstants.SIGTERM) }
                    platformCall { process.waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS) }
                    if (groupExists(group)) platformCall { Os.kill(group, OsConstants.SIGKILL) }
                    platformCall { process.waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS) }
                    if (!process.isAlive && !groupExists(group)) return true
                }
            }
            platformCall { process.destroy() }
            platformCall { process.waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS) }
            if (process.isAlive) platformCall { process.destroyForcibly() }
            return false // no verified group, or descendants still unconfirmed
        }

        fun requestCancel(owner: Running): Boolean {
            owner.cancelRequested = true
            owner.terminationConfirmed = terminate(owner)
            return owner.terminationConfirmed
        }
    }

    companion object {
        private const val UID_SHELL = 2000
        private const val KIB = 1_024
        private const val COMMAND_MAX_BYTES = 16 * KIB
        private const val MAX_OUTPUT_BYTES = 256 * KIB
        private const val TIMEOUT_MIN_MS = 1_000
        private const val TIMEOUT_MAX_MS = 120_000
        private const val JOIN_MS = 500L
        private const val COMPLETED_CACHE = 16
        private const val KILL_DEADLINE_MS = 500
        private const val KILL_POLL_MS = 20L
        private const val KILL_WAIT_MS = 300L
        private const val BINDER_CHAR_LIMIT = 180_000
        private const val BINDER_BYTE_LIMIT = 500_000
        private const val SYSTEM_PATH = "/system/bin:/system/xbin:/vendor/bin"
        private const val WRAPPER = "printf 'OCRPID=%s\\n' \"\$\$\" >&2; exec /system/bin/sh -c \"\$1\""
        private val ALLOWED_UIDS = setOf(0, UID_SHELL)
        private val instance = java.util.UUID.randomUUID().toString()

        private fun launch(argv: List<String>): Process = ProcessBuilder(argv).apply {
            directory(File("/")) // Android's filesystem, never an Ubuntu project directory.
            environment()["PATH"] = SYSTEM_PATH
        }.start()

        private fun noExecution(id: String, reason: String, serviceInstance: String): String =
            json(
                Outcome(
                    id,
                    if (reason == "cancelled_before_start") "cancelled" else "failed",
                    reason, null, ShizukuCommandOutput.Snapshot("", "", false), null, null,
                    if (reason == "cancelled_before_start") "confirmed" else "not_requested",
                ),
                serviceInstance,
            )

        private fun stateOf(owner: Running, timedOut: Boolean, exit: Int?): Pair<String, String?> =
            when {
                owner.cancelRequested ->
                    if (owner.terminationConfirmed) "cancelled" to "cancelled" else "unknown" to "cancel_unconfirmed"
                timedOut ->
                    if (owner.terminationConfirmed) "failed" to "timeout" else "unknown" to "timeout_unconfirmed"
                exit == null -> "unknown" to "exit_unconfirmed"
                exit == 0 -> "succeeded" to null
                else -> "failed" to "nonzero_exit"
            }

        private fun terminationOf(owner: Running, timedOut: Boolean): String =
            when {
                !owner.cancelRequested && !timedOut -> "not_requested"
                owner.terminationConfirmed -> "confirmed"
                else -> "unconfirmed"
            }

        private fun json(value: Outcome, serviceInstance: String): String {
            val built = JSONObject()
                .put("protocolVersion", ShizukuProtocol.VERSION)
                .put("uid", Os.getuid())
                .put("operationId", value.id)
                .put("state", value.state)
                .put("reason", value.reason ?: JSONObject.NULL)
                .put("exitCode", value.exit ?: JSONObject.NULL)
                .put("stdout", value.output.stdout)
                .put("stderr", value.output.stderr)
                .put("truncated", value.output.truncated)
                .put("termination", value.termination)
                .put("startedAt", value.startedAt ?: JSONObject.NULL)
                .put("elapsedMs", value.started?.let { SystemClock.elapsedRealtime() - it } ?: JSONObject.NULL)
                .put("serviceInstance", serviceInstance)
            // Binder strings use UTF-16, and JSON escapes can multiply binary output.
            // The configured byte cap is an upper limit, not permission to exceed Binder's frame budget.
            var text = built.toString()
            while (text.length > BINDER_CHAR_LIMIT || text.toByteArray(Charsets.UTF_8).size > BINDER_BYTE_LIMIT) {
                for (key in listOf("stdout", "stderr")) {
                    built.put(key, built.getString(key).take(built.getString(key).length / 2))
                }
                built.put("truncated", true)
                text = built.toString()
            }
            return text
        }
    }
}
