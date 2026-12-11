package com.handover.core.camera.photo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageSizingTest {
    @Test fun `landscape photo is scaled to 1600 on the long edge`() {
        assertEquals(PixelSize(1600, 1200), ImageSizing.targetSize(PixelSize(4000, 3000)))
    }

    @Test fun `portrait photo is scaled on its height`() {
        assertEquals(PixelSize(900, 1600), ImageSizing.targetSize(PixelSize(2160, 3840)))
    }

    @Test fun `small images are never upscaled`() {
        assertEquals(PixelSize(800, 600), ImageSizing.targetSize(PixelSize(800, 600)))
        assertEquals(PixelSize(1600, 1600), ImageSizing.targetSize(PixelSize(1600, 1600)))
    }

    @Test fun `extreme aspect ratios keep at least one pixel`() {
        assertEquals(PixelSize(1600, 1), ImageSizing.targetSize(PixelSize(100_000, 10)))
    }

    @Test fun `sample size keeps the decoded image at or above the target`() {
        assertEquals(1, ImageSizing.inSampleSize(PixelSize(1600, 1200)))
        assertEquals(1, ImageSizing.inSampleSize(PixelSize(3199, 2000)))
        assertEquals(2, ImageSizing.inSampleSize(PixelSize(3200, 2400)))
        assertEquals(2, ImageSizing.inSampleSize(PixelSize(4000, 3000)))
        assertEquals(4, ImageSizing.inSampleSize(PixelSize(8000, 6000)))
        assertEquals(1, ImageSizing.inSampleSize(PixelSize(10, 10)))
        for (w in listOf(1601, 2500, 5000, 12000)) {
            val s = ImageSizing.inSampleSize(PixelSize(w, w / 2))
            assertTrue(w / s >= 1600)
        }
    }

    @Test fun `exif orientations map to rotation and mirror`() {
        assertEquals(OrientationTransform(0, false), ImageSizing.orientationTransform(1))
        assertEquals(OrientationTransform(0, false), ImageSizing.orientationTransform(0))
        assertEquals(OrientationTransform(0, true), ImageSizing.orientationTransform(2))
        assertEquals(OrientationTransform(180, false), ImageSizing.orientationTransform(3))
        assertEquals(OrientationTransform(180, true), ImageSizing.orientationTransform(4))
        assertEquals(OrientationTransform(90, true), ImageSizing.orientationTransform(5))
        assertEquals(OrientationTransform(90, false), ImageSizing.orientationTransform(6))
        assertEquals(OrientationTransform(270, true), ImageSizing.orientationTransform(7))
        assertEquals(OrientationTransform(270, false), ImageSizing.orientationTransform(8))
        assertEquals(OrientationTransform(0, false), ImageSizing.orientationTransform(99))
    }

    @Test fun `rotated orientations swap dimensions`() {
        val stored = PixelSize(4000, 3000)
        assertEquals(PixelSize(3000, 4000), ImageSizing.uprightSize(stored, ImageSizing.orientationTransform(6)))
        assertEquals(stored, ImageSizing.uprightSize(stored, ImageSizing.orientationTransform(3)))
        assertFalse(ImageSizing.orientationTransform(4).swapsDimensions)
        assertTrue(ImageSizing.orientationTransform(7).swapsDimensions)
    }
}
