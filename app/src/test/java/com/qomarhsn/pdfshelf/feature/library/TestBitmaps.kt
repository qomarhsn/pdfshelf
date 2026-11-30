package com.qomarhsn.pdfshelf.feature.library

import android.graphics.Bitmap

/**
 * JVM unit tests get the stubbed android.jar, where bitmap creation is not mocked.
 * A bare instance (no constructor, no native state) is enough for fakes that only
 * pass the reference around and never touch its pixels.
 */
object TestBitmaps {

    val anyCover: Bitmap by lazy {
        val field = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null) as sun.misc.Unsafe
        unsafe.allocateInstance(Bitmap::class.java) as Bitmap
    }
}
