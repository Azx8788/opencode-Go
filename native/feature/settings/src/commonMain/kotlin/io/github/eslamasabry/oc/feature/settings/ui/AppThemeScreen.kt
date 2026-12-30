package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.eslamasabry.oc.feature.settings.presentation.AppThemeUi
import io.github.eslamasabry.oc.feature.settings.presentation.AppThemeViewModel
import io.github.eslamasabry.oc.feature.settings.presentation.ApplicationThemeMode
import io.github.eslamasabry.oc.ui.design.color.AppTheme
import io.github.eslamasabry.oc.ui.design.color.AppThemeBrightness
import io.github.eslamasabry.oc.ui.design.motion.MotionLevel
import io.github.eslamasabry.oc.ui.design.text.AppTextSize
import io.github.eslamasabry.oc.ui.design.tokens.Space
import io.github.eslamasabry.oc.ui.kit.choice.KitSegment
import io.github.eslamasabry.oc.ui.kit.choice.KitSegmented
import io.github.eslamasabry.oc.ui.kit.frame.KitScreen
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenEdges
import io.github.eslamasabry.oc.ui.kit.frame.KitScreenWidth
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBar
import io.github.eslamasabry.oc.ui.kit.frame.KitTopBarExit
import io.github.eslamasabry.oc.ui.kit.frame.kitPageScrollState
import io.github.eslamasabry.oc.ui.kit.row.KitGroupNote
import io.github.eslamasabry.oc.ui.kit.row.KitRow
import io.github.eslamasabry.oc.ui.kit.row.KitRowGroup
import io.github.eslamasabry.oc.ui.kit.row.KitRowTrailing
import io.github.eslamasabry.oc.ui.kit.row.KitSectionLabel
import io.github.eslamasabry.oc.ui.kit.row.KitSwitchRow
import io.github.eslamasabry.oc.ui.kit.state.KitNotice
import io.github.eslamasabry.oc.ui.kit.theme.LocalKitTokens
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.appThemeAppearance
import io.github.eslamasabry.oc.ui.words.res.appThemeAppearanceSub
import io.github.eslamasabry.oc.ui.words.res.appThemeBrightness
import io.github.eslamasabry.oc.ui.words.res.appThemeClaude
import io.github.eslamasabry.oc.ui.words.res.appThemeClaudeNote
import io.github.eslamasabry.oc.ui.words.res.appThemeDark
import io.github.eslamasabry.oc.ui.words.res.appThemeHaptics
import io.github.eslamasabry.oc.ui.words.res.appThemeIntro
import io.github.eslamasabry.oc.ui.words.res.appThemeLarge
import io.github.eslamasabry.oc.ui.words.res.appThemeLight
import io.github.eslamasabry.oc.ui.words.res.appThemeLucent
import io.github.eslamasabry.oc.ui.words.res.appThemeLucentNote
import io.github.eslamasabry.oc.ui.words.res.appThemeMotion
import io.github.eslamasabry.oc.ui.words.res.appThemeMotionCalm
import io.github.eslamasabry.oc.ui.words.res.appThemeMotionOff
import io.github.eslamasabry.oc.ui.words.res.appThemeNormal
import io.github.eslamasabry.oc.ui.words.res.appThemeSaveFailed
import io.github.eslamasabry.oc.ui.words.res.appThemeSmallest
import io.github.eslamasabry.oc.ui.words.res.appThemeSmall
import io.github.eslamasabry.oc.ui.words.res.appThemeSystem
import io.github.eslamasabry.oc.ui.words.res.appThemeTextSize
import io.github.eslamasabry.oc.ui.words.res.appThemeTitle
import io.github.eslamasabry.oc.ui.words.res.kitTopBarBack
import org.jetbrains.compose.resources.stringResource

