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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The page a reader last stopped on (user-approved UI-6). Decoded fresh per composition —
 * the reader overwrites the file under the same path, so a path-keyed cache would serve
 * stale pixels; a small thumb decode is cheap. While the file is missing or failed, the
 * card falls back to the cover and never shows an empty box.
 */
@Composable
fun PageThumbImage(
    thumbPath: String?,
    fallbackCoverPath: String?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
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
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            Image(
                bitmap = thumb.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        CoverImage(
            coverPath = fallbackCoverPath,
            modifier = modifier,
            contentDescription = contentDescription,
        )
    }
}
