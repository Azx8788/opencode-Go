package io.github.eslamasabry.oc.feature.settings.ui

import androidx.compose.runtime.Composable
import io.github.eslamasabry.oc.engine.settings.walkthrough.AppearanceGroup
import io.github.eslamasabry.oc.feature.settings.presentation.AppearanceUi
import io.github.eslamasabry.oc.feature.settings.presentation.LiveStrength
import io.github.eslamasabry.oc.ui.design.text.TextScalePolicy
import io.github.eslamasabry.oc.ui.words.res.Res
import io.github.eslamasabry.oc.ui.words.res.liveIntensityBold
import io.github.eslamasabry.oc.ui.words.res.liveIntensityNormal
import io.github.eslamasabry.oc.ui.words.res.liveIntensitySubtle
import org.jetbrains.compose.resources.stringResource

/** The page's tabs, in order; Style only where the app draws styles. */
internal fun appearanceTabs(ui: AppearanceUi): List<AppearanceGroup> =
    listOfNotNull(
        AppearanceGroup.Colours,
        AppearanceGroup.Style.takeIf { ui.styles },
        AppearanceGroup.Background,
        AppearanceGroup.Comfort,
    )

internal fun themeColumns(guided: Boolean, chosenScale: Float): Int {
    val base = if (guided) 2 else 3
    return when {
        chosenScale >= HUGE_TEXT -> 1
        TextScalePolicy.isLargeText(chosenScale) -> minOf(base, 2)
        else -> base
    }
}

private const val HUGE_TEXT = 2.0f

@Composable
internal fun strengthWords(strength: LiveStrength): String =
    stringResource(
        when (strength) {
            LiveStrength.Subtle -> Res.string.liveIntensitySubtle
            LiveStrength.Normal -> Res.string.liveIntensityNormal
            LiveStrength.Bold -> Res.string.liveIntensityBold
        }
    )
