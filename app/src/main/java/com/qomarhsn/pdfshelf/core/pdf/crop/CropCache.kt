package com.qomarhsn.pdfshelf.core.pdf.crop

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Per-book crop results on disk (SPEC "Cache"): `filesDir/crops/<bookId>.json`, keyed by the
 * book's file fingerprint and the algorithm version, so a changed file or a detector update
 * invalidates silently and the book is re-analysed. Not part of backups (device-local like
 * covers and page thumbs); deleted with the book.
 */
class CropCache(private val dir: File, private val json: Json = Json { ignoreUnknownKeys = true }) {

    /** Bump when the detector or planner changes meaning; old files are re-analysed. */
    companion object {
        const val VERSION = 1
        const val DIR = "crops"
    }

    /** Loads the book's cached results, or null when missing/mismatched/corrupt. */
    fun load(bookId: String, fingerprint: String): CropBookDto? {
        val file = fileOf(bookId)
        if (!file.isFile) return null
        val book = try {
            json.decodeFromString<CropBookDto>(file.readText())
        } catch (_: Exception) {
            return null
        }
        if (book.version != VERSION || book.fingerprint != fingerprint) return null
        return book
    }

    /**
     * Atomic write: tmp file + rename, so a crash mid-write never leaves a torn cache. The
     * cache is best-effort: a full or unwritable disk just means the book is analysed again
     * next time, it must never take the reader down.
     */
    fun save(bookId: String, book: CropBookDto) {
        val tmp = File(dir, "$bookId.json.tmp")
        try {
            dir.mkdirs()
            tmp.writeText(json.encodeToString(CropBookDto.serializer(), book))
            if (!tmp.renameTo(fileOf(bookId))) {
                tmp.delete()
            }
        } catch (_: java.io.IOException) {
            tmp.delete()
        }
    }

    fun delete(bookId: String) {
        fileOf(bookId).delete()
    }

    private fun fileOf(bookId: String) = File(dir, "$bookId.json")

    /** Cached DTOs back into live results (fractions survive the round trip exactly). */
    fun toResults(book: CropBookDto): List<CropResult> = book.pages.map { page ->
        CropResult(
            page = page.page,
            box = page.box?.let {
                PageRect(it.left, it.top, it.right, it.bottom).normalized()
            } ?: PageRect(0f, 0f, 1f, 1f),
            paper = page.paper,
            confidence = page.confidence.toConfidence(),
            rejectedInk = page.rejectedInk,
        )
    }

    fun toDto(results: List<CropResult>, fingerprint: String, w: Float?): CropBookDto = CropBookDto(
        fingerprint = fingerprint,
        version = VERSION,
        w = w,
        pages = results.map { result ->
            CropPageDto(
                page = result.page,
                box = result.box.takeIf { result.confidence != CropConfidence.BLANK }
                    ?.let { CropBoxDto(it.left, it.top, it.right, it.bottom) },
                paper = result.paper,
                confidence = result.confidence.name,
                rejectedInk = result.rejectedInk,
            )
        },
    )

    private fun String.toConfidence(): CropConfidence =
        CropConfidence.entries.firstOrNull { it.name == this } ?: CropConfidence.PICTURE
}

/** Serialisable form of one page's crop result; [box] is null for BLANK pages. */
@Serializable
data class CropPageDto(
    val page: Int,
    val box: CropBoxDto?,
    val paper: Int,
    val confidence: String,
    val rejectedInk: Float,
)

@Serializable
data class CropBoxDto(val left: Float, val top: Float, val right: Float, val bottom: Float)

/** The whole book's cached crop state: fingerprint, algorithm version, W, per-page results. */
@Serializable
data class CropBookDto(
    val fingerprint: String,
    val version: Int,
    val w: Float?,
    val pages: List<CropPageDto>,
)