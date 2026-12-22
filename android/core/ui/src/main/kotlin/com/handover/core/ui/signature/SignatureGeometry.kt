package com.handover.core.ui.signature

import androidx.compose.foundation.layout.size
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.flow.first

/** A point on the signature pad, in the pad's own pixel coordinates. */
data class SignaturePoint(val x: Float, val y: Float)

/** One continuous pen-down…pen-up stroke. */
data class SignatureStroke(val points: List<SignaturePoint>)

/** A drawing instruction, independent of any graphics API so it can be unit-tested on the JVM. */
sealed interface PathOp {
    data class MoveTo(val point: SignaturePoint) : PathOp
    data class LineTo(val point: SignaturePoint) : PathOp

    /** Quadratic Bézier from the current point through [control] to [end]. */
    data class QuadTo(val control: SignaturePoint, val end: SignaturePoint) : PathOp
}

/** Axis-aligned bounds of everything drawn. */
data class SignatureBounds(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** Maps pad coordinates to export coordinates: `x' = x * scale + dx`, `y' = y * scale + dy`. */
data class SignatureTransform(val scale: Float, val dx: Float, val dy: Float) {
    fun apply(point: SignaturePoint) = SignaturePoint(point.x * scale + dx, point.y * scale + dy)
}

/**
 * Pure geometry behind [SignaturePad]: smoothing, bounds, fitting into a fixed export size and
 * (de)serialisation for saved state. No Android or Compose types, so it is fully JVM-testable.
 */
object SignatureGeometry {

    /** Points closer than this (in pad pixels) to the previous one are dropped to reduce jitter. */
    const val DEFAULT_MIN_DISTANCE = 1.5f

    /** Whether [next] is far enough from [last] to be worth recording. */
    fun shouldAppend(last: SignaturePoint?, next: SignaturePoint, minDistance: Float = DEFAULT_MIN_DISTANCE): Boolean =
        last == null || hypot(next.x - last.x, next.y - last.y) >= minDistance

    /**
     * Smooths raw touch points with the midpoint-quadratic technique: each recorded point becomes the
     * control point of a quadratic curve that ends halfway to the next point. A single point becomes a
     * zero-length line, which renders as a dot with a round cap.
     */
    fun smooth(points: List<SignaturePoint>): List<PathOp> = when (points.size) {
        0 -> emptyList()
        1 -> listOf(PathOp.MoveTo(points[0]), PathOp.LineTo(points[0]))
        2 -> listOf(PathOp.MoveTo(points[0]), PathOp.LineTo(points[1]))
        else -> buildList {
            add(PathOp.MoveTo(points.first()))
            for (i in 1 until points.lastIndex) {
                add(PathOp.QuadTo(control = points[i], end = midpoint(points[i], points[i + 1])))
            }
            add(PathOp.LineTo(points.last()))
        }
    }

    /** How far the pen travelled over all [strokes], in pad pixels. A dot has no length. */
    fun inkLength(strokes: List<SignatureStroke>): Float =
        strokes.sumOf { stroke -> stroke.points.zipWithNext { a, b -> hypot(b.x - a.x, b.y - a.y).toDouble() }.sum() }.toFloat()

    /** Bounds of all points in [strokes], or null when nothing has been drawn. */
    fun bounds(strokes: List<SignatureStroke>): SignatureBounds? {
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        var any = false
        for (stroke in strokes) for (p in stroke.points) {
            any = true
            left = min(left, p.x)
            top = min(top, p.y)
            right = max(right, p.x)
            bottom = max(bottom, p.y)
        }
        return if (any) SignatureBounds(left, top, right, bottom) else null
    }

    /**
     * Scales and centres [bounds] inside a [width]×[height] canvas with [padding] on every side,
     * preserving the aspect ratio. [maxScale] stops a tiny mark from being blown up to fill the image.
     */
    fun fit(
        bounds: SignatureBounds,
        width: Int,
        height: Int,
        padding: Float,
        maxScale: Float = DEFAULT_MAX_SCALE,
    ): SignatureTransform {
        require(width > 0 && height > 0) { "Export size must be positive" }
        val availableW = max(width - 2 * padding, 1f)
        val availableH = max(height - 2 * padding, 1f)
        val contentW = max(bounds.width, 1f)
        val contentH = max(bounds.height, 1f)
        val scale = min(min(availableW / contentW, availableH / contentH), maxScale)
        val dx = (width - bounds.width * scale) / 2f - bounds.left * scale
        val dy = (height - bounds.height * scale) / 2f - bounds.top * scale
        return SignatureTransform(scale, dx, dy)
    }

    /** Applies [transform] to every point of every op. */
    fun transform(ops: List<PathOp>, transform: SignatureTransform): List<PathOp> = ops.map { op ->
        when (op) {
            is PathOp.MoveTo -> PathOp.MoveTo(transform.apply(op.point))
            is PathOp.LineTo -> PathOp.LineTo(transform.apply(op.point))
            is PathOp.QuadTo -> PathOp.QuadTo(transform.apply(op.control), transform.apply(op.end))
        }
    }

    /** Flattens strokes to `[x0, y0, x1, y1, …]` arrays, a shape that saved instance state accepts. */
    fun flatten(strokes: List<SignatureStroke>): List<FloatArray> = strokes.map { stroke ->
        FloatArray(stroke.points.size * 2).also { out ->
            stroke.points.forEachIndexed { i, p ->
                out[2 * i] = p.x
                out[2 * i + 1] = p.y
            }
        }
    }

    /** Inverse of [flatten]. A trailing odd value is ignored. */
    fun unflatten(arrays: List<FloatArray>): List<SignatureStroke> = arrays.map { array ->
        SignatureStroke(List(array.size / 2) { i -> SignaturePoint(array[2 * i], array[2 * i + 1]) })
    }

    private fun midpoint(a: SignaturePoint, b: SignaturePoint) = SignaturePoint((a.x + b.x) / 2f, (a.y + b.y) / 2f)

    const val DEFAULT_MAX_SCALE = 4f
}
