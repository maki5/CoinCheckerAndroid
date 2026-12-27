package com.coinchecker.android.data.matching

/**
 * Small pure-Kotlin perceptual hash (average hash) used by the matcher as an optional
 * fast path for rejecting obviously different images. It has no Android or OpenCV
 * dependencies, so it is also usable from plain JVM code.
 *
 * The hash is computed from an 8-bit grayscale buffer by averaging each cell of a
 * [gridSize] x [gridSize] grid and comparing the cell averages against their mean.
 * The first cell in row-major order becomes the most significant bit, so the default
 * 8x8 grid produces a 64-bit hash.
 */
object PerceptualHash {
    const val DEFAULT_GRID_SIZE = 8
    const val MAX_GRID_SIZE = 8

    /**
     * Computes the perceptual hash of a grayscale image.
     *
     * @param gray row-major 8-bit grayscale pixels, one byte per pixel
     * @param width image width in pixels
     * @param height image height in pixels
     * @param gridSize hash grid dimension; [DEFAULT_GRID_SIZE] yields 64 bits
     */
    fun fromGrayscale(
        gray: ByteArray,
        width: Int,
        height: Int,
        gridSize: Int = DEFAULT_GRID_SIZE,
    ): Long {
        require(width > 0 && height > 0) { "Image dimensions must be positive" }
        require(gray.size == width * height) { "Pixel buffer size must equal width * height" }
        require(gridSize in 1..MAX_GRID_SIZE) {
            "gridSize must be between 1 and $MAX_GRID_SIZE so the hash fits in a Long"
        }

        val cellValues = IntArray(gridSize * gridSize)
        for (gridY in 0 until gridSize) {
            val y0 = gridY * height / gridSize
            val y1 = ((gridY + 1) * height / gridSize).coerceAtLeast(y0 + 1).coerceAtMost(height)
            for (gridX in 0 until gridSize) {
                val x0 = gridX * width / gridSize
                val x1 = ((gridX + 1) * width / gridSize).coerceAtLeast(x0 + 1).coerceAtMost(width)
                var sum = 0L
                var count = 0
                for (y in y0 until y1) {
                    val rowOffset = y * width
                    for (x in x0 until x1) {
                        sum += (gray[rowOffset + x].toInt() and 0xFF)
                        count++
                    }
                }
                cellValues[gridY * gridSize + gridX] = if (count > 0) (sum / count).toInt() else 0
            }
        }

        var total = 0L
        for (value in cellValues) total += value
        val mean = total.toDouble() / cellValues.size

        var hash = 0L
        for (value in cellValues) {
            hash = hash shl 1
            if (value.toDouble() > mean) hash = hash or 1L
        }
        return hash
    }

    /** Hamming distance between two perceptual hashes (number of differing bits). */
    fun hammingDistance(first: Long, second: Long): Int = java.lang.Long.bitCount(first xor second)
}
