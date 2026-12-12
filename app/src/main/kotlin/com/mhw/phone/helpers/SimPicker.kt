package com.mhw.phone.helpers

import android.graphics.Color
import com.goodwy.commons.extensions.adjustAlpha
import com.goodwy.commons.extensions.getContrastColor
import com.goodwy.commons.extensions.performHapticFeedback
import com.mhw.phone.databinding.ViewSimPickerBinding
import com.mhw.phone.models.SIMAccount

/**
 * Shows the first two [sims] with [selected] in its colour and the other dimmed, as on the Recents rows. A tap on the
 * unselected SIM calls [onPick]; it never calls the number.
 */
fun ViewSimPickerBinding.bindSims(sims: List<SIMAccount>, selected: SIMAccount?, textColor: Int, onPick: (SIMAccount) -> Unit) {
    val buttons = listOf(
        Triple(simPicker1Button, simPicker1Icon, simPicker1Id),
        Triple(simPicker2Button, simPicker2Icon, simPicker2Id),
    )
    buttons.forEachIndexed { index, (button, icon, id) ->
        val sim = sims[index]
        val isSelected = sim.handle == selected?.handle
        icon.background.mutate().setTint(if (isSelected) sim.color else textColor)
        icon.background.alpha = if (isSelected) 255 else 70
        icon.setColorFilter(if (isSelected) Color.WHITE else textColor.adjustAlpha(0.6f))
        id.setTextColor(if (isSelected) sim.color else textColor.adjustAlpha(0.6f).getContrastColor())
        button.isSelected = isSelected
        button.contentDescription = sim.label
        button.setOnClickListener {
            if (isSelected) return@setOnClickListener
            button.performHapticFeedback()
            onPick(sim)
        }
    }
}
