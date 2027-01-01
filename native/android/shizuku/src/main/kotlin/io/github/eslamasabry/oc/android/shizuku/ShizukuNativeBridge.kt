package io.github.eslamasabry.oc.android.shizuku

import android.content.Context
import android.net.LocalServerSocket
import android.net.LocalSocket
import android.net.LocalSocketAddress
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.system.Os
import android.system.OsConstants
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import android.system.ErrnoException
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.atomic.AtomicBoolean

/** Private filesystem socket shared with the app's Ubuntu. No LAN listener or model-visible credential. */
internal object ShizukuNativeBridge {
    const val GUEST_SOCKET = "/tmp/.oc-shizuku/s"
    const val GUEST_DESCRIPTOR = "/root/.oc-builtin/shizuku-bridge.json"
    @Volatile var available = false
        private set
    @Volatile var reason: String? = null
        private set
    private var endpoint: Endpoint? = null
    @Volatile private var liveRuntime: String? = null
    @Volatile private var liveInstance: String? = null
    private const val RUNTIME_FILE_MAX = 80
    private const val DESCRIPTOR_MAX = 1024
    private const val SOCKET_PATH_MAX = 108
    private const val PRIVATE_DIR_MODE = 0x1c0
    private const val SOCKET_MODE = 0x180
    private const val PERMISSION_MASK = 0x3f
    private const val CLIENT_PERMITS = 4
    private const val WORKERS = 2
    private const val SERVE_TIMEOUT_MS = 15_000L
    private const val PREPARE_TIMEOUT_MS = 42_000L
    private const val READ_TIMEOUT_MS = 5000
    private const val PRIOR_DESCRIPTOR_VERSION = 1

    private fun closeAndThrow(value: Endpoint, error: Throwable): Nothing {
        value.close()
        throw error
    }

    fun isCurrent(runtimeId: String, instance: String): Boolean =
        available && runtimeId == liveRuntime && instance == liveInstance

    @Synchronized fun start(context: Context, rootfs: File, blockedReason: String? = null) {
        ShizukuController.initialize(context)
        ShizukuController.runtimeStarted()
        if (blockedReason != null) {
            stop()
            reason = blockedReason
            ShizukuController.refresh()
            return
        }
        if (endpoint != null) return
        try {
            val canonical = File(context.filesDir.canonicalFile, "linux/ubuntu")
            check(rootfs.canonicalFile == canonical)
            val config = File(canonical, "root/.oc-builtin")
            privateDirectory(config)
            val runtimeFile = File(config, "shizuku-runtime-id")
            val runtimeId = if (runtimeFile.exists()) {
                safeFile(runtimeFile, RUNTIME_FILE_MAX)
                runtimeFile.readText().trim().also { check(it.matches(Regex("[a-f0-9-]{36}"))) }
            } else UUID.randomUUID().toString().also { ShizukuOperationJournal.atomicFile(runtimeFile, "$it\n") }
            val socketDir = File(canonical, "tmp/.oc-shizuku")
            ShizukuBridgeDirectory.prepare(socketDir, ::privateDirectory) { safeFile(it, RUNTIME_FILE_MAX) }
            val file = File(socketDir, "s")
            check(file.path.toByteArray(Charsets.UTF_8).size < SOCKET_PATH_MAX)
            // The main app is the only socket owner. A cold start may leave its old filesystem inode.
            if (file.exists()) {
                val info = Os.lstat(file.path)
                check(OsConstants.S_ISSOCK(info.st_mode) && info.st_uid == Process.myUid())
                check(file.delete())
            }
            val value = Endpoint(file, File(config, "shizuku-bridge.json"), runtimeId)
            try {
                value.start()
                endpoint = value
                liveRuntime = runtimeId
                liveInstance = value.instance
                available = true
                reason = null
            } catch (error: IOException) {
                closeAndThrow(value, error)
            } catch (error: JSONException) {
                closeAndThrow(value, error)
            } catch (error: IllegalStateException) {
                closeAndThrow(value, error)
            } catch (error: ErrnoException) {
                closeAndThrow(value, error)
            }
        } catch (_: Exception) {
            available = false
            liveRuntime = null
            liveInstance = null
            reason = "android_bridge_unavailable" // No paths, commands or credentials in diagnostics.
        }
        ShizukuController.refresh()
    }

    @Synchronized fun stop() {
        available = false
        liveRuntime = null
        liveInstance = null
        endpoint?.close()
        endpoint = null
        reason = null
        ShizukuController.stopRuntime()
    }

    private fun privateDirectory(file: File) {
        if (!file.exists()) check(file.mkdirs())
        check(file.canonicalFile == file.absoluteFile)
        val info = Os.lstat(file.path)
        check(OsConstants.S_ISDIR(info.st_mode) && info.st_uid == Process.myUid())
        Os.chmod(file.path, PRIVATE_DIR_MODE)
    }
    private fun safeFile(file: File, max: Int) {
        val info = Os.lstat(file.path)
        check(
            OsConstants.S_ISREG(info.st_mode) && info.st_uid == Process.myUid() &&
                info.st_nlink == 1L && info.st_size in 1..max.toLong(),
        )
        check(info.st_mode and PERMISSION_MASK == 0)
    }

