package com.qomarhsn.pdfshelf.core.saf

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import com.qomarhsn.pdfshelf.core.common.Fingerprint
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileInputStream
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Display name and size as reported by the document provider. */
data class SafFileMeta(val displayName: String?, val sizeBytes: Long?)

/**
 * Everything the library needs from the Storage Access Framework, behind one narrow port so the
 * import pipeline and missing detection stay unit-testable (see .plan/ARCHITECTURE.md, SAF).
 * URIs are the strings stored on [com.qomarhsn.pdfshelf.core.database.BookEntity]; parsing
 * happens inside the Android-only implementation.
 */
interface SafGateway {

    /** Take a persistable read grant so a picked URI keeps working across reboots. */
    fun persistPermission(uri: String)

    /** Provider row metadata, null when the URI no longer resolves. */
    suspend fun fileMeta(uri: String): SafFileMeta?

    /** Cheap missing-file probe: can the file still be opened for reading? */
    suspend fun isReadable(uri: String): Boolean

    /** First [maxBytes] of the file (fewer when the file is shorter). */
    suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray?
}

/**
 * Runs one SAF/ContentResolver call and returns [fallback] when the provider fails for any
 * non-fatal reason. Providers throw far more than the documented SecurityException/IOException
 * for content that is gone: a document that was deleted between scan and probe crashes the
 * tree-containment resolution with IllegalArgumentException —
 * "Failed to determine if primary:.../x.pdf is child of primary:...: FileNotFoundException:
 * Missing file" — observed on device (M6). Since every SAF call here is a probe of "can I
 * still read this?", such a failure means unreadable, not a crash. Coroutine cancellation
 * and fatal VM errors (OutOfMemoryError, LinkageError, ...) still propagate.
 */
internal inline fun <T> safProbe(fallback: T, block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (e: VirtualMachineError) {
    throw e
} catch (e: LinkageError) {
    throw e
} catch (_: Throwable) {
    fallback
}

/** ContentResolver-backed implementation. All I/O runs on [ioDispatcher]. */
class SafClient(
    private val resolver: ContentResolver,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : SafGateway {

    override fun persistPermission(uri: String) {
        try {
            resolver.takePersistableUriPermission(Uri.parse(uri), Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // The provider refused (e.g. a non-persistable grant); the book still imports,
            // but missing detection may flag it later.
        }
    }

    override suspend fun fileMeta(uri: String): SafFileMeta? = withContext(ioDispatcher) {
        safProbe(fallback = null) {
            resolver.query(
                Uri.parse(uri),
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@safProbe null
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                SafFileMeta(
                    displayName = if (nameIndex >= 0) cursor.getString(nameIndex) else null,
                    sizeBytes = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else null,
                )
            }
        }
    }

    override suspend fun isReadable(uri: String): Boolean = withContext(ioDispatcher) {
        safProbe(fallback = false) {
            resolver.openFileDescriptor(Uri.parse(uri), "r")?.close()
            true
        }
    }

    override suspend fun readPrefix(uri: String, maxBytes: Int): ByteArray? = withContext(ioDispatcher) {
        val pfd = safProbe(fallback = null) { resolver.openFileDescriptor(Uri.parse(uri), "r") }
            ?: return@withContext null
        pfd.use { descriptor ->
            try {
                FileInputStream(descriptor.fileDescriptor).use { input ->
                    val buffer = ByteArray(maxBytes)
                    var offset = 0
                    while (offset < maxBytes) {
                        val read = input.read(buffer, offset, maxBytes - offset)
                        if (read < 0) break
                        offset += read
                    }
                    if (offset == maxBytes) buffer else buffer.copyOf(offset)
                }
            } catch (_: IOException) {
                null
            }
        }
    }
}

/** Computes the architecture fingerprint (`size + SHA-256 of the first 64 KB`) over SAF. */
fun interface Fingerprinter {
    /** Null when the file is unreadable or the provider does not report a size. */
    suspend fun fingerprint(uri: String): String?
}

class SafFingerprinter(
    private val gateway: SafGateway,
    private val prefixBytes: Int = Fingerprint.PREFIX_BYTES,
) : Fingerprinter {
    override suspend fun fingerprint(uri: String): String? {
        val prefix = gateway.readPrefix(uri, prefixBytes) ?: return null
        val size = gateway.fileMeta(uri)?.sizeBytes ?: return null
        return Fingerprint.of(size, prefix)
    }
}
