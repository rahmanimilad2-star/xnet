package com.milad.vpn.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.milad.vpn.R
import androidx.compose.foundation.shape.RoundedCornerShape

/*
 * XNET Design System (UI only).
 * One palette + one ColorScheme per mode; screens read colours from MaterialTheme and only use
 * the semantic accents below (Brand / Cyan / Ok / Warn / Bad) for state colours.
 */

// ------------------------------------------------------------------------------------ accents
internal val Brand = Color(0xFFF5F5F5)
internal val BrandDeep = Color(0xFF2A2A2A)
internal val Cyan = Color(0xFF22D3FF)
internal val CyanDeep = Color(0xFF0E7490)
internal val Steel = Color(0xFFA3A3A3)
internal val SteelDeep = Color(0xFF262626)
internal val Ok = Color(0xFF12B76A)
internal val OkDeep = Color(0xFF0E9F6E)
internal val Warn = Color(0xFFF59E0B)
internal val Bad = Color(0xFFEF4444)

// Shared visual constants used by the redesigned presentation layer.
internal val XnetSurface = Color(0xFF171717)
internal val XnetSurfaceSecondary = Color(0xFF1F1F1F)
internal val XnetPrimaryText = Color(0xFFF5F5F5)
internal val XnetMutedText = Color(0xFFA3A3A3)
internal val XnetCardShape = RoundedCornerShape(28.dp)

/** Shared responsive breakpoint for every app screen. Typography remains accessible. */
internal val LocalXnetCompact = staticCompositionLocalOf { false }
internal val LocalReducedMotion = staticCompositionLocalOf { false }
internal enum class XnetWindowClass { Compact, Medium, Expanded }
internal val LocalXnetWindowClass = staticCompositionLocalOf { XnetWindowClass.Compact }
internal fun xnetWindowClass(widthDp: Int): XnetWindowClass = when {
    widthDp >= 840 -> XnetWindowClass.Expanded
    widthDp >= 600 -> XnetWindowClass.Medium
    else -> XnetWindowClass.Compact
}
// Radius/spacing tokens (audit item 12). Explicit Dp type keeps
// RoundedCornerShape(size = RadiusLg) unambiguous vs the Int-percent overload.
internal val RadiusSm: Dp = 18.dp
internal val RadiusMd: Dp = 24.dp
internal val RadiusLg: Dp = 28.dp
internal val RadiusXl: Dp = 32.dp
internal val SpaceXs: Dp = 4.dp
internal val SpaceSm: Dp = 8.dp
internal val SpaceMd: Dp = 10.dp
internal val SpaceLg: Dp = 14.dp
internal val SpaceXl: Dp = 20.dp
// Theme-aware semantic text colors, contrast >= 4.5:1 on surface in both modes (audit item 2)
@Composable internal fun accentText() = MaterialTheme.colorScheme.onSurface
@Composable internal fun okText() = if (isDarkTheme()) Color(0xFF34D399) else Color(0xFF047857)
@Composable internal fun warnText() = if (isDarkTheme()) Color(0xFFFBBF24) else Color(0xFF92400E)
@Composable internal fun badText() = if (isDarkTheme()) Color(0xFFFFB4B4) else Color(0xFFB91C1C)
internal val XnetFontFamily = FontFamily(
    Font(R.font.noto_sans_arabic_regular, FontWeight.Normal),
    Font(R.font.noto_sans_arabic_bold, FontWeight.Bold),
    Font(R.font.noto_sans_arabic_bold, FontWeight.ExtraBold),
)
internal val XnetTypography = Typography(
    displaySmall = TextStyle(fontFamily = XnetFontFamily, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, lineHeight = 33.sp),
    headlineSmall = TextStyle(fontFamily = XnetFontFamily, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, lineHeight = 25.sp),
    titleMedium = TextStyle(fontFamily = XnetFontFamily, fontWeight = FontWeight.Bold, fontSize = 14.5.sp, lineHeight = 21.sp),
    bodyLarge = TextStyle(fontFamily = XnetFontFamily, fontSize = 14.sp, lineHeight = 21.sp),
    bodyMedium = TextStyle(fontFamily = XnetFontFamily, fontSize = 12.5.sp, lineHeight = 19.sp),
    bodySmall = TextStyle(fontFamily = XnetFontFamily, fontSize = 11.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontFamily = XnetFontFamily, fontWeight = FontWeight.Bold, fontSize = 12.5.sp, lineHeight = 19.sp),
)

