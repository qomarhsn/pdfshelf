package com.qomarhsn.pdfshelf.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.ExperimentalFoundationApi
import com.qomarhsn.pdfshelf.R
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.ui.CoverImage
import com.qomarhsn.pdfshelf.core.ui.PageThumbImage
import com.qomarhsn.pdfshelf.core.ui.coverSharedElement

/** Corner radius shared by every tonal book card (shelves, continue reading, books grid). */
internal val BookCardCorner = 16.dp

internal val BookCardShape = RoundedCornerShape(BookCardCorner)

/** Stroke width of the progress border: a quiet line, not a glow. */
private val ProgressBorderStroke = 3.dp

/** Pure math behind the progress border, unit-tested on the JVM. */
object ProgressStroke {

    /**
     * The fraction of the card's outline that carries the drawn (primary) colour. Null — a
     * never-opened book — and 0 both leave the whole outline to the track tone; values past 1
     * clamp, so the border never draws past the corner.
     */
    fun drawnFraction(fraction: Float?): Float = (fraction ?: 0f).coerceIn(0f, 1f)
}

/**
 * The shared book card (user-approved UI-6): a quiet tonal container whose full rounded border
 * doubles as the reading-progress indicator — the drawn fraction runs in primary, the rest in
 * the outline track tone; 0% or a never-opened book shows the track only. The change snaps
 * (no animation), so reduced motion needs no gating.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ProgressBookCard(
    progress: Float?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val drawnColor = MaterialTheme.colorScheme.primary
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    Surface(
        shape = BookCardShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
            .drawWithContent {
                drawContent()
                drawProgressBorder(
                    fraction = ProgressStroke.drawnFraction(progress),
                    cornerRadiusPx = BookCardCorner.toPx(),
                    strokePx = ProgressBorderStroke.toPx(),
                    drawn = drawnColor,
                    track = trackColor,
                )
            }
            .clip(BookCardShape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            content = content,
        )
    }
}

/**
 * Cuts the card's rounded outline at [fraction] of its length with a PathMeasure: the drawn
 * part strokes in [drawn], the remainder in [track]. Round caps overlap the seam by half a
 * stroke, so the two colours always read as one continuous border.
 */
private fun DrawScope.drawProgressBorder(
    fraction: Float,
    cornerRadiusPx: Float,
    strokePx: Float,
    drawn: Color,
    track: Color,
) {
    if (size.width <= 0f || size.height <= 0f) return
    val inset = strokePx / 2f
    // Nested radius: the outline sits one inset inside the card, so its corners soften too.
    val radius = (cornerRadiusPx - inset).coerceAtLeast(1f)
    val path = Path().apply {
        addRoundRect(
            RoundRect(
                rect = Rect(inset, inset, size.width - inset, size.height - inset),
                cornerRadius = CornerRadius(radius),
            ),
        )
    }
    val measure = PathMeasure().apply { setPath(path, false) }
    val total = measure.length
    if (total <= 0f) return
    val style = Stroke(width = strokePx, cap = StrokeCap.Round)
    val remainder = Path()
    measure.getSegment(fraction * total, total, remainder, true)
    drawPath(remainder, track, style = style)
    if (fraction > 0f) {
        val drawnPath = Path()
        measure.getSegment(0f, fraction * total, drawnPath, true)
        drawPath(drawnPath, drawn, style = style)
    }
}

/** "248 pages" / "1 page" from resources. */
@Composable
fun bookMetaLine(book: BookEntity): String =
    androidx.compose.ui.res.pluralStringResource(
        BookFormatting.pageCountRes(book.pageCount),
        book.pageCount,
        book.pageCount,
    )

/**
 * Grid book card (Books + Category screens, PRD F3/F4): the shared tonal card with the
 * progress border (user-approved UI-6) — cover, title centred, page count or percent below.
 * Tap opens the reader (M4); long-press enters multi-select. [coverKey] participates in the
 * cover→reader shared element when set (M7 motion pass); the key stays tied to the origin
 * screen, so the morph keeps matching even though the card look changed.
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
    val progress = BookFormatting.progressFraction(book)
    ProgressBookCard(
        progress = progress,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier,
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
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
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
            textAlign = TextAlign.Center,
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

/**
 * Continue-reading card (user-approved UI-6): the page the reader last stopped on as the image
 * (the cover shows while the thumb is missing or failed), the title centred below, and the
 * reading progress as the card's border. The percent rides along as a state description so
 * TalkBack can say the progress the border only shows. [coverKey] keeps the origin key so the
 * cover→reader morph still matches (the reader's loading placeholder is unchanged).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ContinueCard(
    book: BookEntity,
    pageThumbPath: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    coverKey: String? = null,
) {
    val progress = BookFormatting.progressFraction(book)
    val progressLabel = progress?.let { percentLabel(it) }
    ProgressBookCard(
        progress = progress,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier
            .width(120.dp)
            .semantics { progressLabel?.let { stateDescription = it } },
    ) {
        PageThumbImage(
            thumbPath = pageThumbPath,
            fallbackCoverPath = book.coverPath,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .alpha(if (book.isMissing) 0.45f else 1f)
                .coverSharedElement(coverKey),
            contentDescription = stringResource(R.string.cd_book_cover, book.title),
        )
        Text(
            text = book.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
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
