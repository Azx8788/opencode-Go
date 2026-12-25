package oc.buildlogic

internal object Namespaces {
    const val ROOT = "io.github.eslamasabry.oc"

    /** The app's namespace keeps the Flutter-era package so OS-visible FQCNs survive (ADR §5.2, §9.9). */
    const val APP = "io.github.eslamasabry.opencode_mobile"

    /** Owner decision (handoff brief): the shipped package is com.azx8788.opencode.go (arm64-v8a only). */
    const val GO_APPLICATION_ID = "com.azx8788.opencode.go"

    /** Side-by-side preview/benchmark package (own data, never the public release). */
    const val GO_PREVIEW_APPLICATION_ID = "com.azx8788.opencode.go.preview"

    const val PREVIEW_APPLICATION_ID = GO_PREVIEW_APPLICATION_ID

    /** ":ui:kit-chat" → "io.github.eslamasabry.oc.ui.kitchat". Hyphens drop out: a namespace is a Java package. */
    fun of(path: String): String =
        when (path) {
            ":androidApp" -> APP
            ":desktopApp" -> "$ROOT.desktop"
            else -> ROOT + "." + path.removePrefix(":").split(':').joinToString(".") { it.replace("-", "") }
        }
}
