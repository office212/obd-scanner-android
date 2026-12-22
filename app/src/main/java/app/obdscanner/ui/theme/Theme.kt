package app.obdscanner.ui.theme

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

object AppColors {
    val Good = Color(0xFF4FD1A5)
    val Idle = Color(0xFFFFB547)
    val Bad = Color(0xFFFF6B6B)
    val Info = Color(0xFF6CB4FF)
    val Sim = Color(0xFF9C8CFF)
    val Muted = Color(0xFF8A96A3)
}

private val Dark = darkColorScheme(
    primary = AppColors.Good,
    onPrimary = Color(0xFF00281C),
    secondary = AppColors.Idle,
    onSecondary = Color(0xFF2B1A00),
    tertiary = AppColors.Info,
    error = AppColors.Bad,
    background = Color(0xFF0E1114),
    onBackground = Color(0xFFE6EAEE),
    surface = Color(0xFF0E1114),
    onSurface = Color(0xFFE6EAEE),
    surfaceVariant = Color(0xFF1A2027),
    onSurfaceVariant = Color(0xFFB4BEC8),
    surfaceContainer = Color(0xFF161B20),
    surfaceContainerHigh = Color(0xFF1C232A),
    surfaceContainerHighest = Color(0xFF232B33),
    surfaceContainerLow = Color(0xFF13171B),
    outline = Color(0xFF3A444F),
    outlineVariant = Color(0xFF2A323B),
)

private val Light = lightColorScheme(
    primary = Color(0xFF00876A),
    secondary = Color(0xFFB36B00),
    tertiary = Color(0xFF1E6FBF),
    error = Color(0xFFC62828),
)

private val Numbers = FontFamily.Default

val AppTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.SemiBold, fontFamily = Numbers),
        displayMedium = t.displayMedium.copy(fontWeight = FontWeight.SemiBold, fontFamily = Numbers),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Huge readable number style for gauges. */
val GaugeNumber = TextStyle(fontSize = 40.sp, fontWeight = FontWeight.Bold, fontFamily = Numbers)

@Composable
fun ObdTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    // Dark by default: this app is mostly used in a car, often at night.
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = AppTypography, content = content)
}
