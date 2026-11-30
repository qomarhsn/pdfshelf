package com.qomarhsn.pdfshelf.core.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.qomarhsn.pdfshelf.core.datastore.ThemeMode

/**
 * PDFshelf theme: M3 expressive motion, dynamic color from the wallpaper when available
 * (on by default), otherwise the paper/ink-teal palette; dark and true-black AMOLED variants.
 * See .plan/UX.md.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PdfshelfTheme(
    themeMode: ThemeMode,
    dynamicColor: Boolean,
    amoled: Boolean,
    content: @Composable () -> Unit,
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialExpressiveTheme(
        colorScheme = resolveColorScheme(darkTheme, dynamicColor, amoled),
        motionScheme = MotionScheme.expressive(),
        typography = PdfshelfTypography,
        content = content,
    )
}

@Composable
private fun resolveColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    amoled: Boolean,
): ColorScheme {
    if (dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val context = LocalContext.current
        val dynamic = if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return if (darkTheme && amoled) dynamic.toAmoled() else dynamic
    }
    return when {
        darkTheme && amoled -> DarkAmoledColorScheme
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
}
