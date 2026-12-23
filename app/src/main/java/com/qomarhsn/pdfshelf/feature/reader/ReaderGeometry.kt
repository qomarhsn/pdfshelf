package com.qomarhsn.pdfshelf.feature.reader

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.qomarhsn.pdfshelf.core.pdf.PageRect
import com.qomarhsn.pdfshelf.core.pdf.PdfPageSize
import com.qomarhsn.pdfshelf.core.pdf.crop.CropWindow
import kotlin.math.roundToInt

/** Saved reading position (PRD F5): a zero-based page plus the scrolled fraction of that page. */
data class ReaderPosition(val page: Int, val offset: Float) {
    fun clamped(pageCount: Int): ReaderPosition {
        if (pageCount <= 0) return ReaderPosition(0, 0f)
        return ReaderPosition(page.coerceIn(0, pageCount - 1), offset.coerceIn(0f, 1f))
    }
}

/** One item of the continuous list as laid out: index, top in viewport pixels (may be negative), height. */
data class VisibleItem(val index: Int, val offset: Int, val size: Int)

/** The page viewport's top/bottom clearance in screen pixels (see [ReaderGeometry.pageViewportInsets]). */
data class ReaderViewportInsets(val top: Int, val bottom: Int)

/** Where the crop hint sits above the bottom chrome, and how far page content clears it. */
data class CropBannerLayout(val bottomOffsetPx: Int, val pageBottomInsetPx: Int)

/**
 * Slider math for the reader's bottom toolbar (user-approved UI batch, item 4): the slider and
 * the page numbers all work in zero-based page units, so the live number preview while dragging
 * and the committed jump agree. A document with at most one page has nothing to scrub.
 */
object ReaderToolbarModel {

    /** True when the scrubber is enabled: the document has more than one page. */
    fun canScrub(pageCount: Int): Boolean = pageCount > 1

    /** The zero-based page a slider value stands for, clamped into the document. */
    fun scrubPage(value: Float, pageCount: Int): Int =
        value.roundToInt().coerceIn(0, (pageCount - 1).coerceAtLeast(0))

    /** Slider value for the reader's zero-based current page, clamped into the document. */
    fun sliderValue(page: Int, pageCount: Int): Float =
        page.coerceIn(0, (pageCount - 1).coerceAtLeast(0)).toFloat()
}

/**
 * Pure geometry for the continuous reader: which page counts as current, how the first
 * visible item maps to a saved position and back. The composable only feeds layout numbers in.
 */
object ReaderGeometry {

    /**
     * How far the page area must stay clear of the chrome, in screen pixels: below the status bar
     * always, below the top bar or search field while either is shown, above the bottom toolbar
     * while it is shown and above the bottom gesture/navigation band always (bug fix: the pager
     * used to fill the whole screen, letting the hidden-inset chrome and system bars cover the
     * page). The composable feeds measured numbers in; bar heights are AS LAID OUT, i.e. they
     * already contain the system inset that bar pads itself with — subtracted here so it is never
     * counted twice, and a bar measured before its layout (0) or mid-animation (smaller than its
     * inset) can never shrink the clearance below the inset itself.
     */
    fun pageViewportInsets(
        statusBarPx: Int,
        topBarPx: Int,
        topBarVisible: Boolean,
        searchBarPx: Int,
        searchOpen: Boolean,
        bottomBandPx: Int,
        bottomBarPx: Int,
        bottomBarVisible: Boolean,
    ): ReaderViewportInsets = ReaderViewportInsets(
        top = statusBarPx +
            (if (topBarVisible) (topBarPx - statusBarPx).coerceAtLeast(0) else 0) +
            (if (searchOpen) (searchBarPx - statusBarPx).coerceAtLeast(0) else 0),
        bottom = bottomBandPx + (if (bottomBarVisible) (bottomBarPx - bottomBandPx).coerceAtLeast(0) else 0),
    )

