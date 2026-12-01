package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.ui.CoverImage
import com.qomarhsn.pdfshelf.core.ui.coverSharedElement

/** "248 pages" / "1 page" from resources. */
@Composable
fun bookMetaLine(book: BookEntity): String =
    androidx.compose.ui.res.pluralStringResource(
        BookFormatting.pageCountRes(book.pageCount),
        book.pageCount,
        book.pageCount,
    )

/**
 * Grid cover card (Books + Category screens, PRD F3/F4). Tap opens the reader (M4);
 * long-press enters multi-select. [coverKey] participates in the cover→reader shared
 * element when set (M7 motion pass).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookGridCard(
    book: BookEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverKey: String? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            CoverImage(
                coverPath = book.coverPath,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.72f)
                    .alpha(if (book.isMissing) 0.45f else 1f)
                    .coverSharedElement(coverKey),
                contentDescription = stringResource(R.string.cd_book_cover, book.title),
            )
            if (book.isMissing) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.book_missing_badge),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            if (book.isFavorite) {
                Icon(
                    imageVector = Icons.Outlined.Star,
                    contentDescription = stringResource(R.string.cd_favorite),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                )
            }
        }
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val progress = BookFormatting.progressFraction(book)
        val secondary = if (book.isMissing) {
            stringResource(R.string.book_missing_badge)
        } else {
            progress?.let { percentLabel(it) } ?: bookMetaLine(book)
        }
        Text(
            text = secondary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Dense list row variant of [BookGridCard]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BookListRow(
    book: BookEntity,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    coverKey: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            coverPath = book.coverPath,
            modifier = Modifier
                .width(52.dp)
                .aspectRatio(0.72f)
                .alpha(if (book.isMissing) 0.45f else 1f)
                .coverSharedElement(coverKey),
            contentDescription = stringResource(R.string.cd_book_cover, book.title),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = book.title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val progress = BookFormatting.progressFraction(book)
            Text(
                text = if (book.isMissing) {
                    stringResource(R.string.book_missing_badge)
                } else {
                    progress?.let { percentLabel(it) } ?: bookMetaLine(book)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (book.isFavorite) {
            Icon(
                imageVector = Icons.Outlined.Star,
                contentDescription = stringResource(R.string.cd_favorite),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
    }
}

/** Continue row card (Library home): cover, title, reading progress. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueCard(
    book: BookEntity,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    coverKey: String? = null,
) {
    Column(
        modifier = modifier
            .width(84.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CoverImage(
            coverPath = book.coverPath,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .coverSharedElement(coverKey),
            contentDescription = stringResource(R.string.cd_book_cover, book.title),
        )
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val progress = BookFormatting.progressFraction(book)
        if (progress != null) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth(),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun percentLabel(fraction: Float): String =
    stringResource(R.string.book_progress_percent, (fraction * 100).toInt())

/**
 * The signature detail of the shelf system (see .plan/UX.md direction): up to three
 * covers fanned like paperbacks, newest on top. Empty shelves show a quiet book glyph.
 * The fan box fixes the height; covers derive their width from it so any tile width
 * stays inside the box.
 */
@Composable
fun FannedCovers(covers: List<String>, modifier: Modifier = Modifier) {
    val shown = covers.take(3)
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (shown.isEmpty()) {
            CoverImage(
                coverPath = null,
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(0.75f),
            )
        } else {
            // Draw oldest first so the newest cover overlaps on top.
            shown.asReversed().forEachIndexed { drawnIndex, path ->
                val slot = drawnIndex - (shown.size - 1) / 2 // -1, 0, +1 across the fan
                CoverImage(
                    coverPath = path,
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(0.72f)
                        .graphicsLayer {
                            rotationZ = slot * 7f
                            translationX = slot * 18.dp.toPx()
                            transformOrigin = TransformOrigin(0.5f, 0.9f)
                        },
                )
            }
        }
    }
}
