package my.ondi.ui.theme

import android.content.res.Resources
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.format.DateTimeFormatter
import java.util.Locale
import my.ondi.R

// The palette is a kuih stall: pandan green, butterfly pea blue, kaya yellow and kuih lapis pink.
private val Light = lightColorScheme(
    primary = Color(0xFF1B7A45), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFEFD9), onPrimaryContainer = Color(0xFF0A3B20),
    secondary = Color(0xFF3F63D2), onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFEFD9), onSecondaryContainer = Color(0xFF0A3B20),
    tertiary = Color(0xFF8F4E00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDCE4), onTertiaryContainer = Color(0xFF5C0F26),
    error = Color(0xFFC22040), onError = Color.White,
    errorContainer = Color(0xFFFFDCE1), onErrorContainer = Color(0xFF4F0716),
    background = Color(0xFFEDF7EF), onBackground = Color(0xFF1D2B22),
    surface = Color(0xFFEDF7EF), onSurface = Color(0xFF1D2B22),
    surfaceVariant = Color(0xFFE3EDE5), onSurfaceVariant = Color(0xFF55655B),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color.White,
    surfaceContainerHigh = Color.White, surfaceContainerHighest = Color(0xFFE3EDE5),
    outline = Color(0xFF75877B), outlineVariant = Color(0xFFD5E3D8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF7FDB9F), onPrimary = Color(0xFF04331B),
    primaryContainer = Color(0xFF1C5535), onPrimaryContainer = Color(0xFFCFEFD9),
    secondary = Color(0xFFB3C3FF), onSecondary = Color(0xFF14286B),
    secondaryContainer = Color(0xFF1C5535), onSecondaryContainer = Color(0xFFCFEFD9),
    tertiary = Color(0xFFFFB95C), onTertiary = Color(0xFF482900),
    tertiaryContainer = Color(0xFF5B2030), onTertiaryContainer = Color(0xFFFFDCE4),
    error = Color(0xFFFFB2BC), onError = Color(0xFF670020),
    errorContainer = Color(0xFF72182D), onErrorContainer = Color(0xFFFFDCE1),
    // True black: One UI's default, and it saves power on OLED screens.
    background = Color.Black, onBackground = Color(0xFFE8F1EA),
    surface = Color.Black, onSurface = Color(0xFFE8F1EA),
    surfaceVariant = Color(0xFF2B3630), onSurfaceVariant = Color(0xFFA9B8AE),
    surfaceContainerLowest = Color(0xFF0E1411), surfaceContainerLow = Color(0xFF18211C), surfaceContainer = Color(0xFF18211C),
    surfaceContainerHigh = Color(0xFF212B25), surfaceContainerHighest = Color(0xFF2B3630),
    outline = Color(0xFF85958B), outlineVariant = Color(0xFF33403A),
)

/** Colours Material has no slot for. */
data class OndiColors(
    /** Butterfly pea blue behind the month's total. */
    val hero: Color, val onHero: Color,
    val bar: Color, val barSoft: Color,
    /** The kuih tray. */
    val tray: Color, val onTray: Color, val slot: Color, val slotEdge: Color,
    val kaya: Color, val kayaEdge: Color, val onKaya: Color,
    val primaryEdge: Color,
    /** Alternating kuih lapis layers. */
    val lapis: Color, val lapisSoft: Color,
)

private val LightOndi = OndiColors(
    hero = Color(0xFF3F63D2), onHero = Color.White, bar = Color(0xFF3F63D2), barSoft = Color(0xFFC3D0FA),
    tray = Color(0xFFFFF0C2), onTray = Color(0xFF5A3E00), slot = Color(0xFFFFE08A), slotEdge = Color(0xFFE9B93C),
    kaya = Color(0xFFFFC93C), kayaEdge = Color(0xFFD99A12), onKaya = Color(0xFF3D2900), primaryEdge = Color(0xFF115530),
    lapis = Color(0xFFF2557A), lapisSoft = Color(0xFFFFA3B6),
)

private val DarkOndi = OndiColors(
    hero = Color(0xFF2D49A8), onHero = Color.White, bar = Color(0xFF8FA8FF), barSoft = Color(0xFF3A4A80),
    tray = Color(0xFF33290F), onTray = Color(0xFFFFE3A0), slot = Color(0xFF4B3B12), slotEdge = Color(0xFF7A6020),
    kaya = Color(0xFFFFC93C), kayaEdge = Color(0xFFB57F0C), onKaya = Color(0xFF3D2900), primaryEdge = Color(0xFF3E9A62),
    lapis = Color(0xFFF2557A), lapisSoft = Color(0xFFFFA3B6),
)