/** Phase 3.3: the Lucent/Claude application theme picker and its independent comfort controls. */
@Composable
public fun AppThemeScreen(ui: AppThemeUi, vm: AppThemeViewModel, onBack: () -> Unit) {
    val gutter = Modifier.padding(horizontal = LocalKitTokens.current.gutter.dp)
    KitScreen(
        topBar = {
            KitTopBar(
                title = stringResource(Res.string.appThemeTitle),
                exit = KitTopBarExit.Back,
                exitLabel = stringResource(Res.string.kitTopBarBack),
                onExit = onBack,
            )
        },
        width = KitScreenWidth.Reading,
        edges = KitScreenEdges.Bleed,
    ) {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(kitPageScrollState())
                .padding(top = Space.S2.dp, bottom = Space.S6.dp),
            verticalArrangement = Arrangement.spacedBy(Space.S3.dp),
        ) {
            if (ui.failed) KitNotice(stringResource(Res.string.appThemeSaveFailed), gutter)
            KitGroupNote(stringResource(Res.string.appThemeIntro), gutter)
            KitRowGroup {
                KitRow(
                    title = stringResource(Res.string.appThemeAppearance),
                    supporting = stringResource(Res.string.appThemeAppearanceSub),
                    selected = ui.mode == ApplicationThemeMode.Appearance,
                    trailing = if (ui.mode == ApplicationThemeMode.Appearance) KitRowTrailing.Check else KitRowTrailing.None,
                    onClick = { vm.onMode(ApplicationThemeMode.Appearance) },
                )
                KitRow(
                    title = stringResource(Res.string.appThemeLucent),
                    selected = ui.enabled && ui.theme == AppTheme.Lucent,
                    trailing =
                        if (ui.enabled && ui.theme == AppTheme.Lucent) KitRowTrailing.Check
                        else KitRowTrailing.None,
                    onClick = { vm.onTheme(AppTheme.Lucent) },
                )
                KitRow(
                    title = stringResource(Res.string.appThemeClaude),
                    selected = ui.enabled && ui.theme == AppTheme.Claude,
                    trailing =
                        if (ui.enabled && ui.theme == AppTheme.Claude) KitRowTrailing.Check
                        else KitRowTrailing.None,
                    onClick = { vm.onTheme(AppTheme.Claude) },
                )
            }
            if (ui.enabled) {
                KitSectionLabel(stringResource(Res.string.appThemeBrightness))
                Box(gutter) {
                    KitSegmented(
                        segments = listOf(
                            KitSegment(AppThemeBrightness.System, stringResource(Res.string.appThemeSystem)),
                            KitSegment(AppThemeBrightness.Light, stringResource(Res.string.appThemeLight)),
                            KitSegment(AppThemeBrightness.Dark, stringResource(Res.string.appThemeDark)),
                        ),
                        selected = ui.brightness,
                        semanticsLabel = stringResource(Res.string.appThemeBrightness),
                        modifier = Modifier.testTag("app-theme-brightness"),
                        onChange = vm::onBrightness,
                    )
                }
                KitSectionLabel(stringResource(Res.string.appThemeTextSize))
                Box(gutter) {
                    KitSegmented(
                        segments = listOf(
                            KitSegment(AppTextSize.Smallest, stringResource(Res.string.appThemeSmallest)),
                            KitSegment(AppTextSize.Small, stringResource(Res.string.appThemeSmall)),
                            KitSegment(AppTextSize.Normal, stringResource(Res.string.appThemeNormal)),
                            KitSegment(AppTextSize.Large, stringResource(Res.string.appThemeLarge)),
                        ),
                        selected = ui.textSize,
                        semanticsLabel = stringResource(Res.string.appThemeTextSize),
                        modifier = Modifier.testTag("app-theme-text-size"),
                        onChange = vm::onTextSize,
                    )
                }
                KitSectionLabel(stringResource(Res.string.appThemeMotion))
                Box(gutter) {
                    KitSegmented(
                        segments = listOf(
                            KitSegment(MotionLevel.Calm, stringResource(Res.string.appThemeMotionCalm)),
                            KitSegment(MotionLevel.Off, stringResource(Res.string.appThemeMotionOff)),
                        ),
                        selected = ui.motion,
                        semanticsLabel = stringResource(Res.string.appThemeMotion),
                        modifier = Modifier.testTag("app-theme-motion"),
                        onChange = vm::onMotion,
                    )
                }
                KitSwitchRow(
                    title = stringResource(Res.string.appThemeHaptics),
                    checked = ui.haptics,
                    onCheckedChange = vm::onHaptics,
                )
                KitGroupNote(
                    stringResource(
                        if (ui.theme == AppTheme.Lucent) Res.string.appThemeLucentNote
                        else Res.string.appThemeClaudeNote
                    ),
                    gutter,
                )
            }
        }
    }
}
