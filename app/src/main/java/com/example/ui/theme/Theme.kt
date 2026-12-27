package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ElFingaColorScheme =
  darkColorScheme(
    primary = ElectricGold,
    onPrimary = ObsidianBackground,
    primaryContainer = GoldContainer,
    onPrimaryContainer = ElectricGoldBright,
    secondary = ElectricGoldBright,
    onSecondary = ObsidianBackground,
    background = ObsidianBackground,
    onBackground = InkPrimary,
    surface = ObsidianSurface,
    onSurface = InkPrimary,
    surfaceVariant = ObsidianSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    error = ErrorCoral,
    onError = ObsidianBackground,
    errorContainer = ErrorContainerDark,
    onErrorContainer = InkPrimary,
  )

@Composable
fun MyApplicationTheme(content: @Composable () -> Unit) {
  MaterialTheme(colorScheme = ElFingaColorScheme, typography = Typography, content = content)
}
