package com.qomarhsn.pdfshelf.core.common

import kotlinx.coroutines.CancellationException

/**
 * Runs one ContentResolver-backed probe and returns [fallback] when the provider fails for any
 * non-fatal reason. Providers throw far more than the documented SecurityException/IOException
 * for content that is gone: a document that was deleted between scan and probe crashes the
 * tree-containment resolution with IllegalArgumentException —
 * "Failed to determine if primary:.../x.pdf is child of primary:...: FileNotFoundException:
 * Missing file" — observed on device (M6), first in the missing scan and again when the reader
 * opened the same vanished book directly. Since every such call is a probe of "can I still
 * read this?", such a failure means unreadable/missing, not a crash. Coroutine cancellation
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
