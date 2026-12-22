package com.handover.core.camera.photo

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlashAuto
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import com.handover.core.camera.R
import com.handover.core.camera.preview.CameraPreview
import com.handover.core.camera.preview.topShade
import com.handover.core.designsystem.theme.Spacing
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** Creates an [ImageProcessor] outside Hilt, for composables. ViewModels should inject one instead. */
@Composable
fun rememberImageProcessor(): ImageProcessor {
    val context = LocalContext.current.applicationContext
    return remember(context) { ImageProcessor(context, Dispatchers.IO) }
}

/**
 * Full-bleed camera with a shutter button and a flash-mode toggle (auto → on → off). Each capture is
 * passed through [ImageProcessor] (≤1600 px, JPEG 80, upright, EXIF/GPS stripped) and delivered to
 * [onPhotoCaptured] as a `file://` Uri in the app cache. The raw capture is deleted.
 * Wrap in `CameraPermissionGate`; this composable assumes permission.
 */
@Composable
fun PhotoCaptureView(
    onPhotoCaptured: (Uri) -> Unit,
    modifier: Modifier = Modifier,
    onError: (Throwable) -> Unit = {},
    imageProcessor: ImageProcessor = rememberImageProcessor(),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnCaptured by rememberUpdatedState(onPhotoCaptured)
    val currentOnError by rememberUpdatedState(onError)
    var flashModeIndex by rememberSaveable { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    val flashMode = FlashModes[flashModeIndex]

    val imageCapture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    LaunchedEffect(flashMode) { imageCapture.flashMode = flashMode.mode }
    val useCases = remember(imageCapture) { listOf(imageCapture) }

    Box(modifier) {
        CameraPreview(useCases = useCases, modifier = Modifier.fillMaxSize().topShade(), onError = onError)

        FilledTonalIconButton(
            onClick = { flashModeIndex = (flashModeIndex + 1) % FlashModes.size },
            modifier = Modifier.align(Alignment.TopEnd).padding(Spacing.lg),
        ) {
            Icon(flashMode.icon, contentDescription = stringResource(flashMode.label))
        }

        val shutterLabel = stringResource(R.string.camera_capture)
        Surface(
            onClick = {
                busy = true
                capture(context, imageCapture) { result ->
                    scope.launch {
                        try {
                            val raw = result.getOrThrow()
                            currentOnCaptured(imageProcessor.process(raw, deleteSource = true))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            currentOnError(e)
                        } finally {
                            busy = false
                        }
                    }
                }
            },
            enabled = !busy,
            shape = CircleShape,
            color = Color.White,
            border = BorderStroke(4.dp, Color.White.copy(alpha = 0.5f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = Spacing.xxl)
                .size(76.dp)
                .semantics {
                    contentDescription = shutterLabel
                    role = Role.Button
                },
        ) {
            if (busy) {
                Box(contentAlignment = Alignment.Center) { CircularProgressIndicator(Modifier.size(32.dp)) }
            }
        }
    }
}

private fun capture(context: Context, imageCapture: ImageCapture, onResult: (Result<Uri>) -> Unit) {
    val file = ImageProcessor.newCaptureFile(context)
    imageCapture.takePicture(
        ImageCapture.OutputFileOptions.Builder(file).build(),
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(output: ImageCapture.OutputFileResults) = onResult(Result.success(file.toUri()))

            override fun onError(exception: ImageCaptureException) {
                file.delete()
                onResult(Result.failure(exception))
            }
        },
    )
}

private class FlashModeOption(val mode: Int, val icon: ImageVector, @param:StringRes val label: Int)

private val FlashModes = listOf(
    FlashModeOption(ImageCapture.FLASH_MODE_AUTO, Icons.Outlined.FlashAuto, R.string.camera_flash_auto),
    FlashModeOption(ImageCapture.FLASH_MODE_ON, Icons.Outlined.FlashOn, R.string.camera_flash_on),
    FlashModeOption(ImageCapture.FLASH_MODE_OFF, Icons.Outlined.FlashOff, R.string.camera_flash_off),
)

/**
 * Remembers a launcher for the system Photo Picker (`PickVisualMedia`, images only, no storage
 * permission needed). The picked image is processed exactly like a camera capture and delivered as a
 * cache `file://` Uri. Call the returned function to open the picker.
 */
@Composable
fun rememberGalleryPhotoPicker(
    onPhotoPicked: (Uri) -> Unit,
    onError: (Throwable) -> Unit = {},
    imageProcessor: ImageProcessor = rememberImageProcessor(),
): () -> Unit {
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPhotoPicked)
    val currentOnError by rememberUpdatedState(onError)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    currentOnPicked(imageProcessor.process(uri))
                } catch (e: IOException) {
                    currentOnError(e)
                }
            }
        }
    }
    return remember(launcher) {
        { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    }
}
