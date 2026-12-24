package com.mhw.phone.views

import android.content.Context
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.appcompat.content.res.AppCompatResources
import com.mhw.phone.R
import com.mhw.phone.extensions.isLiquidLightTheme

/**
 * Static frosted glass as a full One UI squircle, behind 1:1 buttons (the dialpad FAB, the call screen's buttons).
 * Not a [GlassPanel]: the glass library clips its drawing to its own round shape. Opaque, never see-through.
 */
class SquircleGlass @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : FrameLayout(context, attrs) {
    init {
        background = AppCompatResources.getDrawable(
            context,
            if (context.isLiquidLightTheme()) R.drawable.bg_glass_panel_squircle_light else R.drawable.bg_glass_panel_squircle_dark,
        )
    }
}
