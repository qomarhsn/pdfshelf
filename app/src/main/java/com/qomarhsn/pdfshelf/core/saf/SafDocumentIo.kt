package com.qomarhsn.pdfshelf.core.saf

import android.content.ContentResolver
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import androidx.core.net.toUri
import kotlinx.coroutines.withContext

/**
 * Whole-document reads and writes through SAF, for the backup file (PRD F10). Separate from
 * [SafGateway] on purpose: the library only needs metadata, prefixes and grants, while the
 * backup needs the whole JSON text in and out of a `CreateDocument`/`OpenDocument` URI.
 */
interface SafDocumentIo {
    /** The document's bytes, or null when it cannot be read or is larger than [maxBytes]. */
    suspend fun readBytes(uri: String, maxBytes: Int): ByteArray?

    /** True when the document was written completely. */
    suspend fun writeBytes(uri: String, bytes: ByteArray): Boolean
}

class ContentResolverDocumentIo(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SafDocumentIo {

    /**
     * Reads at most [maxBytes]; a longer document yields null rather than a prefix. The buffer
     * grows with the content (M8): the backup cap is 32 MiB, and a small file used to allocate
     * the whole cap up front on every restore attempt.
     */
    override suspend fun readBytes(uri: String, maxBytes: Int): ByteArray? = withContext(ioDispatcher) {
        if (maxBytes <= 0) return@withContext null
        try {
            resolver.openInputStream(uri.toUri())?.use { input ->
                var buffer = ByteArray(minOf(maxBytes, CHUNK_BYTES))
                var offset = 0
                while (true) {
                    if (offset == buffer.size) {
                        if (buffer.size >= maxBytes) {
                            // The cap is full: one more readable byte means the document is too large.
                            return@use if (input.read() >= 0) null else buffer
                        }
                        val grown = minOf(maxBytes, buffer.size * 2)
                        buffer = buffer.copyOf(grown)
                    }
                    val read = input.read(buffer, offset, buffer.size - offset)
                    if (read < 0) break
                    offset += read
                }
                if (offset == buffer.size) buffer else buffer.copyOf(offset)
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            // Malformed or unsupported document URI.
            null
        }
    }

    override suspend fun writeBytes(uri: String, bytes: ByteArray): Boolean = withContext(ioDispatcher) {
        try {
            resolver.openOutputStream(uri.toUri(), "wt")?.use { output -> output.write(bytes) }
            true
        } catch (_: SecurityException) {
            false
        } catch (_: IOException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private companion object {
        /** First allocation; doubled until the cap. */
        const val CHUNK_BYTES = 64 * 1024
    }
}
