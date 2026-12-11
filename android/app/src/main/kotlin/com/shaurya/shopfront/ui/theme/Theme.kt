package com.shaurya.shopfront.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Accent = Color(0xFF0B6E6E) // the one accent colour (teal)

// White surfaces, one accent. Light only: the shop is a bright counter, not a night-mode app.
private val Colors = lightColorScheme(
    primary = Accent,
    onPrimary = Color.White,
    secondary = Accent,
    background = Color.White,
    surface = Color.White,
    surfaceVariant = Color(0xFFF4F6F6),
    onSurface = Color(0xFF1A1C1C),
    outline = Accent,
)

private val PhoneTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
)

// Large type on the counter tablet (>= 600dp wide).
private val TabletTypography = Typography(
    headlineMedium = TextStyle(fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 22.sp, lineHeight = 32.sp),
)

@Composable
fun ShopfrontTheme(content: @Composable () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    MaterialTheme(
        colorScheme = Colors,
        typography = if (wide) TabletTypography else PhoneTypography,
        content = content,
    )
}
