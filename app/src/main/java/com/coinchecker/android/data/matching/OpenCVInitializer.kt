package com.coinchecker.android.data.matching

import org.opencv.android.OpenCVLoader

/**
 * Thread-safe, one-time initialization of the OpenCV native library.
 *
 * The `org.opencv:opencv` AAR bundles the native libraries, so initialization only
 * needs to load `opencv_java4`; no OpenCV Manager app or context is required.
 * All public entry points of this package call [ensureInitialized] automatically.
 */
object OpenCVInitializer {
    private const val OPENCV_LIBRARY_NAME = "opencv_java4"

    @Volatile
    private var initialized = false

    @Volatile
    private var failure: Throwable? = null

    val isInitialized: Boolean get() = initialized

    /**
     * Loads the OpenCV native library once. Subsequent calls are no-ops.
     *
     * @throws OpenCVUnavailableException if the native library cannot be loaded;
     * the failure is sticky, so later calls rethrow the original cause.
     */
    @Synchronized
    fun ensureInitialized() {
        if (initialized) return
        failure?.let { cause ->
            throw OpenCVUnavailableException(
                "OpenCV native library is unavailable; a previous initialization attempt failed",
                cause,
            )
        }
        try {
            val loaded = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false) ||
                runCatching {
                    System.loadLibrary(OPENCV_LIBRARY_NAME)
                    true
                }.getOrDefault(false)
            if (!loaded) {
                throw OpenCVUnavailableException(
                    "Could not load the OpenCV native library '$OPENCV_LIBRARY_NAME'. " +
                        "Make sure the org.opencv:opencv AAR dependency is added to the app module.",
                )
            }
            initialized = true
        } catch (exception: OpenCVUnavailableException) {
            failure = exception
            throw exception
        } catch (throwable: Throwable) {
            failure = throwable
            throw OpenCVUnavailableException("Failed to initialize the OpenCV native library", throwable)
        }
    }
}
