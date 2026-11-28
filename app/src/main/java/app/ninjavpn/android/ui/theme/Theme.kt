package app.ninjavpn.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import app.ninjavpn.android.model.ThemeMode

val NinjaViolet = Color(0xFF7C5CFF)
val NinjaMint = Color(0xFF21E6A4)
val NinjaNavy = Color(0xFF0B0F1A)
val NinjaSurface = Color(0xFF12182B)
val NinjaRed = Color(0xFFFF5A6E)

private val DarkColors = darkColorScheme(
    primary = NinjaViolet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFF2A2450),
    onPrimaryContainer = Color(0xFFE4DEFF),
    secondary = NinjaMint,
    onSecondary = Color(0xFF06251A),
    secondaryContainer = Color(0xFF10382A),
    onSecondaryContainer = Color(0xFFB9FFE3),
    tertiary = NinjaRed,
    background = NinjaNavy,
    onBackground = Color(0xFFEDEFF7),
    surface = NinjaSurface,
    onSurface = Color(0xFFEDEFF7),
    surfaceVariant = Color(0xFF1B2338),
    onSurfaceVariant = Color(0xFFB4BCD2),
    outline = Color(0xFF3A4560),
    error = NinjaRed,
    onError = Color.White
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF5B3BE8),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE6DEFF),
    onPrimaryContainer = Color(0xFF1B1140),
    secondary = Color(0xFF0F9E70),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFC6F5E3),
    onSecondaryContainer = Color(0xFF00291C),
    tertiary = Color(0xFFD33249),
    background = Color(0xFFF7F8FC),
    onBackground = Color(0xFF14161F),
    surface = Color.White,
    onSurface = Color(0xFF14161F),
    surfaceVariant = Color(0xFFEDEFF6),
    onSurfaceVariant = Color(0xFF4A5165),
    outline = Color(0xFFB7BDCC)
)

private val NinjaTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 15.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp
    )
)

@Composable
fun NinjaTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = NinjaTypography,
        content = content
    )
}
