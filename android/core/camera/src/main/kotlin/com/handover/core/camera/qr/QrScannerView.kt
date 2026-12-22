package com.handover.core.camera.qr

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.Camera
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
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
import com.handover.core.camera.preview.topShade
import com.handover.core.designsystem.component.HoIconButton
import com.handover.core.designsystem.component.HoIconButtonStyle
import com.handover.core.designsystem.icon.HoIcons
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Spacing
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.mapNotNull

/**
 * Full-bleed QR scanner: CameraX preview, four brackets that snap onto the code, and a torch toggle. Frames are analysed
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
    var target by remember { mutableStateOf<CodeBounds?>(null) }
    // Scanning again: the brackets let go of the last code.
    LaunchedEffect(enabled) { if (enabled) target = null }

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
                    QrAnalyzer(scanner, ContextCompat.getMainExecutor(context)) { codes ->
                        if (!currentEnabled) return@QrAnalyzer
                        val now = SystemClock.elapsedRealtime()
                        codes.firstOrNull { deduplicator.accept(it.value, now) }?.let {
                            target = it.bounds
                            currentOnScanned(it.value)
                        }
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
            modifier = Modifier.fillMaxSize().topShade(),
            onCameraBound = {
                camera = it
                torchOn = false
            },
            onError = onError,
        )
        ViewfinderOverlay(target, Modifier.fillMaxSize())
        AnimatedVisibility(
            visible = enabled,
            enter = fadeIn(HandoverTheme.motion.fade),
            exit = fadeOut(HandoverTheme.motion.fade),
            modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(top = 84.dp, start = Spacing.xl, end = Spacing.xl),
        ) {
            Text(
                hint,
                color = Color.White,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }
        val bound = camera
        if (bound != null && bound.cameraInfo.hasFlashUnit()) {
            HoIconButton(
                HoIcons.Flash,
                stringResource(if (torchOn) R.string.camera_torch_off else R.string.camera_torch_on),
                onClick = {
                    torchOn = !torchOn
                    bound.cameraControl.enableTorch(torchOn)
                },
                style = if (torchOn) HoIconButtonStyle.Raised else HoIconButtonStyle.Glass,
                modifier = Modifier.align(Alignment.TopEnd).safeDrawingPadding().padding(horizontal = Spacing.lg, vertical = Spacing.sm),
            )
        }
    }
}

/** Where a code is in the upright camera picture, as fractions of that picture's size. */
internal data class CodeBounds(val left: Float, val top: Float, val right: Float, val bottom: Float, val pictureRatio: Float) {

    /** The same place on a view the picture fills by cropping. */
    fun on(view: Size): Rect {
        val scale = max(view.width / pictureRatio, view.height)
        val width = scale * pictureRatio
        val x = (view.width - width) / 2f
        val y = (view.height - scale) / 2f
        return Rect(x + left * width, y + top * scale, x + right * width, y + bottom * scale)
    }
}

private class ScannedCode(val value: String, val bounds: CodeBounds?)

/** Four rounded brackets in the middle of the view, which spring onto [target] when a code is read. */
@Composable
private fun ViewfinderOverlay(target: CodeBounds?, modifier: Modifier) {
    val motion = HandoverTheme.motion
    val snap by animateFloatAsState(if (target != null) 1f else 0f, motion.liquid(), label = "brackets")
    var last by remember { mutableStateOf(target) }
    if (target != null) last = target
    val found = HandoverTheme.statusColors.success
    val color by animateColorAsState(if (target != null) lerp(found, Color.White, 0.25f) else Color.White, motion.gentle(), label = "bracket-color")
    Canvas(modifier) {
        val side = min(size.width, size.height) * 0.62f
        val rest = Rect(Offset((size.width - side) / 2f, (size.height - side) * 0.42f), Size(side, side))
        val code = last?.on(size)?.inflate(18.dp.toPx())
        val frame = if (code == null) {
            rest
        } else {
            Rect(
                rest.left + (code.left - rest.left) * snap,
                rest.top + (code.top - rest.top) * snap,
                rest.right + (code.right - rest.right) * snap,
                rest.bottom + (code.bottom - rest.bottom) * snap,
            )
        }
        drawBrackets(frame, color)
    }
}

private fun DrawScope.drawBrackets(frame: Rect, color: Color) {
    if (frame.width <= 0f || frame.height <= 0f) return
    val arm = min(frame.width, frame.height) * 0.22f
    val r = min(26.dp.toPx(), arm)
    val path = Path()
    for (right in listOf(false, true)) {
        for (bottom in listOf(false, true)) {
            val x = if (right) frame.right else frame.left
            val y = if (bottom) frame.bottom else frame.top
            val dx = if (right) -1 else 1
            val dy = if (bottom) -1 else 1
            path.moveTo(x, y + dy * arm)
            path.lineTo(x, y + dy * r)
            path.quadraticTo(x, y, x + dx * r, y)
            path.lineTo(x + dx * arm, y)
        }
    }
    // A dark edge keeps the white visible on a bright label.
    drawPath(path, Color.Black.copy(alpha = 0.25f), style = Stroke(9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(path, color, style = Stroke(6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/**
 * Feeds CameraX frames to ML Kit. The frame is closed only when ML Kit finishes, which (with
 * KEEP_ONLY_LATEST) naturally throttles analysis to the detector's speed.
 */
private class QrAnalyzer(
    private val scanner: BarcodeScanner,
    private val mainExecutor: Executor,
    private val onCodes: (List<ScannedCode>) -> Unit,
) : ImageAnalysis.Analyzer {

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val media = image.image
        if (media == null) {
            image.close()
            return
        }
        val rotation = image.imageInfo.rotationDegrees
        // ML Kit reports positions in the upright picture.
        val upright = rotation % 180 == 0
        val width = (if (upright) image.width else image.height).toFloat()
        val height = (if (upright) image.height else image.width).toFloat()
        scanner.process(InputImage.fromMediaImage(media, rotation))
            .addOnSuccessListener(DirectExecutor) { barcodes ->
                val codes = barcodes.mapNotNull { code ->
                    code.rawValue?.let { value ->
                        val box = code.boundingBox
                        ScannedCode(value, box?.let { CodeBounds(it.left / width, it.top / height, it.right / width, it.bottom / height, width / height) })
                    }
                }
                if (codes.isNotEmpty()) mainExecutor.execute { onCodes(codes) }
            }
            .addOnCompleteListener(DirectExecutor) { image.close() }
    }

    /** Runs ML Kit callbacks on its own worker thread; they only hop to [mainExecutor] or close the frame. */
    private object DirectExecutor : Executor {
        override fun execute(command: Runnable) = command.run()
    }
}
