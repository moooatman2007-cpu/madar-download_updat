package com.example.ui.home

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

@Immutable
data class HomePalette(
    val isDark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceMuted: Color,
    val border: Color,
    val navy: Color,
    val navySoft: Color,
    val navyTextOnSolid: Color,
    val gold: Color,
    val goldSoft: Color,
    val goldBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val criticalText: Color,
    val criticalBg: Color,
    val criticalBorder: Color,
    val warningText: Color,
    val warningBg: Color,
    val warningBorder: Color,
    val successText: Color,
    val successBg: Color,
    val successBorder: Color,
    val neutralText: Color,
    val neutralBg: Color,
    val neutralBorder: Color,
    val navIndicator: Color,
    val navSelected: Color,
    val navUnselected: Color
)

private val LightHomePalette = HomePalette(
    isDark = false,
    background = Color(0xFFFAF7F0),
    surface = Color(0xFFFFFDF9),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceMuted = Color(0xFFF3EFE4),
    border = Color(0xFFE6DEC9),
    navy = Color(0xFF0F2347),
    navySoft = Color(0xFFEAF0FA),
    navyTextOnSolid = Color(0xFFFAF7F0),
    gold = Color(0xFFA97B1E),
    goldSoft = Color(0xFFF8F0DB),
    goldBorder = Color(0xFFE2C98A),
    textPrimary = Color(0xFF10192D),
    textSecondary = Color(0xFF4F5A6E),
    textMuted = Color(0xFF7B8598),
    criticalText = Color(0xFFB91C1C),
    criticalBg = Color(0xFFFEF1F0),
    criticalBorder = Color(0xFFF6C7C4),
    warningText = Color(0xFF9A5B04),
    warningBg = Color(0xFFFFF8E6),
    warningBorder = Color(0xFFF1DA9C),
    successText = Color(0xFF0E6F64),
    successBg = Color(0xFFECF8F4),
    successBorder = Color(0xFFBDE3D7),
    neutralText = Color(0xFF334155),
    neutralBg = Color(0xFFF0F3F8),
    neutralBorder = Color(0xFFD8E0EC),
    navIndicator = Color(0xFFF5EBCE),
    navSelected = Color(0xFF0F2347),
    navUnselected = Color(0xFF647084)
)

private val DarkHomePalette = HomePalette(
    isDark = true,
    background = Color(0xFF0B1220),
    surface = Color(0xFF121D32),
    surfaceElevated = Color(0xFF172540),
    surfaceMuted = Color(0xFF1A2845),
    border = Color(0xFF28395B),
    navy = Color(0xFF1D3663),
    navySoft = Color(0xFF1E3258),
    navyTextOnSolid = Color(0xFFF8FAFC),
    gold = Color(0xFFE0B85C),
    goldSoft = Color(0xFF2C2415),
    goldBorder = Color(0xFF634F23),
    textPrimary = Color(0xFFF4F7FC),
    textSecondary = Color(0xFFA9B7CC),
    textMuted = Color(0xFF7D8DA6),
    criticalText = Color(0xFFFCA5A5),
    criticalBg = Color(0xFF33181D),
    criticalBorder = Color(0xFF6E2A33),
    warningText = Color(0xFFFCD34D),
    warningBg = Color(0xFF2E2311),
    warningBorder = Color(0xFF654C1D),
    successText = Color(0xFF5EEAD4),
    successBg = Color(0xFF102C29),
    successBorder = Color(0xFF1F5B54),
    neutralText = Color(0xFFCBD5E1),
    neutralBg = Color(0xFF1B2740),
    neutralBorder = Color(0xFF304264),
    navIndicator = Color(0xFF2D2516),
    navSelected = Color(0xFFE0B85C),
    navUnselected = Color(0xFF94A3B8)
)

@Composable
fun rememberHomePalette(): HomePalette {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return remember(isDark) {
        if (isDark) DarkHomePalette else LightHomePalette
    }
}

fun homePaletteForDarkTheme(isDark: Boolean): HomePalette =
    if (isDark) DarkHomePalette else LightHomePalette
