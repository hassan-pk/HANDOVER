package com.handover.core.ui.signature

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R
import java.io.ByteArrayOutputStream

/** Fixed output size of a signature image, matching the `signatures/{org}/{handover}/{party}.png` objects. */
object SignatureExport {
    const val WIDTH = 1000
    const val HEIGHT = 400
    const val PADDING = 24f
    const val STROKE_WIDTH = 6f
}

/**
 * State holder for [SignaturePad]. Survives configuration changes via [rememberSignaturePadState].
 * Read [isEmpty] to enable a Confirm button and call [export] / [exportPng] on confirm.
 */
@Stable
class SignaturePadState internal constructor(initial: List<SignatureStroke>) {
    private val completed = mutableStateListOf<SignatureStroke>().apply { addAll(initial) }
    private val active = mutableStateListOf<SignaturePoint>()

    /** Finished strokes, oldest first. */
    val strokes: List<SignatureStroke> get() = completed

    /** True until the user draws something. Snapshot-backed, so it recomposes readers. */
    val isEmpty: Boolean get() = completed.isEmpty() && active.isEmpty()

    /** Removes everything drawn. */
    fun clear() {
        completed.clear()
        active.clear()
    }

    internal val activePoints: List<SignaturePoint> get() = active

    internal fun begin(point: SignaturePoint) {
        active.clear()
        active.add(point)
    }

    internal fun extend(point: SignaturePoint) {
        if (SignatureGeometry.shouldAppend(active.lastOrNull(), point)) active.add(point)
    }

    internal fun end() {
        if (active.isNotEmpty()) completed.add(SignatureStroke(active.toList()))
        active.clear()
    }

    /**
     * Renders the signature into a [width]×[height] bitmap with a white background and black ink.
     * Strokes are scaled and centred to fit, so the result does not depend on the screen size.
     */
    fun export(
        width: Int = SignatureExport.WIDTH,
        height: Int = SignatureExport.HEIGHT,
        strokeWidth: Float = SignatureExport.STROKE_WIDTH,
    ): Bitmap {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        val all = strokes + listOfNotNull(activePoints.takeIf { it.isNotEmpty() }?.let { SignatureStroke(it.toList()) })
        val bounds = SignatureGeometry.bounds(all) ?: return bitmap
        val fit = SignatureGeometry.fit(bounds, width, height, SignatureExport.PADDING + strokeWidth)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.BLACK
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        for (stroke in all) {
            canvas.drawPath(SignatureGeometry.transform(SignatureGeometry.smooth(stroke.points), fit).toAndroidPath(), paint)
        }
        return bitmap
    }

    /** [export] encoded as PNG bytes, ready for upload. */
    fun exportPng(
        width: Int = SignatureExport.WIDTH,
        height: Int = SignatureExport.HEIGHT,
        strokeWidth: Float = SignatureExport.STROKE_WIDTH,
    ): ByteArray {
        val bitmap = export(width, height, strokeWidth)
        return try {
            ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                out.toByteArray()
            }
        } finally {
            bitmap.recycle()
        }
    }

    companion object {
        /** Saves finished strokes as float arrays; an in-progress stroke is discarded. */
        val Saver = listSaver<SignaturePadState, FloatArray>(
            save = { SignatureGeometry.flatten(it.strokes) },
            restore = { SignaturePadState(SignatureGeometry.unflatten(it)) },
        )
    }
}

/** Creates and remembers a [SignaturePadState] that survives rotation and process death. */
@Composable
fun rememberSignaturePadState(): SignaturePadState =
    rememberSaveable(saver = SignaturePadState.Saver) { SignaturePadState(emptyList()) }

/**
 * An area to sign with a finger or stylus, with its [title], a "Sign here" hint and a Clear action.
 * On screen the ink takes the theme's text colour; [SignaturePadState.export] always produces black
 * ink on white paper, whatever the theme.
 */
