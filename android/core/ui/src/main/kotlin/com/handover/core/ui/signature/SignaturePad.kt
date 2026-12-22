package com.handover.core.ui.signature

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path as ComposePath
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import com.handover.core.designsystem.component.HoButton
import com.handover.core.designsystem.component.HoButtonStyle
import com.handover.core.designsystem.component.HoTextField
import com.handover.core.designsystem.theme.HandoverTheme
import com.handover.core.designsystem.theme.Sizes
import com.handover.core.designsystem.theme.Spacing
import com.handover.core.ui.R
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Fixed output size of a signature image, matching the `signatures/{org}/{handover}/{party}.png` objects. */
object SignatureExport {
    const val WIDTH = 1000
    const val HEIGHT = 400
    const val PADDING = 24f
    const val STROKE_WIDTH = 6f
}

/** How a person signs: by drawing, or by typing their name. */
enum class SignatureMode { Drawn, Typed }

/**
 * State holder for [SignaturePad]. Survives configuration changes and process death via
 * [rememberSignaturePadState]. Read [isEmpty] to enable a Confirm button and call [exportPng] on
 * confirm. Only what belongs to the current [mode] counts and is exported.
 *
 * @param minInk the shortest drawing, in pad pixels, that counts as a signature. A dot, a tap or a
 *   twitch of the finger does not.
 * @param typedCaption printed under a typed name in the exported picture, so that nobody mistakes
 *   it for a drawn signature.
 */
@Stable
class SignaturePadState internal constructor(
    initial: List<SignatureStroke>,
    private val minInk: Float = 0f,
    private val typedCaption: String = "Typed name",
    mode: SignatureMode = SignatureMode.Drawn,
    name: String = "",
) {
    private val completed = mutableStateListOf<SignatureStroke>().apply { addAll(initial) }
    private val active = mutableStateListOf<SignaturePoint>()

    var mode: SignatureMode by mutableStateOf(mode)
        internal set

    /** The field for a typed name. It starts empty: typing the name is the act of signing. */
    internal val name = TextFieldState(name)

    /** Finished strokes, oldest first. */
    val strokes: List<SignatureStroke> get() = completed

    /** True while anything is drawn, even too little to be a signature. */
    internal val hasInk: Boolean get() = completed.isNotEmpty() || active.isNotEmpty()

    /** True until there is a signature in the current [mode]. Snapshot-backed, so it recomposes readers. */
    val isEmpty: Boolean
        get() = when (mode) {
            SignatureMode.Drawn -> !hasInk || SignatureGeometry.inkLength(completed) < minInk
            SignatureMode.Typed -> !TypedSignature.isName(name.text)
        }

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
     * Strokes are scaled and centred to fit, so the result does not depend on the screen size. A
     * typed name is set in plain type above the words "Typed name".
     */
    fun export(
        width: Int = SignatureExport.WIDTH,
        height: Int = SignatureExport.HEIGHT,
        strokeWidth: Float = SignatureExport.STROKE_WIDTH,
    ): Bitmap {
        val bitmap = createBitmap(width, height)
        val canvas = Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.WHITE)
        if (mode == SignatureMode.Typed) {
            if (!isEmpty) TypedSignature.draw(canvas, name.text.toString().trim(), typedCaption)
            return bitmap
        }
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

    /** The picture to send, or null while there is no signature. */
    fun pngOrNull(): ByteArray? = if (isEmpty) null else exportPng()

    companion object {
        /** Saves the mode, the typed name and finished strokes; an in-progress stroke is discarded. */
        fun saver(minInk: Float, typedCaption: String): Saver<SignaturePadState, Any> = listSaver(
            save = { listOf(it.mode.name, it.name.text.toString()) + SignatureGeometry.flatten(it.strokes) },
            restore = { saved ->
                SignaturePadState(
                    initial = SignatureGeometry.unflatten(saved.drop(2).map { it as FloatArray }),
                    minInk = minInk,
                    typedCaption = typedCaption,
                    mode = SignatureMode.valueOf(saved[0] as String),
                    name = saved[1] as String,
                )
            },
        )
    }
}

/** Creates and remembers a [SignaturePadState] that survives rotation and process death. */
@Composable
fun rememberSignaturePadState(): SignaturePadState {
    val minInk = with(LocalDensity.current) { MIN_INK.toPx() }
    val caption = stringResource(R.string.ui_signature_typed_caption)
    return rememberSaveable(saver = SignaturePadState.saver(minInk, caption)) { SignaturePadState(emptyList(), minInk, caption) }
}

/** Shorter than any initials, longer than a tap or a slip of the finger. */
private val MIN_INK = 56.dp

