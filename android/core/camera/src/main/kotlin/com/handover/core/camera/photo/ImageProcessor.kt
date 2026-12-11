package com.handover.core.camera.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.core.net.toUri
import androidx.exifinterface.media.ExifInterface
import com.handover.core.common.dispatchers.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import javax.inject.Inject

/**
 * Prepares photos for upload (proposal §4.5): downscale to [ImageSizing.MAX_LONG_EDGE] px on the long
 * edge, rotate/mirror upright according to EXIF, and re-encode as JPEG at [ImageSizing.JPEG_QUALITY].
 *
 * Re-encoding from a [Bitmap] writes **no** metadata at all, so every EXIF tag of the source —
 * GPS location, device model, timestamps — is stripped; orientation is baked into the pixels instead.
 *
 * Output goes to `cacheDir/handover/photos/`. The system may clear the cache under storage pressure,
 * so callers that queue a photo for later upload should move it to app-private files first.
 */
class ImageProcessor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
) {
    /**
     * Processes a `file://` Uri (camera capture) or a `content://` Uri (photo picker) and returns the
     * `file://` Uri of the new JPEG. Runs on the IO dispatcher.
     *
     * @param deleteSource delete [source] afterwards when it is a file we own (e.g. a raw capture).
     * @throws IOException if the source cannot be read or decoded.
     */
    suspend fun process(source: Uri, deleteSource: Boolean = false): Uri = withContext(ioDispatcher) {
        val output = File(photosDir(context), "${UUID.randomUUID()}.jpg")
        try {
            processTo(source, output)
        } catch (e: IOException) {
            output.delete()
            throw e
        } finally {
            if (deleteSource && source.scheme == "file") source.path?.let { File(it).delete() }
        }
        output.toUri()
    }

    private fun processTo(source: Uri, output: File) {
        val orientation = context.contentResolver.openInputStream(source)?.use { stream ->
            ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: throw IOException("Cannot open $source")

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(source)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a decodable image: $source")
        val stored = PixelSize(bounds.outWidth, bounds.outHeight)

        val decoded = context.contentResolver.openInputStream(source)?.use { stream ->
            BitmapFactory.decodeStream(
                stream,
                null,
                BitmapFactory.Options().apply { inSampleSize = ImageSizing.inSampleSize(stored) },
            )
        } ?: throw IOException("Could not decode $source")

        val upright = transform(decoded, ImageSizing.orientationTransform(orientation))
        try {
            FileOutputStream(output).use { out ->
                if (!upright.compress(Bitmap.CompressFormat.JPEG, ImageSizing.JPEG_QUALITY, out)) {
                    throw IOException("JPEG encoding failed")
                }
            }
        } finally {
            upright.recycle()
            if (decoded !== upright) decoded.recycle()
        }
    }

    /** Scales [bitmap] to the target size and applies the orientation in a single pass. */
    private fun transform(bitmap: Bitmap, orientation: OrientationTransform): Bitmap {
        val decodedSize = PixelSize(bitmap.width, bitmap.height)
        val target = ImageSizing.targetSize(decodedSize)
        val needsScale = target != decodedSize
        if (!needsScale && orientation.rotationDegrees == 0 && !orientation.flipHorizontal) return bitmap
        val matrix = Matrix().apply {
            if (needsScale) postScale(target.width.toFloat() / bitmap.width, target.height.toFloat() / bitmap.height)
            if (orientation.flipHorizontal) postScale(-1f, 1f)
            if (orientation.rotationDegrees != 0) postRotate(orientation.rotationDegrees.toFloat())
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    companion object {
        /** `cacheDir/handover/photos`, created on demand. */
        fun photosDir(context: Context): File = File(context.cacheDir, "handover/photos").apply { mkdirs() }

        /** A fresh file for a raw camera capture, inside [photosDir]. */
        fun newCaptureFile(context: Context): File = File(photosDir(context), "capture-${UUID.randomUUID()}.jpg")
    }
}
