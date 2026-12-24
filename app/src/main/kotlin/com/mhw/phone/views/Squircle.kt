package com.mhw.phone.views

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.view.View
import androidx.core.graphics.createBitmap
import com.bumptech.glide.load.engine.bitmap_recycle.BitmapPool
import com.bumptech.glide.load.resource.bitmap.BitmapTransformation
import com.google.android.material.shape.CornerTreatment
import com.google.android.material.shape.RelativeCornerSize
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.shape.ShapePath
import com.google.android.material.shape.Shapeable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sign
import java.security.MessageDigest

/**
 * One UI squircle geometry, the one source for every squircle button: straight edges joined by superellipse
 * quarter-corners (|x|^n + |y|^n = 1). A square with corners of half its side is the full superellipse, the One UI
 * icon silhouette; a wide button keeps the same corners and only its straight edges grow, so nothing stretches.
 */
const val SQUIRCLE_EXPONENT = 4f
private const val CORNER_STEPS = 16

private fun superellipse(v: Double, n: Float): Float = (sign(v) * abs(v).pow(2.0 / n)).toFloat()

/**
 * Point [step] of [CORNER_STEPS] on a corner of size [r] whose box starts at (0, 0), from (0, r) to (r, 0): the
 * top-left corner. The others are mirrors of it.
 */
private inline fun cornerPoint(step: Int, r: Float, n: Float, block: (Float, Float) -> Unit) {
    val theta = PI + PI / 2 * step / CORNER_STEPS
    block(r + r * superellipse(cos(theta), n), r + r * superellipse(sin(theta), n))
}

/** Replaces [path] with the squircle in [bounds]; [radius] < 0 (or too big) means corners of half the short side. */
fun squirclePath(path: Path, bounds: RectF, radius: Float, n: Float = SQUIRCLE_EXPONENT) {
    path.reset()
    if (bounds.isEmpty) return
    val half = min(bounds.width(), bounds.height()) / 2
    val r = if (radius < 0) half else min(radius, half)
    val l = bounds.left
    val t = bounds.top
    val rt = bounds.right
    val b = bounds.bottom
    for (i in 0..CORNER_STEPS) cornerPoint(i, r, n) { x, y -> if (i == 0) path.moveTo(l + x, t + y) else path.lineTo(l + x, t + y) }
    for (i in 0..CORNER_STEPS) cornerPoint(i, r, n) { x, y -> path.lineTo(rt - y, t + x) }
    for (i in 0..CORNER_STEPS) cornerPoint(i, r, n) { x, y -> path.lineTo(rt - x, b - y) }
    for (i in 0..CORNER_STEPS) cornerPoint(i, r, n) { x, y -> path.lineTo(l + y, b - x) }
    path.close()
}

/** The squircle corner for Material views (buttons, FAB), so their ripple, stroke and shadow follow the shape. */
class SquircleCornerTreatment(private val n: Float = SQUIRCLE_EXPONENT) : CornerTreatment() {
    override fun getCornerPath(shapePath: ShapePath, angle: Float, interpolation: Float, radius: Float) {
        val r = radius * interpolation
        shapePath.reset(0f, r, 180f, 180f - angle)
        for (i in 1..CORNER_STEPS) cornerPoint(i, r, n) { x, y -> shapePath.lineTo(x, y) }
    }
}

/** A squircle for a Material view: [radiusPx] < 0 gives the full 1:1 icon squircle (corners of half the side). */
fun squircleShape(radiusPx: Float = -1f): ShapeAppearanceModel = ShapeAppearanceModel.builder()
    .setAllCorners(SquircleCornerTreatment())
    .apply { if (radiusPx < 0) setAllCornerSizes(RelativeCornerSize(0.5f)) else setAllCornerSizes(radiusPx) }
    .build()

/** Gives a Material button or FAB the squircle shape (see [squircleShape]). */
fun View.applySquircle(radiusPx: Float = -1f) {
    (this as? Shapeable)?.shapeAppearanceModel = squircleShape(radiusPx)
}

/** [source] centre-cropped to a square of [size] and clipped to the full squircle (avatars: photos and letters). */
fun squircleBitmap(source: Bitmap, size: Int = min(source.width, source.height)): Bitmap {
    val output = createBitmap(size, size)
    val canvas = Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val path = Path().also { squirclePath(it, RectF(0f, 0f, size.toFloat(), size.toFloat()), -1f) }
    canvas.drawPath(path, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    val side = min(source.width, source.height)
    val left = (source.width - side) / 2
    val top = (source.height - side) / 2
    canvas.drawBitmap(source, Rect(left, top, left + side, top + side), Rect(0, 0, size, size), paint)
    return output
}

/** Glide transformation for contact photos: a squircle in place of commons' circle crop. */
class SquircleCrop : BitmapTransformation() {
    override fun transform(pool: BitmapPool, toTransform: Bitmap, outWidth: Int, outHeight: Int): Bitmap =
        squircleBitmap(toTransform, min(outWidth, outHeight).takeIf { it > 0 } ?: min(toTransform.width, toTransform.height))

    override fun updateDiskCacheKey(messageDigest: MessageDigest) = messageDigest.update(ID.toByteArray())

    override fun equals(other: Any?): Boolean = other is SquircleCrop

    override fun hashCode(): Int = ID.hashCode()

    private companion object {
        const val ID = "com.mhw.phone.views.SquircleCrop"
    }
}
