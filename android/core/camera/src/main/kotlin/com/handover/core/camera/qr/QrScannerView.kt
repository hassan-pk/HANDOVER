package com.handover.core.camera.qr

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.handover.core.camera.R
import com.handover.core.camera.preview.CameraPreview
import com.handover.core.designsystem.theme.Spacing
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.min

/**
 * Full-bleed QR scanner: CameraX preview, a viewfinder overlay and a torch toggle. Frames are analysed
 * on a background thread by ML Kit's bundled (offline) model, restricted to QR codes, keeping only the
 * latest frame so analysis never lags behind the preview.
 *
 * [onScanned] is called on the main thread with the raw text of each *distinct* code (see
 * [ScanDeduplicator]); parse it with [QrPayload.parse]. Set [enabled] to false to pause emissions,
 * e.g. while resolving a code. Wrap in `CameraPermissionGate`; this composable assumes permission.
 */
@Composable
fun QrScannerView(
    onScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    hint: String = stringResource(R.string.camera_scanner_hint),
    onError: (Throwable) -> Unit = {},
) {
    val context = LocalContext.current
    val currentOnScanned by rememberUpdatedState(onScanned)
    val currentEnabled by rememberUpdatedState(enabled)
    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val scanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    }
    val analysis = remember {
        val deduplicator = ScanDeduplicator()
        ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()
            .apply {
                setAnalyzer(
                    analysisExecutor,
                    QrAnalyzer(scanner, ContextCompat.getMainExecutor(context)) { values ->
                        if (!currentEnabled) return@QrAnalyzer
                        val now = SystemClock.elapsedRealtime()
                        values.firstOrNull { deduplicator.accept(it, now) }?.let { currentOnScanned(it) }
                    },
                )
            }
    }
    val useCases = remember(analysis) { listOf(analysis) }
    DisposableEffect(Unit) {
        onDispose {
            analysis.clearAnalyzer()
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    val description = stringResource(R.string.camera_scanner_description)
    Box(modifier.semantics { contentDescription = description }) {
        CameraPreview(
            useCases = useCases,
            modifier = Modifier.fillMaxSize(),
            onCameraBound = {
                camera = it
                torchOn = false
            },
            onError = onError,
        )
        ViewfinderOverlay(Modifier.fillMaxSize())
        Text(
            hint,
            color = Color.White,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = Spacing.xxxl, start = Spacing.xl, end = Spacing.xl),
        )
        val bound = camera
        if (bound != null && bound.cameraInfo.hasFlashUnit()) {
            FilledTonalIconToggleButton(
                checked = torchOn,
                onCheckedChange = { on ->
                    torchOn = on
                    bound.cameraControl.enableTorch(on)
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = Spacing.xxxl),
            ) {
                Icon(
                    if (torchOn) Icons.Outlined.FlashlightOn else Icons.Outlined.FlashlightOff,
                    contentDescription = stringResource(if (torchOn) R.string.camera_torch_off else R.string.camera_torch_on),
                )
            }
        }
    }
}

/** Dims everything outside a centred square and draws corner brackets around it. */
@Composable
private fun ViewfinderOverlay(modifier: Modifier) {
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val side = min(size.width, size.height) * 0.68f
        val topLeft = Offset((size.width - side) / 2f, (size.height - side) / 2f)
        val radius = CornerRadius(24.dp.toPx())
        drawRect(Color.Black.copy(alpha = 0.55f))
        drawRoundRect(Color.Transparent, topLeft, Size(side, side), radius, blendMode = BlendMode.Clear)

        val stroke = 4.dp.toPx()
        val arm = side * 0.14f
        val r = radius.x
        val left = topLeft.x
        val top = topLeft.y
        val right = left + side
        val bottom = top + side
        val style = Stroke(width = stroke)
        // Corner arcs plus short straight arms.
        drawArc(Color.White, 180f, 90f, false, Offset(left, top), Size(2 * r, 2 * r), style = style)
        drawArc(Color.White, 270f, 90f, false, Offset(right - 2 * r, top), Size(2 * r, 2 * r), style = style)
        drawArc(Color.White, 0f, 90f, false, Offset(right - 2 * r, bottom - 2 * r), Size(2 * r, 2 * r), style = style)
        drawArc(Color.White, 90f, 90f, false, Offset(left, bottom - 2 * r), Size(2 * r, 2 * r), style = style)
        drawLine(Color.White, Offset(left + r, top), Offset(left + r + arm, top), stroke)
        drawLine(Color.White, Offset(left, top + r), Offset(left, top + r + arm), stroke)
        drawLine(Color.White, Offset(right - r, top), Offset(right - r - arm, top), stroke)
        drawLine(Color.White, Offset(right, top + r), Offset(right, top + r + arm), stroke)
        drawLine(Color.White, Offset(right - r, bottom), Offset(right - r - arm, bottom), stroke)
        drawLine(Color.White, Offset(right, bottom - r), Offset(right, bottom - r - arm), stroke)
        drawLine(Color.White, Offset(left + r, bottom), Offset(left + r + arm, bottom), stroke)
        drawLine(Color.White, Offset(left, bottom - r), Offset(left, bottom - r - arm), stroke)
    }
}

/**
 * Feeds CameraX frames to ML Kit. The frame is closed only when ML Kit finishes, which (with
 * KEEP_ONLY_LATEST) naturally throttles analysis to the detector's speed.
 */
private class QrAnalyzer(
    private val scanner: BarcodeScanner,
    private val mainExecutor: Executor,
    private val onValues: (List<String>) -> Unit,
) : ImageAnalysis.Analyzer {

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image
        if (media == null) {
            image.close()
            return
        }
        scanner.process(InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees))
            .addOnSuccessListener(DirectExecutor) { barcodes ->
                val values = barcodes.mapNotNull { it.rawValue }
                if (values.isNotEmpty()) mainExecutor.execute { onValues(values) }
            }
            .addOnCompleteListener(DirectExecutor) { image.close() }
    }

    /** Runs ML Kit callbacks on its own worker thread; they only hop to [mainExecutor] or close the frame. */
    private object DirectExecutor : Executor {
        override fun execute(command: Runnable) = command.run()
    }
}
