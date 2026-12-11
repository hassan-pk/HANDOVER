package com.handover.core.camera.preview

import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.awaitCancellation

/**
 * Binds a CameraX [Preview] plus [useCases] to the current lifecycle and renders the viewfinder with
 * `camera-compose`. Everything is unbound when this leaves the composition or the selector/use cases
 * change, so the camera is never held by a screen that is gone.
 */
@Composable
internal fun CameraPreview(
    useCases: List<UseCase>,
    modifier: Modifier = Modifier,
    cameraSelector: CameraSelector = CameraSelector.DEFAULT_BACK_CAMERA,
    onCameraBound: (Camera) -> Unit = {},
    onError: (Throwable) -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var surfaceRequest by remember { mutableStateOf<SurfaceRequest?>(null) }
    val preview = remember { Preview.Builder().build().apply { setSurfaceProvider { surfaceRequest = it } } }
    val currentOnBound by rememberUpdatedState(onCameraBound)
    val currentOnError by rememberUpdatedState(onError)

    LaunchedEffect(lifecycleOwner, cameraSelector, useCases) {
        val provider = try {
            ProcessCameraProvider.awaitInstance(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentOnError(e)
            return@LaunchedEffect
        }
        val bound = listOf(preview) + useCases
        try {
            val camera = provider.bindToLifecycle(lifecycleOwner, cameraSelector, *bound.toTypedArray())
            currentOnBound(camera)
            awaitCancellation()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // No matching camera, or the camera is in use by another app.
            currentOnError(e)
        } finally {
            provider.unbind(*bound.toTypedArray())
        }
    }

    Box(modifier.background(Color.Black)) {
        surfaceRequest?.let { request ->
            CameraXViewfinder(surfaceRequest = request, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
        }
    }
}
