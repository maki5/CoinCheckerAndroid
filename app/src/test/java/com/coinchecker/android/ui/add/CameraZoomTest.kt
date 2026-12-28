package com.coinchecker.android.ui.add

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraZoomTest {
    @Test
    fun `supported presets retain their requested ratios`() {
        assertEquals(listOf(1f, 2f, 4f), supportedCameraZoomRatios(1f, 4f))
    }

    @Test
    fun `presets outside the camera range use supported endpoints`() {
        assertEquals(listOf(1f, 2f, 3f), supportedCameraZoomRatios(1f, 3f))
        assertEquals(listOf(1f, 1.5f), supportedCameraZoomRatios(1f, 1.5f))
        assertEquals(listOf(2f, 4f), supportedCameraZoomRatios(2f, 4f))
        assertEquals(listOf(1f, 2f, 4f), supportedCameraZoomRatios(0.5f, 4f))
        assertEquals(listOf(0.8f), supportedCameraZoomRatios(0.5f, 0.8f))
    }

    @Test
    fun `duplicate clamped presets are removed`() {
        assertEquals(listOf(3f, 4f), supportedCameraZoomRatios(3f, 4f))
    }

    @Test
    fun `missing or invalid zoom ranges expose no presets`() {
        assertEquals(emptyList<Float>(), supportedCameraZoomRatios(1f, 1f))
        assertEquals(emptyList<Float>(), supportedCameraZoomRatios(2f, 1f))
        assertEquals(emptyList<Float>(), supportedCameraZoomRatios(0f, 4f))
        assertEquals(emptyList<Float>(), supportedCameraZoomRatios(Float.NaN, 4f))
        assertEquals(emptyList<Float>(), supportedCameraZoomRatios(1f, Float.POSITIVE_INFINITY))
    }

    @Test
    fun `zoom labels use whole numbers when possible`() {
        assertEquals("1", formatCameraZoomRatio(1f))
        assertEquals("2", formatCameraZoomRatio(2f))
        assertEquals("1.5", formatCameraZoomRatio(1.5f))
        assertEquals("1.3", formatCameraZoomRatio(1.25f))
        assertEquals("3", formatCameraZoomRatio(2.96f))
    }
}
