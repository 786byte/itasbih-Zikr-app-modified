package com.zikr.ring.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zikr.ring.R

/** Fonts bundled in the app (SIL Open Font License, see assets/licenses). Nothing is downloaded. */
val Amiri = FontFamily(Font(R.font.amiri_regular), Font(R.font.amiri_bold, FontWeight.Bold))

@OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)
val ReemKufi = FontFamily(
    Font(R.font.reem_kufi, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
    Font(R.font.reem_kufi, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    Font(R.font.reem_kufi, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    Font(R.font.reem_kufi, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
)

/** Bangla and Latin body text. */
val HindSiliguri = FontFamily(
    Font(R.font.hind_siliguri_regular),
    Font(R.font.hind_siliguri_semibold, FontWeight.Medium),
    Font(R.font.hind_siliguri_semibold, FontWeight.SemiBold),
    Font(R.font.hind_siliguri_semibold, FontWeight.Bold),
)

/** Emerald and warm gold on cream (light); midnight blue and gold (dark). */
object Palette {
    val Emerald = Color(0xFF0B6B4F)
    val EmeraldDeep = Color(0xFF07402F)
    val Gold = Color(0xFFC59A2E)
    val GoldLight = Color(0xFFE6C877)
    val Cream = Color(0xFFF6F0E1)
    val Midnight = Color(0xFF0A1222)
    val Ok = Color(0xFF2E9E6A)
    val Jamaat = Color(0xFF3A86C8)
    val Warn = Color(0xFFD08A1E)
    val Bad = Color(0xFFC2453B)
}

/** Colours of the Islamic decoration (not part of Material's scheme). */
@Immutable
data class Ornament(
    val gold: Color,
    val goldSoft: Color,
    val pattern: Color,
    val archTop: Color,
    val archBottom: Color,
    val onArch: Color,
    val onArchSoft: Color,
    val beadOff: Color,
)

private val LightOrnament = Ornament(
    gold = Palette.Gold, goldSoft = Color(0x55C59A2E), pattern = Color(0x0F0B6B4F),
    archTop = Color(0xFF0E7A5A), archBottom = Palette.EmeraldDeep, onArch = Color(0xFFFFF8E7), onArchSoft = Color(0xCCF3E9CF),
    beadOff = Color(0x40FFF8E7),
)
private val DarkOrnament = Ornament(
    gold = Palette.GoldLight, goldSoft = Color(0x55E6C877), pattern = Color(0x12E6C877),
    archTop = Color(0xFF17305A), archBottom = Color(0xFF0B1730), onArch = Color(0xFFF3E9CF), onArchSoft = Color(0xB3D9CFB5),
    beadOff = Color(0x33F3E9CF),
)

val LocalOrnament = staticCompositionLocalOf { LightOrnament }

private val Light = lightColorScheme(
    primary = Palette.Emerald,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3ECDF),
    onPrimaryContainer = Palette.EmeraldDeep,
    inversePrimary = Palette.GoldLight,
    secondary = Color(0xFF9A7414),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF3E4B9),
    onSecondaryContainer = Color(0xFF3D2E00),
    tertiary = Color(0xFF3F6C8A),
    background = Palette.Cream,
    onBackground = Color(0xFF1D1B16),
    surface = Color(0xFFFFFBF2),
    onSurface = Color(0xFF1D1B16),
    surfaceVariant = Color(0xFFEDE5D2),
    onSurfaceVariant = Color(0xFF5F5A4C),
    surfaceContainerLowest = Color(0xFFFFFFFB),
    surfaceContainerLow = Color(0xFFFFFAEF),
    surfaceContainer = Color(0xFFFBF5E8),
    surfaceContainerHigh = Color(0xFFF5EEDE),
    surfaceContainerHighest = Color(0xFFEFE7D5),
    outline = Color(0xFFB9AE92),
    outlineVariant = Color(0xFFE2D7BE),
    inverseSurface = Color(0xFF1F2E2A),
    inverseOnSurface = Color(0xFFF3EEE2),
)

private val Dark = darkColorScheme(
    primary = Palette.GoldLight,
    onPrimary = Color(0xFF2A2005),
    primaryContainer = Color(0xFF1B3561),
    onPrimaryContainer = Color(0xFFF1E3BA),
    inversePrimary = Palette.Emerald,
    secondary = Color(0xFF72CFA8),
    onSecondary = Color(0xFF00382A),
    secondaryContainer = Color(0xFF124537),
    onSecondaryContainer = Color(0xFFC9F2DF),
    tertiary = Color(0xFF9CCBEA),
    background = Palette.Midnight,
    onBackground = Color(0xFFE9E4D6),
    surface = Color(0xFF0F1A2E),
    onSurface = Color(0xFFE9E4D6),
    surfaceVariant = Color(0xFF22304A),
    onSurfaceVariant = Color(0xFFB4BBC9),
    surfaceContainerLowest = Color(0xFF070D19),
    surfaceContainerLow = Color(0xFF111D33),
    surfaceContainer = Color(0xFF14213A),
    surfaceContainerHigh = Color(0xFF1A2843),
    surfaceContainerHighest = Color(0xFF20304D),
    outline = Color(0xFF5C6A85),
    outlineVariant = Color(0xFF2C3B58),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

private val AppType = Typography().run {
    fun TextStyle.body() = copy(fontFamily = HindSiliguri)
    fun TextStyle.kufi(w: FontWeight = FontWeight.SemiBold) = copy(fontFamily = ReemKufi, fontWeight = w)
    copy(
        displayLarge = displayLarge.kufi(), displayMedium = displayMedium.kufi(), displaySmall = displaySmall.kufi(),
        headlineLarge = headlineLarge.kufi(), headlineMedium = headlineMedium.kufi(), headlineSmall = headlineSmall.kufi(),
        titleLarge = titleLarge.kufi(),
        titleMedium = titleMedium.body().copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.kufi().copy(letterSpacing = 1.sp),
        bodyLarge = bodyLarge.body(), bodyMedium = bodyMedium.body(), bodySmall = bodySmall.body(),
        labelLarge = labelLarge.body().copy(fontWeight = FontWeight.SemiBold), labelMedium = labelMedium.body(),
        labelSmall = labelSmall.body().copy(letterSpacing = 0.6.sp),
    )
}

/** The big count. */
val CountStyle = TextStyle(fontFamily = ReemKufi, fontSize = 64.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp)

/** Arabic zikr text (Naskh). */
val ArabicStyle = TextStyle(fontFamily = Amiri, fontSize = 30.sp, lineHeight = 52.sp, textDirection = TextDirection.Rtl)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    CompositionLocalProvider(LocalOrnament provides if (dark) DarkOrnament else LightOrnament) {
        MaterialTheme(colorScheme = if (dark) Dark else Light, shapes = AppShapes, typography = AppType, content = content)
    }
}
