package io.github.eslamasabry.oc.ui.design.color

/** Phase 3.3: the two complete application themes ported from the Flutter app (Lucent and Claude). */
public enum class AppTheme { Claude, Lucent }

/** Phase 3.3: the application theme's own brightness choice (independent of Appearance). */
public enum class AppThemeBrightness { System, Light, Dark }

/** The colour roles of the application themes, converted from the legacy Flutter palettes to Native tokens. */
public object AppThemes {
    public fun roles(theme: AppTheme, dark: Boolean): Roles =
        when (theme) {
            AppTheme.Claude -> if (dark) claudeDark else claudeLight
            AppTheme.Lucent -> if (dark) lucentDark else lucentLight
        }

    /** Claude light: warm paper, ink text, quiet warm surfaces. */
    public val claudeLight: Roles =
        Roles(
            dark = false,
            ground = argb(Palette.CLAUDE_LIGHT_GROUND),
            surface1 = argb(Palette.CLAUDE_LIGHT_SURFACE1),
            surface2 = argb(Palette.CLAUDE_LIGHT_SURFACE2),
            surface3 = argb(Palette.CLAUDE_LIGHT_SURFACE3),
            hairline = argb(Palette.CLAUDE_LIGHT_HAIRLINE),
            text1 = argb(Palette.CLAUDE_LIGHT_TEXT1),
            text2 = argb(Palette.CLAUDE_LIGHT_TEXT2),
            text3 = argb(Palette.CLAUDE_LIGHT_TEXT3),
            accent = argb(Palette.CLAUDE_LIGHT_ACCENT),
            onAccent = argb(Palette.CLAUDE_LIGHT_ON_ACCENT),
            partner = argb(Palette.CLAUDE_LIGHT_PARTNER),
            onPartner = argb(Palette.CLAUDE_LIGHT_ON_PARTNER),
            attention = argb(Palette.CLAUDE_LIGHT_ATTENTION),
            attentionFill = argb(Palette.CLAUDE_LIGHT_ATTENTION_FILL),
            onAttentionFill = argb(Palette.CLAUDE_LIGHT_ON_ATTENTION_FILL),
            attentionSurface = argb(Palette.CLAUDE_LIGHT_ATTENTION_SURFACE),
            attentionLine = argb(Palette.CLAUDE_LIGHT_ATTENTION_LINE),
            success = argb(Palette.CLAUDE_LIGHT_SUCCESS),
            scrim = argb(Palette.CLAUDE_LIGHT_SCRIM),
            codeKeyword = argb(Palette.CLAUDE_LIGHT_CODE_KEYWORD),
            codeString = argb(Palette.CLAUDE_LIGHT_CODE_STRING),
            codeType = argb(Palette.CLAUDE_LIGHT_CODE_TYPE),
            elevationShadow = argb(Palette.CLAUDE_LIGHT_ELEVATION_SHADOW),
        )

    /** Claude dark: the warm charcoal companion with the same hierarchy. */
    public val claudeDark: Roles =
        Roles(
            dark = true,
            ground = argb(Palette.CLAUDE_DARK_GROUND),
            surface1 = argb(Palette.CLAUDE_DARK_SURFACE1),
            surface2 = argb(Palette.CLAUDE_DARK_SURFACE2),
            surface3 = argb(Palette.CLAUDE_DARK_SURFACE3),
            hairline = argb(Palette.CLAUDE_DARK_HAIRLINE),
            text1 = argb(Palette.CLAUDE_DARK_TEXT1),
            text2 = argb(Palette.CLAUDE_DARK_TEXT2),
            text3 = argb(Palette.CLAUDE_DARK_TEXT3),
            accent = argb(Palette.CLAUDE_DARK_ACCENT),
            onAccent = argb(Palette.CLAUDE_DARK_ON_ACCENT),
            partner = argb(Palette.CLAUDE_DARK_PARTNER),
            onPartner = argb(Palette.CLAUDE_DARK_ON_PARTNER),
            attention = argb(Palette.CLAUDE_DARK_ATTENTION),
            attentionFill = argb(Palette.CLAUDE_DARK_ATTENTION_FILL),
            onAttentionFill = argb(Palette.CLAUDE_DARK_ON_ATTENTION_FILL),
            attentionSurface = argb(Palette.CLAUDE_DARK_ATTENTION_SURFACE),
            attentionLine = argb(Palette.CLAUDE_DARK_ATTENTION_LINE),
            success = argb(Palette.CLAUDE_DARK_SUCCESS),
            scrim = argb(Palette.CLAUDE_DARK_SCRIM),
            codeKeyword = argb(Palette.CLAUDE_DARK_CODE_KEYWORD),
            codeString = argb(Palette.CLAUDE_DARK_CODE_STRING),
            codeType = argb(Palette.CLAUDE_DARK_CODE_TYPE),
            elevationShadow = argb(Palette.CLAUDE_DARK_ELEVATION_SHADOW),
        )

