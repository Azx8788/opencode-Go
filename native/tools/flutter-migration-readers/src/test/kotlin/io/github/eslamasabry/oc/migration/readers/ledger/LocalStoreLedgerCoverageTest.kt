package io.github.eslamasabry.oc.migration.readers.ledger

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Phase 1 §1.5: every local OpenCode Plus `oc.*` family (29 families) and every name the store scanner finds in the
 * local Flutter checkout that upstream's 396-row ledger did not cover has its own non-catch-all ledger row.
 *
 * Rows are allowed to be READ / DEFERRED / DROPPED / NOT_STORED honestly: DEFERRED names the phase that will read the
 * store and never claims a reader file exists before it does. When that phase lands a Native reader and flips a row to
 * READ, `every READ row points at a reader file that exists` (below) enforces the real repo-relative file path.
 */
class LocalStoreLedgerCoverageTest {
    private val repoRoot = File(System.getProperty("oc.repoRoot") ?: "../../..").canonicalFile
    private val ledger = StoreLedger.load(repoRoot)

    private val localFamilies = listOf(
        "oc.appFonts", "oc.appLaunchStatistics.v1", "oc.applicationTheme",
        "oc.channels.inbox", "oc.channels.manager.apiKey", "oc.channels.manager.config",
        "oc.channels.onebot11", "oc.channels.outbox", "oc.channels.qqOfficial",
        "oc.channels.session", "oc.channels.tasks", "oc.chatFont",
        "oc.claudeGateway.v1", "oc.compactionBackups.v1", "oc.hiddenProviderTemplates.v1",
        "oc.launchSession.v1", "oc.longTermMemory.present.v1", "oc.longTermMemory.v1",
        "oc.providerKeys.v1", "oc.providerRuntimeRefresh", "oc.requestLog.v1",
        "oc.taskTrace", "oc.telegramBot.chat", "oc.telegramBot.directory",
        "oc.telegramBot.enabled", "oc.telegramBot.offset", "oc.telegramBot.session",
        "oc.telegramBot.token", "oc.telegramBot.workspace",
    )

    /** 38 scanner names unmapped before Phase 1 on v4.1.3+69 (78fec8f6) plus 2 string-interpolated FSS secret keys. */
    private val localScannedAndSecureNames = listOf(
        ".InternalStorageProvider", "android.permission.SYSTEM_ALERT_WINDOW", "chat_fonts",
        "logs", "mobile.long-term-memory", "moe.shizuku.manager.permission.API_V23",
        "oc.appFonts", "oc.appLaunchStatistics.v1", "oc.applicationTheme",
        "oc.channels.inbox.", "oc.channels.manager.apiKey", "oc.channels.manager.config",
        "oc.channels.onebot11.", "oc.channels.onebot11.accessToken", "oc.channels.outbox",
        "oc.channels.qqOfficial.", "oc.channels.qqOfficial.clientSecret", "oc.channels.session.",
        "oc.channels.tasks", "oc.chatFont", "oc.claudeGateway.v1.",
        "oc.compactionBackups.v1.", "oc.hiddenProviderTemplates.v1", "oc.launchSession.v1",
        "oc.longTermMemory.present.v1", "oc.longTermMemory.v1", "oc.providerKeys.v1.",
        "oc.requestLog.v1", "oc.taskTrace.", "oc.telegramBot.chat.",
        "oc.telegramBot.directory.", "oc.telegramBot.enabled.", "oc.telegramBot.offset.",
        "oc.telegramBot.session.", "oc.telegramBot.token.", "oc.telegramBot.workspace.",
        "ocPlusClaudeBridge", "restored-chats", "rikka.shizuku.ShizukuProvider",
        "shizuku_settings",
    )

    @Test
    fun `B-MIGR-101 all 29 local families have their own ledger row`() {
        assertEquals(29, localFamilies.size)
        val missing = localFamilies.filter { ledger.rowsFor(it).isEmpty() }
        assertEquals(emptyList(), missing, "local families without a store-ledger row")
        val badStatus = localFamilies.flatMap { fam ->
            ledger.rowsFor(fam)
                .filter { it.status !in setOf(LedgerStatus.READ, LedgerStatus.DEFERRED, LedgerStatus.DROPPED, LedgerStatus.NOT_STORED) }
                .map { "${it.id}: ${it.status}" }
        }
        assertEquals(emptyList(), badStatus, "family rows must be READ, DEFERRED, DROPPED or NOT_STORED")
    }

    @Test
    fun `B-MIGR-101 every locally scanned and concatenated secure name is mapped`() {
        val missing = localScannedAndSecureNames.filter { ledger.rowsFor(it).isEmpty() }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun `B-MIGR-102 every READ row names an existing reader file`() {
        val readRows = ledger.rows.filter { it.status == LedgerStatus.READ }
        assertTrue(readRows.size > 100, "ledger not loaded ($repoRoot)")
        val missing = readRows
            .filter { !it.nativeReader.startsWith("same as ") && !File(repoRoot, it.nativeReader).isFile }
            .map { "${it.id} -> ${it.nativeReader}" }
        assertEquals(emptyList(), missing)
    }

    @Test
    fun `B-MIGR-101 real local Flutter checkout scan leaves zero unmapped names when flutterTree is given`() {
        val tree = System.getProperty("oc.flutterTree").orEmpty()
        assumeTrue(tree.isNotBlank(), "pass -PflutterTree=<legacy Flutter checkout> to run the live scan")
        val scanned = FlutterStoreScanner.scan(File(tree))
        assertEquals(emptyList(), ledger.unmapped(scanned.map { it.name }))
    }
}
