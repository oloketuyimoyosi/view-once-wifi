@file:OptIn(ExperimentalTextApi::class)

package app.viewonce.wifi.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.viewonce.wifi.R

/*
 * "Night signal" design system with swappable accent themes.
 *
 * Accent themes change the *brand*: hero gradient, glow, primary colour and the Share orb.
 * Status colours never change, so they keep their meaning in every theme:
 *   green = time left / OK     amber = running low     red = ending / danger     data = its own hue
 */

// Fixed semantic + neutral colours
val Teal = Color(0xFF0E7C66)       // brief's primary
val Mint = Color(0xFF2EE6B6)
val Emerald = Color(0xFF12B886)
val Cyan = Color(0xFF38BDF8)
val Amber = Color(0xFFF5A524)
val Coral = Color(0xFFEF4E43)
val Danger = Color(0xFFC8372D)     // brief's danger
val Ink = Color(0xFF1B1F2A)        // brief's ink
val Night = Color(0xFF07121A)
val Deep = Color(0xFF0C2A33)
val Violet = Color(0xFF8B7CF6)

enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** One accent theme. Light/dark pairs are chosen for contrast (WCAG AA on their surfaces). */
@Immutable
data class Accent(
    val id: String,
    val label: String,
    val lightPrimary: Color,
    val darkPrimary: Color,
    val onDarkPrimary: Color,
    val lightContainer: Color,
    val darkContainer: Color,
    val onLightContainer: Color,
    val onDarkContainer: Color,
    val glow: Color,
    val orbStart: Color,
    val orbEnd: Color,
    val heroLight: List<Color>,
    val heroDark: List<Color>,
    /** Data colour, chosen to stay distinct from this theme's brand colour. */
    val dataLight: Color,
    val dataDark: Color,
)

object Accents {
    val SIGNAL = Accent(
        "SIGNAL", "Signal",
        lightPrimary = Teal, darkPrimary = Mint, onDarkPrimary = Color(0xFF003828),
        lightContainer = Color(0xFFCFF5EA), darkContainer = Color(0xFF0B4F42),
        onLightContainer = Color(0xFF003828), onDarkContainer = Color(0xFFC4F7E8),
        glow = Mint, orbStart = Mint, orbEnd = Teal,
        heroLight = listOf(Night, Deep, Teal), heroDark = listOf(Color(0xFF050C11), Color(0xFF0A2129), Color(0xFF0B5A4C)),
        dataLight = Color(0xFF0B8FD8), dataDark = Cyan,
    )
    val OCEAN = Accent(
        "OCEAN", "Ocean",
        lightPrimary = Color(0xFF1D5FD8), darkPrimary = Color(0xFF7CB4FF), onDarkPrimary = Color(0xFF00214F),
        lightContainer = Color(0xFFDCE8FF), darkContainer = Color(0xFF15386E),
        onLightContainer = Color(0xFF00214F), onDarkContainer = Color(0xFFD8E5FF),
        glow = Color(0xFF7DD3FC), orbStart = Color(0xFF38BDF8), orbEnd = Color(0xFF1D4ED8),
        heroLight = listOf(Color(0xFF050B1A), Color(0xFF0B2447), Color(0xFF1D4ED8)),
        heroDark = listOf(Color(0xFF03060F), Color(0xFF081A36), Color(0xFF16399E)),
        dataLight = Color(0xFF7C5CE0), dataDark = Color(0xFFB8A6FF),
    )
    val SUNSET = Accent(
        "SUNSET", "Sunset",
        lightPrimary = Color(0xFFB4470F), darkPrimary = Color(0xFFFFA36C), onDarkPrimary = Color(0xFF3D1500),
        lightContainer = Color(0xFFFFE1CF), darkContainer = Color(0xFF6A2A0C),
        onLightContainer = Color(0xFF3D1500), onDarkContainer = Color(0xFFFFDCC8),
        glow = Color(0xFFFFB86B), orbStart = Color(0xFFFFB347), orbEnd = Color(0xFFD9480F),
        heroLight = listOf(Color(0xFF160A0D), Color(0xFF3B1421), Color(0xFFB4470F)),
        heroDark = listOf(Color(0xFF0B0507), Color(0xFF2A0E18), Color(0xFF8A330B)),
        dataLight = Color(0xFF0B8FD8), dataDark = Cyan,
    )
    val GRAPE = Accent(
        "GRAPE", "Grape",
        lightPrimary = Color(0xFF6D3FD9), darkPrimary = Color(0xFFC3AEFF), onDarkPrimary = Color(0xFF270A62),
        lightContainer = Color(0xFFE9DEFF), darkContainer = Color(0xFF41208F),
        onLightContainer = Color(0xFF270A62), onDarkContainer = Color(0xFFEADDFF),
        glow = Color(0xFFD0BCFF), orbStart = Color(0xFFC084FC), orbEnd = Color(0xFF6D28D9),
        heroLight = listOf(Color(0xFF0E0718), Color(0xFF2A1450), Color(0xFF6D28D9)),
        heroDark = listOf(Color(0xFF07040D), Color(0xFF1C0D38), Color(0xFF4C1D95)),
        dataLight = Color(0xFF0B8FD8), dataDark = Cyan,
    )
    val GRAPHITE = Accent(
        "GRAPHITE", "Graphite",
        lightPrimary = Color(0xFF2B3440), darkPrimary = Color(0xFFE3E8EE), onDarkPrimary = Color(0xFF151A20),
        lightContainer = Color(0xFFE3E8EE), darkContainer = Color(0xFF333C47),
        onLightContainer = Color(0xFF151A20), onDarkContainer = Color(0xFFE3E8EE),
        glow = Color(0xFFE6EDF3), orbStart = Color(0xFF6B7785), orbEnd = Color(0xFF1F2630),
        heroLight = listOf(Color(0xFF050608), Color(0xFF151A20), Color(0xFF3A4452)),
        heroDark = listOf(Color(0xFF000000), Color(0xFF0D1014), Color(0xFF262D36)),
        dataLight = Color(0xFF0B8FD8), dataDark = Cyan,
    )
    val all = listOf(SIGNAL, OCEAN, SUNSET, GRAPE, GRAPHITE)
    fun byId(id: String?) = all.firstOrNull { it.id == id } ?: SIGNAL
}

