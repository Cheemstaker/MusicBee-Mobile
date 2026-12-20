package com.musicbee.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.musicbee.mobile.data.model.AppSkin

private val DarkHoneyColorScheme = darkColorScheme(
    primary = HoneyGold,
    onPrimary = Color(0xFF1A1100),
    primaryContainer = HoneyAmberContainer,
    onPrimaryContainer = HoneyGoldLight,
    secondary = HoneyGoldLight,
    onSecondary = Color(0xFF1A1100),
    background = DarkBg,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    outline = DarkOutline,
    error = StatusError
)

private val AmoledColorScheme = darkColorScheme(
    primary = HoneyGold,
    onPrimary = Color(0xFF1A1100),
    primaryContainer = HoneyAmberContainer,
    onPrimaryContainer = HoneyGoldLight,
    secondary = HoneyGoldLight,
    onSecondary = Color(0xFF1A1100),
    background = AmoledBg,
    onBackground = DarkOnSurface,
    surface = AmoledSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = AmoledSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceMuted,
    outline = Color(0xFF262833),
    error = StatusError
)

private val ClassicSlateColorScheme = darkColorScheme(
    primary = SlateAccent,
    onPrimary = Color(0xFF061B33),
    primaryContainer = Color(0xFF152D47),
    onPrimaryContainer = Color(0xFFA8D3FF),
    secondary = HoneyGold,
    onSecondary = Color(0xFF1A1100),
    background = SlateBg,
    onBackground = DarkOnSurface,
    surface = SlateSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = Color(0xFF2B313A),
    onSurfaceVariant = DarkOnSurfaceMuted,
    outline = Color(0xFF3E4652),
    error = StatusError
)

private val WarmLightColorScheme = lightColorScheme(
    primary = HoneyGoldDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE5B4),
    onPrimaryContainer = Color(0xFF3B2400),
    secondary = HoneyGold,
    onSecondary = Color(0xFF1A1100),
    background = LightBg,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceMuted,
    outline = Color(0xFFD5CFC3),
    error = Color(0xFFDC2626)
)

@Composable
fun MusicBeeTheme(
    skin: AppSkin = AppSkin.DARK_HONEY,
    content: @Composable () -> Unit
) {
    val colorScheme = when (skin) {
        AppSkin.DARK_HONEY -> DarkHoneyColorScheme
        AppSkin.AMOLED_PITCH -> AmoledColorScheme
        AppSkin.CLASSIC_SLATE -> ClassicSlateColorScheme
        AppSkin.WARM_LIGHT -> WarmLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = MusicBeeTypography,
        content = content
    )
}
