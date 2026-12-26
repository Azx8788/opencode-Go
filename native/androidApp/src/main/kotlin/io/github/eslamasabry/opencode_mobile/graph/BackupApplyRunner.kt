package io.github.eslamasabry.opencode_mobile.graph

import io.github.eslamasabry.oc.android.backup.BackupArchiveData
import io.github.eslamasabry.oc.android.backup.BackupKeyValueMerge
import io.github.eslamasabry.oc.android.backup.BackupRestoreReport
import io.github.eslamasabry.oc.android.backup.BackupRestoreSession
import io.github.eslamasabry.oc.android.backup.ConflictDecision
import io.github.eslamasabry.oc.android.backup.RestoreDecisions
import io.github.eslamasabry.oc.core.common.AppDispatchers
import io.github.eslamasabry.oc.core.common.Failure
import io.github.eslamasabry.oc.core.common.Outcome
import io.github.eslamasabry.oc.core.common.attempt
import io.github.eslamasabry.oc.core.common.ids.ProfileId
import io.github.eslamasabry.oc.engine.agents.claude.gateway.ClaudeGatewayStore
import io.github.eslamasabry.oc.engine.integrations.catalog.provideradv.ProviderKeyRingStore
import io.github.eslamasabry.oc.engine.settings.backup.BackupPortResult
import io.github.eslamasabry.oc.engine.settings.backup.BackupProblem
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreChoices
import io.github.eslamasabry.oc.engine.settings.backup.BackupRestoreReceipt
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Per-group write + read-back counts for one restore pass. */
internal data class KeyApplyStats(
    val applied: Int,
    val unchanged: Int,
    val keptLocal: Int,
    val skipped: Int,
    val failed: Int,
    val failedVerification: Int,
    /** Keys whose value after restore is the archived value (newly written or already equal locally). */
    val archiveKeys: Set<String>,
)

/**
 * Applies one preflighted v2 archive with per-key conflict decisions and true read-after-write verification on the
 * persistent stores (suspend store APIs only). Settings and credentials are decided separately,
 * legacy `oc.providerKeys.v1.*` values are converted via `ProviderKeyRingStore.importLegacy` instead of being written
 * back as plaintext prefs, legacy `oc.claudeGateway.v1.*` values populate Native binding metadata and local tokens,
 * and staging plus the cached preflight archive are deleted in `finally` on every path.
 */