@Immutable
data class ExtraColors(
    val success: Color,
    val warning: Color,
    val danger: Color,
    val onDanger: Color,
    val data: Color,
    val qrBackground: Color,
    val qrForeground: Color,
    val subtle: Color,
    val glow: Color,
    val heroStart: Color,
    val heroMid: Color,
    val heroEnd: Color,
    val onHero: Color,
    val onHeroMuted: Color,
    val orbStart: Color,
    val orbEnd: Color,
) {
    val heroBrush: Brush get() = Brush.linearGradient(listOf(heroStart, heroMid, heroEnd))
    val orbBrush: Brush get() = Brush.linearGradient(listOf(orbStart, orbEnd))
    val dangerBrush: Brush get() = Brush.linearGradient(listOf(Coral, danger))
}

private fun extraFor(accent: Accent, dark: Boolean, pureBlack: Boolean): ExtraColors {
    val hero = if (dark) accent.heroDark else accent.heroLight
    return ExtraColors(
        success = if (dark) Mint else Color(0xFF0E9F7A),
        warning = if (dark) Color(0xFFFFC14D) else Color(0xFFD88A00),
        danger = if (dark) Color(0xFFFF6B5E) else Danger,
        onDanger = if (dark) Color(0xFF2A0603) else Color.White,
        data = if (dark) accent.dataDark else accent.dataLight,
        qrBackground = Color.White,
        qrForeground = Ink,
        subtle = if (dark) (if (pureBlack) Color(0xFF111316) else Color(0xFF15232B)) else Color(0xFFEEF3F1),
        glow = accent.glow,
        heroStart = if (dark && pureBlack) Color.Black else hero[0],
        heroMid = hero[1],
        heroEnd = hero[2],
        onHero = Color.White,
        onHeroMuted = Color(0xB3FFFFFF),
        orbStart = accent.orbStart,
        orbEnd = accent.orbEnd,
    )
}

private val BaseLight = lightColorScheme(
    secondary = Color(0xFF2F6F8F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEEF7),
    onSecondaryContainer = Color(0xFF0B2A38),
    tertiary = Amber,
    background = Color(0xFFF3F6F5),
    onBackground = Ink,
    surface = Color.White,
    onSurface = Ink,
    surfaceVariant = Color(0xFFEAF0EE),
    onSurfaceVariant = Color(0xFF55606B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF8FAF9),
    surfaceContainer = Color(0xFFF0F4F3),
    surfaceContainerHigh = Color(0xFFE8EEEC),
    surfaceContainerHighest = Color(0xFFE1E8E6),
    outline = Color(0xFFC6D0CD),
    outlineVariant = Color(0xFFE0E7E5),
    error = Danger,
    onError = Color.White,
    errorContainer = Color(0xFFFDE5E2),
    onErrorContainer = Color(0xFF5F120C),
)

private val BaseDark = darkColorScheme(
    secondary = Cyan,
    onSecondary = Color(0xFF00263A),
    secondaryContainer = Color(0xFF123444),
    onSecondaryContainer = Color(0xFFCDEBFA),
    tertiary = Color(0xFFFFC14D),
    background = Night,
    onBackground = Color(0xFFE8EEF0),
    surface = Color(0xFF0E1A21),
    onSurface = Color(0xFFE8EEF0),
    surfaceVariant = Color(0xFF16242C),
    onSurfaceVariant = Color(0xFF9DABB5),
    surfaceContainerLowest = Color(0xFF050C11),
    surfaceContainerLow = Color(0xFF0C171D),
    surfaceContainer = Color(0xFF111E25),
    surfaceContainerHigh = Color(0xFF17252D),
    surfaceContainerHighest = Color(0xFF1D2D36),
    outline = Color(0xFF34444E),
    outlineVariant = Color(0xFF22313A),
    error = Color(0xFFFF6B5E),
    onError = Color(0xFF3B0905),
    errorContainer = Color(0xFF4A1712),
    onErrorContainer = Color(0xFFFFDAD5),
)