    private class Endpoint(private val file: File, private val descriptor: File, private val runtimeId: String) {
        private val listener = LocalSocket()
        private var server: LocalServerSocket? = null
        private val workers =
            Executors.newFixedThreadPool(WORKERS) { task -> Thread(task, "shizuku-bridge").apply { isDaemon = true } }
        private val clients = ConcurrentHashMap.newKeySet<LocalSocket>()
        private val permits = Semaphore(CLIENT_PERMITS)
        private val main = Handler(Looper.getMainLooper())
        val instance = UUID.randomUUID().toString()
        @Volatile private var active = false
        private var bound = false

        fun start() {
            if (descriptor.exists()) {
                safeFile(descriptor, DESCRIPTOR_MAX)
                val prior = JSONObject(descriptor.readText())
                check(
                    prior.getInt("protocolVersion") == PRIOR_DESCRIPTOR_VERSION &&
                        prior.getString("runtimeId") == runtimeId &&
                        prior.getString("socketPath") == GUEST_SOCKET,
                )
            }
            listener.bind(LocalSocketAddress(file.path, LocalSocketAddress.Namespace.FILESYSTEM))
            bound = true
            Os.chmod(file.path, SOCKET_MODE)
            server = LocalServerSocket(listener.fileDescriptor)
            ShizukuOperationJournal.atomicFile(descriptor, JSONObject().put("protocolVersion", ShizukuProtocol.VERSION)
                .put("socketPath", GUEST_SOCKET).put("runtimeId", runtimeId).put("bridgeInstance", instance).toString())
            active = true
            Thread({
                while (active) {
                    if (!acceptOne()) break
                }
            }, "shizuku-accept").apply { isDaemon = true; start() }
        }

        /** Accepts one client; false ends the accept loop because the server socket closed. */
        private fun acceptOne(): Boolean {
            val client = try { server!!.accept() } catch (_: Exception) { return false }
            if (permits.tryAcquire()) {
                clients.add(client)
                try {
                    workers.execute { serve(client) }
                } catch (_: Exception) {
                    release(client)
                }
            } else {
                platformCall { client.close() }
            }
            return true
        }

        private fun serve(client: LocalSocket) {
            val done = AtomicBoolean(false)
            val timeout = Runnable { done.set(true); release(client) }
            // A prepare request may wait for the server's 30s UserService startup.
            main.postDelayed(timeout, SERVE_TIMEOUT_MS)
            fun reply(value: JSONObject) {
                if (!done.compareAndSet(false, true)) return
                try { workers.execute {
                    try {
                        value.put("runtimeId", runtimeId).put("bridgeInstance", instance)
                        val bytes = value.toString().toByteArray(Charsets.UTF_8)
                        check(bytes.size <= ShizukuProtocol.MAX_RESPONSE_BYTES)
                        DataOutputStream(client.outputStream).apply { writeInt(bytes.size); write(bytes); flush() }
                    } catch (_: Exception) { /* A lost reply is reconciled by operation ID, never resubmitted. */ }
                    finally { main.removeCallbacks(timeout); release(client) }
                } } catch (_: Exception) { main.removeCallbacks(timeout); release(client) }
            }
            try {
                check(client.peerCredentials.uid == Process.myUid())
                client.soTimeout = READ_TIMEOUT_MS
                val input = DataInputStream(client.inputStream)
                val size = input.readInt()
                check(size in 1..ShizukuProtocol.MAX_REQUEST_BYTES)
                val bytes = ByteArray(size).also { input.readFully(it) }
                val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
                val request = JSONObject(text)
                if (!active || request.getString("bridgeInstance") != instance) {
                    reply(ShizukuProtocol.error("bridge_instance_changed"))
                    return
                }
                if (request.optString("method") == "prepare") {
                    // Allow server-side UserService startup to finish its 30s budget.
                    main.removeCallbacks(timeout)
                    main.postDelayed(timeout, PREPARE_TIMEOUT_MS)
                }
                ShizukuController.bridge(request, runtimeId, ::reply)
            } catch (_: Exception) {
                reply(ShizukuProtocol.error("invalid_bridge_request"))
            }
        }
        private fun release(client: LocalSocket) {
            if (!clients.remove(client)) return
            platformCall { client.close() }
            permits.release()
        }
        fun close() {
            active = false
            platformCall { server?.close() }; platformCall { listener.close() }
            clients.toList().forEach(::release)
            workers.shutdownNow()
            if (bound) platformCall { file.delete() }
            platformCall {
                safeFile(descriptor, DESCRIPTOR_MAX)
                if (JSONObject(descriptor.readText()).getString("bridgeInstance") == instance) descriptor.delete()
            }
        }
    }
}
