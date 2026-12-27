package com.coinchecker.android.data.matching

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptualHashTest {
    @Test
    fun identicalPixelsProduceIdenticalHashes() {
        val pixels = ByteArray(64) { (it * 7).toByte() }
        val first = PerceptualHash.fromGrayscale(pixels, 8, 8)
        val second = PerceptualHash.fromGrayscale(pixels.copyOf(), 8, 8)

        assertEquals(first, second)
        assertEquals(0, PerceptualHash.hammingDistance(first, second))
    }

    @Test
    fun differentPixelsProduceDifferentHashes() {
        val firstPixels = ByteArray(64) { 0 }
        val secondPixels = ByteArray(64) { if (it % 2 == 0) 255.toByte() else 0 }
        val first = PerceptualHash.fromGrayscale(firstPixels, 8, 8)
        val second = PerceptualHash.fromGrayscale(secondPixels, 8, 8)

        assertTrue(PerceptualHash.hammingDistance(first, second) > 0)
    }

    @Test(expected = IllegalArgumentException::class)
    fun pixelBufferMustMatchDimensions() {
        PerceptualHash.fromGrayscale(ByteArray(3), 2, 2)
    }
}