    /**
     * Bottom placement of the crop suggestion banner: above the bottom toolbar when it is
     * shown, otherwise above the bottom gesture band. The page content's bottom inset grows
     * to clear the whole banner, so footnotes, page numbers and the toolbar stay visible.
     */
    fun cropBannerLayout(
        viewportBottomPx: Int,
        bottomBarPx: Int,
        bottomBandPx: Int,
        toolbarVisible: Boolean,
        bannerHeightPx: Int,
        bannerShown: Boolean,
        gapPx: Int,
    ): CropBannerLayout {
        if (!bannerShown) return CropBannerLayout(0, viewportBottomPx)
        val bottomOffset = (if (toolbarVisible) bottomBarPx else bottomBandPx) + gapPx
        val pageInset = maxOf(viewportBottomPx, bottomOffset + bannerHeightPx + gapPx)
        return CropBannerLayout(bottomOffset, pageInset)
    }

    /** The item containing the viewport's vertical centre, or null when nothing is visible. */
    fun pageAtCentre(items: List<VisibleItem>, viewportHeight: Int): Int? {
        val centre = viewportHeight / 2f
        return items.lastOrNull { it.offset <= centre && it.offset + it.size > centre }?.index
            ?: items.lastOrNull()?.index
    }

    /**
     * The item whose page the reader reports as current: the topmost visible one — unless the
     * list is scrolled to the very end of the document, where the final page can never reach the
     * top, the tail of the previous page still peeks in, and the reader is on the LAST page (the
     * jump-to-page label must read "5000 / 5000", not the peeking "4999 / 5000"). A document that
     * fits the viewport whole is read at its start. The returned item feeds [positionOf], whose
     * recipe ("index + scrolled fraction") restores exactly for both anchors.
     */
    fun currentItem(items: List<VisibleItem>, canScrollForward: Boolean, canScrollBackward: Boolean): VisibleItem? =
        when {
            items.isEmpty() -> null
            canScrollForward -> items.first()
            canScrollBackward -> items.last()
            else -> items.first()
        }

    /** Exact restore recipe: first visible item plus how far it has scrolled (fraction of its height). */
    fun positionOf(first: VisibleItem): ReaderPosition {
        if (first.size <= 0 || first.offset >= 0) return ReaderPosition(first.index, 0f)
        return ReaderPosition(first.index, (-first.offset).toFloat() / first.size)
    }

    /** Scroll offset (pixels) that puts [position] back, given the item's laid-out height. */
    fun scrollOffsetPx(position: ReaderPosition, itemHeightPx: Int): Int =
        if (itemHeightPx <= 0) 0 else (position.offset * itemHeightPx).roundToInt()

    /**
     * A page is never laid out more than 32 times taller than wide (M8): a pathological page
     * (14 x 14400 pt) at fit-width would otherwise be 7.2 million px tall, past the 262,143 px a
     * Compose [IntSize] constraint can hold, and a long screenshot 720 x 26,666 px. Such pages are
     * squished; wide pages are harmless and keep their true shape.
     */
    const val MAX_TALL_ASPECT = 32f

    /** Safe pad around a cropped page on screen (display only; crop boxes never change). */
    const val CROP_SAFE_PADDING_DP = 10

    /**
     * On-screen size of [page]: fit width fills the viewport width; fit page scales until the
     * whole page is inside the viewport. Zoom multiplies either. [safePaddingPx] is display-only
     * breathing room around a cropped page, subtracted from both sides before fitting.
     * Items in the continuous list are exactly this tall, so saved offsets are fractions of it.
     */
    fun displaySize(
        page: PdfPageSize,
        viewportWidth: Int,
        viewportHeight: Int,
        fit: PageFit,
        zoom: Float,
        safePaddingPx: Int = 0,
    ): IntSize {
        val aspect = page.aspectRatio.coerceAtLeast(1f / MAX_TALL_ASPECT)
        val usableWidth = (viewportWidth - 2 * safePaddingPx).coerceAtLeast(1)
        val usableHeight = (viewportHeight - 2 * safePaddingPx).coerceAtLeast(1)
        val width = when (fit) {
            PageFit.WIDTH -> usableWidth * zoom
            PageFit.PAGE -> minOf(usableWidth.toFloat(), usableHeight * aspect) * zoom
        }
        return IntSize(width.roundToInt().coerceAtLeast(1), (width / aspect).roundToInt().coerceAtLeast(1))
    }

