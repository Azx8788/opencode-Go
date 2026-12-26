package io.github.eslamasabry.oc.engine.settings.backup

/** One conversation on the in-app read-only shelf; never represented as a live server session. */
public data class BackupShelfItem(
    public val id: String,
    public val title: String?,
    public val updatedEpochMillis: Long?,
    public val messageCount: Int,
)

/** One readable text bubble of a read-only shelf conversation ([role] is user/assistant/system/tool/other). */
public data class BackupShelfMessage(
    public val role: String,
    public val text: String,
)

/**
 * Read access to conversations kept on the app's read-only shelf after a v2 restore (stored under
 * `filesDir/restored-v2` by the Android bridge; never writes to an OpenCode server database).
 */
public interface BackupShelfPort {
    /** Lists unique read-only conversations, newest activity first. */
    public suspend fun items(): List<BackupShelfItem>

    /** Reads the text messages of one shelf conversation by [chatId]; empty when the chat is no longer on the shelf. */
    public suspend fun messages(chatId: String): List<BackupShelfMessage>
}
