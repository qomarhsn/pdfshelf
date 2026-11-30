package com.qomarhsn.pdfshelf.core.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Design direction: calm, bookish, precise. Warm paper surfaces, one muted ink-teal accent,
// Literata serif for titles and large headings (see .plan/UX.md). No purple, no gradients.

// ---- Light: warm paper, ink-teal accent ----
internal val LightColorScheme = lightColorScheme(
    primary = Color(0xFF2A5A54),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB6E4DA),
    onPrimaryContainer = Color(0xFF0B2622),
    secondary = Color(0xFF4B635D),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFE6DF),
    onSecondaryContainer = Color(0xFF0D2621),
    tertiary = Color(0xFF6D5648),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFF1DACB),
    onTertiaryContainer = Color(0xFF261A11),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFBF8F2),
    onBackground = Color(0xFF1C1C19),
    surface = Color(0xFFFBF8F2),
    onSurface = Color(0xFF1C1C19),
    surfaceVariant = Color(0xFFE4E2D8),
    onSurfaceVariant = Color(0xFF45483F),
    outline = Color(0xFF76796F),
    outlineVariant = Color(0xFFC6C8BB),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF5F2EB),
    surfaceContainer = Color(0xFFEFECE4),
    surfaceContainerHigh = Color(0xFFE9E6DE),
    surfaceContainerHighest = Color(0xFFE3E0D8),
    inverseSurface = Color(0xFF31312C),
    inverseOnSurface = Color(0xFFF3F1E9),
    inversePrimary = Color(0xFF9BD3C6),
)

// ---- Dark: warm ink-dark neutrals, same teal family ----
internal val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF8BD0C3),
    onPrimary = Color(0xFF063730),
    primaryContainer = Color(0xFF1F5049),
    onPrimaryContainer = Color(0xFFB2EFE2),
    secondary = Color(0xFFB4CCC4),
    onSecondary = Color(0xFF1F3630),
    secondaryContainer = Color(0xFF354C46),
    onSecondaryContainer = Color(0xFFD0E8E0),
    tertiary = Color(0xFFD9BFA6),
    onTertiary = Color(0xFF3C2B18),
    tertiaryContainer = Color(0xFF54402C),
    onTertiaryContainer = Color(0xFFF6DCBF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF181714),
    onBackground = Color(0xFFE4E1DA),
    surface = Color(0xFF181714),
    onSurface = Color(0xFFE4E1DA),
    surfaceVariant = Color(0xFF44473E),
    onSurfaceVariant = Color(0xFFC5C7BA),
    outline = Color(0xFF8F9185),
    outlineVariant = Color(0xFF4A4C43),
    surfaceContainerLowest = Color(0xFF100F0D),
    surfaceContainerLow = Color(0xFF201F1B),
    surfaceContainer = Color(0xFF24231F),
    surfaceContainerHigh = Color(0xFF2E2D29),
    surfaceContainerHighest = Color(0xFF393833),
    inverseSurface = Color(0xFFE4E1DA),
    inverseOnSurface = Color(0xFF33322D),
    inversePrimary = Color(0xFF2A5A54),
)

// ---- AMOLED: true black surfaces on top of the dark scheme ----
internal val DarkAmoledColorScheme = DarkColorScheme.copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0C0B0A),
    surfaceContainer = Color(0xFF131210),
    surfaceContainerHigh = Color(0xFF1B1A17),
    surfaceContainerHighest = Color(0xFF262521),
    outlineVariant = Color(0xFF292B25),
)

/** Forces true-black surfaces on any scheme (used when AMOLED is on with dynamic color). */
internal fun ColorScheme.toAmoled(): ColorScheme = copy(
    background = Color(0xFF000000),
    surface = Color(0xFF000000),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF111111),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF242424),
)
