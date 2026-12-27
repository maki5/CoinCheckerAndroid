package com.coinchecker.android.ui.add

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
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
    var isCapturing by remember { mutableStateOf(false) }
    var isDisposed by remember { mutableStateOf(false) }

    LaunchedEffect(lifecycleOwner, context) {
        try {
            val provider = awaitCameraProvider(context)
            ensureActive()
            providerReference[0] = provider
            val preview = Preview.Builder().build().also { preview ->
                preview.setSurfaceProvider(previewView.surfaceProvider)
            }
            imageCapture.targetRotation = previewView.display?.rotation ?: Surface.ROTATION_0
            provider.unbindAll()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.DEFAULT_BACK_CAMERA,
                preview,
                imageCapture,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            onError()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            isDisposed = true
            providerReference[0]?.unbindAll()
        }
    }

    Column(modifier = modifier) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxWidth()
                .height(320.dp)
                .clipToBounds(),
        )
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
