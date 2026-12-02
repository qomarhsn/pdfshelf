package com.qomarhsn.pdfshelf.core.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The page a reader last stopped on (user-approved UI-6). Decoded fresh per composition —
 * the reader overwrites the file under the same path, so a path-keyed cache would serve
 * stale pixels; a small thumb decode is cheap. While the file is missing or failed, the
 * card falls back to the cover and never shows an empty box.
 *
 * [contentScale] and [bitmapContainerColor] let the equal-height card family fit the image
 * inside its fixed slot and letterbox on the card tone; the defaults keep the old cropped
 * fill on the variant surface.
 */
@Composable
fun PageThumbImage(
    thumbPath: String?,
    fallbackCoverPath: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    contentScale: ContentScale = ContentScale.Crop,
    bitmapContainerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    val thumb = produceState<Bitmap?>(initialValue = null, key1 = thumbPath) {
        value = thumbPath?.let { path ->
            withContext(Dispatchers.IO) {
                try {
                    BitmapFactory.decodeFile(path)
                } catch (_: OutOfMemoryError) {
                    null
                }
            }
        }
    }.value

    if (thumb != null) {
        Surface(
            modifier = modifier,
            shape = MaterialTheme.shapes.small,
            color = bitmapContainerColor,
        ) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        CoverImage(
            coverPath = fallbackCoverPath,
            modifier = modifier,
            contentDescription = contentDescription,
            contentScale = contentScale,
            bitmapContainerColor = bitmapContainerColor,
        )
    }
}