internal fun isCompactLayout(widthDp: Int, heightDp: Int, fontScale: Float): Boolean =
    widthDp < 380 || heightDp < 760 || fontScale >= 1.15f

// ------------------------------------------------------------------------------------ schemes
private val XnetDark = darkColorScheme(
    primary = Color(0xFFF5F5F5),
    onPrimary = Color(0xFF0A0A0A),
    primaryContainer = Color(0xFF262626),
    onPrimaryContainer = Color(0xFFF5F5F5),
    secondary = Color(0xFFD4D4D4),
    onSecondary = Color(0xFF111111),
    secondaryContainer = Color(0xFF262626),
    onSecondaryContainer = Color(0xFFF5F5F5),
    tertiary = Cyan,
    onTertiary = Color(0xFF062A33),
    tertiaryContainer = Color(0xFF12333B),
    onTertiaryContainer = Color(0xFFA5F3FC),
    background = Color.Black,
    onBackground = Color(0xFFF5F5F5),
    surface = Color(0xFF111111),
    onSurface = Color(0xFFF5F5F5),
    surfaceVariant = Color(0xFF1F1F1F),
    onSurfaceVariant = Color(0xFFA3A3A3),
    outline = Color(0xFF333333),
    outlineVariant = Color(0xFF242424),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF111111),
    surfaceContainer = Color(0xFF171717),
    surfaceContainerHigh = Color(0xFF1E1E1E),
    surfaceContainerHighest = Color(0xFF262626),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFFF5F5F5),
    inverseOnSurface = Color(0xFF111111),
    error = Bad,
    onError = Color.White,
)
private val XnetLight = lightColorScheme(
    primary = Color(0xFF171717),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE7E7E7),
    onPrimaryContainer = Color(0xFF171717),
    secondary = Color(0xFF404040),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEDEDED),
    onSecondaryContainer = Color(0xFF262626),
    tertiary = Color(0xFF0E7490),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE0F2F7),
    onTertiaryContainer = Color(0xFF164E63),
    background = Color(0xFFF7F7F7),
    onBackground = Color(0xFF171717),
    surface = Color.White,
    onSurface = Color(0xFF171717),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF5F5F5F),
    outline = Color(0xFFCFCFCF),
    outlineVariant = Color(0xFFE3E3E3),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF4F4F4),
    surfaceContainerHigh = Color(0xFFEEEEEE),
    surfaceContainerHighest = Color(0xFFE5E5E5),
    surfaceTint = Color.Transparent,
    inverseSurface = Color(0xFF171717),
    inverseOnSurface = Color(0xFFF5F5F5),
    error = Bad,
    onError = Color.White,
)
internal val XnetShapes = Shapes(
    extraSmall = RoundedCornerShape(18.dp),
    small = RoundedCornerShape(22.dp),
    medium = RoundedCornerShape(26.dp),
    large = RoundedCornerShape(30.dp),
    extraLarge = RoundedCornerShape(32.dp),
)
@Composable
fun AppTheme(darkTheme: Boolean = true, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) XnetDark else XnetLight, typography = XnetTypography, shapes = XnetShapes) {
        // Paint the whole window so both modes cover every pixel (behind status/navigation bars too).
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
    }
}

/** Dark input containers with a thin blue outline. */
@Composable
internal fun xnetFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = MaterialTheme.colorScheme.primary,
    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
    cursorColor = MaterialTheme.colorScheme.primary,
    focusedLabelColor = MaterialTheme.colorScheme.primary,
    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
)

@Composable
internal fun muted(): Color {
    val dark = isDarkTheme()
    return if (dark) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        Color(0xFF525252)
    }
}

/** Theme-aware structural colors. Never reuse the dark palette in Light mode. */
@Composable
internal fun xnetBorder() = MaterialTheme.colorScheme.outline

@Composable
internal fun xnetGrid() = MaterialTheme.colorScheme.outlineVariant

@Composable
internal fun isDarkTheme() = MaterialTheme.colorScheme.background.luminance() < 0.5f

/**
 * Solid (fully opaque) surfaces for the Servers screen. Every value is a literal ARGB colour, never a
 * low-alpha overlay, so cards cannot blend into the page background in either theme.
 */
