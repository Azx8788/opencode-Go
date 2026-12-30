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
            ground = argb(0xFFFAF9F5),
            surface1 = argb(0xFFFFFFFF),
            surface2 = argb(0xFFFFFFFF),
            surface3 = argb(0xFFF0EEE6),
            hairline = argb(0xFFE6E3DA),
            text1 = argb(0xFF141413),
            text2 = argb(0xFF5E5D59),
            text3 = argb(0xFF6B6961),
            accent = argb(0xFF141413),
            onAccent = argb(0xFFFAF9F5),
            partner = argb(0xFF141413),
            onPartner = argb(0xFFFAF9F5),
            attention = argb(0xFF5E5D59),
            attentionFill = argb(0xFFF0EEE6),
            onAttentionFill = argb(0xFF141413),
            attentionSurface = argb(0xFFF0EEE6),
            attentionLine = argb(0xFFE6E3DA),
            success = argb(0xFF5E5D59),
            scrim = argb(0x66141413),
            codeKeyword = argb(0xFF141413),
            codeString = argb(0xFF5E5D59),
            codeType = argb(0xFF6B6961),
            elevationShadow = argb(0x14141413),
        )

    /** Claude dark: the warm charcoal companion with the same hierarchy. */
    public val claudeDark: Roles =
        Roles(
            dark = true,
            ground = argb(0xFF201F1C),
            surface1 = argb(0xFF282723),
            surface2 = argb(0xFF282723),
            surface3 = argb(0xFF34332E),
            hairline = argb(0xFF45433C),
            text1 = argb(0xFFFAF9F5),
            text2 = argb(0xFFC6C2B7),
            text3 = argb(0xFFADA99E),
            accent = argb(0xFFFAF9F5),
            onAccent = argb(0xFF201F1C),
            partner = argb(0xFFFAF9F5),
            onPartner = argb(0xFF201F1C),
            attention = argb(0xFFC6C2B7),
            attentionFill = argb(0xFF34332E),
            onAttentionFill = argb(0xFFFAF9F5),
            attentionSurface = argb(0xFF34332E),
            attentionLine = argb(0xFF45433C),
            success = argb(0xFFC6C2B7),
            scrim = argb(0x99000000),
            codeKeyword = argb(0xFFFAF9F5),
            codeString = argb(0xFFC6C2B7),
            codeType = argb(0xFFADA99E),
            elevationShadow = argb(0x14000000),
        )

    /** Lucent light: cool light, graphite and one signal for a successful outcome. */
    public val lucentLight: Roles =
        Roles(
            dark = false,
            ground = argb(0xFFF3F4F6),
            surface1 = argb(0xFFFFFFFF),
            surface2 = argb(0xFFFFFFFF),
            surface3 = argb(0xFFF4F4F6),
            hairline = argb(0x12111114),
            text1 = argb(0xFF111114),
            text2 = argb(0xFF606067),
            text3 = argb(0xFF64646B),
            accent = argb(0xFF111114),
            onAccent = argb(0xFFFFFFFF),
            partner = argb(0xFF111114),
            onPartner = argb(0xFFFFFFFF),
            attention = argb(0xFF32343A),
            attentionFill = argb(0xFFE4ECF4),
            onAttentionFill = argb(0xFF111114),
            attentionSurface = argb(0xFFF4F4F6),
            attentionLine = argb(0x33111114),
            success = argb(0xFF09664B),
            scrim = argb(0x66111114),
            codeKeyword = argb(0xFF111114),
            codeString = argb(0xFF495662),
            codeType = argb(0xFF55505D),
            elevationShadow = argb(0x0D000000),
        )

    /** Lucent dark: graphite blue-black with a soft mint success signal. */
    public val lucentDark: Roles =
        Roles(
            dark = true,
            ground = argb(0xFF14161A),
            surface1 = argb(0xFF21242A),
            surface2 = argb(0xFF272B32),
            surface3 = argb(0xFF30343C),
            hairline = argb(0x1FF4F5F8),
            text1 = argb(0xFFF4F5F8),
            text2 = argb(0xFFC6CAD2),
            text3 = argb(0xFFB0B6C1),
            accent = argb(0xFFF4F5F8),
            onAccent = argb(0xFF14161A),
            partner = argb(0xFFF4F5F8),
            onPartner = argb(0xFF14161A),
            attention = argb(0xFFEBEEF4),
            attentionFill = argb(0xFF30343C),
            onAttentionFill = argb(0xFFF4F5F8),
            attentionSurface = argb(0xFF272B32),
            attentionLine = argb(0x40F4F5F8),
            success = argb(0xFF75D8B3),
            scrim = argb(0x9906080C),
            codeKeyword = argb(0xFFF4F5F8),
            codeString = argb(0xFFB7CBDC),
            codeType = argb(0xFFD4C9DE),
            elevationShadow = argb(0x24000000),
        )
}
