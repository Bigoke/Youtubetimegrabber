package com.bigoke.timegrabber

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Accent palettes. DYNAMIC follows the wallpaper (Material You). */
enum class Accent(val label: String, val seed: Color?) {
    DYNAMIC("Material You", null),
    CRIMSON("Crimson", Color(0xFFE5383B)),
    OCEAN("Ocean", Color(0xFF1E88E5)),
    FOREST("Forest", Color(0xFF2E9D5B)),
    AMBER("Amber", Color(0xFFF2A10F)),
    VIOLET("Violet", Color(0xFF7C5CFF)),
    ROSE("Rose", Color(0xFFE0457B)),
    GRAPHITE("Graphite", Color(0xFF78909C)),
}

/** Live theme settings so changes apply instantly. */
object ThemeState {
    var mode by mutableStateOf(ThemeMode.SYSTEM)
    var accent by mutableStateOf(Accent.DYNAMIC)
    var haptics by mutableStateOf(true)

    fun load() {
        mode = Prefs.themeMode
        accent = runCatching { Accent.valueOf(Prefs.accent) }.getOrDefault(Accent.DYNAMIC)
        haptics = Prefs.haptics
    }
}

private fun seededScheme(seed: Color, dark: Boolean): ColorScheme {
    val tertiarySeed = lerp(seed, Color(0xFFFFB74D), 0.35f)
    return if (!dark) lightColorScheme(
        primary = lerp(seed, Color.Black, 0.08f),
        onPrimary = Color.White,
        primaryContainer = lerp(seed, Color.White, 0.80f),
        onPrimaryContainer = lerp(seed, Color.Black, 0.65f),
        secondary = lerp(seed, Color(0xFF5F6368), 0.55f),
        secondaryContainer = lerp(seed, Color.White, 0.88f),
        onSecondaryContainer = lerp(seed, Color.Black, 0.70f),
        tertiary = lerp(tertiarySeed, Color.Black, 0.15f),
        tertiaryContainer = lerp(tertiarySeed, Color.White, 0.80f),
        onTertiaryContainer = lerp(tertiarySeed, Color.Black, 0.70f),
        background = Color(0xFFFBFAFC),
        surface = Color(0xFFFBFAFC),
        surfaceContainerLowest = Color.White,
        surfaceContainerLow = lerp(Color(0xFFF6F4F8), seed, 0.02f),
        surfaceContainer = lerp(Color(0xFFF0EEF3), seed, 0.03f),
        surfaceContainerHigh = lerp(Color(0xFFEAE8ED), seed, 0.04f),
        surfaceContainerHighest = lerp(Color(0xFFE4E2E7), seed, 0.05f),
        surfaceVariant = lerp(Color(0xFFE6E3EA), seed, 0.04f),
    ) else darkColorScheme(
        primary = lerp(seed, Color.White, 0.30f),
        onPrimary = lerp(seed, Color.Black, 0.75f),
        primaryContainer = lerp(seed, Color.Black, 0.55f),
        onPrimaryContainer = lerp(seed, Color.White, 0.80f),
        secondary = lerp(seed, Color(0xFFC4C7CC), 0.6f),
        secondaryContainer = lerp(seed, Color(0xFF1E1E22), 0.78f),
        onSecondaryContainer = lerp(seed, Color.White, 0.85f),
        tertiary = lerp(tertiarySeed, Color.White, 0.35f),
        tertiaryContainer = lerp(tertiarySeed, Color.Black, 0.6f),
        onTertiaryContainer = lerp(tertiarySeed, Color.White, 0.8f),
        background = Color(0xFF111114),
        surface = Color(0xFF111114),
        surfaceContainerLowest = Color(0xFF0B0B0E),
        surfaceContainerLow = lerp(Color(0xFF17171B), seed, 0.03f),
        surfaceContainer = lerp(Color(0xFF1C1C21), seed, 0.04f),
        surfaceContainerHigh = lerp(Color(0xFF242429), seed, 0.05f),
        surfaceContainerHighest = lerp(Color(0xFF2E2E34), seed, 0.06f),
        surfaceVariant = lerp(Color(0xFF2A2A30), seed, 0.05f),
    )
}

private fun ColorScheme.amoled(): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF070707),
    surfaceContainer = Color(0xFF0D0D0F),
    surfaceContainerHigh = Color(0xFF151518),
    surfaceContainerHighest = Color(0xFF1D1D21),
    surfaceVariant = Color(0xFF1A1A1E),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun isAppDark(): Boolean = when (ThemeState.mode) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.AMOLED -> true
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isAppDark()
    val ctx = LocalContext.current
    val seed = ThemeState.accent.seed
    var scheme = when {
        seed == null && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        else -> seededScheme(seed ?: Accent.CRIMSON.seed!!, dark)
    }
    if (ThemeState.mode == ThemeMode.AMOLED) scheme = scheme.amoled()

    // Smoothly animate the key colours when the theme changes
    val anim = tween<Color>(450)
    val primary by animateColorAsState(scheme.primary, anim, label = "p")
    val primaryContainer by animateColorAsState(scheme.primaryContainer, anim, label = "pc")
    val background by animateColorAsState(scheme.background, anim, label = "bg")
    val surface by animateColorAsState(scheme.surface, anim, label = "s")
    val container by animateColorAsState(scheme.surfaceContainer, anim, label = "sc")
    val animated = scheme.copy(
        primary = primary, primaryContainer = primaryContainer,
        background = background, surface = surface, surfaceContainer = container,
    )
    MaterialTheme(colorScheme = animated, typography = AppTypography, shapes = AppShapes, content = content)
}
