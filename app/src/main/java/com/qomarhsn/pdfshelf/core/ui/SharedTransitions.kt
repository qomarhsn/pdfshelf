package com.qomarhsn.pdfshelf.core.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext

/**
 * Provided around the NavHost so screens can take part in the navigation shared-element
 * transitions (UX.md motion: shared element from cover to reader). Null outside them.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Provided per navigation destination around its screen content. */
val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * True when the system removed animations (Accessibility: remove animations, or any
 * developer animator-scale set to 0). Motion that only decorates is skipped then.
 */
@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember { context.readsZeroAnimatorScale() }
}

private fun Context.readsZeroAnimatorScale(): Boolean =
    Settings.Global.getFloat(
        contentResolver,
        Settings.Global.ANIMATOR_DURATION_SCALE,
        1f,
    ) == 0f

/**
 * Morphs a book cover tile into the reader (and back when the reader still shows its
 * loading cover), keyed per origin screen so only one pair of elements ever shares a key
 * (UX.md motion). No-op without the navigation scopes or when the system reduced-motion
 * setting removed animations.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.coverSharedElement(key: String?): Modifier {
    if (key == null) return this
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val animatedScope = LocalNavAnimatedVisibilityScope.current ?: return this
    if (rememberReducedMotion()) return this
    return with(sharedScope) {
        sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = animatedScope,
        )
    }
}
