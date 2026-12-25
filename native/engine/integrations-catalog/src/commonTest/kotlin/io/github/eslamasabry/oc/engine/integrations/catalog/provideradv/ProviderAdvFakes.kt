package io.github.eslamasabry.oc.engine.integrations.catalog.provideradv

import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import kotlin.time.Clock
import kotlin.time.Instant

/** In-memory [ProviderPrefs] fake with optional commit failure injection. */
class FakeProviderPrefs : ProviderPrefs {
    val strings: MutableMap<String, String> = mutableMapOf()
    val lists: MutableMap<String, List<String>> = mutableMapOf()
    var failCommit: Boolean = false
    var commits: Int = 0

    override fun string(key: String): String? = strings[key]

    override fun stringList(key: String): List<String>? = lists[key]

    override fun keys(prefix: String): Set<String> =
        (strings.keys + lists.keys).filter { it.startsWith(prefix) }.toSet()

    override suspend fun commit(edit: ProviderPrefsEdit.() -> Unit): Outcome<Unit> {
        if (failCommit) return Outcome.Failed(Failure.StorageRefused())
        val putStrings = mutableMapOf<String, String>()
        val putLists = mutableMapOf<String, List<String>>()
        val removed = mutableSetOf<String>()
        val target =
            object : ProviderPrefsEdit {
                override fun putString(key: String, value: String) {
                    putStrings[key] = value
                    removed.remove(key)
                }

                override fun putStringList(key: String, value: List<String>) {
                    putLists[key] = value
                    removed.remove(key)
                }

                override fun remove(key: String) {
                    removed += key
                }
            }
        target.edit()
        for (key in removed) {
            strings.remove(key)
            lists.remove(key)
        }
        for ((key, value) in putStrings) {
            lists.remove(key)
            strings[key] = value
        }
        for ((key, value) in putLists) {
            strings.remove(key)
            lists[key] = value
        }
        commits++
        return Outcome.Ok(Unit)
    }
}

/** In-memory [ProviderSecrets] fake with write-failure injection. */
class FakeProviderSecrets : ProviderSecrets {
    val values: MutableMap<String, String> = mutableMapOf()
    val writes: MutableList<String> = mutableListOf()
    val deletes: MutableList<String> = mutableListOf()
    var failWriteOn: String? = null
    var failDelete: Boolean = false

    override suspend fun read(name: String): Outcome<String?> = Outcome.Ok(values[name])

    override suspend fun write(name: String, value: String): Outcome<Unit> {
        if (name == failWriteOn) return Outcome.Failed(Failure.StorageRefused())
        writes += name
        values[name] = value
        return Outcome.Ok(Unit)
    }

    override suspend fun delete(name: String): Outcome<Unit> {
        if (failDelete) return Outcome.Failed(Failure.StorageRefused())
        deletes += name
        values.remove(name)
        return Outcome.Ok(Unit)
    }

    override suspend fun names(prefix: String): Outcome<Set<String>> =
        Outcome.Ok(values.keys.filter { it.startsWith(prefix) }.toSet())
}

/** Recording fake HTTP transport. */
class FakeTransport(
    var respond: suspend (ProviderHttpRequest) -> ProviderHttpResponse = { ProviderHttpResponse(200, "{}") },
) : ProviderHttpTransport {
    val requests: MutableList<ProviderHttpRequest> = mutableListOf()

    override suspend fun execute(request: ProviderHttpRequest): ProviderHttpResponse {
        requests += request
        return respond(request)
    }
}

/** Deterministic clock for timestamp assertions. */
class FakeClock(var ms: Long = 1_700_000_000_000L) : Clock {
    override fun now(): Instant = Instant.fromEpochMilliseconds(ms)
}
