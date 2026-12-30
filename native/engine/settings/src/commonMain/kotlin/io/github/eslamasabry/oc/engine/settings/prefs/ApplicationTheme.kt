package io.github.eslamasabry.oc.engine.settings.prefs

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Phase 3.3: the visual owner (`oc.applicationTheme` mode: `appearance` or `applicationTheme`). */
public enum class ApplicationVisualMode(override val wire: String) : WireNamed {
    Appearance("appearance"),
    ApplicationTheme("applicationTheme"),
}

/** Phase 3.3: the two complete application themes. */
public enum class ApplicationThemeChoice(override val wire: String) : WireNamed {
    Claude("claude"),
    Lucent("lucent"),
}

/** Phase 3.3: the application theme's brightness, independent of Appearance. */
public enum class ApplicationThemeBrightness(override val wire: String) : WireNamed {
    System("system"),
    Light("light"),
    Dark("dark"),
}

/**
 * The stored `oc.applicationTheme` record (legacy Flutter `ApplicationThemeSettings.encode`). A record is atomic:
 * an unknown or missing field, a non-boolean haptics, malformed JSON or more than 4096 characters reads as the
 * defaults. Defaults match the Flutter app: Appearance mode, Claude, light, normal text, calm motion, haptics on.
 */
public data class ApplicationThemeSettings(
    val mode: ApplicationVisualMode = ApplicationVisualMode.Appearance,
    val theme: ApplicationThemeChoice = ApplicationThemeChoice.Claude,
    val brightness: ApplicationThemeBrightness = ApplicationThemeBrightness.Light,
    val textSize: TextSize = TextSize.Normal,
    val motion: MotionLevel = MotionLevel.Calm,
    val haptics: Boolean = true,
) {
    public val enabled: Boolean get() = mode == ApplicationVisualMode.ApplicationTheme

    public fun encode(): String =
        buildJsonObject {
            put("mode", mode.wire)
            put("theme", theme.wire)
            put("brightness", brightness.wire)
            put("textSize", textSize.wire)
            put("motion", motion.wire)
            put("haptics", haptics)
        }.toString()

    public companion object {
        public const val KEY: String = "oc.applicationTheme"
        public const val MAX_CHARS: Int = 4096
        public val Defaults: ApplicationThemeSettings = ApplicationThemeSettings()

        public fun decode(raw: String?): ApplicationThemeSettings {
            if (raw == null || raw.length > MAX_CHARS) return Defaults
            val data =
                try {
                    Json.parseToJsonElement(raw) as? JsonObject
                } catch (_: IllegalArgumentException) {
                    null
                } ?: return Defaults
            fun string(key: String): String? = (data[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
            val mode = ApplicationVisualMode.entries.firstOrNull { it.wire == string("mode") } ?: return Defaults
            val theme = ApplicationThemeChoice.entries.firstOrNull { it.wire == string("theme") } ?: return Defaults
            val brightness =
                ApplicationThemeBrightness.entries.firstOrNull { it.wire == string("brightness") } ?: return Defaults
            val textSize = TextSize.entries.firstOrNull { it.wire == string("textSize") } ?: return Defaults
            val motion = MotionLevel.entries.firstOrNull { it.wire == string("motion") } ?: return Defaults
            val haptics = (data["haptics"] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: return Defaults
            return ApplicationThemeSettings(mode, theme, brightness, textSize, motion, haptics)
        }
    }
}
