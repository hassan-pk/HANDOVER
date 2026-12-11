package com.handover.core.ui.signature

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureGeometryTest {

    private fun p(x: Float, y: Float) = SignaturePoint(x, y)

    @Test fun `no points gives no ops`() {
        assertTrue(SignatureGeometry.smooth(emptyList()).isEmpty())
    }

    @Test fun `single point becomes a zero length line so it renders as a dot`() {
        assertEquals(
            listOf(PathOp.MoveTo(p(1f, 2f)), PathOp.LineTo(p(1f, 2f))),
            SignatureGeometry.smooth(listOf(p(1f, 2f))),
        )
    }

    @Test fun `two points become a straight line`() {
        assertEquals(
            listOf(PathOp.MoveTo(p(0f, 0f)), PathOp.LineTo(p(10f, 0f))),
            SignatureGeometry.smooth(listOf(p(0f, 0f), p(10f, 0f))),
        )
    }

    @Test fun `inner points become quad control points ending at midpoints`() {
        val ops = SignatureGeometry.smooth(listOf(p(0f, 0f), p(10f, 10f), p(20f, 0f), p(30f, 10f)))
        assertEquals(
            listOf(
                PathOp.MoveTo(p(0f, 0f)),
                PathOp.QuadTo(control = p(10f, 10f), end = p(15f, 5f)),
                PathOp.QuadTo(control = p(20f, 0f), end = p(25f, 5f)),
                PathOp.LineTo(p(30f, 10f)),
            ),
            ops,
        )
    }

    @Test fun `jitter below the minimum distance is dropped`() {
        assertTrue(SignatureGeometry.shouldAppend(null, p(0f, 0f)))
        assertFalse(SignatureGeometry.shouldAppend(p(0f, 0f), p(0.5f, 0.5f)))
        assertTrue(SignatureGeometry.shouldAppend(p(0f, 0f), p(3f, 4f)))
    }

    @Test fun `bounds cover all strokes and are null when empty`() {
        assertNull(SignatureGeometry.bounds(emptyList()))
        assertNull(SignatureGeometry.bounds(listOf(SignatureStroke(emptyList()))))
        val bounds = SignatureGeometry.bounds(
            listOf(SignatureStroke(listOf(p(10f, 20f), p(30f, 5f))), SignatureStroke(listOf(p(-4f, 50f)))),
        )
        assertEquals(SignatureBounds(-4f, 5f, 30f, 50f), bounds)
    }

    @Test fun `fit scales to the limiting dimension and centres the content`() {
        // 100x50 content into a 1000x400 canvas with 20px padding: available 960x360 -> scale 7.2 by
        // height, but capped at maxScale 4 by default.
        val bounds = SignatureBounds(0f, 0f, 100f, 50f)
        val capped = SignatureGeometry.fit(bounds, 1000, 400, padding = 20f)
        assertEquals(4f, capped.scale, 1e-4f)
        assertCentered(bounds, capped, 1000, 400)

        val uncapped = SignatureGeometry.fit(bounds, 1000, 400, padding = 20f, maxScale = 100f)
        assertEquals(7.2f, uncapped.scale, 1e-4f)
        assertCentered(bounds, uncapped, 1000, 400)
    }

    @Test fun `fit of an offset wide signature keeps it inside the padding`() {
        val bounds = SignatureBounds(200f, 300f, 1200f, 400f)
        val t = SignatureGeometry.fit(bounds, 1000, 400, padding = 30f)
        val topLeft = t.apply(p(bounds.left, bounds.top))
        val bottomRight = t.apply(p(bounds.right, bounds.bottom))
        assertEquals(30f, topLeft.x, 1e-3f)
        assertEquals(970f, bottomRight.x, 1e-3f)
        assertTrue(topLeft.y >= 30f && bottomRight.y <= 370f)
        assertCentered(bounds, t, 1000, 400)
    }

    @Test fun `fit handles a single dot without dividing by zero`() {
        val t = SignatureGeometry.fit(SignatureBounds(5f, 5f, 5f, 5f), 1000, 400, padding = 10f)
        val centre = t.apply(p(5f, 5f))
        assertEquals(500f, centre.x, 1e-3f)
        assertEquals(200f, centre.y, 1e-3f)
    }

    @Test fun `transform maps every point of every op`() {
        val t = SignatureTransform(scale = 2f, dx = 1f, dy = -1f)
        val ops = listOf(PathOp.MoveTo(p(1f, 1f)), PathOp.QuadTo(p(2f, 2f), p(3f, 3f)), PathOp.LineTo(p(4f, 4f)))
        assertEquals(
            listOf(PathOp.MoveTo(p(3f, 1f)), PathOp.QuadTo(p(5f, 3f), p(7f, 5f)), PathOp.LineTo(p(9f, 7f))),
            SignatureGeometry.transform(ops, t),
        )
    }

    @Test fun `flatten and unflatten round trip`() {
        val strokes = listOf(
            SignatureStroke(listOf(p(1f, 2f), p(3f, 4f))),
            SignatureStroke(listOf(p(5f, 6f))),
            SignatureStroke(emptyList()),
        )
        val flat = SignatureGeometry.flatten(strokes)
        assertEquals(listOf(4, 2, 0), flat.map { it.size })
        assertEquals(strokes, SignatureGeometry.unflatten(flat))
    }

    private fun assertCentered(bounds: SignatureBounds, t: SignatureTransform, width: Int, height: Int) {
        val a = t.apply(p(bounds.left, bounds.top))
        val b = t.apply(p(bounds.right, bounds.bottom))
        assertEquals(width / 2f, (a.x + b.x) / 2f, 1e-3f)
        assertEquals(height / 2f, (a.y + b.y) / 2f, 1e-3f)
    }
}
