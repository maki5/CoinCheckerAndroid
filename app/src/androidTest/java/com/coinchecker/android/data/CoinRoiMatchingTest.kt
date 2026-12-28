package com.coinchecker.android.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.matching.CoinImageMatcher
import java.io.File
import java.util.Random
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinRoiMatchingTest {
    @Test
    fun fullCoinUsesRoiAndPartialCoinFallsBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val full = copyAsset(context, "germany-2-euro.jpg")
        val partial = copyAsset(context, "uk-1-pound.jpg")
        try {
            runBlocking {
                val fullWithRoi = CoinImageMatcher(coinRoiEnabled = true).extractFeatures(full)
                val fullWithoutRoi = CoinImageMatcher(coinRoiEnabled = false).extractFeatures(full)
                assertFalse(
                    "A complete coin should produce ROI-masked features",
                    fullWithRoi.descriptorBytes.contentEquals(fullWithoutRoi.descriptorBytes),
                )

                val partialWithRoi = CoinImageMatcher(coinRoiEnabled = true).extractFeatures(partial)
                val partialWithoutRoi = CoinImageMatcher(coinRoiEnabled = false).extractFeatures(partial)
                assertTrue(
                    "A partial coin should use the full-image fallback",
                    partialWithRoi.descriptorBytes.contentEquals(partialWithoutRoi.descriptorBytes),
                )
            }
        } finally {
            full.delete()
            partial.delete()
        }
    }

    @Test
    fun dimLightSameDesignMatchesAndDifferentDesignDoesNot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dim = darkenAsset(context, "germany-2-euro.jpg", 0.35f)
        val variant = copyAsset(context, "germany-2-euro-variant.jpg")
        val different = copyAsset(context, "spain-2-euro.jpg")
        try {
            val matcher = CoinImageMatcher()
            val positive = runBlocking { matcher.matchFiles(dim, variant) }
            val negative = runBlocking { matcher.matchFiles(dim, different) }
            println("Dim same-design result: $positive")
            println("Dim different-design result: $negative")
            assertTrue("Expected the dim same-design pair to match: $positive", positive.isMatch)
            assertFalse("Expected the dim different-design pair not to match: $negative", negative.isMatch)
        } finally {
            dim.delete()
            variant.delete()
            different.delete()
        }
    }

    @Test
    fun multipleCoinsFallBackToFullImageFeatures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = multipleCoinsFile(context)
        try {
            runBlocking {
                val withRoi = CoinImageMatcher(coinRoiEnabled = true).extractFeatures(file)
                val withoutRoi = CoinImageMatcher(coinRoiEnabled = false).extractFeatures(file)
                assertTrue("The composite should contain usable features", withRoi.keypointCount > 0)
                assertTrue(
                    "Ambiguous multiple coins must not be cropped to one coin",
                    withRoi.descriptorBytes.contentEquals(withoutRoi.descriptorBytes),
                )
            }
        } finally {
            file.delete()
        }
    }

    @Test
    fun noisyImageFallsBackToFullImageFeatures() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = noisyFile(context)
        try {
            runBlocking {
                val withRoi = CoinImageMatcher(coinRoiEnabled = true).extractFeatures(file)
                val withoutRoi = CoinImageMatcher(coinRoiEnabled = false).extractFeatures(file)
                assertTrue(
                    "Noise must not produce an unreliable coin crop",
                    withRoi.descriptorBytes.contentEquals(withoutRoi.descriptorBytes),
                )
            }
        } finally {
            file.delete()
        }
    }

    private fun copyAsset(context: Context, name: String): File {
        val destination = File(context.cacheDir, "roi-$name")
        InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use { input ->
            destination.outputStream().use { output -> input.copyTo(output) }
        }
        return destination
    }

    private fun darkenAsset(context: Context, name: String, scale: Float): File {
        val source = InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use {
            BitmapFactory.decodeStream(it)
        } ?: error("Could not decode $name")
        val dark = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
        try {
            val matrix = ColorMatrix().apply { setScale(scale, scale, scale, 1f) }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            Canvas(dark).drawBitmap(source, 0f, 0f, paint)
            return File(context.cacheDir, "dim-$name").also { output ->
                output.outputStream().use { stream ->
                    check(dark.compress(Bitmap.CompressFormat.JPEG, 95, stream))
                }
            }
        } finally {
            source.recycle()
            dark.recycle()
        }
    }

    private fun noisyFile(context: Context): File {
        val bitmap = Bitmap.createBitmap(320, 240, Bitmap.Config.ARGB_8888)
        try {
            val random = Random(7)
            val pixels = IntArray(bitmap.width * bitmap.height) {
                val value = random.nextInt(256)
                Color.rgb(value, value, value)
            }
            bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            return File(context.cacheDir, "roi-noise.jpg").also { output ->
                output.outputStream().use { stream ->
                    check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, stream))
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun multipleCoinsFile(context: Context): File {
        val source = InstrumentationRegistry.getInstrumentation().context.assets.open(
            "coin_samples/germany-2-euro.jpg",
        ).use { BitmapFactory.decodeStream(it) } ?: error("Could not decode coin fixture")
        val composite = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(composite)
            canvas.drawColor(Color.rgb(180, 180, 180))
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            canvas.drawBitmap(source, null, RectF(50f, 50f, 450f, 450f), paint)
            canvas.drawBitmap(source, null, RectF(550f, 50f, 950f, 450f), paint)
            return File(context.cacheDir, "roi-multiple-coins.jpg").also { output ->
                output.outputStream().use { stream ->
                    check(composite.compress(Bitmap.CompressFormat.JPEG, 95, stream))
                }
            }
        } finally {
            source.recycle()
            composite.recycle()
        }
    }
}