/** AMOLED: true-black background, near-black cards (saves battery, very high contrast). */
private fun ColorScheme.pureBlack() = copy(
    background = Color.Black,
    surface = Color(0xFF0B0C0E),
    surfaceVariant = Color(0xFF131518),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF07080A),
    surfaceContainer = Color(0xFF0D0F11),
    surfaceContainerHigh = Color(0xFF15171A),
    surfaceContainerHighest = Color(0xFF1C1F23),
    outlineVariant = Color(0xFF1E2226),
)

fun colorSchemeFor(accent: Accent, dark: Boolean, pureBlack: Boolean): ColorScheme =
    if (dark) {
        BaseDark.copy(
            primary = accent.darkPrimary,
            onPrimary = accent.onDarkPrimary,
            primaryContainer = accent.darkContainer,
            onPrimaryContainer = accent.onDarkContainer,
        ).let { if (pureBlack) it.pureBlack() else it }
    } else {
        BaseLight.copy(
            primary = accent.lightPrimary,
            onPrimary = Color.White,
            primaryContainer = accent.lightContainer,
            onPrimaryContainer = accent.onLightContainer,
        )
    }

val LocalExtraColors = staticCompositionLocalOf { extraFor(Accents.SIGNAL, dark = false, pureBlack = false) }

/** Animations on/off (Settings → Appearance, and the system "remove animations" switch). */
val LocalMotion = staticCompositionLocalOf { true }

/** Whether the app is currently drawing in dark mode (may differ from the system setting). */
val LocalDarkTheme = staticCompositionLocalOf { false }

private fun jakarta(weight: Int) = Font(
    R.font.plus_jakarta_sans,
    weight = FontWeight(weight),
    variationSettings = FontVariation.Settings(FontVariation.weight(weight)),
)

val Jakarta = FontFamily(jakarta(400), jakarta(500), jakarta(600), jakarta(700), jakarta(800))

private val AppTypography = Typography().let { t ->
    fun TextStyle.j(w: FontWeight, ls: Float? = null) =
        copy(fontFamily = Jakarta, fontWeight = w, letterSpacing = ls?.sp ?: letterSpacing)
    t.copy(
        displayLarge = t.displayLarge.j(FontWeight.ExtraBold, -1.5f),
        displayMedium = t.displayMedium.j(FontWeight.ExtraBold, -1f),
        displaySmall = t.displaySmall.j(FontWeight.Bold, -0.5f),
        headlineLarge = t.headlineLarge.j(FontWeight.ExtraBold, -0.5f),
        headlineMedium = t.headlineMedium.j(FontWeight.Bold, -0.4f),
        headlineSmall = t.headlineSmall.j(FontWeight.Bold, -0.2f),
        titleLarge = t.titleLarge.j(FontWeight.Bold, -0.2f),
        titleMedium = t.titleMedium.j(FontWeight.SemiBold, 0f),
        titleSmall = t.titleSmall.j(FontWeight.SemiBold, 0f),
        bodyLarge = t.bodyLarge.j(FontWeight.Normal, 0f).copy(lineHeight = 24.sp),
        bodyMedium = t.bodyMedium.j(FontWeight.Normal, 0f),
        bodySmall = t.bodySmall.j(FontWeight.Medium, 0.05f),
        labelLarge = t.labelLarge.j(FontWeight.SemiBold, 0f),
        labelMedium = t.labelMedium.j(FontWeight.Bold, 0.6f),
        labelSmall = t.labelSmall.j(FontWeight.SemiBold, 0.3f),
    )
}

val MonoCredential = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontWeight = FontWeight.Bold,
    fontSize = 24.sp,
    letterSpacing = 1.5.sp,
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(36.dp),
)

@Composable
fun ViewOnceTheme(
    mode: ThemeMode = ThemeMode.SYSTEM,
    accent: Accent = Accents.SIGNAL,
    pureBlack: Boolean = false,
    animations: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    CompositionLocalProvider(
        LocalExtraColors provides extraFor(accent, dark, pureBlack),
        LocalMotion provides animations,
        LocalDarkTheme provides dark,
    ) {
        MaterialTheme(
            colorScheme = colorSchemeFor(accent, dark, pureBlack),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

object AppTheme {
    val extra: ExtraColors @Composable get() = LocalExtraColors.current
    val motion: Boolean @Composable get() = LocalMotion.current
    val isDark: Boolean @Composable get() = LocalDarkTheme.current
}
