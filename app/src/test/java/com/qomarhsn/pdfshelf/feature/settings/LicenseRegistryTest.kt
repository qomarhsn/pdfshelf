package com.qomarhsn.pdfshelf.feature.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The licences screen is built from this registry; a broken entry would show an empty
 * screen, so the structure is pinned here. The asset files themselves are device-side
 * (verified in the walkthrough).
 */
class LicenseRegistryTest {

    @Test
    fun `every entry has a unique id and a non-blank asset path`() {
        val ids = LicenseRegistry.all.map { it.id }
        assertEquals(ids.size, ids.distinct().size)
        assertTrue(LicenseRegistry.all.all { it.assetPath.startsWith("licenses/") })
    }

    @Test
    fun `every bundled license text is covered by an entry`() {
        val covered = setOf(
            "licenses/gpl-3.0.txt",
            "licenses/apache-2.0.txt",
            "licenses/bsd-3-clause-pdfium.txt",
            "licenses/ofl-1.1.txt",
        )
        assertEquals(covered, LicenseRegistry.all.map { it.assetPath }.toSet())
    }

    @Test
    fun `lookup by id finds entries`() {
        assertEquals("licenses/bsd-3-clause-pdfium.txt", LicenseRegistry.byId("pdfium")?.assetPath)
        assertEquals(null, LicenseRegistry.byId("missing"))
    }
}
