package com.coinchecker.android.ui.add

import android.content.Context
import android.graphics.PointF
import android.net.Uri
import android.view.Surface
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.core.ZoomState
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.coinchecker.android.R
import com.coinchecker.android.data.storage.CAMERA_CAPTURE_PREFIX
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

@Composable
fun CameraCapture(
    onImageCaptured: (Uri) -> Unit,
    onError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val imageCapture = remember { ImageCapture.Builder().build() }
    val providerReference = remember { arrayOfNulls<ProcessCameraProvider>(1) }
    val cameraReference = remember { arrayOfNulls<Camera>(1) }
    var isCapturing by remember { mutableStateOf(false) }
    var isDisposed by remember { mutableStateOf(false) }
    var isFlashOn by remember { mutableStateOf(false) }
    var isFlashSupported by remember { mutableStateOf(false) }
    var focusPoint by remember { mutableStateOf<PointF?>(null) }
    var showFocusIndicator by remember { mutableStateOf(false) }
    var zoomState by remember { mutableStateOf<ZoomState?>(null) }
    var selectedZoomRatio by remember { mutableStateOf(1f) }
    var zoomRequestId by remember { mutableStateOf(0) }
    val zoomStateObserver = remember {
        Observer<ZoomState?> { state ->
            zoomState = state
            selectedZoomRatio = state?.zoomRatio ?: 1f
        }
    }
    val zoomRatios = zoomState?.let {
        supportedCameraZoomRatios(it.minZoomRatio, it.maxZoomRatio)
    }.orEmpty()

    fun selectZoomRatio(ratio: Float) {
        val camera = cameraReference[0] ?: return
        val future = try {
            camera.cameraControl.setZoomRatio(ratio)
        } catch (_: Exception) {
            return
        }
        val requestId = ++zoomRequestId
        future.addListener({
            if (isDisposed || future.isCancelled ||
                cameraReference[0] !== camera || requestId != zoomRequestId
            ) {
                return@addListener
            }
            try {
                future.get()
                selectedZoomRatio = ratio
            } catch (_: Exception) {
                val state = camera.cameraInfo.zoomState.value
                if (state != null) {
                    zoomState = state
                    selectedZoomRatio = state.zoomRatio
                }
            }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(lifecycleOwner, context) {
        try {
            cameraReference[0]?.cameraInfo?.zoomState?.removeObserver(zoomStateObserver)
            val provider = awaitCameraProvider(context)
            ensureActive()
            providerReference[0] = provider
            val preview = Preview.Builder().build().also { preview ->
                preview.setSurfaceProvider(previewView.surfaceProvider)
            }
            imageCapture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
            cameraReference[0] = null
            zoomState = null
            selectedZoomRatio = 1f
            zoomRequestId += 1
            provider.unbindAll()
            val camera = provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
            )
            cameraReference[0] = camera
            isFlashSupported = camera.cameraInfo.hasFlashUnit()
            camera.cameraInfo.zoomState.observe(lifecycleOwner, zoomStateObserver)
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            onError()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            cameraReference[0]?.cameraInfo?.zoomState?.removeObserver(zoomStateObserver)
            providerReference[0]?.unbindAll()
        }
    }

    // Auto-hide focus indicator after a delay
    LaunchedEffect(showFocusIndicator) {
        if (showFocusIndicator) {
            kotlinx.coroutines.delay(1500)
            showFocusIndicator = false
        }
    }

    Column(modifier = modifier) {
        Box {
            AndroidView(
                factory = { previewView },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(320.dp)
                    .clipToBounds()
                    .pointerInput(Unit) {
                        detectTapGestures { offset ->
                            val camera = cameraReference[0] ?: return@detectTapGestures
                            
                            val factory = previewView.meteringPointFactory
                            val point = factory.createPoint(offset.x, offset.y)
                            val action = FocusMeteringAction.Builder(point).build()
                            camera.cameraControl.startFocusAndMetering(action)
                            
                            focusPoint = PointF(offset.x, offset.y)
                            showFocusIndicator = true
                        }
                    },
            )
            
            // Flash toggle icon overlay (top-right)
            if (isFlashSupported) {
                IconButton(
                    onClick = {
                        val camera = cameraReference[0] ?: return@IconButton
                        val newState = !isFlashOn
                        camera.cameraControl.enableTorch(newState)
                        isFlashOn = newState
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(Color.Black.copy(alpha = 0.5f)),
                ) {
                    Icon(
                        imageVector = if (isFlashOn) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = if (isFlashOn) {
                            stringResource(R.string.flash_on)
                        } else {
                            stringResource(R.string.flash_off)
                        },
                        tint = Color.White,
                    )
                }
            }

            CameraZoomSelector(
                ratios = zoomRatios,
                selectedRatio = selectedZoomRatio,
                onSelect = ::selectZoomRatio,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp),
            )

            // Focus indicator overlay
            if (showFocusIndicator && focusPoint != null) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .offset {
                            IntOffset(
                                (focusPoint!!.x - 40).toInt(),
                                (focusPoint!!.y - 40).toInt(),
                            )
                        }
                        .background(Color.White.copy(alpha = 0.3f)),
                )
            }
        }
        
        Button(
            onClick = {
                if (isCapturing) return@Button
                val outputFile = File(context.cacheDir, "$CAMERA_CAPTURE_PREFIX${UUID.randomUUID()}.jpg")
                val outputOptions = ImageCapture.OutputFileOptions.Builder(outputFile).build()
                imageCapture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
                isCapturing = true
                try {
                    imageCapture.takePicture(
                        outputOptions,
                        ContextCompat.getMainExecutor(context),
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                if (isDisposed) {
                                    outputFile.delete()
                                    return
                                }
                                isCapturing = false
                                onImageCaptured(Uri.fromFile(outputFile))
                            }

                            override fun onError(exception: ImageCaptureException) {
                                isCapturing = false
                                outputFile.delete()
                                if (!isDisposed) onError()
                            }
                        },
                    )
                } catch (_: Exception) {
                    isCapturing = false
                    outputFile.delete()
                    if (!isDisposed) onError()
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            enabled = !isCapturing,
        ) {
            Text(text = stringResource(R.string.capture_photo))
        }
    }
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCancellableCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(context.applicationContext)
        future.addListener({
            if (!continuation.isActive) return@addListener
            if (future.isCancelled) {
                continuation.cancel()
                return@addListener
            }
            try {
                continuation.resume(future.get())
            } catch (exception: Exception) {
                continuation.resumeWithException(exception)
            }
        }, ContextCompat.getMainExecutor(context))
    }
