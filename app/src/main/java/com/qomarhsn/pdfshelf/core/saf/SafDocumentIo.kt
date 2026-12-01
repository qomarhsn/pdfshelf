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

    override suspend fun readBytes(uri: String, maxBytes: Int): ByteArray? = withContext(ioDispatcher) {
        try {
            resolver.openInputStream(uri.toUri())?.use { input ->
                val buffer = ByteArray(maxBytes)
                var offset = 0
                while (offset < maxBytes) {
                    val read = input.read(buffer, offset, maxBytes - offset)
                    if (read < 0) break
                    offset += read
                }
                // One more byte means the file is over the cap: refuse rather than restore a prefix.
                if (offset == maxBytes && input.read() >= 0) null else buffer.copyOf(offset)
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
}
