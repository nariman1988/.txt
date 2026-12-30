package com.bluevault.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * BlueVault palette — deliberately only white and blue.
 * Clean white surfaces, one confident blue accent, soft blue-tinted
 * containers for cards/fields. No dark mode: the brand is light & minimal.
 */
object BlueVaultColors {
    val Primary = Color(0xFF2563EB)        // blue-600
    val PrimaryDark = Color(0xFF1D4ED8)    // blue-700
    val PrimaryContainer = Color(0xFFEFF6FF) // blue-50
    val SecondaryContainer = Color(0xFFDBEAFE) // blue-100
    val Background = Color(0xFFFFFFFF)
    val SurfaceSoft = Color(0xFFF7FAFF)    // barely-there blue white
    val OnBackground = Color(0xFF0B1F3F)   // deep navy ink
    val OnSurfaceVariant = Color(0xFF5B7194) // muted steel blue-grey
    val Outline = Color(0xFFDCE7F7)        // pale blue hairline
    val OutlineStrong = Color(0xFFB9D2F2)
}

private val BlueVaultScheme = lightColorScheme(
    primary = BlueVaultColors.Primary,
    onPrimary = Color.White,
    primaryContainer = BlueVaultColors.PrimaryContainer,
    onPrimaryContainer = BlueVaultColors.PrimaryDark,
    secondary = BlueVaultColors.PrimaryDark,
    onSecondary = Color.White,
    secondaryContainer = BlueVaultColors.SecondaryContainer,
    onSecondaryContainer = BlueVaultColors.PrimaryDark,
    background = BlueVaultColors.Background,
    onBackground = BlueVaultColors.OnBackground,
    surface = BlueVaultColors.Background,
    onSurface = BlueVaultColors.OnBackground,
    surfaceVariant = BlueVaultColors.SurfaceSoft,
    onSurfaceVariant = BlueVaultColors.OnSurfaceVariant,
    outline = BlueVaultColors.Outline,
    outlineVariant = BlueVaultColors.Outline,
)

private val BlueVaultTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.5).sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
)

@Composable
fun BlueVaultTheme(
    @Suppress("UNUSED_PARAMETER") darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Always light: white & blue by design.
    MaterialTheme(
        colorScheme = BlueVaultScheme,
        typography = BlueVaultTypography,
        content = content,
    )
}
