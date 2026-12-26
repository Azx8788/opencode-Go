package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.android.backup.BackupKeyValueStore
import io.github.eslamasabry.oc.android.backup.BackupServerFile
import io.github.eslamasabry.oc.android.backup.BackupServerFileTarget
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.data.migration.MigrationOnly
import io.github.eslamasabry.oc.core.security.Redactor
import java.io.File
import java.io.IOException
import io.github.eslamasabry.opencode_mobile.BuiltinLinux

/**
 * Built-in server home file target over the Ubuntu rootfs `root` directory on app-private storage.
 * All paths must pass [BackupServerFile.allowed] and canonical containment; bytes never cross a guest shell.
 */
internal class AndroidServerFileTarget(private val rootDir: File) : BackupServerFileTarget {
    constructor(linux: BuiltinLinux) : this(File(linux.rootfs, "root"))

    override fun read(path: String): ByteArray? {
        val file = safeFile(path)
        if (file == null || !file.isFile) return null
        if (file.length() > MAX_SERVER_FILE_BYTES) throw IOException("server file exceeds size limit")
        return file.readBytes()
    }

    override fun write(path: String, bytes: ByteArray) {
        val file = safeFile(path) ?: throw IOException("server file path refused")
        if (!BackupServerFile.allowed(path) || bytes.size > MAX_SERVER_FILE_BYTES) {
            throw IOException("server file refused")
        }
        val parent = file.parentFile
        if (parent != null) parent.mkdirs()
        val staged = File(parent, ".${file.name}.uploading")
        try {
            staged.writeBytes(bytes)
            staged.setReadable(false, false)
            staged.setWritable(false, false)
            staged.setReadable(true, true)
            staged.setWritable(true, true)
            if (!staged.renameTo(file)) file.writeBytes(bytes)
        } finally {
            if (staged.exists()) staged.delete()
        }
    }

    /** Reads every allowlisted config/auth/key file currently present under the built-in server home. */
    fun readAllAllowed(): List<BackupServerFile> {
        val fixed = FIXED_SERVER_PATHS
        val keyFiles =
            File(rootDir, KEY_DIR)
                .walkTopDown()
                .maxDepth(KEY_TREE_DEPTH)
                .filter { it.isFile && it.name.endsWith(KEY_SUFFIX) }
                .mapNotNull { file -> safeRelative(file)?.takeIf { safeFile(it) != null } }
                .take(MAX_KEY_FILES)
                .toList()
        return (fixed + keyFiles).distinct().mapNotNull { path ->
            val bytes = try {
                read(path)
            } catch (_: IOException) {
                null
            }
            if (bytes != null) BackupServerFile(path, bytes) else null
        }
    }

    private fun safeRelative(file: File): String? =
        try {
            val root = rootDir.canonicalFile
            val canonical = file.canonicalFile
            if (canonical.path.startsWith(root.path + File.separator)) {
                canonical.relativeTo(root).invariantSeparatorsPath
            } else {
                null
            }
        } catch (_: IOException) {
            null
        }

    private fun safeFile(path: String): File? {
        if (!BackupServerFile.allowed(path)) return null
        return try {
            val root = rootDir.canonicalFile
            val canonical = File(root, path).canonicalFile
            if (canonical.path.startsWith(root.path + File.separator)) canonical else null
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    private companion object {
        const val KEY_DIR = ".secrets/opencode-plus"
        const val KEY_SUFFIX = ".key"
        const val KEY_TREE_DEPTH = 2
        const val MAX_KEY_FILES = 256
        const val MAX_SERVER_FILE_BYTES = 8L * 1024 * 1024

        val FIXED_SERVER_PATHS =
            listOf(
                ".oc-opencode2/config/opencode/opencode.json",
                ".oc-opencode2/config/opencode/opencode.jsonc",
                ".config/opencode/opencode.json",
                ".config/opencode/opencode.jsonc",
                ".oc-opencode2/data/opencode/auth.json",
                ".local/share/opencode/auth.json",
            )
    }
}

/** Bridge over the app's Flutter-format preferences store; suspend writes go to `commit(lanes.app)`. */
@OptIn(MigrationOnly::class)
internal class BackupPrefsStore(private val stores: PreviewStores) {
    fun readAll(): Map<String, String> {
        val reader = stores.prefs.migrationReader()
        return reader.keys("").mapNotNull { key ->
            reader.get(key)?.let { pref -> BackupPrefCodec.encodePref(pref)?.let { value -> key to value } }
        }.toMap()
    }

    fun read(key: String): String? =
        stores.prefs.migrationReader().get(key)?.let(BackupPrefCodec::encodePref)

    suspend fun write(key: String, value: String): Boolean {
        val existing = stores.prefs.migrationReader().get(key)
        var staged = false
        val result =
            stores.prefs.commit(stores.lanes.app) {
                staged = BackupPrefCodec.putPref(this, key, value, existing)
            }
        return result is Outcome.Ok && staged
    }

    suspend fun remove(key: String): Boolean =
        stores.prefs.commit(stores.lanes.app) { remove(key) } is Outcome.Ok
}

/** Bridge over the app's encrypted secrets store; every value written or read is registered with the Redactor. */
internal class BackupSecretsStore(
    private val stores: PreviewStores,
    private val redactor: Redactor,
) {
    suspend fun readAll(): Map<String, String> {
        val names = (stores.secrets.names("") as? Outcome.Ok)?.value.orEmpty().sorted()
        return names.mapNotNull { name ->
            val value = read(name)
            if (value != null) name to value else null
        }.toMap()
    }

    suspend fun write(key: String, value: String): Boolean {
        redactor.registerSecret(value)
        return stores.secrets.write(key, value) is Outcome.Ok
    }

    suspend fun read(key: String): String? {
        val result = stores.secrets.read(key)
        val value = (result as? Outcome.Ok)?.value
        if (value != null) redactor.registerSecret(value)
        return value
    }
}

/** Placeholder key-value store when `BackupRestoreSession.apply` is used for server files only. */
private class EmptyBackupKvStore : BackupKeyValueStore {
    override fun readAll(): Map<String, String> = emptyMap()

    override fun write(key: String, value: String): Unit = Unit
}

internal val EmptyServerKvStore: BackupKeyValueStore = EmptyBackupKvStore()
