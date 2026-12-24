package com.mhw.phone.extensions

import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import androidx.core.graphics.drawable.toDrawable
import com.mhw.phone.views.SquircleCrop
import com.mhw.phone.views.squirclePath
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.content.res.ColorStateList
import android.graphics.ColorFilter
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.ViewGroup
import androidx.core.view.children
import android.util.LruCache
import android.view.View
import android.widget.ImageView
import androidx.core.graphics.createBitmap
import com.goodwy.commons.extensions.baseConfig
import com.goodwy.commons.extensions.getLetterBackgroundColors
import com.goodwy.commons.extensions.getNameLetter
import com.goodwy.commons.extensions.getProperPrimaryColor
import com.goodwy.commons.helpers.SimpleContactsHelper
import androidx.core.graphics.ColorUtils
import android.view.ViewTreeObserver
import androidx.core.view.isInvisible
import com.example.liquidglass.GlassMaterial
import com.example.liquidglass.LiquidGlassView
import com.goodwy.commons.extensions.getProperBackgroundColor
import com.mhw.phone.R
import kotlin.math.abs

// Single source of truth for the app's Liquid Glass look: every screen paints the same
// backdrop and every glass panel is configured here, so the style can be tuned in one place.

/** A screen that is always dark (the conference screen), whatever the app theme. */
interface AlwaysDarkScreen

/** Whether the user's theme is light, judged from the theme's background colour; false on an [AlwaysDarkScreen]. */
fun Context.isLiquidLightTheme(): Boolean {
    var context: Context? = this
    while (context is ContextWrapper) {
        if (context is AlwaysDarkScreen) return false
        context = context.baseContext
    }
    return ColorUtils.calculateLuminance(getProperBackgroundColor()) > 0.5
}

// RULE — glass look, never see-through: any surface that floats over other content (bars, tab
// bar, dialpad keypad, sheets) gets an opaque frosted base. Glass shows as tint, sheen, rim and
// blur; content behind it (list rows, text) must never be legible through it. Only the plain
// colour-field backdrop may show through, as it carries no content.

/** Opaque frosted sheet for panels floating over scrolling content (e.g. the dialpad keypad). */
fun View.applyGlassSurface(topCornerRadiusDp: Float = 28f) {
    val radius = topCornerRadiusDp * resources.displayMetrics.density
    background = android.graphics.drawable.GradientDrawable().apply {
        cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        setColor(if (context.isLiquidLightTheme()) 0xFFF7FAFD.toInt() else 0xFF001123.toInt())
        setStroke(resources.displayMetrics.density.toInt().coerceAtLeast(1), 0x40FFFFFF)
    }
    // Opaque to touch as well as to sight: taps on the sheet's empty areas must not reach the
    // list rows underneath.
    isClickable = true
}

/**
 * Contact avatar in the brand look, a One UI squircle: a photo when there is one, otherwise the name's letter on a
 * squircle in the theme's primary colour (commons draws a fixed grey when coloured contacts are off,
 * and its palettes are hardcoded). With coloured contacts on, the commons palette is kept.
 */
fun ImageView.loadBrandedContactImage(photoUri: String, name: String) {
    if (photoUri.isEmpty() && name.isEmpty()) {
        SimpleContactsHelper(context).loadContactImage(photoUri, this, name)
        return
    }
    if (photoUri.isNotEmpty()) {
        // Our own load: commons' loadContactImage circle-crops; a failed photo falls back to the letter
        Glide.with(context)
            .load(photoUri)
            .diskCacheStrategy(DiskCacheStrategy.RESOURCE)
            .transform(SquircleCrop())
            .error(context.brandedLetterAvatar(name).toDrawable(resources))
            .into(this)
        return
    }
    // Drop any in-flight photo load so it cannot land on top of the letter (views are recycled)
    Glide.with(context).clear(this)
    setImageBitmap(context.brandedLetterAvatar(name))
}

