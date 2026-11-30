package com.qomarhsn.pdfshelf.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.qomarhsn.pdfshelf.R

/**
 * Literata (OFL, bundled in res/font) carries book titles and large headings;
 * the system sans handles the rest of the UI (see .plan/UX.md).
 * Static instances at optical size 12, weights 400/500/600.
 */
internal val Literata = FontFamily(
    Font(R.font.literata_regular, FontWeight.Normal),
    Font(R.font.literata_medium, FontWeight.Medium),
    Font(R.font.literata_semibold, FontWeight.SemiBold),
)

private val Base = Typography()

/** M3 type scale; Literata slots in where books and large headings appear. Hierarchy by size, not weight. */
internal val PdfshelfTypography = Base.copy(
    displayLarge = Base.displayLarge.copy(fontFamily = Literata),
    displayMedium = Base.displayMedium.copy(fontFamily = Literata),
    displaySmall = Base.displaySmall.copy(fontFamily = Literata),
    headlineLarge = Base.headlineLarge.copy(fontFamily = Literata),
    headlineMedium = Base.headlineMedium.copy(fontFamily = Literata),
    headlineSmall = Base.headlineSmall.copy(fontFamily = Literata),
    titleLarge = Base.titleLarge.copy(fontFamily = Literata),
    titleMedium = Base.titleMedium.copy(fontFamily = Literata, fontWeight = FontWeight.Normal),
)
