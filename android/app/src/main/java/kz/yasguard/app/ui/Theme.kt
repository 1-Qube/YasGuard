package kz.yasguard.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** High-contrast, large-text palette designed specifically for elderly users. */
object YasColors {
    val Navy = Color(0xFF0D2B4E)
    val Primary = Color(0xFF14539A)
    val SafeGreen = Color(0xFF157A4A)
    val WarnAmber = Color(0xFFC47A00)
    val DangerRed = Color(0xFFC62828)
    val SurfaceBg = Color(0xFFF4F7FB)
    val CardWhite = Color(0xFFFFFFFF)
    val TextDark = Color(0xFF102033)
    val TextMuted = Color(0xFF4A5D73)
}

private val LightColors = lightColorScheme(
    primary = YasColors.Primary,
    onPrimary = Color.White,
    background = YasColors.SurfaceBg,
    surface = YasColors.CardWhite,
    onBackground = YasColors.TextDark,
    onSurface = YasColors.TextDark,
    error = YasColors.DangerRed,
)

private val ElderlyTypography = Typography(
    headlineLarge = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 34.sp),
    headlineMedium = TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Bold, lineHeight = 29.sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
    bodyLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Normal, lineHeight = 25.sp),
    bodyMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun YasGuardTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = ElderlyTypography,
        content = content,
    )
}
