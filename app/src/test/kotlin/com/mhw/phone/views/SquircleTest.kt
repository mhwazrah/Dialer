package com.mhw.phone.views

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import com.google.android.material.shape.ShapePath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SquircleTest {
    private fun region(w: Int, h: Int, radius: Float): Region {
        val path = Path()
        squirclePath(path, RectF(0f, 0f, w.toFloat(), h.toFloat()), radius)
        return Region().apply { setPath(path, Region(0, 0, w, h)) }
    }

    @Test
    fun fullSquircleFillsItsBoundsAndCutsOnlyTheCorners() {
        val r = region(100, 100, -1f)
        assertEquals(android.graphics.Rect(0, 0, 100, 100), r.bounds)
        assertTrue(r.contains(50, 50))
        assertTrue(r.contains(50, 1)) // the middle of each edge is on the edge
        assertFalse(r.contains(2, 2)) // the corner is cut
        // (10, 10) is outside a circle of the same size, inside the n = 4 superellipse: a squircle, not a circle
        assertTrue(r.contains(10, 10))
    }

    @Test
    fun wideButtonKeepsItsCornersAndStretchesOnlyTheEdges() {
        val r = region(300, 60, 22f)
        assertEquals(android.graphics.Rect(0, 0, 300, 60), r.bounds)
        assertTrue(r.contains(30, 1)) // straight top edge right after the 22px corner
        assertTrue(r.contains(270, 58))
        assertFalse(r.contains(1, 1))
        assertFalse(r.contains(298, 58))
    }

    @Test
    fun radiusIsClampedToHalfTheShortSide() {
        val clamped = region(200, 40, 100f)
        val full = region(200, 40, -1f)
        assertEquals(full.bounds, clamped.bounds)
        assertFalse(clamped.contains(2, 2))
        assertTrue(clamped.contains(100, 1))
    }

    @Test
    fun materialCornerRunsFromTheLeftEdgeToTheTopEdge() {
        val shapePath = ShapePath()
        SquircleCornerTreatment().getCornerPath(shapePath, 90f, 1f, 10f)
        assertEquals(0f, shapePath.startX, 0.001f)
        assertEquals(10f, shapePath.startY, 0.001f)
        assertEquals(10f, shapePath.endX, 0.001f)
        assertEquals(0f, shapePath.endY, 0.001f)
    }

    @Test
    fun avatarBitmapIsASquareSquircleCutFromTheCentre() {
        val source = Bitmap.createBitmap(200, 100, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.RED) }
        val avatar = squircleBitmap(source)
        assertEquals(100, avatar.width)
        assertEquals(100, avatar.height)
        assertEquals(0, Color.alpha(avatar.getPixel(1, 1))) // corner cut
        assertEquals(Color.RED, avatar.getPixel(50, 50))
        assertEquals(Color.RED, avatar.getPixel(10, 10)) // inside the squircle, outside a circle
    }

    @Test
    fun tintAndAlphaStayOnOneCopyOfTheSharedFill() {
        val res = RuntimeEnvironment.getApplication().resources
        val faded = res.getDrawable(com.mhw.phone.R.drawable.bg_squircle_fill, null)
        val solid = res.getDrawable(com.mhw.phone.R.drawable.bg_squircle_fill, null)
        faded.setTint(Color.BLUE)
        faded.alpha = 40
        fun centre(d: android.graphics.drawable.Drawable): Int {
            val bmp = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, 100, 100)
            d.draw(Canvas(bmp))
            return bmp.getPixel(50, 50)
        }
        assertEquals(40f, Color.alpha(centre(faded)).toFloat(), 2f) // the messenger and SIM icons' faded backing
        assertEquals(Color.WHITE, centre(solid)) // the call and dialpad buttons stay opaque, untinted
    }
}
