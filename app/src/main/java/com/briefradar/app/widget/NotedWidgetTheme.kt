package com.briefradar.app.widget

import androidx.compose.ui.graphics.Color
import androidx.glance.color.ColorProvider

/**
 * Nothing OS dual-mode Glance ColorProviders matching NothingTheme in Light and Dark mode.
 */
object NotedWidgetColors {
    val card = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF141414))
    val border = ColorProvider(day = Color(0xFFDCDCE0), night = Color(0xFF262626))
    val innerControl = ColorProvider(day = Color(0xFFEAEAEA), night = Color(0xFF1F1F1F))
    val textPrimary = ColorProvider(day = Color(0xFF0A0A0A), night = Color(0xFFFFFFFF))
    val textSecondary = ColorProvider(day = Color(0xFF5C5C60), night = Color(0xFF8E8E93))
    val textMuted = ColorProvider(day = Color(0xFF8E8E93), night = Color(0xFF636366))
    val primaryBg = ColorProvider(day = Color(0xFF0A0A0A), night = Color(0xFFFFFFFF))
    val primaryText = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFF000000))
    val accentRed = ColorProvider(day = Color(0xFFD71921), night = Color(0xFFD71921))
    val onAccentRed = ColorProvider(day = Color(0xFFFFFFFF), night = Color(0xFFFFFFFF))
}
