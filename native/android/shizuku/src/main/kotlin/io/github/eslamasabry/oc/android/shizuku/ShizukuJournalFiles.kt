package io.github.eslamasabry.oc.android.shizuku

import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Hash-named journal files, atomic replacement, private permissions and row validation. */
internal object ShizukuJournalFiles {
    const val ROW_READ_LIMIT = 8192
    private const val CURRENT_VERSION = 1
    private val terminal = setOf("succeeded", "failed", "denied", "cancelled", "unknown")
    private val sources = setOf("settings_test", "opencode_tool")
    private const val PREFIX = ".shizuku-"

    fun resultFile(directory: File, id: String): File =
        File(directory, "${ShizukuProtocol.hash(id)}.result")

    fun rowFile(directory: File, row: JSONObject): File =
        File(directory, "${ShizukuProtocol.hash(row.getString("operationId"))}.json")

    fun base(id: String, owner: ShizukuProtocol.Owner, now: Long): JSONObject =
        JSONObject()
            .put("version", CURRENT_VERSION)
            .put("operationId", id)
            .put("ownerHash", owner.ownerHash)
            .put("sessionHash", owner.sessionHash)
            .put("source", owner.source)
            .put("fingerprint", JSONObject.NULL)
            .put("acceptedAt", now)
            .put("reason", JSONObject.NULL)
            .put("serviceInstance", JSONObject.NULL)
            .put("uid", JSONObject.NULL)
            .put("cancelRequested", false)
            .put("termination", "not_requested")

    fun validate(row: JSONObject) {
        check(
            row.getInt("version") == CURRENT_VERSION &&
                ShizukuProtocol.idPattern.matches(row.getString("operationId")),
        )
        check(
            ShizukuProtocol.validDigest(row.getString("ownerHash")) &&
                ShizukuProtocol.validDigest(row.getString("sessionHash")),
        )
        check(row.isNull("fingerprint") || ShizukuProtocol.validDigest(row.getString("fingerprint")))
        check(row.getString("state") in terminal + setOf("queued", "waiting", "running"))
        check(row.getString("source") in sources)
    }

    fun read(file: File, max: Int): String {
        check(!Files.isSymbolicLink(file.toPath()) && file.isFile && file.length() in 1..max.toLong())
        return file.inputStream().use { input ->
            val bytes = ByteArray(max + 1)
            var count = 0
            while (count < bytes.size) {
                val n = input.read(bytes, count, bytes.size - count)
                if (n < 0) break
                count += n
            }
            check(count in 1..max)
            String(bytes, 0, count, Charsets.UTF_8)
        }
    }

    fun expose(directory: File, row: JSONObject): JSONObject {
        val public = JSONObject(row.toString())
        for (key in listOf("ownerHash", "sessionHash", "fingerprint", "version")) public.remove(key)
        public.put("protocolVersion", ShizukuProtocol.VERSION)
            .put("environment", "android")
            .put("fallback", false)
            .put("backend", ShizukuProtocol.backend(if (row.isNull("uid")) null else row.getInt("uid")))
        // The marker precedes Binder dispatch. Absence is evidence of no
        // dispatch; presence alone cannot prove the shell actually started.
        public.put(
            "executionStage",
            if (row.has("dispatchAt") && !row.isNull("dispatchAt")) "dispatched" else "not_dispatched",
        )
        val result = resultFile(directory, row.getString("operationId"))
        val done = row.getString("state") in terminal
        if (done && result.exists()) {
            val data = JSONObject(read(result, ShizukuProtocol.MAX_RESPONSE_BYTES))
            check(data.getString("operationId") == row.getString("operationId"))
            check(data.getString("serviceInstance") == row.getString("serviceInstance"))
            for (key in listOf("stdout", "stderr", "truncated", "startedAt", "elapsedMs", "exitCode", "termination")) {
                if (data.has(key)) public.put(key, data.get(key))
            }
        } else if (done && !row.isNull("serviceInstance")) {
            public.put("outputUnavailable", true)
        }
        return public
    }

    fun pruneResults(directory: File, rows: Collection<JSONObject>, cachedResults: Int) {
        val keep =
            rows.filter { !it.isNull("finishedAt") && it.getString("state") in terminal }
                .sortedByDescending { it.getLong("finishedAt") }
                .take(cachedResults)
                .map { resultFile(directory, it.getString("operationId")).name }
                .toSet()
        for (row in rows) {
            val file = resultFile(directory, row.getString("operationId"))
            if (file.name !in keep && file.exists()) {
                check(!Files.isSymbolicLink(file.toPath()))
                check(file.delete())
            }
        }
    }

    fun atomicFile(file: File, text: String) {
        check(!Files.isSymbolicLink(file.toPath()) && file.parentFile.canonicalFile == file.parentFile.absoluteFile)
        val temporary = File.createTempFile(PREFIX, ".tmp", file.parentFile)
        try {
            privateMode(temporary)
            FileOutputStream(temporary).use { it.write(text.toByteArray(Charsets.UTF_8)); it.fd.sync() }
            Files.move(
                temporary.toPath(), file.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
            FileChannel.open(file.parentFile.toPath(), StandardOpenOption.READ).use { it.force(true) }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun privateMode(file: File) {
        check(file.setReadable(false, false) && file.setWritable(false, false))
        check(file.setReadable(true, true) && file.setWritable(true, true))
        if (file.isDirectory) {
            check(file.setExecutable(false, false))
            check(file.setExecutable(true, true))
        }
    }
}