    /** Lucent light: cool light, graphite and one signal for a successful outcome. */
    public val lucentLight: Roles =
        Roles(
            dark = false,
            ground = argb(Palette.LUCENT_LIGHT_GROUND),
            surface1 = argb(Palette.LUCENT_LIGHT_SURFACE1),
            surface2 = argb(Palette.LUCENT_LIGHT_SURFACE2),
            surface3 = argb(Palette.LUCENT_LIGHT_SURFACE3),
            hairline = argb(Palette.LUCENT_LIGHT_HAIRLINE),
            text1 = argb(Palette.LUCENT_LIGHT_TEXT1),
            text2 = argb(Palette.LUCENT_LIGHT_TEXT2),
            text3 = argb(Palette.LUCENT_LIGHT_TEXT3),
            accent = argb(Palette.LUCENT_LIGHT_ACCENT),
            onAccent = argb(Palette.LUCENT_LIGHT_ON_ACCENT),
            partner = argb(Palette.LUCENT_LIGHT_PARTNER),
            onPartner = argb(Palette.LUCENT_LIGHT_ON_PARTNER),
            attention = argb(Palette.LUCENT_LIGHT_ATTENTION),
            attentionFill = argb(Palette.LUCENT_LIGHT_ATTENTION_FILL),
            onAttentionFill = argb(Palette.LUCENT_LIGHT_ON_ATTENTION_FILL),
            attentionSurface = argb(Palette.LUCENT_LIGHT_ATTENTION_SURFACE),
            attentionLine = argb(Palette.LUCENT_LIGHT_ATTENTION_LINE),
            success = argb(Palette.LUCENT_LIGHT_SUCCESS),
            scrim = argb(Palette.LUCENT_LIGHT_SCRIM),
            codeKeyword = argb(Palette.LUCENT_LIGHT_CODE_KEYWORD),
            codeString = argb(Palette.LUCENT_LIGHT_CODE_STRING),
            codeType = argb(Palette.LUCENT_LIGHT_CODE_TYPE),
            elevationShadow = argb(Palette.LUCENT_LIGHT_ELEVATION_SHADOW),
        )

    /** Lucent dark: graphite blue-black with a soft mint success signal. */
    public val lucentDark: Roles =
        Roles(
            dark = true,
            ground = argb(Palette.LUCENT_DARK_GROUND),
            surface1 = argb(Palette.LUCENT_DARK_SURFACE1),
            surface2 = argb(Palette.LUCENT_DARK_SURFACE2),
            surface3 = argb(Palette.LUCENT_DARK_SURFACE3),
            hairline = argb(Palette.LUCENT_DARK_HAIRLINE),
            text1 = argb(Palette.LUCENT_DARK_TEXT1),
            text2 = argb(Palette.LUCENT_DARK_TEXT2),
            text3 = argb(Palette.LUCENT_DARK_TEXT3),
            accent = argb(Palette.LUCENT_DARK_ACCENT),
            onAccent = argb(Palette.LUCENT_DARK_ON_ACCENT),
            partner = argb(Palette.LUCENT_DARK_PARTNER),
            onPartner = argb(Palette.LUCENT_DARK_ON_PARTNER),
            attention = argb(Palette.LUCENT_DARK_ATTENTION),
            attentionFill = argb(Palette.LUCENT_DARK_ATTENTION_FILL),
            onAttentionFill = argb(Palette.LUCENT_DARK_ON_ATTENTION_FILL),
            attentionSurface = argb(Palette.LUCENT_DARK_ATTENTION_SURFACE),
            attentionLine = argb(Palette.LUCENT_DARK_ATTENTION_LINE),
            success = argb(Palette.LUCENT_DARK_SUCCESS),
            scrim = argb(Palette.LUCENT_DARK_SCRIM),
            codeKeyword = argb(Palette.LUCENT_DARK_CODE_KEYWORD),
            codeString = argb(Palette.LUCENT_DARK_CODE_STRING),
            codeType = argb(Palette.LUCENT_DARK_CODE_TYPE),
            elevationShadow = argb(Palette.LUCENT_DARK_ELEVATION_SHADOW),
        )
}

