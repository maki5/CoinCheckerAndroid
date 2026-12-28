package com.coinchecker.android.ui.add

import java.util.Locale

internal val CAMERA_ZOOM_PRESETS = listOf(1f, 2f, 4f)

internal fun supportedCameraZoomRatios(minRatio: Float, maxRatio: Float): List<Float> {
    if (!minRatio.isFinite() || !maxRatio.isFinite() ||
        minRatio <= 0f || maxRatio <= minRatio
    ) {
        return emptyList()
    }
    return CAMERA_ZOOM_PRESETS
        .map { it.coerceIn(minRatio, maxRatio) }
        .distinct()
}

internal fun formatCameraZoomRatio(ratio: Float): String {
    val rounded = java.lang.Math.round(ratio.toDouble() * 10.0) / 10.0
    return if (rounded == rounded.toInt().toDouble()) {
        rounded.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", rounded)
    }
}