/** Letter-avatar bitmap (e.g. for notifications), same rules as [loadBrandedContactImage]; [round] for the widgets. */
fun Context.contactLetterBitmap(name: String, round: Boolean = false): Bitmap = brandedLetterAvatar(name, round)

private data class LetterAvatarKey(val letter: String, val color: Int, val size: Int, val round: Boolean)

// Avatars are tiny and shared by every list row; the cache lives as long as the process.
private val letterAvatarCache = LruCache<LetterAvatarKey, Bitmap>(64)

private fun Context.brandedLetterAvatar(name: String, round: Boolean = false): Bitmap {
    val size = resources.getDimension(com.goodwy.commons.R.dimen.contact_photo_big_size).toInt()
    // Coloured contacts: the commons palette colour for this name (same pick as the rows), else the theme primary
    val primary = if (baseConfig.useColoredContacts) {
        getLetterBackgroundColors().let { it[abs(name.hashCode()) % it.size].toInt() }
    } else {
        getProperPrimaryColor()
    }
    val letter = name.getNameLetter()
    val key = LetterAvatarKey(letter, primary, size, round)
    letterAvatarCache.get(key)?.let { return it }

    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = primary }
    if (round) {
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, fill)
    } else {
        canvas.drawPath(Path().also { squirclePath(it, RectF(0f, 0f, size.toFloat(), size.toFloat()), -1f) }, fill)
    }
    val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // Navy letter on light primaries (e.g. the dark-theme light blue), white on dark ones.
        color = if (ColorUtils.calculateLuminance(primary) > 0.3) 0xFF001123.toInt() else android.graphics.Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = size / 2f
    }
    canvas.drawText(letter, size / 2f, size / 2f - (text.descent() + text.ascent()) / 2, text)
    letterAvatarCache.put(key, bitmap)
    return bitmap
}

/** Paints the colour-field backdrop the glass panels refract, matching the theme brightness. */
fun View.applyLiquidBackdrop() {
    val resId = if (context.isLiquidLightTheme()) R.drawable.bg_liquid_backdrop_light else R.drawable.bg_liquid_backdrop_dark
    // Repainted only when the theme changed or something else replaced the background since
    val applied = getTag(R.id.glass_backdrop) as? Pair<*, *>
    if (applied != null && applied.first == resId && applied.second === background) return
    setBackgroundResource(resId)
    setTag(R.id.glass_backdrop, resId to background)
}

/**
 * Swipe rows draw their action backgrounds (call / delete) behind the row content. With a
 * translucent glass row those backgrounds would always show through, so only draw them while the
 * row is actually swiped. Safe to call on every bind: the listener is installed once per view.
 */
fun View.showSwipeActionsOnlyWhileSwiping(content: View, vararg actions: View) {
    if (getTag(R.id.glass_swipe_listener) != null) return
    // INVISIBLE, not GONE: the swipe view measures its action views for the swipe distance.
    // SwipeActionView has no callback for a swipe that starts and returns without activating, so the
    // row is polled. The check reads the views' real visibility (cheap field reads): the adapter may
    // show the action views again when it rebinds a recycled row, so a remembered state would go stale.
    // While swiping, each action paints only the strip the row has uncovered: its rounded shape minus the card's
    // rounded shape, so the inner side curves around the card corners and nothing is drawn under the card.
    val radius = resources.getDimension(R.dimen.glass_card_radius)
    actions.forEach { action ->
        val strip = SwipeStripDrawable(radius)
        action.backgroundTintList?.let { strip.setTintList(it) }
        action.background = strip
    }
    val listener = ViewTreeObserver.OnPreDrawListener {
        val shift = content.translationX
        actions.forEach { action ->
            val coverStart = content.left + shift - action.left
            val coverEnd = content.right + shift - action.left
            val hidden = shift == 0f || (shift > 0f && coverStart <= 0f) || (shift < 0f && coverEnd >= action.width)
            if (!hidden) {
                (action.background as? SwipeStripDrawable)?.setCard(
                    coverStart, (content.top - action.top).toFloat(), coverEnd, (content.bottom - action.top).toFloat()
                )
                // Icons stop at the card edge.
                (action as? ViewGroup)?.children?.forEach { child ->
                    val clip = if (shift > 0f) {
                        Rect(0, 0, (coverStart - child.left).toInt().coerceIn(0, child.width), child.height)
                    } else {
                        Rect((coverEnd - child.left).toInt().coerceIn(0, child.width), 0, child.width, child.height)
                    }
                    if (clip != child.clipBounds) child.clipBounds = clip
                }
            }
            if (action.isInvisible != hidden) action.isInvisible = hidden
        }
        true
    }
    setTag(R.id.glass_swipe_listener, listener)
    addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) = v.viewTreeObserver.addOnPreDrawListener(listener)
        override fun onViewDetachedFromWindow(v: View) = v.viewTreeObserver.removeOnPreDrawListener(listener)
    })
    if (isAttachedToWindow) viewTreeObserver.addOnPreDrawListener(listener)
}