/** The literal palette values of the four application themes, named once so the tables read as roles. */
private object Palette {
    const val CLAUDE_LIGHT_GROUND: Long = 0xFFFAF9F5
    const val CLAUDE_LIGHT_SURFACE1: Long = 0xFFFFFFFF
    const val CLAUDE_LIGHT_SURFACE2: Long = 0xFFFFFFFF
    const val CLAUDE_LIGHT_SURFACE3: Long = 0xFFF0EEE6
    const val CLAUDE_LIGHT_HAIRLINE: Long = 0xFFE6E3DA
    const val CLAUDE_LIGHT_TEXT1: Long = 0xFF141413
    const val CLAUDE_LIGHT_TEXT2: Long = 0xFF5E5D59
    const val CLAUDE_LIGHT_TEXT3: Long = 0xFF6B6961
    const val CLAUDE_LIGHT_ACCENT: Long = 0xFF141413
    const val CLAUDE_LIGHT_ON_ACCENT: Long = 0xFFFAF9F5
    const val CLAUDE_LIGHT_PARTNER: Long = 0xFF141413
    const val CLAUDE_LIGHT_ON_PARTNER: Long = 0xFFFAF9F5
    const val CLAUDE_LIGHT_ATTENTION: Long = 0xFF5E5D59
    const val CLAUDE_LIGHT_ATTENTION_FILL: Long = 0xFFF0EEE6
    const val CLAUDE_LIGHT_ON_ATTENTION_FILL: Long = 0xFF141413
    const val CLAUDE_LIGHT_ATTENTION_SURFACE: Long = 0xFFF0EEE6
    const val CLAUDE_LIGHT_ATTENTION_LINE: Long = 0xFFE6E3DA
    const val CLAUDE_LIGHT_SUCCESS: Long = 0xFF5E5D59
    const val CLAUDE_LIGHT_SCRIM: Long = 0x66141413
    const val CLAUDE_LIGHT_CODE_KEYWORD: Long = 0xFF141413
    const val CLAUDE_LIGHT_CODE_STRING: Long = 0xFF5E5D59
    const val CLAUDE_LIGHT_CODE_TYPE: Long = 0xFF6B6961
    const val CLAUDE_LIGHT_ELEVATION_SHADOW: Long = 0x14141413
    const val CLAUDE_DARK_GROUND: Long = 0xFF201F1C
    const val CLAUDE_DARK_SURFACE1: Long = 0xFF282723
    const val CLAUDE_DARK_SURFACE2: Long = 0xFF282723
    const val CLAUDE_DARK_SURFACE3: Long = 0xFF34332E
    const val CLAUDE_DARK_HAIRLINE: Long = 0xFF45433C
    const val CLAUDE_DARK_TEXT1: Long = 0xFFFAF9F5
    const val CLAUDE_DARK_TEXT2: Long = 0xFFC6C2B7
    const val CLAUDE_DARK_TEXT3: Long = 0xFFADA99E
    const val CLAUDE_DARK_ACCENT: Long = 0xFFFAF9F5
    const val CLAUDE_DARK_ON_ACCENT: Long = 0xFF201F1C
    const val CLAUDE_DARK_PARTNER: Long = 0xFFFAF9F5
    const val CLAUDE_DARK_ON_PARTNER: Long = 0xFF201F1C
    const val CLAUDE_DARK_ATTENTION: Long = 0xFFC6C2B7
    const val CLAUDE_DARK_ATTENTION_FILL: Long = 0xFF34332E
    const val CLAUDE_DARK_ON_ATTENTION_FILL: Long = 0xFFFAF9F5
    const val CLAUDE_DARK_ATTENTION_SURFACE: Long = 0xFF34332E
    const val CLAUDE_DARK_ATTENTION_LINE: Long = 0xFF45433C
    const val CLAUDE_DARK_SUCCESS: Long = 0xFFC6C2B7
    const val CLAUDE_DARK_SCRIM: Long = 0x99000000
    const val CLAUDE_DARK_CODE_KEYWORD: Long = 0xFFFAF9F5
    const val CLAUDE_DARK_CODE_STRING: Long = 0xFFC6C2B7
    const val CLAUDE_DARK_CODE_TYPE: Long = 0xFFADA99E
    const val CLAUDE_DARK_ELEVATION_SHADOW: Long = 0x14000000
    const val LUCENT_LIGHT_GROUND: Long = 0xFFF3F4F6
    const val LUCENT_LIGHT_SURFACE1: Long = 0xFFFFFFFF
    const val LUCENT_LIGHT_SURFACE2: Long = 0xFFFFFFFF
    const val LUCENT_LIGHT_SURFACE3: Long = 0xFFF4F4F6
    const val LUCENT_LIGHT_HAIRLINE: Long = 0x12111114
    const val LUCENT_LIGHT_TEXT1: Long = 0xFF111114
    const val LUCENT_LIGHT_TEXT2: Long = 0xFF606067
    const val LUCENT_LIGHT_TEXT3: Long = 0xFF64646B
    const val LUCENT_LIGHT_ACCENT: Long = 0xFF111114
    const val LUCENT_LIGHT_ON_ACCENT: Long = 0xFFFFFFFF
    const val LUCENT_LIGHT_PARTNER: Long = 0xFF111114
    const val LUCENT_LIGHT_ON_PARTNER: Long = 0xFFFFFFFF
    const val LUCENT_LIGHT_ATTENTION: Long = 0xFF32343A
    const val LUCENT_LIGHT_ATTENTION_FILL: Long = 0xFFE4ECF4
    const val LUCENT_LIGHT_ON_ATTENTION_FILL: Long = 0xFF111114
    const val LUCENT_LIGHT_ATTENTION_SURFACE: Long = 0xFFF4F4F6
    const val LUCENT_LIGHT_ATTENTION_LINE: Long = 0x33111114
    const val LUCENT_LIGHT_SUCCESS: Long = 0xFF09664B
    const val LUCENT_LIGHT_SCRIM: Long = 0x66111114
    const val LUCENT_LIGHT_CODE_KEYWORD: Long = 0xFF111114
    const val LUCENT_LIGHT_CODE_STRING: Long = 0xFF495662
    const val LUCENT_LIGHT_CODE_TYPE: Long = 0xFF55505D
    const val LUCENT_LIGHT_ELEVATION_SHADOW: Long = 0x0D000000
    const val LUCENT_DARK_GROUND: Long = 0xFF14161A
    const val LUCENT_DARK_SURFACE1: Long = 0xFF21242A
    const val LUCENT_DARK_SURFACE2: Long = 0xFF272B32
    const val LUCENT_DARK_SURFACE3: Long = 0xFF30343C
    const val LUCENT_DARK_HAIRLINE: Long = 0x1FF4F5F8
    const val LUCENT_DARK_TEXT1: Long = 0xFFF4F5F8
    const val LUCENT_DARK_TEXT2: Long = 0xFFC6CAD2
    const val LUCENT_DARK_TEXT3: Long = 0xFFB0B6C1
    const val LUCENT_DARK_ACCENT: Long = 0xFFF4F5F8
    const val LUCENT_DARK_ON_ACCENT: Long = 0xFF14161A
    const val LUCENT_DARK_PARTNER: Long = 0xFFF4F5F8
    const val LUCENT_DARK_ON_PARTNER: Long = 0xFF14161A
    const val LUCENT_DARK_ATTENTION: Long = 0xFFEBEEF4
    const val LUCENT_DARK_ATTENTION_FILL: Long = 0xFF30343C
    const val LUCENT_DARK_ON_ATTENTION_FILL: Long = 0xFFF4F5F8
    const val LUCENT_DARK_ATTENTION_SURFACE: Long = 0xFF272B32
    const val LUCENT_DARK_ATTENTION_LINE: Long = 0x40F4F5F8
    const val LUCENT_DARK_SUCCESS: Long = 0xFF75D8B3
    const val LUCENT_DARK_SCRIM: Long = 0x9906080C
    const val LUCENT_DARK_CODE_KEYWORD: Long = 0xFFF4F5F8
    const val LUCENT_DARK_CODE_STRING: Long = 0xFFB7CBDC
    const val LUCENT_DARK_CODE_TYPE: Long = 0xFFD4C9DE
    const val LUCENT_DARK_ELEVATION_SHADOW: Long = 0x24000000
}
