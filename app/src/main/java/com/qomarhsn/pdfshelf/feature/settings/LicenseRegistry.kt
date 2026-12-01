package com.qomarhsn.pdfshelf.feature.settings

import androidx.annotation.StringRes
import com.qomarhsn.pdfshelf.R

/**
 * One bundled component shown on the licences screen (PRD F12: open-source licences,
 * offline). The full licence texts live in `assets/licenses/`; Literata's OFL text ships
 * with the font and is copied there so both stay together. One row per dependency family of
 * the resolved runtime classpath (M8 audit, see .plan/STATE.md): the "Kotlin" row covers the
 * stdlib, kotlinx.coroutines, kotlinx.serialization and atomicfu; "Guava" covers its
 * failureaccess/listenablefuture companions; the annotations row covers the Error Prone,
 * JSpecify and J2ObjC jars AndroidX and Guava bring along.
 */
data class LicenseEntry(
    val id: String,
    @StringRes val nameRes: Int,
    /** Short licence identifier shown on the row, e.g. "Apache-2.0". */
    @StringRes val licenseLabelRes: Int,
    /** Path inside assets of the full licence text. */
    val assetPath: String,
)

object LicenseRegistry {

    val all: List<LicenseEntry> = listOf(
        LicenseEntry(
            id = "pdfshelf",
            nameRes = R.string.license_pdfshelf_name,
            licenseLabelRes = R.string.license_label_gpl,
            assetPath = "licenses/gpl-3.0.txt",
        ),
        LicenseEntry(
            id = "androidx",
            nameRes = R.string.license_androidx_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "kotlin",
            nameRes = R.string.license_kotlin_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "pdfiumandroidkt",
            nameRes = R.string.license_pdfiumandroidkt_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "pdfium",
            nameRes = R.string.license_pdfium_name,
            licenseLabelRes = R.string.license_label_bsd,
            assetPath = "licenses/bsd-3-clause-pdfium.txt",
        ),
        LicenseEntry(
            id = "guava",
            nameRes = R.string.license_guava_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "okio",
            nameRes = R.string.license_okio_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "protobuf",
            nameRes = R.string.license_protobuf_name,
            licenseLabelRes = R.string.license_label_bsd,
            assetPath = "licenses/bsd-3-clause-protobuf.txt",
        ),
        LicenseEntry(
            id = "googleannotations",
            nameRes = R.string.license_googleannotations_name,
            licenseLabelRes = R.string.license_label_apache,
            assetPath = "licenses/apache-2.0.txt",
        ),
        LicenseEntry(
            id = "literata",
            nameRes = R.string.license_literata_name,
            licenseLabelRes = R.string.license_label_ofl,
            assetPath = "licenses/ofl-1.1.txt",
        ),
    )

    fun byId(id: String): LicenseEntry? = all.firstOrNull { it.id == id }
}
