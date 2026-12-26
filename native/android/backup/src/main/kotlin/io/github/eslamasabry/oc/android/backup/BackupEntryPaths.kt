package io.github.eslamasabry.oc.android.backup

/** Path safety for archive entries and conversation file names (ported from legacy backup/restore code). */
public object BackupEntryPaths {
    private const val UNIX_MODE_SHIFT = 16
    private const val UNIX_TYPE_MASK = 0xF000
    private const val UNIX_REGULAR = 0x8000
    private const val UNIX_DIRECTORY = 0x4000
    private const val MAX_ENTRY_NAME_LENGTH = 512
    private const val SPACE_CODE = 0x20
    private const val DELETE_CODE = 0x7f
    private const val MAX_TITLE_LENGTH = 40
    private const val DEFAULT_LABEL_LIMIT = 120
    private val LABEL = Regex("[^A-Za-z0-9._-]+")
    private val DASHES = Regex("-{2,}")
    private val EDGE_DOTS = Regex("^[.-]+|[.-]+$")
    private val TITLE_BAD = Regex("[/\\\\:*?\"<>|\\s]+")
    private val ID_BAD = Regex("[^a-zA-Z0-9._-]+")
    private val DRIVE_PREFIX = Regex("^[A-Za-z]:")

    /** True when [name] is a safe relative zip entry using `/` only, with no traversal or special files. */
    public fun safeEntry(name: String): Boolean =
        name.isNotEmpty() && name.length <= MAX_ENTRY_NAME_LENGTH &&
            !name.startsWith('/') && !name.contains('\\') &&
            !hasControlChar(name) && !hasDriveLetter(name) &&
            name.split('/').all(::safeSegment)

    private fun hasControlChar(name: String): Boolean =
        name.any { it.code < SPACE_CODE || it.code == DELETE_CODE || it.isISOControl() }

    private fun hasDriveLetter(name: String): Boolean =
        name.contains(':') && name.take(2).matches(DRIVE_PREFIX)

    private fun safeSegment(segment: String): Boolean =
        segment.isNotEmpty() && segment != "." && segment != ".." && !hasControlChar(segment)

    /** True when [entryName] with ZIP central-directory [externalAttributes] is not a symlink or special file. */
    public fun safeUnixMode(entryName: String, externalAttributes: Long): Boolean {
        val unixMode = (externalAttributes ushr UNIX_MODE_SHIFT).toInt() and UNIX_TYPE_MASK
        if (unixMode == 0) return true // No Unix mode recorded (e.g. FAT); content is read as plain bytes only.
        val isDirectory = entryName.endsWith("/")
        return unixMode == UNIX_REGULAR || (isDirectory && unixMode == UNIX_DIRECTORY)
    }

    /** Canonical collision key for an already-validated entry name (merges repeated slashes and `.` segments). */
    public fun canonical(name: String): String =
        name.split('/').filter { it.isNotEmpty() && it != "." }.joinToString("/").lowercase()

    /** Converts a conversation title and server id into one safe file-name label (legacy `chatFileLabel`). */
    public fun chatFileLabel(title: String?, id: String): String {
        val cleaned = title.orEmpty().replace(TITLE_BAD, "-").replace(DASHES, "-").trim('-')
        val short = cleaned.take(MAX_TITLE_LENGTH)
        val safeId = id.replace(ID_BAD, "-")
        return plainFileLabel(if (short.isEmpty()) safeId else "$short-$safeId")
    }

    /** Filters [value] into one path segment: letters, digits, `.`, `_`, `-`, never empty or `.`/`..`. */
    public fun plainFileLabel(value: String, limit: Int = DEFAULT_LABEL_LIMIT): String {
        val filtered = value.replace(LABEL, "-").replace(DASHES, "-").replace(EDGE_DOTS, "")
        val capped = filtered.take(limit).replace(EDGE_DOTS, "")
        return capped.ifEmpty { "chat" }
    }
}
