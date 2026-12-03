package com.zikr.ring.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Emerald and gold, calm cream background (light) or deep green night (dark). */
object Palette {
    val Emerald = Color(0xFF11694F)
    val EmeraldDeep = Color(0xFF0B3D2E)
    val Mint = Color(0xFF66D6A8)
    val Gold = Color(0xFFC9A227)
    val GoldLight = Color(0xFFE8C766)
    val Cream = Color(0xFFF7F3EA)
    val Ok = Color(0xFF2E9E6A)
    val Jamaat = Color(0xFF3A86C8)
    val Warn = Color(0xFFD08A1E)
    val Bad = Color(0xFFC2453B)
}

private val Light = lightColorScheme(
    primary = Palette.Emerald,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F0E3),
    onPrimaryContainer = Palette.EmeraldDeep,
    secondary = Palette.Gold,
    onSecondary = Color(0xFF2B2100),
    secondaryContainer = Color(0xFFF6E9BE),
    onSecondaryContainer = Color(0xFF3D3000),
    tertiary = Color(0xFF3F6C8A),
    background = Palette.Cream,
    onBackground = Color(0xFF1B1D1A),
    surface = Color(0xFFFFFCF6),
    onSurface = Color(0xFF1B1D1A),
    surfaceVariant = Color(0xFFEAE4D6),
    onSurfaceVariant = Color(0xFF5E5D55),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFFCF6),
    surfaceContainer = Color(0xFFFBF7EE),
    surfaceContainerHigh = Color(0xFFF3EEE2),
    surfaceContainerHighest = Color(0xFFEDE7DA),
    outline = Color(0xFFB9B3A5),
    outlineVariant = Color(0xFFDCD5C6),
)

private val Dark = darkColorScheme(
    primary = Palette.Mint,
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0F553F),
    onPrimaryContainer = Color(0xFFC9F2DF),
    secondary = Palette.GoldLight,
    onSecondary = Color(0xFF3A2E00),
    secondaryContainer = Color(0xFF574500),
    onSecondaryContainer = Color(0xFFF8E6A8),
    tertiary = Color(0xFF9CCBEA),
    background = Color(0xFF0A1411),
    onBackground = Color(0xFFE2E8E4),
    surface = Color(0xFF0E1B17),
    onSurface = Color(0xFFE2E8E4),
    surfaceVariant = Color(0xFF22332D),
    onSurfaceVariant = Color(0xFFB4C2BC),
    surfaceContainerLowest = Color(0xFF07100D),
    surfaceContainerLow = Color(0xFF111F1A),
    surfaceContainer = Color(0xFF14241F),
    surfaceContainerHigh = Color(0xFF192B25),
    surfaceContainerHighest = Color(0xFF1E322B),
    outline = Color(0xFF5E716A),
    outlineVariant = Color(0xFF2F423B),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val AppType = Typography().run {
    copy(
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp),
        labelSmall = labelSmall.copy(letterSpacing = 0.8.sp),
    )
}

val CountStyle = TextStyle(fontSize = 76.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2).sp)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) Dark else Light,
        shapes = AppShapes,
        typography = AppType,
        content = content,
    )
}
