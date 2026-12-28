package com.coinchecker.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.coinchecker.android.data.storage.AndroidCoinImageStorage
import com.coinchecker.android.data.storage.CoinImageStorageException
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinImageStorageTest {
    @Test
    fun corruptImageIsRejectedWithoutLeavingAStoredFile() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "corrupt-coin-source.jpg")
        source.writeBytes(byteArrayOf(1, 2, 3, 4, 5))
        val storage = AndroidCoinImageStorage(context)
        val directory = File(context.filesDir, "coin_images")
        val before = storedFilePaths(directory)
        var created = emptySet<String>()
        try {
            assertThrows(CoinImageStorageException::class.java) {
                runBlocking { storage.save(source.toURI().toString()) }
            }

            created = storedFilePaths(directory) - before
            assertTrue(created.isEmpty())
        } finally {
            source.delete()
            created.map(::File).forEach { it.delete() }
        }
    }

    @Test
    fun largeImageIsResizedAndStoredAsReadableJpeg() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val source = File(context.cacheDir, "large-coin-source.jpg")
        val bitmap = Bitmap.createBitmap(2400, 1200, Bitmap.Config.ARGB_8888)
        try {
            FileOutputStream(source).use { output ->
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, output))
            }
        } finally {
            bitmap.recycle()
        }
        val storage = AndroidCoinImageStorage(context)
        var storedFile: File? = null
        try {
            val stored = runBlocking { storage.save(source.toURI().toString()) }
            storedFile = storage.fileFor(stored.fileName)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(storedFile.absolutePath, bounds)

            assertTrue(storedFile.exists())
            assertTrue(max(bounds.outWidth, bounds.outHeight) <= 1600)
            assertEquals(bounds.outWidth, stored.width)
            assertEquals(bounds.outHeight, stored.height)
        } finally {
            source.delete()
            storedFile?.delete()
        }
    }

    @Test
    fun staleInterruptedWriteIsRemovedButRecentWriteIsPreserved() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val directory = File(context.filesDir, "coin_images")
        check(directory.isDirectory || directory.mkdirs())
        val suffix = System.nanoTime()
        val stale = File(directory, "coin_output_stale_$suffix.tmp")
        val recent = File(directory, "coin_output_recent_$suffix.tmp")
        stale.writeText("partial")
        recent.writeText("active")
        assertTrue(stale.setLastModified(System.currentTimeMillis() - 2 * 60 * 60 * 1000L))
        try {
            AndroidCoinImageStorage(context)

            assertFalse(stale.exists())
            assertTrue(recent.exists())
        } finally {
            stale.delete()
            recent.delete()
        }
    }

    private fun storedFilePaths(directory: File): Set<String> =
        directory.listFiles().orEmpty().map { it.absolutePath }.toSet()
}
