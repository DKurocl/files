@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package ua.olex.family

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

/** Google Sans Flex: weight and optical size follow each style; [round] is the ROND axis (0 = the family's standard cut). */
private fun flex(style: TextStyle, round: Float): TextStyle {
    val weight = style.fontWeight ?: FontWeight.Normal
    val size = if (style.fontSize.isSp) style.fontSize.value else 14f
    // One entry per weight, so asking for Medium or Bold anywhere really gets that weight of the variable font.
    fun entry(w: FontWeight) = Font(R.font.google_sans_flex, weight = w, variationSettings = FontVariation.Settings(
        FontVariation.weight(w.weight), FontVariation.Setting("opsz", size.coerceIn(6f, 144f)), FontVariation.Setting("ROND", round)))
    val weights = listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    return style.copy(fontFamily = FontFamily(weights.map(::entry)), fontWeight = weight)
}

/** The family's type: Google Sans Flex on every Material style; the same in every app. */
fun familyTypography(round: Float = 0f): Typography = Typography().let { t ->
    fun f(s: TextStyle) = flex(s, round)
    Typography(
        displayLarge = f(t.displayLarge), displayMedium = f(t.displayMedium), displaySmall = f(t.displaySmall),
        headlineLarge = f(t.headlineLarge), headlineMedium = f(t.headlineMedium), headlineSmall = f(t.headlineSmall),
        titleLarge = f(t.titleLarge), titleMedium = f(t.titleMedium), titleSmall = f(t.titleSmall),
        bodyLarge = f(t.bodyLarge), bodyMedium = f(t.bodyMedium), bodySmall = f(t.bodySmall),
        labelLarge = f(t.labelLarge), labelMedium = f(t.labelMedium), labelSmall = f(t.labelSmall),
        displayLargeEmphasized = f(t.displayLargeEmphasized), displayMediumEmphasized = f(t.displayMediumEmphasized),
        displaySmallEmphasized = f(t.displaySmallEmphasized), headlineLargeEmphasized = f(t.headlineLargeEmphasized),
        headlineMediumEmphasized = f(t.headlineMediumEmphasized), headlineSmallEmphasized = f(t.headlineSmallEmphasized),
        titleLargeEmphasized = f(t.titleLargeEmphasized), titleMediumEmphasized = f(t.titleMediumEmphasized),
        titleSmallEmphasized = f(t.titleSmallEmphasized), bodyLargeEmphasized = f(t.bodyLargeEmphasized),
        bodyMediumEmphasized = f(t.bodyMediumEmphasized), bodySmallEmphasized = f(t.bodySmallEmphasized),
        labelLargeEmphasized = f(t.labelLargeEmphasized), labelMediumEmphasized = f(t.labelMediumEmphasized),
        labelSmallEmphasized = f(t.labelSmallEmphasized),
    )
}

/** Material 3 Expressive with the wallpaper's colours, Google Sans Flex and the expressive springs, in every owner app. */
@Composable
fun FamilyTheme(round: Float = 0f, motion: MotionScheme = MotionScheme.expressive(), dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colors = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    val typography = androidx.compose.runtime.remember(round) { familyTypography(round) }
    MaterialExpressiveTheme(colorScheme = colors, motionScheme = motion, typography = typography) {
        CompositionLocalProvider(LocalPowerSave provides rememberPowerSave(), content = content)
    }
}

/** The three tones of the family: the page, a row or card on it, a control on a row. */
object Surfaces {
    // The owner's pick, closest to Android's Settings: in dark, a low page under the brightest rows; in light, a grey page under white rows.
    val page: Color @Composable get() = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surfaceContainer
    val card: Color @Composable get() = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.surfaceContainerHighest else MaterialTheme.colorScheme.surfaceBright
    val control: Color @Composable get() = if (isSystemInDarkTheme()) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerHighest
}

object UiTokens {
    val pageGutter = 16.dp
    val rowGap = 2.dp
    val outerCorner = 28.dp
    val innerCorner = 4.dp
    val rowMinHeight = 72.dp
    val sectionTitleGap = 8.dp
}

/** Battery Saver: decoration that costs power stops while it is on. Provided by [FamilyTheme]. */
val LocalPowerSave = staticCompositionLocalOf { false }

/** Tests and design galleries draw dialogs and sheets inline (a real window is missed by a capture). */
val LocalInline = staticCompositionLocalOf { false }

@Composable
fun rememberPowerSave(): Boolean {
    val context = LocalContext.current
    val power = remember(context) { context.getSystemService(PowerManager::class.java) }
    var on by remember { mutableStateOf(power?.isPowerSaveMode == true) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) { on = power?.isPowerSaveMode == true }
        }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }
    return on
}
