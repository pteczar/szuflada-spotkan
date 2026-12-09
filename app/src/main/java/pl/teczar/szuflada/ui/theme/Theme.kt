package pl.teczar.szuflada.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SzufladaColors {

    private var darkMode by mutableStateOf(false)

    /** Ustawiane raz na kompozycję przez [SzufladaTheme]; zmiana przerysowuje cały interfejs. */
    fun applyDarkMode(value: Boolean) {
        if (darkMode != value) darkMode = value
    }

    val isDark: Boolean get() = darkMode

    val Ink: Color get() = if (darkMode) Color(0xFFEDEFE7) else Color(0xFF1C201D)
    val InkMuted: Color get() = if (darkMode) Color(0xFFAEB4AA) else Color(0xFF535953)
    val Surface: Color get() = if (darkMode) Color(0xFF141613) else Color(0xFFFAFBF7)
    val SurfaceTablet: Color get() = if (darkMode) Color(0xFF141613) else Color(0xFFF7F8F4)
    val SurfacePhone: Color get() = if (darkMode) Color(0xFF101210) else Color(0xFFFFFEFA)
    val BorderSoft: Color get() = if (darkMode) Color(0xFF4A5048) else Color(0xFFBABEB6)

    // Tło wyłączonej akcji głównej: biel na tym tle ma 5,1:1 w jasnym motywie (A15 wymagał ≥3:1).
    val BorderDisabled: Color get() = if (darkMode) Color(0xFF6E746C) else Color(0xFF6A6F67)
    // W ciemnym motywie obwódki muszą być jaśniejsze: na Highlight #23271F #7C8378 dawało
    // 3,9:1 (technicznie OK, wizualnie „duch”), a #8E958B daje 4,9:1 i czyta się jak linia.
    val BorderStrong: Color get() = if (darkMode) Color(0xFF8E958B) else Color(0xFF656A64)
    val Highlight: Color get() = if (darkMode) Color(0xFF23271F) else Color(0xFFEAEDE5)

    // Tło trafienia w transkrypcie (A13): stonowana oliwka, czytelna na E Ink.
    // Nie może być jaskrawa — na czytniku żółty i pomarańczowy „świecą".
    val SearchHit: Color get() = if (darkMode) Color(0xFF33402A) else Color(0xFFDCE3CB)
    val SearchHitBorder: Color get() = if (darkMode) Color(0xFFA3B37C) else Color(0xFF77815F)
    /**
     * Kolor treści na wypełnieniu [Ink]. W ciemnym motywie atrament jest jasny, więc biały
     * napis na nim byłby nieczytelny — wtedy tekst robi się ciemny.
     */
    val OnInk: Color get() = if (darkMode) Color(0xFF141613) else Color(0xFFFFFFFF)
    val Record: Color get() = if (darkMode) Color(0xFFE3705A) else Color(0xFF963D26)
    val OnRecord: Color get() = if (darkMode) Color(0xFF161614) else Color(0xFFFFFFFF)
    val Danger: Color get() = if (darkMode) Color(0xFFF08A6A) else Color(0xFF8C2F1B)
    val Ok: Color get() = if (darkMode) Color(0xFF86C79F) else Color(0xFF2E5B3E)
}

/**
 * Schematy budujemy przy każdej kompozycji: kolory są teraz dynamiczne (jasny/ciemny),
 * a `val` policzony raz przy starcie trzymałby paletę z chwili uruchomienia aplikacji.
 */
private fun lightScheme() = lightColorScheme(
    primary = SzufladaColors.Ink,
    onPrimary = Color.White,
    secondary = SzufladaColors.InkMuted,
    onSecondary = Color.White,
    background = SzufladaColors.Surface,
    onBackground = SzufladaColors.Ink,
    surface = SzufladaColors.Surface,
    onSurface = SzufladaColors.Ink,
    surfaceVariant = SzufladaColors.Highlight,
    onSurfaceVariant = SzufladaColors.InkMuted,
    // Material3 domyślnie wstawia tu fiolet — na E Ink i w tej palecie jest niedopuszczalny.
    secondaryContainer = SzufladaColors.Highlight,
    onSecondaryContainer = SzufladaColors.Ink,
    tertiaryContainer = SzufladaColors.Highlight,
    onTertiaryContainer = SzufladaColors.Ink,
    surfaceContainerHighest = SzufladaColors.Highlight,
    surfaceContainerHigh = SzufladaColors.Surface,
    surfaceContainer = SzufladaColors.Surface,
    surfaceContainerLow = SzufladaColors.Surface,
    surfaceTint = SzufladaColors.Ink,
    inverseSurface = SzufladaColors.Ink,
    inverseOnSurface = Color.White,
    outline = SzufladaColors.BorderStrong,
    outlineVariant = SzufladaColors.BorderSoft,
    error = SzufladaColors.Danger,
    errorContainer = SzufladaColors.Highlight,
    onErrorContainer = SzufladaColors.Danger
)

private fun darkScheme() = darkColorScheme(
    primary = SzufladaColors.Ink,
    onPrimary = Color(0xFF141613),
    secondary = SzufladaColors.InkMuted,
    onSecondary = Color(0xFF141613),
    background = SzufladaColors.Surface,
    onBackground = SzufladaColors.Ink,
    surface = SzufladaColors.Surface,
    onSurface = SzufladaColors.Ink,
    surfaceVariant = SzufladaColors.Highlight,
    onSurfaceVariant = SzufladaColors.InkMuted,
    secondaryContainer = SzufladaColors.Highlight,
    onSecondaryContainer = SzufladaColors.Ink,
    tertiaryContainer = SzufladaColors.Highlight,
    onTertiaryContainer = SzufladaColors.Ink,
    surfaceContainerHighest = SzufladaColors.Highlight,
    surfaceContainerHigh = SzufladaColors.Surface,
    surfaceContainer = SzufladaColors.Surface,
    surfaceContainerLow = SzufladaColors.Surface,
    surfaceTint = SzufladaColors.Ink,
    inverseSurface = SzufladaColors.Ink,
    inverseOnSurface = Color(0xFF141613),
    outline = SzufladaColors.BorderStrong,
    outlineVariant = SzufladaColors.BorderSoft,
    error = SzufladaColors.Danger,
    errorContainer = SzufladaColors.Highlight,
    onErrorContainer = SzufladaColors.Danger
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 28.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelMedium = TextStyle(fontSize = 13.sp, lineHeight = 18.sp)
)

@Composable
fun SzufladaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    // Ciemny wariant jest opcjonalny: na BOOX-ie odświeżanie czerni zostawia smugi,
    // więc domyślnie wybieramy to, co ustawi system, a użytkownik może wymusić jasny.
    SzufladaColors.applyDarkMode(darkTheme)
    MaterialTheme(
        colorScheme = if (darkTheme) darkScheme() else lightScheme(),
        typography = AppTypography,
        content = content
    )
}
