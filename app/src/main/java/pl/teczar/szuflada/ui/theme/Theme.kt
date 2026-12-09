package pl.teczar.szuflada.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object SzufladaColors {
    val Ink = Color(0xFF1C201D)
    val InkMuted = Color(0xFF535953)
    val Surface = Color(0xFFFAFBF7)
    val SurfaceTablet = Color(0xFFF7F8F4)
    val SurfacePhone = Color(0xFFFFFEFA)
    val BorderSoft = Color(0xFFBABEB6)
    // Tło wyłączonej akcji głównej: biel na tym tle ma 5,1:1 (A15 wymagał ≥3:1,
    // wcześniej było 1,89:1 na BorderSoft).
    val BorderDisabled = Color(0xFF6A6F67)
    val BorderStrong = Color(0xFF656A64)
    val Highlight = Color(0xFFEAEDE5)
    // Tło trafienia w transkrypcie (A13): stonowana oliwka, czytelna na E Ink.
    // Nie może być jaskrawa — na czytniku żółty i pomarańczowy „świecą".
    val SearchHit = Color(0xFFDCE3CB)
    val SearchHitBorder = Color(0xFF77815F)
    val Record = Color(0xFF963D26)
    val OnRecord = Color(0xFFFFFFFF)
    val Danger = Color(0xFF8C2F1B)
    val Ok = Color(0xFF2E5B3E)
}

private val LightScheme = lightColorScheme(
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
fun SzufladaTheme(content: @Composable () -> Unit) {
    // Motyw jasny w obu trybach: E Ink nie ma trybu ciemnego, a spójność
    // kontrastu jest wymagana na obu urządzeniach.
    MaterialTheme(
        colorScheme = LightScheme,
        typography = AppTypography,
        content = content
    )
}
