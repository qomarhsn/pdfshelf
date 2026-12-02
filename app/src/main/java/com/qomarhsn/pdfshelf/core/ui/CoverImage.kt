package com.qomarhsn.pdfshelf.core.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import com.qomarhsn.pdfshelf.R
/**
 * A book cover from the cache directory. Covers are the decoration of the app (see
 * .plan/UX.md), so a missing cover falls back to a quiet book glyph on the variant
 * surface instead of a spinner or a gray rectangle.
 *
 * [contentScale] and [bitmapContainerColor] apply only while a bitmap is showing: the
 * equal-height card family (user-approved UI-7) fits the bitmap inside its fixed 3:4 slot
 * and letterboxes on the card's own tone; the defaults keep the old cropped fill on the
 * variant surface for the shelf fans and dense rows.
 */
@Composable
fun CoverImage(
    coverPath: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    bitmapContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val bitmap = produceState<android.graphics.Bitmap?>(initialValue = null, key1 = coverPath) {
        value = coverPath?.let { CoverBitmapCache.bitmap(it) }
    }.value

    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.small,
        // A present bitmap letterboxes on the caller's tone; the missing-cover placeholder
        // keeps its own stronger variant slab so an empty slot still reads as one.
        color = if (bitmap != null) bitmapContainerColor else MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        val resolvedBitmap = bitmap
        if (resolvedBitmap != null) {
            Image(
                bitmap = resolvedBitmap.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = androidx.compose.ui.Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.MenuBook,
                    contentDescription = contentDescription
                        ?: stringResource(R.string.cd_cover_placeholder),
                    modifier = Modifier.fillMaxSize(0.38f),
                )
            }
        }
    }
}
