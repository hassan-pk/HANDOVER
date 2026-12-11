package com.handover.core.camera.photo

import kotlin.math.max
import kotlin.math.roundToInt

/** Width and height in pixels. */
data class PixelSize(val width: Int, val height: Int) {
    val longEdge: Int get() = max(width, height)
}

/** How to turn stored pixels upright, decoded from an EXIF orientation tag. */
data class OrientationTransform(val rotationDegrees: Int, val flipHorizontal: Boolean) {
    /** Rotating by 90° or 270° swaps width and height. */
    val swapsDimensions: Boolean get() = rotationDegrees % 180 != 0
}

/** Pure size and orientation maths for [ImageProcessor]. */
object ImageSizing {
    /** Long edge of processed photos (proposal §4.5). */
    const val MAX_LONG_EDGE = 1600

    /** JPEG quality of processed photos (proposal §4.5). */
    const val JPEG_QUALITY = 80

    /**
     * Largest power-of-two `inSampleSize` that keeps the decoded long edge at or above [maxLongEdge],
     * so the final resize is always a downscale (best quality) while memory use stays bounded.
     */
    fun inSampleSize(source: PixelSize, maxLongEdge: Int = MAX_LONG_EDGE): Int {
        require(maxLongEdge > 0) { "maxLongEdge must be positive" }
        var sample = 1
        while (source.longEdge / (sample * 2) >= maxLongEdge) sample *= 2
        return sample
    }

    /** [source] scaled to fit [maxLongEdge] preserving aspect ratio. Never upscales; never below 1 px. */
    fun targetSize(source: PixelSize, maxLongEdge: Int = MAX_LONG_EDGE): PixelSize {
        require(source.width > 0 && source.height > 0) { "Image has no pixels" }
        if (source.longEdge <= maxLongEdge) return source
        val scale = maxLongEdge.toDouble() / source.longEdge
        return PixelSize(
            width = (source.width * scale).roundToInt().coerceIn(1, maxLongEdge),
            height = (source.height * scale).roundToInt().coerceIn(1, maxLongEdge),
        )
    }

    /**
     * Maps an EXIF orientation value (1–8, as in `ExifInterface.ORIENTATION_*`) to a rotation and
     * mirror. Unknown or undefined values mean "already upright".
     *
     * The transform is applied as: mirror horizontally first (if set), then rotate clockwise.
     */
    fun orientationTransform(exifOrientation: Int): OrientationTransform = when (exifOrientation) {
        2 -> OrientationTransform(0, flipHorizontal = true) // FLIP_HORIZONTAL
        3 -> OrientationTransform(180, flipHorizontal = false) // ROTATE_180
        4 -> OrientationTransform(180, flipHorizontal = true) // FLIP_VERTICAL
        5 -> OrientationTransform(90, flipHorizontal = true) // TRANSPOSE
        6 -> OrientationTransform(90, flipHorizontal = false) // ROTATE_90
        7 -> OrientationTransform(270, flipHorizontal = true) // TRANSVERSE
        8 -> OrientationTransform(270, flipHorizontal = false) // ROTATE_270
        else -> OrientationTransform(0, flipHorizontal = false) // NORMAL / UNDEFINED
    }

    /** Size of the upright image after [transform] is applied to [stored]. */
    fun uprightSize(stored: PixelSize, transform: OrientationTransform): PixelSize =
        if (transform.swapsDimensions) PixelSize(stored.height, stored.width) else stored
}
