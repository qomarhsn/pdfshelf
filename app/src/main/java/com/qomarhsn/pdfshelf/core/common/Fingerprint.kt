package com.qomarhsn.pdfshelf.core.common

import java.security.MessageDigest

/**
 * Stable book identity for duplicate detection and relinking (see .plan/ARCHITECTURE.md, Data):
 * file size plus the SHA-256 of the first 64 KB. Cheap to compute over a SAF stream and stable
 * across moves and renames, unlike the URI.
 */
object Fingerprint {

    /** Number of leading bytes hashed. */
    const val PREFIX_BYTES: Int = 64 * 1024

    /** `"<sizeBytes>:<sha256 hex>"`, e.g. `"5312:e3b0c442..."`. */
    fun of(sizeBytes: Long, prefix: ByteArray): String = "$sizeBytes:${sha256Hex(prefix)}"

    fun sha256Hex(bytes: ByteArray): String = MessageDigest
        .getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }
}
