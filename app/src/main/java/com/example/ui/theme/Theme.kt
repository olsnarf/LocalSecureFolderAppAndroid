package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val VaultDarkColorScheme = darkColorScheme(
    primary = ChampagneGold,
    onPrimary = OnChampagneGold,
    primaryContainer = ChampagneGoldContainer,
    onPrimaryContainer = ChampagneGoldBright,
    secondary = VaultEmerald,
    onSecondary = ObsidianVoid,
    secondaryContainer = VaultEmeraldContainer,
    onSecondaryContainer = VaultEmerald,
    tertiary = SlateMuted,
    onTertiary = ObsidianVoid,
    background = ObsidianVoid,
    onBackground = SilverText,
    surface = ObsidianSurface,
    onSurface = SilverText,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = SlateMuted,
    surfaceContainerLowest = ObsidianVoid,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianElevated,
    surfaceContainerHigh = ObsidianHigh,
    surfaceContainerHighest = Color(0xFF2B3549),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF1D2535),
    error = VaultCrimson,
    onError = ObsidianVoid,
    errorContainer = VaultCrimsonContainer,
    onErrorContainer = VaultCrimson
)

private val VaultLightColorScheme = lightColorScheme(
    primary = BronzeGold,
    onPrimary = Color.White,
    primaryContainer = BronzeGoldContainer,
    onPrimaryContainer = Color(0xFF3E2904),
    secondary = EmeraldLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD6F3E6),
    onSecondaryContainer = Color(0xFF0D4D31),
    background = AlabasterBg,
    onBackground = InkText,
    surface = AlabasterSurface,
    onSurface = InkText,
    surfaceVariant = AlabasterElevated,
    onSurfaceVariant = InkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = AlabasterBg,
    surfaceContainer = AlabasterElevated,
    surfaceContainerHigh = AlabasterHigh,
    surfaceContainerHighest = Color(0xFFD9D3C7),
    outline = AlabasterBorder,
    outlineVariant = Color(0xFFE7E2D8),
    error = CrimsonLight,
    onError = Color.White,
    errorContainer = Color(0xFFFCE4E5),
    onErrorContainer = Color(0xFF691218)
)

val VaultShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Immutable
data class VaultExtendedColors(
    val verified: Color,
    val verifiedContainer: Color,
    val cardBorder: Color,
    val scrimStrong: Color
)

val LocalVaultColors = staticCompositionLocalOf {
    VaultExtendedColors(
        verified = VaultEmerald,
        verifiedContainer = VaultEmeraldContainer,
        cardBorder = ObsidianBorder,
        scrimStrong = Color(0xCC07090D)
    )
}

enum class ThemeMode { DARK, LIGHT, SYSTEM }

@Composable
fun VaultLockTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) VaultDarkColorScheme else VaultLightColorScheme
    val extendedColors = if (isDark) {
        VaultExtendedColors(
            verified = VaultEmerald,
            verifiedContainer = VaultEmeraldContainer,
            cardBorder = ObsidianBorder,
            scrimStrong = Color(0xD907090D)
        )
    } else {
        VaultExtendedColors(
            verified = EmeraldLight,
            verifiedContainer = Color(0xFFD6F3E6),
            cardBorder = AlabasterBorder,
            scrimStrong = Color(0xCC12161E)
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalVaultColors provides extendedColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = VaultShapes,
            content = content
        )
    }
}
