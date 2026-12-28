package com.coinchecker.android.data.matching

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoinRoiDetectorTest {
    @Test
    fun smallRoiMaskIncludesPadding() {
        OpenCVInitializer.ensureInitialized()
        val mask = requireNotNull(
            CoinRoiDetector.createMask(CoinRoi(centerX = 50, centerY = 50, radius = 6), 100, 100),
        )
        try {
            assertEquals(255.0, mask.get(50, 43)!![0], 0.0)
            assertEquals(0.0, mask.get(50, 42)!![0], 0.0)
        } finally {
            mask.release()
        }
    }
}