internal class BackupApplyRunner(
    private val services: BackupHostServices,
    private val stores: PreviewStores,
    private val builtin: BuiltinServerBackupBridge,
    private val chats: BackupChatTransfer,
    private val slot: PendingBackupSlot,
    private val dispatchers: AppDispatchers,
) {
    private val prefStore = BackupPrefsStore(stores)
    private val secretsStore = BackupSecretsStore(stores, services.redactor)

    suspend fun run(choices: BackupRestoreChoices): BackupPortResult<BackupRestoreReceipt> {
        val pending = slot.current()
        val nameFailure = pending?.second?.let(BackupRestoreSession::nameProblem)
        return when {
            pending == null -> BackupPortResult.Cancelled
            nameFailure != null -> {
                slot.clear()
                BackupPortResult.Refused(AndroidBackupMapping.problemOf(nameFailure))
            }
            else -> applyFromFile(pending.first, choices)
        }
    }

    private suspend fun applyFromFile(
        file: File,
        choices: BackupRestoreChoices,
    ): BackupPortResult<BackupRestoreReceipt> {
        val staging = File(services.app.cacheDir, "apply-staging-${services.clock.now().toEpochMilliseconds()}")
        try {
            val parsed = withContext(dispatchers.io) { readBackupArchive(file, staging) }
            return when (parsed) {
                is BackupPortResult.Ok -> applyParsed(parsed.value, choices)
                is BackupPortResult.Refused -> BackupPortResult.Refused(parsed.problem)
                BackupPortResult.Cancelled -> BackupPortResult.Cancelled
            }
        } finally {
            withContext(NonCancellable + dispatchers.io) { staging.deleteRecursively() }
            slot.clear()
        }
    }

    private suspend fun applyParsed(
        archive: BackupArchiveData,
        choices: BackupRestoreChoices,
    ): BackupPortResult<BackupRestoreReceipt> {
        val decisions = AndroidBackupMapping.restoreDecisions(choices)
        val plainSettings = LegacyBackupMapping.normalSettings(archive.settings)
        val settings =
            applyKeyMap(
                prefStore.readAll(),
                plainSettings,
                decisions.settings,
                { k, v -> prefStore.write(k, v) },
                { k -> prefStore.read(k) },
            )
        val secrets =
            applyKeyMap(
                secretsStore.readAll(),
                archive.secrets,
                decisions.secrets,
                { k, v -> secretsStore.write(k, v) },
                { k -> secretsStore.read(k) },
            )
        val serverReport = withContext(dispatchers.io) { applyServerFiles(archive, decisions) }
        val legacyKeys = migrateLegacyKeys(archive)
        migrateLegacyGateways(plainSettings, settings.archiveKeys)
        val chatSummary = chats.importChatsOrShelf(archive.chats, archive, services.clock.now().toString())
        val baseReport =
            BackupRestoreReport(
                appliedSettings = settings.applied,
                appliedSecrets = secrets.applied,
                unchangedSettings = settings.unchanged,
                unchangedSecrets = secrets.unchanged,
                keptLocalSettings = settings.keptLocal,
                keptLocalSecrets = secrets.keptLocal,
                skippedSettings = settings.skipped + archive.skippedSettings,
                skippedSecrets = secrets.skipped,
                failedVerification =
                    settings.failedVerification + secrets.failedVerification + serverReport.failedVerification,
                failed = settings.failed + secrets.failed + serverReport.failed + if (chatSummary.shelfFailed) 1 else 0,
                serverFilesApplied = serverReport.serverFilesApplied,
                serverProviderConflicts = serverReport.serverProviderConflicts,
                serverConflictsKept = serverReport.serverConflictsKept,
                damagedChats = archive.damagedChats,
            )
        if (builtin.serverTarget() != null && archive.serverFiles.isNotEmpty()) builtin.restartOwnedIfManaged()
        return BackupPortResult.Ok(AndroidBackupMapping.receiptOf(baseReport, chatSummary.shelfChats, legacyKeys))
    }

    private fun applyServerFiles(archive: BackupArchiveData, decisions: RestoreDecisions): BackupRestoreReport {
        val onlyServer =
            archive.copy(settings = emptyMap(), secrets = emptyMap(), skippedSettings = 0, chats = emptyList())
        return BackupRestoreSession.apply(
            onlyServer,
            EmptyServerKvStore,
            EmptyServerKvStore,
            decisions,
            builtin.serverTarget(),
        )
    }

    private suspend fun applyKeyMap(
        current: Map<String, String>,
        incoming: Map<String, String>,
        decisions: Map<String, ConflictDecision>,
        writer: suspend (String, String) -> Boolean,
        reader: suspend (String) -> String?,
    ): KeyApplyStats {
        val merge = BackupKeyValueMerge.merge(current, incoming, decisions)
        var applied = 0
        var failed = 0
        var failedVerification = 0
        for ((key, value) in merge.write) {
            val writeAttempt = attempt({ Failure.StorageRefused() }) { writer(key, value) }
            val wrote = (writeAttempt as? Outcome.Ok)?.value == true
            val readBack = attempt({ Failure.StorageRefused() }) { reader(key) }
            val actual = (readBack as? Outcome.Ok)?.value
            when {
                !wrote -> failed++
                actual != value -> failedVerification++
                else -> applied++
            }
        }
        val archiveKeys = merge.write.keys + incoming.keys.filter { current[it] == incoming[it] }
        return KeyApplyStats(
            applied,
            merge.unchanged,
            merge.keptLocal,
            merge.skipped,
            failed,
            failedVerification,
            archiveKeys,
        )
    }

    private suspend fun migrateLegacyKeys(archive: BackupArchiveData): Int {
        val knownIds = stores.profiles.profiles.value.map { it.id.raw }
        val targets = LegacyBackupMapping.legacyKeyRingTargets(archive.settings, knownIds)
        if (targets.isEmpty()) return 0
        val serverTarget = builtin.serverTarget()
        var migrated = 0
        for ((profileId, providerId, raw) in targets) {
            val lane = stores.lanes.forProfile(ProfileId(profileId))
            val ring =
                ProviderKeyRingStore(
                    prefs = KvProviderPrefs(stores.prefs, lane),
                    secrets = StoreProviderSecrets(stores),
                    clock = services.clock,
                    newId = { UUID.randomUUID().toString().replace("-", "") },
                    registerSecret = services.redactor::registerSecret,
                )
            val result =
                ring.importLegacy(profileId, providerId, raw) { path ->
                    val rel = if (path.startsWith("/root/")) path.removePrefix("/root/") else path
                    val fromArchive = archive.serverFiles.firstOrNull { it.path == rel }?.bytes
                    fromArchive?.toString(Charsets.UTF_8) ?: readLocalServerFile(serverTarget, rel)
                }
            if (result is Outcome.Ok) {
                migrated += result.value.imported.size
                val localKey = LegacyBackupMapping.LEGACY_KEY_RING_PREFIX + "$profileId.$providerId"
                if (prefStore.read(localKey) != null) prefStore.remove(localKey)
            }
        }
        return migrated
    }

    private suspend fun migrateLegacyGateways(settings: Map<String, String>, archiveKeys: Set<String>) {
        val knownIds = stores.profiles.profiles.value.map { it.id.raw }
        val gatewayEntries =
            settings.entries.filter { (key, _) ->
                key.startsWith(LegacyBackupMapping.LEGACY_GATEWAY_PREFIX) && key in archiveKeys
            }
        for ((key, raw) in gatewayEntries) {
            val suffix = key.removePrefix(LegacyBackupMapping.LEGACY_GATEWAY_PREFIX)
            val parts = LegacyBackupMapping.splitLegacySuffix(suffix, knownIds) ?: continue
            val (profileId, providerId) = parts
            val store =
                ClaudeGatewayStore(
                    prefs = KvAgentPrefs(stores.prefs, stores.lanes.forProfile(ProfileId(profileId))),
                    secrets = StoreSecrets(stores),
                    newToken = {
                        UUID.randomUUID().toString().replace("-", "") +
                            UUID.randomUUID().toString().replace("-", "")
                    },
                    registerSecret = services.redactor::registerSecret,
                )
            val binding = LegacyBackupMapping.gatewayBinding(providerId, raw)
            if (binding != null) {
                if (store.binding(profileId, providerId) == null) {
                    store.saveBinding(profileId, providerId, binding)
                }
                store.gatewayToken(profileId)
            }
        }
    }

    private fun readLocalServerFile(target: AndroidServerFileTarget?, rel: String): String? {
        if (target == null) return null
        return try {
            target.read(rel)?.toString(Charsets.UTF_8)
        } catch (_: IOException) {
            null
        }
    }
}
