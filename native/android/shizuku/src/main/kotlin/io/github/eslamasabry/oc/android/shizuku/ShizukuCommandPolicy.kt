package io.github.eslamasabry.oc.android.shizuku

/** Risk is classification, not a shell sandbox. Unverified commands still ask. */
internal object ShizukuCommandPolicy {
    enum class Risk { GREEN, BLUE, YELLOW, RED }

    data class Decision(val risk: Risk, val kind: String, val readOnly: Boolean = false)
    data class Admission(val automatic: Boolean, val allowDelaySeconds: Int)

    const val DIAGNOSTIC = "id; getprop ro.build.version.release"
    private val destructiveWords = Regex("\\b(reboot|shutdown|halt|wipe|mkfs|dd)\\b")
    private val deleteWords =
        Regex("\\b(rm|rmdir|shred|unlink|force-stop|disable|disable-user|uninstall|suspend|clear)\\b")
    private val privilegeWords =
        Regex("\\b(su|mount|umount|setenforce|chmod|chown|restorecon|magisk|setprop)\\b")
    private val serviceWords = setOf("start", "startservice", "broadcast")
    private val installWords = setOf("install", "install-existing", "enable", "enable-user")
    private val cmdPackageWords = setOf("install-existing", "set-enabled-setting", "set-harmful-app-warning")
    private val namespace = setOf("system", "secure", "global")

    private const val RED_DELAY_SECONDS = 3
    private const val SETTINGS_PUT_ARGS = 4
    private const val SETTINGS_DELETE_ARGS = 3
    private const val APPOPS_SET_ARGS = 4
    private const val SLEEP_MAX_SECONDS = 120

    fun admission(decision: Decision, directReadOnly: Boolean, advanced: Boolean, delaySeconds: Int): Admission =
        Admission(
            automatic = (directReadOnly && decision.readOnly) || (advanced && decision.risk != Risk.RED),
            allowDelaySeconds = if (advanced && decision.risk == Risk.RED) RED_DELAY_SECONDS else delaySeconds,
        )

    fun inspect(command: String): Decision {
        val normalized = command.trim()
        val red = destructiveKind(normalized.lowercase())
        val words = if (red == null) simpleWords(normalized) else null
        return when {
            ShizukuCommandReadPolicy.isSafeReadOnly(normalized) -> Decision(Risk.GREEN, "read_only", readOnly = true)
            red != null -> Decision(Risk.RED, red)
            words == null -> Decision(Risk.RED, "unverified_shell")
            sensitiveRead(words) -> Decision(Risk.RED, "sensitive_read")
            isWrite(words) -> Decision(Risk.YELLOW, "write_or_configuration")
            isLowImpact(words) -> Decision(Risk.BLUE, "low_impact")
            else -> Decision(Risk.RED, "unverified_shell")
        }
    }

    fun isSafeReadOnly(command: String): Boolean = ShizukuCommandReadPolicy.isSafeReadOnly(command)

    /** The red kinds matched on whole words; null when nothing destructive is named. */
    private fun destructiveKind(lower: String): String? =
        when {
            destructiveWords.containsMatchIn(lower) -> "catastrophic_destructive_or_privilege"
            deleteWords.containsMatchIn(lower) -> "delete_stop_or_remove"
            privilegeWords.containsMatchIn(lower) -> "privilege_escalation_or_system"
            else -> null
        }

    private fun simpleWords(command: String): List<String>? = ShizukuCommandReadPolicy.simpleWords(command)

    private fun sensitiveRead(words: List<String>): Boolean = ShizukuCommandReadPolicy.sensitiveRead(words)

    private fun isWrite(words: List<String>): Boolean {
        val args = words.drop(1)
        return when (words[0]) {
            "settings" -> settingsWrite(args)
            "appops" -> appopsWrite(args)
            "am" -> args.isNotEmpty() && args[0] in serviceWords
            "pm" -> args.isNotEmpty() && args[0] in installWords
            "cmd" -> args.size >= 2 && args[0] == "package" && args[1] in cmdPackageWords
            else -> false
        }
    }

    private fun settingsWrite(args: List<String>): Boolean =
        (args.size == SETTINGS_PUT_ARGS && args[0] == "put" && args[1] in namespace) ||
            (args.size == SETTINGS_DELETE_ARGS && args[0] == "delete" && args[1] in namespace)

    private fun appopsWrite(args: List<String>): Boolean =
        (args.size == APPOPS_SET_ARGS && args[0] == "set") ||
            (args.size in ShizukuCommandReadPolicy.APPOPS_GET_MIN..ShizukuCommandReadPolicy.APPOPS_GET_MAX &&
                args[0] == "reset")

    private fun isLowImpact(words: List<String>): Boolean {
        val args = words.drop(1)
        return when (words[0]) {
            "sleep" -> args.size == 1 && args[0].toLongOrNull()?.let { it in 0..SLEEP_MAX_SECONDS } == true
            "echo" -> true
            "true", "false" -> args.isEmpty()
            else -> false
        }
    }
}

