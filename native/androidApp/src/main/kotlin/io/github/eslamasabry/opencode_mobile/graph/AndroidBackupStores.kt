package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.android.backup.BackupKeyValueStore
import io.github.eslamasabry.oc.android.backup.BackupServerFileTarget
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.data.kv.PrefEdit
import io.github.eslamasabry.oc.core.data.kv.PrefValue
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.util.Base64

/** Bridge over the app's Flutter-format preferences store for one v2 backup pass. */
internal class BackupPrefsStore(private val stores: PreviewStores) : BackupKeyValueStore {
    override fun readAll(): Map<String, String> {
        val reader = stores.prefs.migrationReader()
        return reader.keys("").associateNotNull { key ->
            reader.get(key)?.let { key to encode(it) }
        }
    }

    override fun write(key: String, value: String) {
        val result = runBlockingOnIo {
            stores.prefs.commit(stores.lanes.app) { putTyped(key, value, stores.prefs.migrationReader().get(key)) }
        }
        if (result is Outcome.Failed) throw IOException("preferences write refused")
    }

    private fun encode(pref: PrefValue): String? =
        when (pref) {
            is PrefValue.Str -> pref.value
            is PrefValue.Bool -> "b:${pref.value}"
            is PrefValue.Int64 -> "i:${pref.value}"
            is PrefValue.Dbl -> "d:${pref.value}"
            is PrefValue.StrList -> "l:${Json.encodeToString(JsonArray(pref.value.map { JsonPrimitive(it) }))}"
            is PrefValue.Undecodable -> null
        }

    private fun PrefEdit.putTyped(key: String, value: String, existing: PrefValue?) {
        when (existing) {
            is PrefValue.Bool -> putBool(key, value.removePrefix("b:").toBooleanStrictOrNull() ?: return)
            is PrefValue.Int64 -> putLong(key, value.removePrefix("i:").toLongOrNull() ?: return)
            is PrefValue.Dbl -> putDouble(key, value.removePrefix("d:").toDoubleOrNull() ?: return)
            is PrefValue.StrList -> {
                val raw = value.removePrefix("l:")
                val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return
                putStringList(key, array.mapNotNull { (it as? JsonPrimitive)?.contentOrNull })
            }
            else -> putString(key, value)
        }
    }
}

/** Bridge over the app's encrypted secrets store for one v2 backup pass. */
internal class BackupSecretsStore(private val stores: PreviewStores) : BackupKeyValueStore {
    override fun readAll(): Map<String, String> =
        runBlockingOnIo {
            val names = stores.secrets.names("")
            if (names is Outcome.Failed) return@runBlockingOnIo emptyMap()
            names.value.associateNotNull { name ->
                val read = stores.secrets.read(name)
                if (read is Outcome.Ok) read.value?.let { name to it } else null
            }
        }

    override fun write(key: String, value: String) {
        val result = runBlockingOnIo { stores.secrets.write(key, value) }
        if (result is Outcome.Failed) throw IOException("secret write refused")
    }
}

/** Built-in server home file target; when the server is not installed this target is null. */
internal class AndroidServerFileTarget(private val linux: BuiltinLinux) : BackupServerFileTarget {
    override fun read(path: String): ByteArray? {
        val script = "base64 -w0 \"/root/$path\" 2>/dev/null"
        val result = linux.run(script, READ_TIMEOUT_SECONDS, logOutput = false)
        if (result.exitCode != 0) return null
        return runCatching { Base64.getDecoder().decode(result.output.trim()) }.getOrNull()
    }

    override fun write(path: String, bytes: ByteArray) {
        val encoded = Base64.getEncoder().encodeToString(bytes)
        val result = linux.run("base64 -d > \"/root/$path\"", WRITE_TIMEOUT_SECONDS, logOutput = false, stdin = encoded)
        if (result.exitCode != 0) throw IOException("server file write refused")
    }

    private companion object {
        const val READ_TIMEOUT_SECONDS = 20L
        const val WRITE_TIMEOUT_SECONDS = 20L
    }
}

/** Helper for the synchronous backup interfaces backed by suspend stores. */
internal fun <T> runBlockingOnIo(block: suspend () -> T): T =
    kotlinx.coroutines.runBlocking(kotlinx.coroutines.Dispatchers.IO, block)

private inline fun <K, V> Set<K>.associateNotNull(transform: (K) -> Pair<K, V>?): Map<K, V> {
    val result = LinkedHashMap<K, V>()
    for (item in this) transform(item)?.let { (key, value) -> result[key] = value }
    return result
}