@Composable
fun SignaturePad(
    state: SignaturePadState,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.ui_signature_title),
    height: Dp = 180.dp,
    enabled: Boolean = true,
) {
    val description = stringResource(R.string.ui_signature_pad_description)
    val stateText = stringResource(
        if (state.isEmpty) R.string.ui_signature_state_empty else R.string.ui_signature_state_signed,
    )
    val strokePx = with(LocalDensity.current) { 2.5.dp.toPx() }
    val shape = MaterialTheme.shapes.large
    val paper = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val rule = MaterialTheme.colorScheme.outline
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            TextButton(
                onClick = state::clear,
                enabled = enabled && !state.isEmpty,
                modifier = Modifier.height(Sizes.minTouchTarget),
            ) { Text(stringResource(R.string.ui_signature_clear)) }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(height)
                .clip(shape)
                .semantics {
                    contentDescription = description
                    stateDescription = stateText
                },
        ) {
            Canvas(
                Modifier
                    .matchParentSize()
                    .then(if (enabled) Modifier.pointerInput(state) { trackStrokes(state) } else Modifier),
            ) {
                drawRect(paper)
                // Signature line, as on paper.
                val y = size.height * 0.75f
                drawLine(rule, Offset(24.dp.toPx(), y), Offset(size.width - 24.dp.toPx(), y), 1.5.dp.toPx())
                val style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round)
                state.strokes.forEach { drawPath(SignatureGeometry.smooth(it.points).toComposePath(), ink, style = style) }
                if (state.activePoints.isNotEmpty()) {
                    drawPath(SignatureGeometry.smooth(state.activePoints).toComposePath(), ink, style = style)
                }
            }
            if (state.isEmpty) {
                Row(
                    Modifier.align(Alignment.Center),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Draw, contentDescription = null, tint = quiet)
                    Text(
                        stringResource(R.string.ui_signature_hint),
                        color = quiet,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(start = Spacing.sm),
                    )
                }
            }
        }
    }
}

private suspend fun PointerInputScope.trackStrokes(state: SignaturePadState) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        state.begin(SignaturePoint(down.position.x, down.position.y))
        val id = down.id
        while (true) {
            val event = awaitPointerEvent()
            val change = event.changes.firstOrNull { it.id == id } ?: break
            // Historical samples keep fast strokes smooth on high-rate digitizers and styluses.
            change.historical.forEach { state.extend(SignaturePoint(it.position.x, it.position.y)) }
            state.extend(SignaturePoint(change.position.x, change.position.y))
            change.consume()
            if (!change.pressed) break
        }
        state.end()
    }
}

private fun List<PathOp>.toComposePath(): ComposePath = ComposePath().also { path ->
    forEach { op ->
        when (op) {
            is PathOp.MoveTo -> path.moveTo(op.point.x, op.point.y)
            is PathOp.LineTo -> path.lineTo(op.point.x, op.point.y)
            is PathOp.QuadTo -> path.quadraticTo(op.control.x, op.control.y, op.end.x, op.end.y)
        }
    }
}

private fun List<PathOp>.toAndroidPath(): Path = Path().also { path ->
    forEach { op ->
        when (op) {
            is PathOp.MoveTo -> path.moveTo(op.point.x, op.point.y)
            is PathOp.LineTo -> path.lineTo(op.point.x, op.point.y)
            is PathOp.QuadTo -> path.quadTo(op.control.x, op.control.y, op.end.x, op.end.y)
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun SignaturePadEmptyPreview() = HandoverTheme {
    SignaturePad(rememberSignaturePadState(), Modifier.padding(Spacing.lg))
}

@Preview(showBackground = true)
@Composable
private fun SignaturePadSignedPreview() = HandoverTheme {
    val state = SignaturePadState(
        listOf(
            SignatureStroke(
                listOf(
                    SignaturePoint(60f, 200f), SignaturePoint(120f, 80f), SignaturePoint(180f, 220f),
                    SignaturePoint(260f, 90f), SignaturePoint(340f, 210f), SignaturePoint(420f, 120f),
                ),
            ),
        ),
    )
    SignaturePad(state, Modifier.padding(Spacing.lg))
}
