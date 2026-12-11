package com.handover.core.camera.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.core.graphics.createBitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

/**
 * [ImageProcessor] with real JPEG decoding/encoding (Robolectric native graphics) and real EXIF:
 * size limits, orientation baked into the pixels, and every metadata tag (GPS above all) removed.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageProcessorRobolectricTest {

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val processor = ImageProcessor(context, Dispatchers.Unconfined)

    /** A JPEG whose left half is red and right half blue (as stored), with EXIF metadata. */
    private fun sourceJpeg(width: Int, height: Int, orientation: Int, withGps: Boolean = true): File {
        val bitmap = createBitmap(width, height)
        Canvas(bitmap).apply {
            drawColor(Color.BLUE)
            drawRect(0f, 0f, width / 2f, height.toFloat(), Paint().apply { color = Color.RED })
        }
        val file = File(context.cacheDir, "source-${System.nanoTime()}.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            if (withGps) setLatLong(48.858370, 2.294481)
            setAttribute(ExifInterface.TAG_GPS_ALTITUDE, "35/1")
            setAttribute(ExifInterface.TAG_MAKE, "Acme")
            setAttribute(ExifInterface.TAG_MODEL, "Phone 9")
            setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2026:12:11 10:00:00")
            saveAttributes()
        }
        // The fixture really carries what the processor must remove.
        ExifInterface(file).apply {
            if (withGps) assertTrue(latLong != null)
            assertEquals("Acme", getAttribute(ExifInterface.TAG_MAKE))
        }
        return file
    }

    private fun bounds(file: File): Pair<Int, Int> {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, options)
        return options.outWidth to options.outHeight
    }

    private fun Int.isReddish() = Color.red(this) > 180 && Color.blue(this) < 90
    private fun Int.isBluish() = Color.blue(this) > 180 && Color.red(this) < 90

    @Test
    fun runsOnTheNewestEmulatedSdk() {
        assertEquals(37, Build.VERSION.SDK_INT)
    }

    @Test
    fun aLargePhotoIsScaledToTheLongEdgeLimitAndLosesAllMetadata() = runTest {
        val source = sourceJpeg(3200, 2400, ExifInterface.ORIENTATION_NORMAL)

        val output = File(processor.process(Uri.fromFile(source)).path!!)

        assertEquals(1600 to 1200, bounds(output))
        val exif = ExifInterface(output)
        assertNull("GPS position must be stripped", exif.latLong)
        for (tag in listOf(
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME_ORIGINAL,
        )) {
            assertNull("$tag must be stripped", exif.getAttribute(tag))
        }
        assertEquals(
            ExifInterface.ORIENTATION_UNDEFINED,
            exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_UNDEFINED),
        )
        assertTrue(output.parentFile == ImageProcessor.photosDir(context))
        assertTrue("source is kept unless asked", source.exists())
    }

    @Test
    fun anExifRotationIsBakedIntoThePixels() = runTest {
        // Stored landscape, EXIF says "rotate 90° clockwise": the result is portrait.
        val source = sourceJpeg(3200, 2400, ExifInterface.ORIENTATION_ROTATE_90)

        val output = File(processor.process(Uri.fromFile(source)).path!!)

        assertEquals(1200 to 1600, bounds(output))
        val bitmap = BitmapFactory.decodeFile(output.path)
        // Rotating clockwise moves the stored left (red) half to the top.
        assertTrue(bitmap.getPixel(600, 300).isReddish())
        assertTrue(bitmap.getPixel(600, 1300).isBluish())
        assertNull(ExifInterface(output).latLong)
    }

    @Test
    fun aMirroredPhotoIsFlippedBack() = runTest {
        val source = sourceJpeg(800, 600, ExifInterface.ORIENTATION_FLIP_HORIZONTAL)

        val output = File(processor.process(Uri.fromFile(source)).path!!)

        assertEquals(800 to 600, bounds(output))
        val bitmap = BitmapFactory.decodeFile(output.path)
        assertTrue(bitmap.getPixel(100, 300).isBluish())
        assertTrue(bitmap.getPixel(700, 300).isReddish())
    }

    @Test
    fun aSmallPhotoIsNotUpscaledButStillReencodedWithoutGps() = runTest {
        val source = sourceJpeg(640, 480, ExifInterface.ORIENTATION_NORMAL)

        val output = File(processor.process(Uri.fromFile(source), deleteSource = true).path!!)

        assertEquals(640 to 480, bounds(output))
        assertNull(ExifInterface(output).latLong)
        assertNull(ExifInterface(output).getAttribute(ExifInterface.TAG_MODEL))
        assertFalse("a raw capture is deleted when asked", source.exists())
    }

    @Test
    fun aFileThatIsNotAnImageFailsAndLeavesNothingBehind() = runTest {
        val source = File(context.cacheDir, "not-an-image.jpg").apply { writeText("hello") }
        val before = ImageProcessor.photosDir(context).listFiles().orEmpty().toSet()

        try {
            processor.process(Uri.fromFile(source))
            fail("expected an IOException")
        } catch (_: IOException) {
        }

        assertEquals(before, ImageProcessor.photosDir(context).listFiles().orEmpty().toSet())
    }

    @Test
    fun aMissingFileFails() = runTest {
        try {
            processor.process(Uri.fromFile(File(context.cacheDir, "missing.jpg")))
            fail("expected an IOException")
        } catch (_: IOException) {
        }
    }
}
