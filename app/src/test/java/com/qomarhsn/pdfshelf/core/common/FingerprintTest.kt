package com.qomarhsn.pdfshelf.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class FingerprintTest {

    @Test
    fun `sha256 of empty input matches the standard vector`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            Fingerprint.sha256Hex(ByteArray(0)),
        )
    }

    @Test
    fun `sha256 of abc matches the standard vector`() {
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            Fingerprint.sha256Hex("abc".toByteArray()),
        )
    }

    @Test
    fun `fingerprint is size prefix plus hash`() {
        val prefix = "abc".toByteArray()
        assertEquals("123:${Fingerprint.sha256Hex(prefix)}", Fingerprint.of(123L, prefix))
    }

    @Test
    fun `same content different size is a different fingerprint`() {
        val prefix = ByteArray(16) { it.toByte() }
        assertEquals(false, Fingerprint.of(16, prefix) == Fingerprint.of(17, prefix))
    }

    @Test
    fun `fingerprint is stable for identical input`() {
        val prefix = "stable".toByteArray()
        assertEquals(Fingerprint.of(6, prefix), Fingerprint.of(6, prefix))
    }

    @Test
    fun `64KB prefix constant matches the architecture decision`() {
        assertEquals(64 * 1024, Fingerprint.PREFIX_BYTES)
    }
}