/** The exact read-only grammar every green decision is judged against. */
internal object ShizukuCommandReadPolicy {
    const val APPOPS_GET_MIN = 2
    const val APPOPS_GET_MAX = 3

    private val safeWord = Regex("[A-Za-z0-9_./:=,@%+~-]+")
    private val propertyName = Regex("[A-Za-z0-9_.-]+")
    private val packageLists = setOf("packages", "permissions", "libraries", "features", "users", "instrumentation")
    private val sensitivePaths = Regex(
        "(?i)(^|/)(data|metadata|expand)(/|$)|" +
            "(^|/)proc/(self|[0-9]+)/(environ|cmdline|mem|maps|fd)(/|$)|" +
            "(^|/)(\\.env|\\.ssh|id_rsa|id_ed25519|credentials?)(/|$)|" +
            "(^|[./_-])(secret|token|password|api[_-]?key)([./_-]|$)|" +
            "^ro\\.(serialno|boot\\.)|^persist\\.",
    )

    private const val SETTINGS_GET_ARGS = 3
    private const val PACKAGE_LIST_ARGS_MAX = 5
    private const val COMMAND_LIMIT_CHARS = 16 * 1024

    /**
     * Direct reads are exact query forms, not matches for a word like `cat`
     * somewhere in a script. Arbitrary scripts and service-specific subcommands
     * remain available via explicit red confirmation (also in advanced mode).
     */
    fun isSafeReadOnly(command: String): Boolean {
        val normalized = command.trim()
        val words = when {
            normalized == ShizukuCommandPolicy.DIAGNOSTIC -> return true // exactly these two fixed reads
            else -> simpleWords(normalized)
        }
        return words != null && readRule(words[0], words.drop(1), words)
    }

    internal fun sensitiveRead(words: List<String>): Boolean {
        if (words.firstOrNull() == "settings" && words.getOrNull(1) == "get" && words.getOrNull(2) == "secure") {
            return true
        }
        return words.drop(1).any { sensitivePaths.containsMatchIn(it) }
    }

    internal fun simpleWords(command: String): List<String>? {
        // Splitting only ASCII spaces/tabs means a newline/control character,
        // expansion, glob, quote, redirect or operator fails safeWord validation.
        if (command.isEmpty() || command.length > COMMAND_LIMIT_CHARS) return null
        val words = command.split(Regex("[ \\t]+"))
        return words.takeIf { it.isNotEmpty() && it.all(safeWord::matches) }
    }

    private fun readRule(word: String, args: List<String>, words: List<String>): Boolean = when (word) {
        "id", "whoami", "uname", "date", "uptime", "free", "df", "ps", "top", "mount" -> args.isEmpty()
        "getprop" -> propRead(args)
        "ls" -> argsRead(args, words)
        "cat", "head", "tail", "du", "stat", "wc" -> args.isNotEmpty() && argsRead(args, words)
        else -> specializedRead(word, args, words)
    }

    private fun specializedRead(word: String, args: List<String>, words: List<String>): Boolean = when (word) {
        "grep" -> args.size >= 2 && argsRead(args, words)
        // e.g. `dumpsys battery set level 1` can mutate service state.
        "dumpsys" -> args.size == 1 && (args[0] == "-l" || args[0].matches(propertyName))
        "settings" -> settingsRead(args, words)
        "appops" ->
            args.size in APPOPS_GET_MIN..APPOPS_GET_MAX && args[0] == "get" && args.drop(1).all(::readArgument)
        "pm" -> packageQuery(args)
        "cmd" -> args.firstOrNull() == "package" && packageQuery(args.drop(1))
        else -> false
    }

    private fun propRead(args: List<String>): Boolean =
        args.size <= 1 && args.all { it.matches(propertyName) } && args.none { sensitivePaths.containsMatchIn(it) }

    private fun argsRead(args: List<String>, words: List<String>): Boolean =
        args.all(::readArgument) && !sensitiveRead(words)

    private fun settingsRead(args: List<String>, words: List<String>): Boolean =
        args.size == SETTINGS_GET_ARGS && args[0] == "get" && args[1] in setOf("system", "global") &&
            readArgument(args[2]) && !sensitiveRead(words)

    private fun packageQuery(args: List<String>): Boolean = when (args.firstOrNull()) {
        "list" -> args.size in APPOPS_GET_MIN..PACKAGE_LIST_ARGS_MAX && args[1] in packageLists &&
            args.drop(2).all(::readArgument)
        "path", "dump" -> args.size == 2 && !args[1].startsWith("-") && readArgument(args[1])
        else -> false
    }

    private fun readArgument(value: String): Boolean =
        safeWord.matches(value) && !value.startsWith("--") && !value.startsWith("-exec")
}
