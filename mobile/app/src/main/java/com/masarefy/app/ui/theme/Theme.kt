package com.masarefy.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.masarefy.app.R

// القيم من الهوية البصرية (brand/tokens.json)
@Immutable
data class BrandColors(
    val brand: Color, val brandStrong: Color, val brandSoft: Color, val onBrand: Color,
    val accent: Color, val accentInk: Color, val inkOnAccent: Color,
    val surface100: Color, val surface200: Color, val surface300: Color,
    val border: Color, val borderStrong: Color, val ink: Color, val inkMuted: Color,
    val positive: Color, val warning: Color, val danger: Color,
)

val LightBrand = BrandColors(
    brand = Color(0xFF0B6B5C), brandStrong = Color(0xFF0A4D43), brandSoft = Color(0xFFDCEFEA), onBrand = Color(0xFFFFFFFF),
    accent = Color(0xFFE8A33D), accentInk = Color(0xFF8A5A12), inkOnAccent = Color(0xFF12201D),
    surface100 = Color(0xFFF7F5EE), surface200 = Color(0xFFFFFFFF), surface300 = Color(0xFFEEEBE1),
    border = Color(0xFFDAD6C9), borderStrong = Color(0xFF7D8A84), ink = Color(0xFF12201D), inkMuted = Color(0xFF56645F),
    positive = Color(0xFF17703E), warning = Color(0xFF8F5B00), danger = Color(0xFFB42318),
)

val DarkBrand = BrandColors(
    brand = Color(0xFF2BB39A), brandStrong = Color(0xFF0F4A40), brandSoft = Color(0xFF12352F), onBrand = Color(0xFF062520),
    accent = Color(0xFFF0B65A), accentInk = Color(0xFFF0B65A), inkOnAccent = Color(0xFF12201D),
    surface100 = Color(0xFF0E1715), surface200 = Color(0xFF16221F), surface300 = Color(0xFF1F2D2A),
    border = Color(0xFF2C3D39), borderStrong = Color(0xFF5E716B), ink = Color(0xFFEEF3F1), inkMuted = Color(0xFFA3B3AE),
    positive = Color(0xFF4CC984), warning = Color(0xFFF2B84B), danger = Color(0xFFFF8A80),
)

val LocalBrand = staticCompositionLocalOf { LightBrand }

val PlexArabic = FontFamily(
    Font(R.font.plex_arabic_400, FontWeight.Normal),
    Font(R.font.plex_arabic_600, FontWeight.SemiBold),
    Font(R.font.plex_arabic_700, FontWeight.Bold),
)

private fun style(size: Int, line: Int, weight: FontWeight) =
    TextStyle(fontFamily = PlexArabic, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight)

val MasarefyTypography = Typography(
    displaySmall = style(36, 44, FontWeight.Bold),          // amount-xl
    headlineMedium = style(28, 36, FontWeight.Bold),        // h1
    headlineSmall = style(22, 30, FontWeight.SemiBold),     // h2
    titleLarge = style(22, 30, FontWeight.SemiBold),
    titleMedium = style(18, 26, FontWeight.SemiBold),       // h3
    titleSmall = style(16, 24, FontWeight.SemiBold),        // amount
    bodyLarge = style(16, 26, FontWeight.Normal),           // body
    bodyMedium = style(14, 22, FontWeight.Normal),          // body-sm
    bodySmall = style(12, 18, FontWeight.Normal),
    labelLarge = style(14, 20, FontWeight.SemiBold),        // label
    labelMedium = style(12, 18, FontWeight.Medium),         // caption
    labelSmall = style(11, 16, FontWeight.Medium),
)

val MasarefyShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),     // radius-sm
    medium = RoundedCornerShape(14.dp),   // radius-md
    large = RoundedCornerShape(22.dp),    // radius-lg
    extraLarge = RoundedCornerShape(22.dp),
)

@Composable
fun MasarefyTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val b = if (dark) DarkBrand else LightBrand
    val scheme = if (dark) {
        darkColorScheme(
            primary = b.brand, onPrimary = b.onBrand, primaryContainer = b.brandSoft, onPrimaryContainer = b.ink,
            secondary = b.accent, onSecondary = b.inkOnAccent, secondaryContainer = b.brandSoft, onSecondaryContainer = b.ink,
            tertiary = b.accent, onTertiary = b.inkOnAccent, background = b.surface100, onBackground = b.ink,
            surface = b.surface200, onSurface = b.ink, surfaceVariant = b.surface300, onSurfaceVariant = b.inkMuted,
            surfaceContainer = b.surface200, surfaceContainerHigh = b.surface200, surfaceContainerLow = b.surface100,
            outline = b.borderStrong, outlineVariant = b.border, error = b.danger, onError = Color(0xFF2A0705),
        )
    } else {
        lightColorScheme(
            primary = b.brand, onPrimary = b.onBrand, primaryContainer = b.brandSoft, onPrimaryContainer = b.ink,
            secondary = b.accent, onSecondary = b.inkOnAccent, secondaryContainer = b.brandSoft, onSecondaryContainer = b.ink,
            tertiary = b.accent, onTertiary = b.inkOnAccent, background = b.surface100, onBackground = b.ink,
            surface = b.surface200, onSurface = b.ink, surfaceVariant = b.surface300, onSurfaceVariant = b.inkMuted,
            surfaceContainer = b.surface200, surfaceContainerHigh = b.surface200, surfaceContainerLow = b.surface100,
            outline = b.borderStrong, outlineVariant = b.border, error = b.danger, onError = Color.White,
        )
    }
    // التطبيق عربي بالكامل: RTL دائمًا حتى لو لغة الموبايل إنجليزي
    CompositionLocalProvider(LocalBrand provides b, LocalLayoutDirection provides LayoutDirection.Rtl) {
        MaterialTheme(colorScheme = scheme, typography = MasarefyTypography, shapes = MasarefyShapes, content = content)
    }
}
