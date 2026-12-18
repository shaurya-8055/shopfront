package com.shaurya.shopfront.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shaurya.shopfront.R

/** The shop's blue palette, the same as the website. */
object Brand {
    val Royal = Color(0xFF073DAF)
    val Blue = Color(0xFF0866F5)
    val Sky = Color(0xFFB9DCFF)
    val Ice = Color(0xFFF5F9FF)
    val Gold = Color(0xFFFFB83F)
    val Coral = Color(0xFFF47D82) // decoration only: white text on it is 2.6:1
    val CoralDeep = Color(0xFFC2414B) // fills that carry white text (5.1:1)
    val Ink = Color(0xFF0B1B3F)
    val Muted = Color(0xFF5B6B8C)
    val Line = Color(0xFFE3ECFA)
    val Outline = Color(0xFF7F93B5) // field and button borders (3.1:1)
    val Error = Color(0xFFC93A46)
    val ErrorTint = Color(0xFFFBE3E5)
    val OnErrorTint = Color(0xFF7A1D26)
    val WhatsApp = Color(0xFF25D366) // only on the WhatsApp mark
}

// One variable font file, four weights. Hindi falls back to the device's Devanagari font.
@OptIn(ExperimentalTextApi::class)
val Jakarta = FontFamily(
    listOf(500, 600, 700, 800).map { w ->
        Font(R.font.plus_jakarta_sans, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

// White surfaces, blue accent. Light only: the shop is a bright counter, not a night-mode app.
// outline #7F93B5: field and button borders (3.1:1); Line stays for cards
private val Colors = lightColorScheme(
    primary = Brand.Blue,
    onPrimary = Color.White,
    secondary = Brand.Royal,
    tertiary = Brand.Coral,
    // Containers set explicitly: unset roles fall back to Material's lavender baseline.
    primaryContainer = Brand.Sky,
    onPrimaryContainer = Brand.Royal,
    secondaryContainer = Brand.Sky,
    onSecondaryContainer = Brand.Royal,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Brand.Ice,
    surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Brand.Ice,
    background = Color.White,
    surface = Color.White,
    surfaceVariant = Brand.Ice,
    onBackground = Brand.Ink,
    onSurface = Brand.Ink,
    onSurfaceVariant = Brand.Muted,
    outline = Brand.Outline,
    outlineVariant = Brand.Line,
    error = Brand.Error,
    errorContainer = Brand.ErrorTint,
    onErrorContainer = Brand.OnErrorTint,
)

private val BrandShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

private val PhoneTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Jakarta, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold),
    titleMedium = TextStyle(fontFamily = Jakarta, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold),
    labelLarge = TextStyle(fontFamily = Jakarta, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = Jakarta, fontSize = 16.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
).withJakarta()

// Large type on the counter tablet (>= 600dp wide).
private val TabletTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Jakarta, fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.ExtraBold),
    titleMedium = TextStyle(fontFamily = Jakarta, fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold),
    labelLarge = TextStyle(fontFamily = Jakarta, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontFamily = Jakarta, fontSize = 22.sp, lineHeight = 32.sp, fontWeight = FontWeight.Medium),
).withJakarta()

// Every other Material style keeps its default size but takes the font and a weight by role.
private fun Typography.withJakarta(): Typography {
    fun TextStyle.j(w: FontWeight) = copy(fontFamily = Jakarta, fontWeight = w)
    return copy(
        displayLarge = displayLarge.j(FontWeight.ExtraBold), displayMedium = displayMedium.j(FontWeight.ExtraBold), displaySmall = displaySmall.j(FontWeight.ExtraBold),
        headlineLarge = headlineLarge.j(FontWeight.ExtraBold), headlineSmall = headlineSmall.j(FontWeight.ExtraBold),
        titleLarge = titleLarge.j(FontWeight.Bold), titleSmall = titleSmall.j(FontWeight.Bold),
        bodyMedium = bodyMedium.j(FontWeight.Medium), bodySmall = bodySmall.j(FontWeight.Medium),
        labelMedium = labelMedium.j(FontWeight.SemiBold), labelSmall = labelSmall.j(FontWeight.SemiBold),
    )
}

@Composable
fun ShopfrontTheme(content: @Composable () -> Unit) {
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    MaterialTheme(
        colorScheme = Colors,
        typography = if (wide) TabletTypography else PhoneTypography,
        shapes = BrandShapes,
        content = content,
    )
}
