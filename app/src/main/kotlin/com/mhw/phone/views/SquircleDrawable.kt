package com.mhw.phone.views

import android.content.res.ColorStateList
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.AttributeSet
import androidx.core.graphics.ColorUtils
import com.mhw.phone.R
import org.xmlpull.v1.XmlPullParser

/**
 * A One UI squircle ([squirclePath]) for XML backgrounds, used in place of `<shape>`:
 *
 * ```
 * <drawable class="com.mhw.phone.views.SquircleDrawable" app:squircleColor="…" app:squircleRadius="22dp" />
 * ```
 *
 * Fill (a colour or a state list), an optional top-to-bottom gradient (the glass sheen), an optional stroke following
 * the same contour, and a focus ring along the edge while the view has keyboard focus. Tint and colour filters recolour
 * the fill and stroke, as for a `<shape>`, so code that tints SIM chips keeps working. Its outline is the squircle, for
 * shadows. Inside `<ripple>` the ripple is masked to it.
 *
 * The inflated attributes live in a [ConstantState], so every view gets its own instance (with its own tint, filter and
 * alpha) from the drawable cache: without one, `<ripple>` and `<layer-list>` copies would all share one squircle.
 */
@Suppress("TooManyFunctions") // the Drawable overrides a squircle needs, nothing more
class SquircleDrawable private constructor(private var spec: Spec) : Drawable() {
    constructor() : this(Spec())

    @Suppress("LongParameterList") // the inflated XML attributes, one each
    private class Spec(
        val radius: Float = -1f,
        val fill: ColorStateList? = null,
        val stroke: ColorStateList? = null,
        val strokeWidth: Float = 0f,
        val focusColor: Int = Color.TRANSPARENT,
        val gradient: IntArray? = null,
        val gradientCenterY: Float = 0.5f,
        val changingConfigs: Int = 0,
    ) : ConstantState() {
        override fun newDrawable(): Drawable = SquircleDrawable(this)
        // e.g. night-qualified colours: the cache then drops this squircle on a theme switch
        override fun getChangingConfigurations(): Int = changingConfigs
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val focusPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val path = Path()
    private val strokePath = Path()
    private val rect = RectF()
    private val radius get() = spec.radius
    private val fill get() = spec.fill
    private val stroke get() = spec.stroke
    private val gradient get() = spec.gradient
    private var tint: ColorStateList? = null
    private var filter: ColorFilter? = null
    private var drawAlpha = 255
    private var focused = false

    override fun inflate(r: Resources, parser: XmlPullParser, attrs: AttributeSet, theme: Resources.Theme?) {
        super.inflate(r, parser, attrs, theme)
        val a = theme?.obtainStyledAttributes(attrs, R.styleable.SquircleDrawable, 0, 0)
            ?: r.obtainAttributes(attrs, R.styleable.SquircleDrawable)
        val hasGradient = a.hasValue(R.styleable.SquircleDrawable_squircleStartColor)
        spec = Spec(
            radius = a.getDimension(R.styleable.SquircleDrawable_squircleRadius, -1f),
            fill = a.getColorStateList(R.styleable.SquircleDrawable_squircleColor),
            stroke = a.getColorStateList(R.styleable.SquircleDrawable_squircleStrokeColor),
            strokeWidth = a.getDimension(R.styleable.SquircleDrawable_squircleStrokeWidth, 0f),
            focusColor = a.getColor(R.styleable.SquircleDrawable_squircleFocusColor, Color.TRANSPARENT),
            gradient = if (hasGradient) {
                intArrayOf(
                    a.getColor(R.styleable.SquircleDrawable_squircleStartColor, 0),
                    a.getColor(R.styleable.SquircleDrawable_squircleCenterColor, 0),
                    a.getColor(R.styleable.SquircleDrawable_squircleEndColor, 0),
                )
            } else {
                null
            },
            gradientCenterY = a.getFloat(R.styleable.SquircleDrawable_squircleCenterY, 0.5f),
            changingConfigs = a.changingConfigurations,
        )
        a.recycle()
        applySpec()
    }

    init {
        applySpec()
    }

    private fun applySpec() {
        strokePaint.strokeWidth = spec.strokeWidth
        focusPaint.color = spec.focusColor
        focusPaint.strokeWidth = 2 * Resources.getSystem().displayMetrics.density // the 2dp focus ring
        updateColors()
    }

    override fun getConstantState(): ConstantState = spec

    override fun onBoundsChange(bounds: Rect) {
        rect.set(bounds)
        squirclePath(path, rect, radius)
        // The stroke and the focus ring are drawn inside the edge, along the same contour
        val inset = strokePaint.strokeWidth / 2
        rect.inset(inset, inset)
        squirclePath(strokePath, rect, if (radius < 0) radius else radius - inset)
        fillPaint.shader = gradient?.let {
            LinearGradient(
                0f, bounds.top.toFloat(), 0f, bounds.bottom.toFloat(),
                it, floatArrayOf(0f, spec.gradientCenterY, 1f), Shader.TileMode.CLAMP,
            )
        }
    }

    override fun draw(canvas: Canvas) {
        if (fill != null || gradient != null) canvas.drawPath(path, fillPaint)
        if (stroke != null && strokePaint.strokeWidth > 0) canvas.drawPath(strokePath, strokePaint)
        if (focused && focusPaint.color != Color.TRANSPARENT) canvas.drawPath(path, focusPaint)
    }

    override fun getOutline(outline: Outline) {
        if (path.isEmpty) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            outline.setPath(path)
        } else {
            @Suppress("DEPRECATION") // the squircle is convex, which is all API 26-29 can take
            outline.setConvexPath(path)
        }
        outline.alpha = drawAlpha / 255f
    }

    override fun isStateful(): Boolean = fill?.isStateful == true || stroke?.isStateful == true ||
        tint?.isStateful == true || focusPaint.color != Color.TRANSPARENT

    override fun onStateChange(state: IntArray): Boolean {
        focused = android.R.attr.state_focused in state
        updateColors()
        return true
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        updateColors()
    }

    override fun setAlpha(alpha: Int) {
        drawAlpha = alpha
        updateColors()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        filter = colorFilter
        updateColors()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    // A tint replaces the colours (as SRC_IN would) and keeps each one's own alpha; a colour filter applies on top
    private fun updateColors() {
        val tinted = tint?.getColorForState(state, tint!!.defaultColor)
        fun resolve(list: ColorStateList?): Int {
            val own = list?.getColorForState(state, list.defaultColor) ?: Color.TRANSPARENT
            val color = if (tinted != null) ColorUtils.setAlphaComponent(tinted, Color.alpha(own)) else own
            return ColorUtils.setAlphaComponent(color, Color.alpha(color) * drawAlpha / 255)
        }
        fillPaint.color = if (gradient != null) Color.argb(drawAlpha, 255, 255, 255) else resolve(fill)
        fillPaint.colorFilter = filter ?: tinted?.takeIf { gradient != null }?.let { PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN) }
        strokePaint.color = resolve(stroke)
        strokePaint.colorFilter = filter
        invalidateSelf()
    }
}