    // ---- Crop margins (M4) ------------------------------------------------------------

    /**
     * Full-page y fraction -> cropped-item fraction (SPEC: one pure mapping). Positions are
     * STORED as full-page fractions; the item shows the window, so restore and jumps convert
     * through here. Identity when [region] is null (crop off, or the window is the whole page).
     */
    fun croppedOffset(y: Float, region: PageRect?): Float {
        region ?: return y
        return ((y - region.top) / region.height).coerceIn(0f, 1f)
    }

    /** Cropped-item fraction -> full-page y fraction; identity when [region] is null. */
    fun pageOffset(fraction: Float, region: PageRect?): Float {
        region ?: return fraction
        return region.top + fraction * region.height
    }

    /**
     * Where the full page sits inside a window item: the page is drawn at [CropPlacement.scale]
     * (item width over window width) and offset so the window region's top-left lands at the
     * item's 0,0 — usually negative. PageCanvas clips to the item and draws only the content
     * box; the rest of the window is paper. Null when crop is off.
     */
    fun cropPlacement(window: CropWindow?, pageSize: PdfPageSize, itemWidth: Int): CropPlacement? {
        window ?: return null
        if (itemWidth <= 0 || window.widthPt <= 0) return null
        val scale = itemWidth.toFloat() / window.widthPt
        val pageWidth = (pageSize.widthPt * scale).roundToInt().coerceAtLeast(1)
        val pageHeight = (pageSize.heightPt * scale).roundToInt().coerceAtLeast(1)
        return CropPlacement(
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            offset = IntOffset(
                -(window.region.left * pageWidth).roundToInt(),
                -(window.region.top * pageHeight).roundToInt(),
            ),
            box = window.content,
            paperGray = window.paper,
        )
    }
}

/** The full page's size and position inside a window item (see [ReaderGeometry.cropPlacement]). */
data class CropPlacement(
    /** Full page size in item pixels at the window's fit scale. */
    val pageWidth: Int,
    val pageHeight: Int,
    /** Page top-left inside the item (≤ 0: the item clips to the window). */
    val offset: IntOffset,
    /** Content box as full-page fractions — the only part rendered; null = BLANK (paper). */
    val box: PageRect?,
    /** Detected paper gray (0..255); null keeps the default white. */
    val paperGray: Int?,
)

/** Zoom range and anchoring math for the pinch/double-tap container. */
object ZoomMath {

    const val MIN = 1f
    const val MAX = 5f
    const val DOUBLE_TAP = 2.5f

    fun clamp(zoom: Float): Float = zoom.coerceIn(MIN, MAX)

    /**
     * Horizontal scroll so the content point under [anchorViewport] (viewport pixels) stays
     * there when zoom changes [from] -> [to]; [contentWidth] gives the content width at a zoom.
     */
    fun anchoredScroll(
        scroll: Int,
        viewport: Int,
        anchorViewport: Int,
        from: Float,
        to: Float,
        contentWidth: (zoom: Float) -> Int,
    ): Int {
        val anchorContent = scroll + anchorViewport
        val target = anchorContent * (to / from) - anchorViewport
        val maxScroll = (contentWidth(to) - viewport).coerceAtLeast(0)
        return target.roundToInt().coerceIn(0, maxScroll)
    }

    /**
     * Scroll offset inside the anchor item after a zoom. Items are laid out at base size and
     * shown scaled by the zoom, so the anchor point is a fixed number of layout pixels into
     * its item; the screen row it must stay on is [anchorViewportY] screen pixels, which is
     * anchorViewportY / zoom layout pixels. Never negative (an anchor near the item top may
     * drift a little instead).
     */
    fun anchoredItemOffset(anchorWithinItemPx: Int, anchorViewportY: Int, to: Float): Int =
        (anchorWithinItemPx - anchorViewportY / to).roundToInt().coerceAtLeast(0)
}
