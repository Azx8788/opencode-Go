package io.github.eslamasabry.oc.android.shizuku

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files

/** Permanent bounded dedup metadata; only the separate recent output cache is pruned. */
internal class ShizukuOperationJournal(
    directory: File,
    private val now: () -> Long,
    private val capacity: Int = 4096,
    private val cachedResults: Int = 16,
) {
    private var directory = directory.absoluteFile
    private val rows = linkedMapOf<String, JSONObject>()
    private var healthy = true
    val mutations = Mutations()

    init {
        try {
            // Android can expose its app-owned filesDir through /data/user/0
            // or another alias. Canonicalize that parent, never the journal itself.
            val path = this.directory
            this.directory = File(checkNotNull(path.parentFile).canonicalFile, path.name)
            val canonical = this.directory
            check(!Files.isSymbolicLink(canonical.toPath()))
            if (!canonical.exists()) check(canonical.mkdirs())
            check(canonical.canonicalFile == canonical && canonical.isDirectory)
            ShizukuJournalFiles.privateMode(canonical)
            val entries = checkNotNull(canonical.listFiles()).filter { it.name.endsWith(".json") }
            check(entries.size <= capacity)
            for (file in entries) {
                check(file.name.matches(Regex("[a-f0-9]{64}\\.json")))
                val row = JSONObject(ShizukuJournalFiles.read(file, ShizukuJournalFiles.ROW_READ_LIMIT))
                ShizukuJournalFiles.validate(row)
                check(file.name == "${ShizukuProtocol.hash(row.getString("operationId"))}.json")
                rows[row.getString("operationId")] = row
            }
            // A dispatch marker was committed before IPC. No result means uncertain, not safe to retry.
            for (row in rows.values) {
                when (row.getString("state")) {
                    "running" -> {
                        row.put("state", "unknown").put("reason", "app_restarted")
                        mutations.persistRow(row)
                    }
                    "queued", "waiting" -> {
                        row.put("state", "cancelled")
                            .put("reason", "interrupted_before_dispatch")
                            .put("finishedAt", now())
                        mutations.persistRow(row)
                    }
                }
            }
        } catch (_: Exception) {
            healthy = false
        }
    }

    @Synchronized fun available() = healthy

    @Synchronized fun full() = healthy && rows.size >= capacity

    /** true only for a newly durably admitted operation. */
    @Synchronized fun admit(id: String, owner: ShizukuProtocol.Owner, digest: String): Boolean =
        mutations.admit(id, owner, digest)

    @Synchronized fun get(id: String, owner: ShizukuProtocol.Owner, exact: Boolean = false): JSONObject? {
        check(healthy) { "operation_storage_unavailable" }
        val row = rows[id] ?: return null
        check(
            row.getString(if (exact) "ownerHash" else "sessionHash") ==
                if (exact) owner.ownerHash else owner.sessionHash,
        ) { "operation_conflict" }
        return try {
            ShizukuJournalFiles.expose(directory, row)
        } catch (error: IOException) {
            unhealthy(this, error)
        } catch (error: JSONException) {
            unhealthy(this, error)
        } catch (error: IllegalStateException) {
            unhealthy(this, error)
        } catch (error: IllegalArgumentException) {
            unhealthy(this, error)
        }
    }

    @Synchronized fun lookup(id: String, owner: ShizukuProtocol.Owner, digest: String): JSONObject? {
        check(healthy) { "operation_storage_unavailable" }
        val row = rows[id] ?: return null
        check(
            row.getString("ownerHash") == owner.ownerHash &&
                (row.isNull("fingerprint") || row.getString("fingerprint") == digest),
        ) { "operation_conflict" }
        return get(id, owner, true)
    }

    @Synchronized fun waiting(id: String): Boolean = mutations.changeBeforeDispatch(id, "waiting")

    /** Serializes the irreversible IPC boundary against cancellation, with a durable marker first. */
    @Synchronized fun dispatch(id: String, instance: String, uid: Int): Boolean =
        mutations.dispatch(id, instance, uid)

    @Synchronized fun cancel(id: String, owner: ShizukuProtocol.Owner): JSONObject = mutations.cancel(id, owner)

    @Synchronized fun finish(id: String, instance: String, uid: Int, result: JSONObject) {
        check(healthy) { "operation_storage_unavailable" }
        val row = checkNotNull(rows[id])
        check(row.getString("serviceInstance") == instance && row.getInt("uid") == uid)
        check(
            result.getString("operationId") == id &&
                result.getString("serviceInstance") == instance &&
                result.getInt("uid") == uid,
        )
        check(result.getString("state") in FINISHED && result.getString("state") != "denied")
        if (row.getString("state") !in setOf("running", "unknown")) return
        val value = JSONObject(result.toString())
        value.put("protocolVersion", ShizukuProtocol.VERSION)
            .put("environment", "android")
            .put("backend", ShizukuProtocol.backend(uid))
        val text = value.toString()
        check(text.toByteArray(Charsets.UTF_8).size <= ShizukuProtocol.MAX_RESPONSE_BYTES)
        try {
            ShizukuJournalFiles.atomicFile(ShizukuJournalFiles.resultFile(directory, id), text)
            val next = JSONObject(row.toString())
                .put("state", value.getString("state"))
                .put("reason", value.opt("reason") ?: JSONObject.NULL)
                .put("finishedAt", now())
                .put("termination", value.optString("termination", "not_requested"))
            for (key in listOf("exitCode", "elapsedMs", "startedAt")) {
                next.put(key, value.opt(key) ?: JSONObject.NULL)
            }
            mutations.persistRow(next)
            ShizukuJournalFiles.pruneResults(directory, rows.values, cachedResults)
        } catch (error: IOException) {
            unhealthy(this, error)
        } catch (error: JSONException) {
            unhealthy(this, error)
        } catch (error: IllegalStateException) {
            unhealthy(this, error)
        } catch (error: IllegalArgumentException) {
            unhealthy(this, error)
        }
    }

    /** State transitions that durably write a row before returning; all run inside the synchronized journal API. */
    internal inner class Mutations {
        fun admit(id: String, owner: ShizukuProtocol.Owner, digest: String): Boolean {
            check(healthy) { "operation_storage_unavailable" }
            require(ShizukuProtocol.idPattern.matches(id) && ShizukuProtocol.validDigest(digest))
            rows[id]?.let {
                check(it.getString("ownerHash") == owner.ownerHash) { "operation_conflict" }
                check(it.isNull("fingerprint") || it.getString("fingerprint") == digest) { "operation_conflict" }
                return false
            }
            check(rows.size < capacity) { "operation_history_full" }
            val row = ShizukuJournalFiles.base(id, owner, now())
                .put("fingerprint", digest)
                .put("state", "queued")
            persistRow(row)
            return true
        }

        fun dispatch(id: String, instance: String, uid: Int): Boolean {
            check(healthy) { "operation_storage_unavailable" }
            val row = checkNotNull(rows[id])
            if (row.getString("state") !in setOf("queued", "waiting") || row.optBoolean("cancelRequested")) {
                return false
            }
            persistRow(
                JSONObject(row.toString())
                    .put("state", "running")
                    .put("serviceInstance", instance)
                    .put("uid", uid)
                    .put("dispatchAt", now()),
            )
            return true
        }

        fun cancel(id: String, owner: ShizukuProtocol.Owner): JSONObject {
            check(healthy) { "operation_storage_unavailable" }
            require(ShizukuProtocol.idPattern.matches(id))
            val row = rows[id]
            if (row == null) {
                check(rows.size < capacity) { "operation_history_full" }
                // A late submit with this ID is now rejected, even after an app restart.
                val tombstone = ShizukuJournalFiles.base(id, owner, now())
                    .put("state", "cancelled")
                    .put("reason", "cancelled_before_admission")
                    .put("cancelRequested", true)
                    .put("finishedAt", now())
                persistRow(tombstone)
                return ShizukuJournalFiles.expose(directory, tombstone)
            }
            check(row.getString("ownerHash") == owner.ownerHash) { "operation_conflict" }
            val changed = JSONObject(row.toString())
            if (row.getString("state") in setOf("queued", "waiting")) {
                changed.put("state", "cancelled")
                    .put("reason", "cancelled_before_dispatch")
                    .put("finishedAt", now())
            }
            if (row.getString("state") !in FINISHED || row.getString("state") == "unknown") {
                changed.put("cancelRequested", true).put("termination", "requested")
            }
            persistRow(changed)
            return ShizukuJournalFiles.expose(directory, changed)
        }

        fun failBeforeDispatch(id: String, reason: String) {
            check(healthy) { "operation_storage_unavailable" }
            val row = rows[id] ?: return
            if (row.getString("state") !in setOf("queued", "waiting")) return
            persistRow(
                JSONObject(row.toString())
                    .put("state", "denied")
                    .put("reason", reason)
                    .put("finishedAt", now()),
            )
        }

        fun uncertain(id: String, reason: String) {
            check(healthy) { "operation_storage_unavailable" }
            val row = rows[id] ?: return
            if (row.getString("state") != "running") return
            persistRow(
                JSONObject(row.toString())
                    .put("state", "unknown")
                    .put("reason", reason)
                    .put("observedAt", now()),
            )
        }

        fun changeBeforeDispatch(id: String, state: String): Boolean {
            check(healthy) { "operation_storage_unavailable" }
            val row = checkNotNull(rows[id])
            if (row.getString("state") !in setOf("queued", "waiting")) return false
            persistRow(JSONObject(row.toString()).put("state", state))
            return true
        }

        fun persistRow(row: JSONObject) {
            try {
                ShizukuJournalFiles.atomicFile(ShizukuJournalFiles.rowFile(directory, row), row.toString())
                rows[row.getString("operationId")] = row
            } catch (error: IOException) {
                unhealthy(this@ShizukuOperationJournal, error)
            } catch (error: JSONException) {
                unhealthy(this@ShizukuOperationJournal, error)
            } catch (error: IllegalStateException) {
                unhealthy(this@ShizukuOperationJournal, error)
            } catch (error: IllegalArgumentException) {
                unhealthy(this@ShizukuOperationJournal, error)
            }
        }
    }

    companion object {
        val FINISHED = setOf("succeeded", "failed", "denied", "cancelled", "unknown")

        internal fun atomicFile(file: File, text: String) = ShizukuJournalFiles.atomicFile(file, text)

        private fun unhealthy(journal: ShizukuOperationJournal, error: Throwable): Nothing {
            journal.healthy = false
            throw error
        }
    }
}
