package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val StudyLockColorScheme = darkColorScheme(
    primary = MintGreen,
    onPrimary = SlateBlueDark,
    secondary = SlateBlueLight,
    onSecondary = TextPrimary,
    tertiary = WarningAmber,
    onTertiary = SlateBlueDark,
    background = SlateBlueDark,
    onBackground = TextPrimary,
    surface = SlateBlueDark,
    onSurface = TextPrimary,
    surfaceVariant = SlateBlueLight,
    onSurfaceVariant = TextSecondary,
    error = CrimsonRed,
    onError = TextPrimary
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = StudyLockColorScheme,
        typography = Typography,
        content = content
    )
}
