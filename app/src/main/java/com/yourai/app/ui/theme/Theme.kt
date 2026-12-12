package com.yourai.app.ui.theme

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object YC {
    val Bg = Color(0xFF000000)
    val Deep = Color(0xFF0B0B0B)
    val Violet = Color(0xFFFFFFFF)
    val VioletLight = Color(0xFFD6D6D6)
    val Blue = Color(0xFF9B9B9B)
    val Cyan = Color(0xFFBEBEBE)
    val Danger = Color(0xFFEF4444)
    val Ok = Color(0xFF34D399)
    val Warn = Color(0xFFFBBF24)
    val Text = Color(0xFFF5F5F5)
    val Muted = Color(0xFF9A9A9A)
}

private val scheme = darkColorScheme(
    primary = YC.Violet, onPrimary = Color.Black,
    secondary = YC.Blue, background = YC.Bg, onBackground = YC.Text,
    surface = Color(0xFF111111), onSurface = YC.Text, surfaceVariant = Color(0xFF1B1B1B), onSurfaceVariant = YC.Muted,
    error = YC.Danger, outline = Color(0x33FFFFFF),
)

private val base = FontFamily.SansSerif
private val typo = Typography(
    headlineMedium = TextStyle(fontFamily = base, fontWeight = FontWeight.Bold, fontSize = 26.sp, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 20.sp),
    titleMedium = TextStyle(fontFamily = base, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
    bodyLarge = TextStyle(fontFamily = base, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = base, fontSize = 14.sp, lineHeight = 21.sp),
    labelLarge = TextStyle(fontFamily = base, fontWeight = FontWeight.Medium, fontSize = 14.sp),
    labelMedium = TextStyle(fontFamily = base, fontWeight = FontWeight.Medium, fontSize = 12.sp, letterSpacing = 0.3.sp),
)

@Composable
fun YourAITheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo, content = content)
}
