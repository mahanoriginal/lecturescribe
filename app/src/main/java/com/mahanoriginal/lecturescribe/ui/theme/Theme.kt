package com.mahanoriginal.lecturescribe.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font as GoogleFontRef
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.unit.sp
import com.mahanoriginal.lecturescribe.R
import com.mahanoriginal.lecturescribe.domain.model.ThemeMode

val PaperBackground = Color(0xFFFAF7F0)
val PaperSurface = Color(0xFFFFFFFF)
val PaperSurfaceVariant = Color(0xFFF2EDE2)
val InkPrimary = Color(0xFF1C1B17)
val InkSecondary = Color(0xFF57534E)
val DeepTeal = Color(0xFF0F766E)
val DeepTealLight = Color(0xFFCCFBF1)
val DeepTealDarkText = Color(0xFF115E59)
val PaperOutline = Color(0xFFE5DFD3)
val AcademicError = Color(0xFFB91C1C)
val AcademicErrorContainer = Color(0xFFFEE2E2)
val AcademicAmber = Color(0xFFB45309)
val AcademicAmberContainer = Color(0xFFFEF3C7)

val DarkPaperBackground = Color(0xFF141311)
val DarkPaperSurface = Color(0xFF1E1C19)
val DarkPaperSurfaceVariant = Color(0xFF2A2723)
val DarkInkPrimary = Color(0xFFF5F2EB)
val DarkInkSecondary = Color(0xFFA8A29E)
val DarkTeal = Color(0xFF2DD4BF)
val DarkTealContainer = Color(0xFF134E4A)
val DarkOutline = Color(0xFF3A3631)

private val LightColors = lightColorScheme(
    primary = DeepTeal,
    onPrimary = Color.White,
    primaryContainer = DeepTealLight,
    onPrimaryContainer = DeepTealDarkText,
    secondary = Color(0xFF44403C),
    onSecondary = Color.White,
    secondaryContainer = PaperSurfaceVariant,
    onSecondaryContainer = InkPrimary,
    background = PaperBackground,
    onBackground = InkPrimary,
    surface = PaperSurface,
    onSurface = InkPrimary,
    surfaceVariant = PaperSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    outline = PaperOutline,
    outlineVariant = PaperOutline,
    error = AcademicError,
    onError = Color.White,
    errorContainer = AcademicErrorContainer,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = DarkTeal,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = DarkTealContainer,
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFD6D3D1),
    onSecondary = Color(0xFF1C1917),
    secondaryContainer = DarkPaperSurfaceVariant,
    onSecondaryContainer = DarkInkPrimary,
    background = DarkPaperBackground,
    onBackground = DarkInkPrimary,
    surface = DarkPaperSurface,
    onSurface = DarkInkPrimary,
    surfaceVariant = DarkPaperSurfaceVariant,
    onSurfaceVariant = DarkInkSecondary,
    outline = DarkOutline,
    outlineVariant = DarkOutline,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF7F1D1D),
    onErrorContainer = Color(0xFFFEE2E2)
)

private val googleFontProvider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.com_google_android_gms_fonts_certs
)

private val vazirmatnFont = GoogleFont("Vazirmatn")

// Primary bilingual font family: Vazirmatn via Google Fonts with bundled offline NotoSansArabic + Inter fallback.
val LectureFontFamily = FontFamily(
    GoogleFontRef(googleFont = vazirmatnFont, fontProvider = googleFontProvider, weight = FontWeight.Normal),
    GoogleFontRef(googleFont = vazirmatnFont, fontProvider = googleFontProvider, weight = FontWeight.Medium),
    GoogleFontRef(googleFont = vazirmatnFont, fontProvider = googleFontProvider, weight = FontWeight.SemiBold),
    GoogleFontRef(googleFont = vazirmatnFont, fontProvider = googleFontProvider, weight = FontWeight.Bold)
)

val LectureTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    titleSmall = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 25.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 22.sp
    ),
    labelLarge = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = LectureFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun LectureScribeTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = LectureTypography,
        content = content
    )
}
