package com.qomarhsn.pdfshelf

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins `version.properties` (the F-Droid update-check anchor, see
 * fdroid/com.qomarhsn.pdfshelf.yml) to `pdfshelfVersionName` in app/build.gradle.kts, so the
 * two can never drift: a release bump must touch both, or the build fails here.
 *
 * Pure JVM — reads files relative to the Gradle test working directory (the `app` module),
 * falling back to the repo root so the test works from either invocation context.
 */
class VersionReferenceTest {

    private fun resolve(vararg candidates: String): File =
        candidates.map(::File).firstOrNull(File::exists)
            ?: error("None of ${candidates.toList()} exist; run from the app module or repo root")

    @Test
    fun `version properties match pdfshelfVersionName and the derived version code`() {
        val gradleFile = resolve("app/build.gradle.kts", "../app/build.gradle.kts")
        val gradleText = gradleFile.readText()
        val gradleVersion = Regex("""pdfshelfVersionName\s*=\s*"([^"]+)"""")
            .find(gradleText)?.groupValues?.get(1)
            ?: error("pdfshelfVersionName assignment not found in ${gradleFile.path}")

        val props = java.util.Properties().apply {
            resolve("version.properties", "../version.properties").inputStream().use(::load)
        }
        val propsVersion = checkNotNull(props.getProperty("versionName")) {
            "versionName missing from version.properties"
        }
        val propsCode = props.getProperty("versionCode")?.toIntOrNull()
            ?: error("versionCode missing or not an int in version.properties")

        assertEquals(
            "version.properties versionName must equal pdfshelfVersionName",
            gradleVersion,
            propsVersion,
        )

        val parts = gradleVersion.split('.')
        assertEquals("versionName must be major.minor.patch", 3, parts.size)
        val (major, minor, patch) = parts.map { it.toIntOrNull() ?: error("Bad version part in $gradleVersion") }
        assertTrue(
            "minor and patch must stay single-digit so the derived code is unambiguous",
            minor in 0..9 && patch in 0..9,
        )
        assertEquals(
            "versionCode must be major*100 + minor*10 + patch of the versionName",
            major * 100 + minor * 10 + patch,
            propsCode,
        )
    }
}
