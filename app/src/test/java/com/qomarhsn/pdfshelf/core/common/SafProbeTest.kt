package com.qomarhsn.pdfshelf.core.common

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/**
 * Pins the exception contract of the SAF probe helper (M6 device crash): a document deleted
 * between scan and probe makes the provider fail with IllegalArgumentException
 * ("Failed to determine if ... is child of ...: FileNotFoundException: Missing file"), not
 * with the documented SecurityException/IOException — the probe must answer "unreadable"
 * instead of crashing the caller. Cancellation and fatal VM errors still propagate.
 */
class SafProbeTest {

    /** The exact failure Waydroid produced for a folder-scanned book whose file was deleted. */
    private val vanishedDocument = IllegalArgumentException(
        "Failed to determine if primary:Download/pdfshelf-cancel/u060.pdf is child of " +
            "primary:Download/pdfshelf-cancel: java.io.FileNotFoundException: Missing file",
    )

    @Test
    fun `a vanished document is reported unreadable`() {
        assertEquals(false, safProbe(fallback = false) { throw vanishedDocument })
        assertEquals(null, safProbe<String?>(fallback = null) { throw vanishedDocument })
    }

    @Test
    fun `revoked grants and provider io failures are reported unreadable`() {
        assertEquals(false, safProbe(false) { throw SecurityException("no grant") })
        assertEquals(false, safProbe(false) { throw IOException("EIO") })
        // Providers can also fail with bare RuntimeExceptions (DeadObjectException, ...).
        assertEquals(false, safProbe(false) { throw IllegalStateException("provider died") })
    }

    @Test
    fun `a working probe passes its value through`() {
        assertEquals(true, safProbe(false) { true })
        assertEquals("meta", safProbe<String?>("x") { "meta" })
    }

    @Test
    fun `cancellation is never swallowed`() {
        val cancelled = CancellationException("job cancelled")
        try {
            safProbe(false) { throw cancelled }
            fail("CancellationException was swallowed by the probe")
        } catch (expected: CancellationException) {
            assertSame(cancelled, expected)
        }
    }

    @Test
    fun `fatal vm errors are never swallowed`() {
        try {
            safProbe(false) { throw OutOfMemoryError("real error") }
            fail("OutOfMemoryError was swallowed by the probe")
        } catch (expected: OutOfMemoryError) {
            assertSame("real error", expected.message)
        }
        try {
            safProbe(false) { throw LinkageError("class broken") }
            fail("LinkageError was swallowed by the probe")
        } catch (expected: LinkageError) {
            assertSame("class broken", expected.message)
        }
    }
}