private val LocalOndiColors = staticCompositionLocalOf { LightOndi }

/** Dates the way the app's language writes them. */
class Dates(words: Resources) {
    private val locale = Locale.forLanguageTag(words.getString(R.string.locale_tag))
    private val pattern = { id: Int -> DateTimeFormatter.ofPattern(words.getString(id), locale) }
    /** "Fri, 25 Dec". No year: only three months of records are kept. */
    val day: DateTimeFormatter = pattern(R.string.date_day)
    /** "25 Dec 2026", for plans that run for years. */
    val fullDay: DateTimeFormatter = pattern(R.string.date_full)
    val dayShort: DateTimeFormatter = pattern(R.string.date_day_short)
    val month: DateTimeFormatter = pattern(R.string.date_month)
    val monthName: DateTimeFormatter = pattern(R.string.date_month_name)
    val monthShort: DateTimeFormatter = pattern(R.string.date_month_short)
    val time: DateTimeFormatter = pattern(R.string.date_time)
    val weekdayLetter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEEE", locale)
    val isChinese: Boolean = locale.language == "zh"
}

private val LocalDates = staticCompositionLocalOf<Dates> { error("No OndiTheme") }

object OndiTheme {
    val colors: OndiColors
        @Composable get() = LocalOndiColors.current
    val dates: Dates
        @Composable get() = LocalDates.current
}

// Rounded Fredoka for titles and big amounts. Nunito for everything else: its figures are all one width, so columns of prices line up.
private val Fredoka = FontFamily(Font(R.font.fredoka_medium, FontWeight.Medium), Font(R.font.fredoka_semibold, FontWeight.SemiBold))
private val Nunito = FontFamily(
    Font(R.font.nunito_regular, FontWeight.Normal), Font(R.font.nunito_semibold, FontWeight.SemiBold), Font(R.font.nunito_bold, FontWeight.Bold),
)

private fun TextStyle.fredoka(weight: FontWeight = FontWeight.SemiBold) = copy(fontFamily = Fredoka, fontWeight = weight)
private fun TextStyle.nunito(weight: FontWeight = FontWeight.Normal) = copy(fontFamily = Nunito, fontWeight = weight)

private val OndiTypography = Typography().run {
    copy(
        displayLarge = displayLarge.fredoka(), displayMedium = displayMedium.fredoka(), displaySmall = displaySmall.fredoka(),
        headlineLarge = headlineLarge.fredoka(), headlineMedium = headlineMedium.fredoka(), headlineSmall = headlineSmall.fredoka(),
        titleLarge = titleLarge.fredoka(), titleMedium = titleMedium.fredoka(FontWeight.Medium), titleSmall = titleSmall.nunito(FontWeight.Bold),
        bodyLarge = bodyLarge.nunito(), bodyMedium = bodyMedium.nunito(), bodySmall = bodySmall.nunito(),
        labelLarge = labelLarge.nunito(FontWeight.Bold), labelMedium = labelMedium.nunito(FontWeight.SemiBold), labelSmall = labelSmall.nunito(FontWeight.SemiBold),
    )
}

@Composable
fun OndiTheme(dark: Boolean, content: @Composable () -> Unit) {
    val words = LocalResources.current
    val dates = remember(LocalConfiguration.current, words) { Dates(words) }
    CompositionLocalProvider(LocalOndiColors provides if (dark) DarkOndi else LightOndi, LocalDates provides dates) {
        MaterialTheme(
            colorScheme = if (dark) Dark else Light,
            shapes = Shapes(
                small = RoundedCornerShape(14.dp), medium = RoundedCornerShape(20.dp),
                large = RoundedCornerShape(28.dp), extraLarge = RoundedCornerShape(32.dp),
            ),
            // Chinese characters are too dense at 11sp, and their labels are short enough to be bigger.
            typography = if (dates.isChinese) OndiTypography.run { copy(labelSmall = labelSmall.copy(fontSize = 12.sp)) } else OndiTypography,
            content = content,
        )
    }
}
