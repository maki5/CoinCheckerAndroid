package com.coinchecker.android.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coinchecker.android.data.matching.CoinImageMatcher
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Uses pushed photos when present, with bundled fixtures as a self-contained fallback. */
@RunWith(AndroidJUnit4::class)
class EmulatorCoinSampleTest {
    @Test
    fun downloadedSameDesignPhotosAreSimilarAndDifferentDesignIsNot() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manualDirectory = File(context.filesDir, "CoinSamples")
        val fallbackDirectory = File(context.filesDir, "CoinSamplesFallback")
        val germany = fixture(manualDirectory, fallbackDirectory, "germany-2-euro.jpg")
        val variant = fixture(manualDirectory, fallbackDirectory, "germany-2-euro-variant.jpg")
        val spain = fixture(manualDirectory, fallbackDirectory, "spain-2-euro.jpg")

        val matcher = CoinImageMatcher()
        val positive = runBlocking { matcher.matchFiles(germany, variant) }
        val negative = runBlocking { matcher.matchFiles(germany, spain) }
        println("Emulator same-design result: $positive")
        println("Emulator different-design result: $negative")

        assertTrue("Expected the downloaded same-design photos to match: $positive", positive.isMatch)
        assertFalse("Expected the downloaded different design not to match: $negative", negative.isMatch)
    }

    private fun fixture(manualDirectory: File, fallbackDirectory: File, name: String): File {
        val manual = File(manualDirectory, name)
        if (manual.isFile) return manual

        val fallback = File(fallbackDirectory, name)
        check(fallbackDirectory.isDirectory || fallbackDirectory.mkdirs()) {
            "Could not create fixture directory"
        }
        InstrumentationRegistry.getInstrumentation().context.assets.open("coin_samples/$name").use { input ->
            fallback.outputStream().use { output -> input.copyTo(output) }
        }
        return fallback
    }
}