/**
 * An area to sign with a finger or stylus, with its [title], a "Sign here" hint and a Clear action.
 * Below it a button switches to a text field for people who cannot or do not want to draw, and back.
 * On screen the ink takes the theme's text colour; [SignaturePadState.export] always produces black
 * ink on white paper, whatever the theme.
 *
 * On a small screen the pad may be partly hidden. It then does not draw: a swipe scrolls the page as
 * anywhere else, and a tap brings the whole pad into view.
 */
@Composable
fun SignaturePad(
    state: SignaturePadState,
    modifier: Modifier = Modifier,
    title: String = stringResource(R.string.ui_signature_title),
    height: Dp = 180.dp,
    enabled: Boolean = true,
) {
    val typing = state.mode == SignatureMode.Typed
    // Only a switch made here opens the keyboard, not a return to the page.
    var switched by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).semantics { heading() })
            if (!typing) {
                TextButton(
                    onClick = state::clear,
                    enabled = enabled && state.hasInk,
                    modifier = Modifier.heightIn(min = Sizes.minTouchTarget),
                ) { Text(stringResource(R.string.ui_signature_clear)) }
            }
        }
        if (typing) TypedName(state, enabled, takeFocus = switched) else DrawingArea(state, height, enabled)
        HoButton(
            stringResource(if (typing) R.string.ui_signature_draw_instead else R.string.ui_signature_type_instead),
            onClick = {
                switched = true
                state.mode = if (typing) SignatureMode.Drawn else SignatureMode.Typed
            },
            style = HoButtonStyle.Text,
            enabled = enabled,
            fullWidth = false,
            // The words, not their touch area, line up with the pad.
            modifier = Modifier.offset(x = -Spacing.lg),
        )
    }
}

@Composable
private fun TypedName(state: SignaturePadState, enabled: Boolean, takeFocus: Boolean) {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (takeFocus) requester.requestFocus() }
    HoTextField(
        state = state.name,
        label = stringResource(R.string.ui_signature_name),
        supportingText = stringResource(R.string.ui_signature_name_hint),
        enabled = enabled,
        inputTransformation = InputTransformation.maxLength(TypedSignature.MAX_LENGTH),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, autoCorrectEnabled = false, imeAction = ImeAction.Done),
        modifier = Modifier.padding(top = Spacing.xs).focusRequester(requester),
    )
}

@Composable
private fun DrawingArea(state: SignaturePadState, height: Dp, enabled: Boolean) {
    val description = stringResource(R.string.ui_signature_pad_description)
    val stateText = stringResource(
        if (state.isEmpty) R.string.ui_signature_state_empty else R.string.ui_signature_state_signed,
    )
    val strokePx = with(LocalDensity.current) { 2.5.dp.toPx() }
    val paper = MaterialTheme.colorScheme.surfaceVariant
    val ink = MaterialTheme.colorScheme.onSurface
    val rule = MaterialTheme.colorScheme.outline
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val intoView = remember { BringIntoViewRequester() }
    val visibility = remember { PadVisibility() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(height)
            .bringIntoViewRequester(intoView)
            .onGloballyPositioned { visibility.update(it) }
            .clip(MaterialTheme.shapes.large)
            .semantics {
                contentDescription = description
                stateDescription = stateText
            },
    ) {
        Canvas(
            Modifier
                .matchParentSize()
                .then(if (enabled) Modifier.pointerInput(state) { trackStrokes(state, visibility, intoView) } else Modifier),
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
        if (!state.hasInk) {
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

/** Whether the whole pad can be seen, or as much of it as this screen can ever show. */
private class PadVisibility {
    private var visible = 0f
    private var full = 0f

    /** The most the page could show when asked: below [full] on a very low screen. */
    private var reachable = Float.POSITIVE_INFINITY

    val ready: Boolean get() = visible >= minOf(full, reachable) - 1f

    fun update(coordinates: LayoutCoordinates) {
        visible = coordinates.boundsInRoot().height
        full = coordinates.size.height.toFloat()
    }

    fun broughtIntoView() {
        reachable = visible
    }
}

private suspend fun PointerInputScope.trackStrokes(state: SignaturePadState, visibility: PadVisibility, intoView: BringIntoViewRequester) = coroutineScope {
    awaitEachGesture {
        val down = awaitFirstDown()
        if (!visibility.ready) {
            // Not consumed, so the page can take a swipe; null when it did.
            if (waitForUpOrCancellation() != null) {
                launch {
                    intoView.bringIntoView()
                    withFrameNanos {}
                    visibility.broughtIntoView()
                }
            }
            return@awaitEachGesture
        }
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