internal class ServerPalette(
    val cardSurface: Color, val cardBorder: Color, val iconTile: Color,
    val selectedSurface: Color, val selectedBorder: Color, val accent: Color,
    val autoSurface: Color, val autoSurfaceSelected: Color, val autoBorder: Color, val autoBorderSelected: Color,
    val autoOnSurface: Color, val autoMuted: Color, val autoChip: Color,
    val okText: Color, val okBorder: Color, val okChip: Color,
    val errSurface: Color, val errBorder: Color, val errText: Color, val errChip: Color,
    val headerStart: Color, val headerEnd: Color, val headerBorder: Color,
)

private val ServerPaletteDark = ServerPalette(
    cardSurface = Color(0xFF171717), cardBorder = Color(0xFF2A2A2A), iconTile = Color(0xFF242424),
    selectedSurface = Color(0xFF242424), selectedBorder = Color(0xFFF5F5F5), accent = Cyan,
    autoSurface = Color(0xFF171717), autoSurfaceSelected = Color(0xFF242424),
    autoBorder = Color(0xFF333333), autoBorderSelected = Color(0xFFF5F5F5),
    autoOnSurface = Color(0xFFF5F5F5), autoMuted = Color(0xFFA3A3A3), autoChip = Color(0xFF2A2A2A),
    okText = Color(0xFF67E8F9), okBorder = Color(0xFF155E75), okChip = Color(0xFF12333B),
    errSurface = Color(0xFF2A1518), errBorder = Color(0xFF8E3A3A), errText = Color(0xFFFFB4B4), errChip = Color(0xFF3A1E22),
    headerStart = Color(0xFF1E1E1E), headerEnd = Color(0xFF111111), headerBorder = Color(0xFF2A2A2A),
)

private val ServerPaletteLight = ServerPalette(
    cardSurface = Color.White, cardBorder = Color(0xFFE3E3E3), iconTile = Color(0xFFF0F0F0),
    selectedSurface = Color(0xFFF0F0F0), selectedBorder = Color(0xFF171717), accent = Color(0xFF0E7490),
    autoSurface = Color.White, autoSurfaceSelected = Color(0xFFF0F0F0),
    autoBorder = Color(0xFFE3E3E3), autoBorderSelected = Color(0xFF171717),
    autoOnSurface = Color(0xFF171717), autoMuted = Color(0xFF5F5F5F), autoChip = Color.White,
    okText = Color(0xFF0E7490), okBorder = Color(0xFF67E8F9), okChip = Color(0xFFE0F2F7),
    errSurface = Color(0xFFFDECEC), errBorder = Color(0xFFE08A8A), errText = Color(0xFF9B1C1C), errChip = Color(0xFFFAD4D4),
    headerStart = Color.White, headerEnd = Color(0xFFF4F4F4), headerBorder = Color(0xFFE3E3E3),
)

@Composable
internal fun serverPalette(): ServerPalette = if (isDarkTheme()) ServerPaletteDark else ServerPaletteLight

/** Shared card outline: a thin cyan-to-blue gradient line. */
@Composable
internal fun glassBorder(strength: Float = 1f): BorderStroke =
    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = strength.coerceIn(0f, 1f)))

// ----------------------------------------------------------------------------------- backdrop
/** Calm true-black backdrop: one barely-visible neutral lift, no grid or decorative noise. */
@Composable
internal fun HomeBackdrop(accent: Color, strength: Float) {
    val dark = isDarkTheme()
    val lift = if (dark) Color.White.copy(alpha = 0.035f) else Color.Black.copy(alpha = 0.025f)
    val halo = accent.copy(alpha = (if (dark) 0.055f else 0.035f) * strength.coerceIn(0f, 1f))
    Canvas(Modifier.fillMaxSize()) {
        drawRect(
            Brush.radialGradient(
                listOf(lift, Color.Transparent),
                center = Offset(size.width / 2f, -size.height * 0.08f),
                radius = size.width * 1.05f,
            ),
        )
        drawRect(
            Brush.radialGradient(
                listOf(halo, Color.Transparent),
                center = Offset(size.width / 2f, size.height * 0.38f),
                radius = size.width * 0.72f,
            ),
        )
    }
}
