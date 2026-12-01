package com.qomarhsn.pdfshelf.core.saf

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.random.Random

/** M8 on device: whole-document reads honour the cap and never hand back a prefix (backup restore). */
@RunWith(AndroidJUnit4::class)
class SafDocumentIoTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val io = ContentResolverDocumentIo(context.contentResolver)

    private fun file(name: String, size: Int): Pair<Uri, ByteArray> {
        val bytes = Random(size).nextBytes(size)
        val uri = Uri.fromFile(File(context.cacheDir, name).apply { writeBytes(bytes) })
        return uri to bytes
    }

    @Test
    fun readsWholeSmallFilesAndExactCapFiles() = runBlocking {
        val (smallUri, small) = file("io-small.json", 100)
        assertArrayEquals(small, io.readBytes(smallUri.toString(), maxBytes = 1_000))
        val (capUri, atCap) = file("io-cap.json", 70_000)
        assertArrayEquals(atCap, io.readBytes(capUri.toString(), maxBytes = 70_000))
        val (emptyUri, _) = file("io-empty.json", 0)
        assertArrayEquals(ByteArray(0), io.readBytes(emptyUri.toString(), maxBytes = 10))
        Unit
    }

    @Test
    fun aFileOverTheCapIsNullNotAPrefix() = runBlocking {
        val (uri, _) = file("io-big.json", 200_000)
        assertNull(io.readBytes(uri.toString(), maxBytes = 199_999))
        assertNull(io.readBytes(uri.toString(), maxBytes = 1))
        assertNull(io.readBytes(uri.toString(), maxBytes = 0))
        assertNull(io.readBytes(uri.toString(), maxBytes = -5))
        Unit
    }

    @Test
    fun writesThenReadsBackAndReportsFailures() = runBlocking {
        val target = File(context.cacheDir, "io-roundtrip.json")
        val payload = """{"schemaVersion":1}""".toByteArray()
        assertTrue(io.writeBytes(Uri.fromFile(target).toString(), payload))
        assertArrayEquals(payload, io.readBytes(Uri.fromFile(target).toString(), maxBytes = 1_000))
        // A missing document and a malformed URI are null / false, never exceptions.
        assertNull(io.readBytes(Uri.fromFile(File(context.cacheDir, "nope/missing.json")).toString(), maxBytes = 10))
        assertNull(io.readBytes("not a uri at all", maxBytes = 10))
        assertFalse(io.writeBytes("not a uri at all", payload))
        Unit
    }
}
