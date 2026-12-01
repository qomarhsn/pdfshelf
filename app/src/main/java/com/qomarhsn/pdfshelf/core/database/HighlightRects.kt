package com.qomarhsn.pdfshelf.core.database

import com.qomarhsn.pdfshelf.core.pdf.PageRect
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * JSON codec for [HighlightEntity.rectsJson]. Rects are fractions of the page the reader shows,
 * so a highlight survives zoom, device rotation and a re-render. Decoding never throws: a row
 * written by an older or broken build simply has no rects.
 */
object HighlightRects {

    @Serializable
    private data class Dto(val l: Float, val t: Float, val r: Float, val b: Float)

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(rects: List<PageRect>): String =
        json.encodeToString(ListSerializer, rects.map { Dto(it.left, it.top, it.right, it.bottom) })

    fun decode(raw: String?): List<PageRect> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            json.decodeFromString(ListSerializer, raw)
                .map { PageRect(it.l, it.t, it.r, it.b).normalized() }
                .filter { it.width > 0f && it.height > 0f }
        }.getOrDefault(emptyList())
    }

    private val ListSerializer = kotlinx.serialization.builtins.ListSerializer(Dto.serializer())
}