/** Swipe action fill: the action's rounded rect minus the card's rounded rect. Colour comes from the view's backgroundTint. */
private class SwipeStripDrawable(private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val card = RectF()
    private val path = Path()
    private val cardPath = Path()
    private var tint: ColorStateList? = null

    fun setCard(left: Float, top: Float, right: Float, bottom: Float) {
        if (card.left == left && card.top == top && card.right == right && card.bottom == bottom) return
        card.set(left, top, right, bottom)
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        paint.color = tint?.getColorForState(state, tint!!.defaultColor) ?: return
        path.reset()
        path.addRoundRect(RectF(bounds), radius, radius, Path.Direction.CW)
        cardPath.reset()
        cardPath.addRoundRect(card, radius, radius, Path.Direction.CW)
        path.op(cardPath, Path.Op.DIFFERENCE)
        canvas.drawPath(path, paint)
    }

    override fun setTintList(tint: ColorStateList?) {
        this.tint = tint
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        paint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * Configures a glass panel with the app's look. Dynamic background stays on: panels float over
 * scrolling content, and without it the backdrop is captured once and the glass looks frozen.
 */
fun LiquidGlassView.applyLiquidGlass(pressable: Boolean = false) {
    val isLight = context.isLiquidLightTheme()
    material = GlassMaterial.REGULAR
    // Frosted, not clear: content scrolling under the bars should read as soft colour, never as
    // legible rows. Strong tint plus a wide blur (radius = base + blurAmount * 32 px).
    glassTint = if (isLight) 0xEBF7FAFD.toInt() else 0xEB001123.toInt()
    blurAmount = 0.75f
    dispersionStrength = 0.08f
    enableAdaptiveTint = false
    enableSensorHighlight = false
    enablePressEffect = pressable
    collectFrameStats = false
    enableDynamicBackground = true
    // Below Android 13 the library blurs on the CPU with a native library it ships for ARM only.
    // A device running the app as x86/x86_64 (Intel Chromebooks, emulators) doesn't have it, and
    // the first draw crashes; keep tint and highlight, drop the native-backed effects instead.
    if (effectiveApiLevel < 33 && !isNativeGlassBlurAvailable) {
        enableBackdropBlur = false
        enableChromaticAberration = false
        enableChromaticDispersion = false
    }
}

/** Loads the CPU-blur native library (needed below Android 13 only) so the first live glass draw does not. */
fun warmUpNativeGlassBlur() {
    if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) isNativeGlassBlurAvailable
}

private val isNativeGlassBlurAvailable: Boolean by lazy {
    try {
        System.loadLibrary("nativegauss")
        true
    } catch (_: UnsatisfiedLinkError) {
        false
    }
}
