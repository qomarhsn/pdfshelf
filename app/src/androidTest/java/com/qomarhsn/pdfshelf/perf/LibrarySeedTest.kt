package com.qomarhsn.pdfshelf.perf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.qomarhsn.pdfshelf.core.database.BookEntity
import com.qomarhsn.pdfshelf.core.database.PdfshelfDatabase
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Library perf seed (M8, PRD: "1,000-book library scrolls at 60 fps"). Writes into the app's REAL
 * database so the UI can be measured on a normal launch. By default the run is a round trip
 * (1,000 rows and covers inserted in one transaction, then removed again), which doubles as a
 * bulk-write test. With the instrumentation argument `seed1000=true` the rows are left behind for
 * a scroll measurement:
 *
 * `adb shell am instrument -w -e class com.qomarhsn.pdfshelf.perf.LibrarySeedTest#thousandBooks \
 *      -e seed1000 true com.qomarhsn.pdfshelf.test/androidx.test.runner.AndroidJUnitRunner`
 *
 * Rows are recognisable by the id prefix `perf-`; `perf1000=false` (or any other value) removes
 * a previous seed instead of inserting one.
 */
@RunWith(AndroidJUnit4::class)
class LibrarySeedTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun thousandBooks() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        val keep = arguments.getString("seed1000") == "true"
        val remove = arguments.getString("seed1000") == "false"
        val db = Room
            .databaseBuilder(context, PdfshelfDatabase::class.java, PdfshelfDatabase.NAME)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.bookDao()
            val seededBefore = dao.allBooks().count { it.id.startsWith(PREFIX) }
            if (remove || (!keep && seededBefore > 0)) {
                db.withTransaction { seeded(dao).forEach { dao.delete(it.id) } }
                assertEquals(0, dao.allBooks().count { it.id.startsWith(PREFIX) })
                coversDir().deleteRecursively()
                return@runBlocking
            }

            val books = (1..COUNT).map { index ->
                BookEntity(
                    id = "$PREFIX%04d".format(index),
                    uri = "content://perf.invalid/books/$index.pdf",
                    treeUri = null,
                    displayName = "Book $index",
                    title = "Perf book $index of $COUNT",
                    pageCount = 100 + index % 400,
                    sizeBytes = 1_000_000L * (index % 50 + 1),
                    fingerprint = "${index}:perf",
                    coverPath = coverFile(index).absolutePath,
                    addedAt = 1_000_000L + index,
                    lastOpenedAt = if (index % 3 == 0) 2_000_000L + index else null,
                    lastPage = index % 50,
                    lastOffset = 0.25f,
                    readingMode = null,
                    isFavorite = index % 10 == 0,
                    isMissing = index % 25 == 0,
                    isEncrypted = false,
                )
            }
            writeCovers()
            val start = System.currentTimeMillis()
            db.withTransaction {
                // Idempotent: a seed left by an earlier run is replaced, never duplicated.
                seeded(dao).forEach { dao.delete(it.id) }
                dao.insertAll(books)
            }
            val elapsed = System.currentTimeMillis() - start
            assertEquals(COUNT, seeded(dao).size)
            assertTrue("1,000 rows should insert in seconds, took $elapsed ms", elapsed < 10_000)
            if (!keep) {
                db.withTransaction { books.forEach { dao.delete(it.id) } }
                assertEquals(0, seeded(dao).size)
                coversDir().deleteRecursively()
            }
        } finally {
            db.close()
        }
    }

    private suspend fun seeded(dao: com.qomarhsn.pdfshelf.core.database.BookDao) = dao.allBooks().filter { it.id.startsWith(PREFIX) }

    private fun coversDir(): File = File(context.filesDir, "covers")

    private fun coverFile(index: Int): File = File(coversDir(), "$PREFIX%04d.jpg".format(index))

    /** 1,000 distinct 480x640 JPEG covers with varying hues, so the grid decodes real images. */
    private fun writeCovers() {
        val dir = coversDir()
        dir.mkdirs()
        val paint = Paint()
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 48f }
        for (index in 1..COUNT) {
            val bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            paint.color = android.graphics.Color.HSVToColor(floatArrayOf((index * 37) % 360f, 0.45f, 0.85f))
            canvas.drawRect(0f, 0f, 480f, 640f, paint)
            paint.color = android.graphics.Color.argb(90, 0, 0, 0)
            canvas.drawRect(0f, 400f, 480f, 640f, paint)
            text.color = android.graphics.Color.WHITE
            canvas.drawText("Book $index", 32f, 540f, text)
            coverFile(index).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bitmap.recycle()
        }
    }

    private companion object {
        const val PREFIX = "perf-"
        const val COUNT = 1_000
    }
}
