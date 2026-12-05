package com.xurify.music.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

internal object XurifyColors {
    val Black = Color(0xFF000000)
    val Surface = Color(0xFF101010)
    val Tile = Color(0xFF222222)
    val Thumbnail = Color(0xFF292929)
    val Divider = Color(0xFF303030)
    val Artwork = Color(0xFF192719)
    val Lime = Color(0xFFA3E635)
    val Text = Color(0xFFF5F5F5)
    val Muted = Color(0xFFA7A7A7)
    val Inactive = Color(0xFFBDBDBD)
    val Rail = Color(0xFF444444)
}

private val Colors = darkColorScheme(
    primary = XurifyColors.Lime,
    onPrimary = XurifyColors.Black,
    primaryContainer = XurifyColors.Artwork,
    onPrimaryContainer = XurifyColors.Lime,
    secondary = XurifyColors.Inactive,
    background = XurifyColors.Black,
    onBackground = XurifyColors.Text,
    surface = XurifyColors.Surface,
    onSurface = XurifyColors.Text,
    onSurfaceVariant = XurifyColors.Muted,
    surfaceVariant = XurifyColors.Tile,
    surfaceContainer = XurifyColors.Tile,
    outline = XurifyColors.Rail,
    outlineVariant = XurifyColors.Divider,
)

private fun type(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontWeight = weight,
    )

private val Type = Typography(
    headlineSmall = type(24, 30, FontWeight.SemiBold),
    titleLarge = type(22, 28, FontWeight.SemiBold),
    titleMedium = type(18, 24, FontWeight.SemiBold),
    bodyLarge = type(16, 22),
    bodyMedium = type(14, 20),
    bodySmall = type(13, 18),
    labelMedium = type(13, 18, FontWeight.Medium),
)

@Composable
internal fun XurifyTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Colors, typography = Type, content = content)
}
