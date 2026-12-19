package com.briefradar.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val NothingRed = Color(0xFFD71921)

@Immutable
data class NothingPalette(
    val isDark: Boolean,
    val canvas: Color,
    val card: Color,
    val innerControl: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val primaryButtonBg: Color,
    val primaryButtonText: Color,
    val accentRed: Color = NothingRed,
    val onAccentRed: Color = Color(0xFFFFFFFF)
)

private val NothingDarkPalette = NothingPalette(
    isDark = true,
    canvas = Color(0xFF000000),
    card = Color(0xFF141414),
    innerControl = Color(0xFF1F1F1F),
    border = Color(0xFF262626),
    textPrimary = Color(0xFFFFFFFF),
    textSecondary = Color(0xFF8E8E93),
    textMuted = Color(0xFF636366),
    primaryButtonBg = Color(0xFFFFFFFF),
    primaryButtonText = Color(0xFF000000)
)

private val NothingLightPalette = NothingPalette(
    isDark = false,
    canvas = Color(0xFFF2F2F2),
    card = Color(0xFFFFFFFF),
    innerControl = Color(0xFFEAEAEA),
    border = Color(0xFFDCDCE0),
    textPrimary = Color(0xFF0A0A0A),
    textSecondary = Color(0xFF5C5C60),
    textMuted = Color(0xFF76767A),
    primaryButtonBg = Color(0xFF0A0A0A),
    primaryButtonText = Color(0xFFFFFFFF)
)

val LocalNothingColors = staticCompositionLocalOf { NothingDarkPalette }

object NothingTheme {
    val colors: NothingPalette
        @Composable get() = LocalNothingColors.current
}

// Monospace styles strictly use slashed zeros ("zero") and minimum Medium weight.
val NothingSectionHeaderStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    letterSpacing = 1.2.sp,
    fontFeatureSettings = "zero"
)

val NothingTagStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 11.sp,
    letterSpacing = 0.8.sp,
    fontFeatureSettings = "zero"
)

val NothingMonoNumberStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Medium,
    fontSize = 12.sp,
    fontFeatureSettings = "zero"
)

val NothingHeroStatStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontSize = 30.sp,
    letterSpacing = (-0.5).sp,
    fontFeatureSettings = "zero"
)

val NothingCountdownStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontSize = 32.sp,
    letterSpacing = 1.0.sp,
    fontFeatureSettings = "zero"
)

private val NothingTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
    )
)

@Composable
fun nothingTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NothingTheme.colors.textPrimary,
    unfocusedTextColor = NothingTheme.colors.textPrimary,
    focusedBorderColor = NothingTheme.colors.textPrimary,
    unfocusedBorderColor = NothingTheme.colors.border,
    focusedLabelColor = NothingTheme.colors.textSecondary,
    unfocusedLabelColor = NothingTheme.colors.textMuted,
    cursorColor = NothingTheme.colors.accentRed,
    focusedContainerColor = NothingTheme.colors.innerControl,
    unfocusedContainerColor = NothingTheme.colors.innerControl
)

@Composable
fun nothingSwitchColors() = SwitchDefaults.colors(
    checkedThumbColor = NothingTheme.colors.primaryButtonText,
    checkedTrackColor = NothingTheme.colors.primaryButtonBg,
    uncheckedThumbColor = NothingTheme.colors.textSecondary,
    uncheckedTrackColor = NothingTheme.colors.innerControl,
    uncheckedBorderColor = NothingTheme.colors.border
)

@Composable
fun NothingTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val palette = if (useDark) NothingDarkPalette else NothingLightPalette
    val materialScheme = if (useDark) {
        darkColorScheme(
            primary = palette.primaryButtonBg,
            onPrimary = palette.primaryButtonText,
            secondary = palette.textSecondary,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.innerControl,
            onSurfaceVariant = palette.textSecondary,
            error = palette.accentRed,
            onError = palette.onAccentRed,
            outline = palette.border
        )
    } else {
        lightColorScheme(
            primary = palette.primaryButtonBg,
            onPrimary = palette.primaryButtonText,
            secondary = palette.textSecondary,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.card,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.innerControl,
            onSurfaceVariant = palette.textSecondary,
            error = palette.accentRed,
            onError = palette.onAccentRed,
            outline = palette.border
        )
    }

    CompositionLocalProvider(LocalNothingColors provides palette) {
        MaterialTheme(
            colorScheme = materialScheme,
            typography = NothingTypography,
            content = content
        )
    }
}

@Composable
fun BriefRadarTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    content: @Composable () -> Unit
) = NothingTheme(themeMode = themeMode, content = content)
