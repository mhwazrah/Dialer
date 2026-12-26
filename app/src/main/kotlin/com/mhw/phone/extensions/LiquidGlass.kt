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
import android.graphics.Path
import android.graphics.RectF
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
 * Swipe rows show their actions (call / delete) behind the row content. With a translucent glass row those would
 * always show through, so they only draw while the row is actually swiped. Safe to call on every bind: the listener
 * is installed once per view.
 *
 * One UI style: no coloured strip. Each action is a squircle icon button (its icon view's own squircle background)
 * in the action's colour, which the adapter sets as the holder's backgroundTint on every bind. The button grows with
 * the gap the row uncovers and never reaches under the translucent card.
 */
fun View.showSwipeActionsOnlyWhileSwiping(content: View, vararg actions: View) {
    if (getTag(R.id.glass_swipe_listener) != null) return
    // INVISIBLE, not GONE: the swipe view measures its action views for the swipe distance.
    // SwipeActionView has no callback for a swipe that starts and returns without activating, so the
    // row is polled. The check reads the views' real visibility (cheap field reads): the adapter may
    // show the action views again when it rebinds a recycled row, so a remembered state would go stale.
    val gapPadding = resources.displayMetrics.density * SWIPE_BUTTON_GAP_DP
    // The holder keeps its backgroundTintList (the action colour) but paints nothing itself
    actions.forEach { it.background = null }
    val listener = ViewTreeObserver.OnPreDrawListener {
        val shift = content.translationX
        actions.forEach { action ->
            val coverStart = content.left + shift - action.left
            val coverEnd = content.right + shift - action.left
            val hidden = shift == 0f || (shift > 0f && coverStart <= 0f) || (shift < 0f && coverEnd >= action.width)
            if (!hidden) (action as? ViewGroup)?.children?.forEach { button ->
                val tint = action.backgroundTintList
                if (button.backgroundTintList != tint) button.backgroundTintList = tint
                // Grow from the row's edge (where the card's edge rests) into the uncovered gap, so it shows, small, as
                // soon as the swipe passes the gap; at full size it sits in its own place (it may slide on activation)
                val edge = if (shift > 0f) 0f else action.width.toFloat()
                val far = if (shift > 0f) button.right + button.translationX else button.left + button.translationX
                val room = if (shift > 0f) coverStart - gapPadding else edge - coverEnd - gapPadding
                val scale = (room / abs(far - edge)).coerceIn(0f, 1f)
                button.pivotX = edge - button.left - button.translationX
                button.pivotY = button.height / 2f
                button.scaleX = scale
                button.scaleY = scale
                // No fade: the size alone shows the swipe's progress (resets the alpha a recycled row kept)
                button.alpha = 1f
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

// Space kept between a swipe button and the card it sits beside
/** Long-press highlight and press ripple clipped to the glass card's squircle (the library's setupViewBackground is a rectangle) */
fun View.setupGlassCardBackground() = setBackgroundResource(R.drawable.selector_glass_card)

private const val SWIPE_BUTTON_GAP_DP = 6f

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
