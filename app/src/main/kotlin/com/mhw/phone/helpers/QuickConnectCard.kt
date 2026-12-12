package com.mhw.phone.helpers

import android.content.res.ColorStateList
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.ImageView
import androidx.appcompat.content.res.AppCompatResources
import com.goodwy.commons.activities.BaseSimpleActivity
import com.goodwy.commons.extensions.applyColorFilter
import com.goodwy.commons.extensions.beGone
import com.goodwy.commons.extensions.beVisible
import com.goodwy.commons.extensions.beVisibleIf
import com.goodwy.commons.extensions.getContrastColor
import com.goodwy.commons.extensions.getProperPrimaryColor
import com.goodwy.commons.extensions.getProperTextColor
import com.goodwy.commons.extensions.isRTLLayout
import com.goodwy.commons.extensions.launchSendSMSIntent
import com.goodwy.commons.extensions.setupViewBackground
import com.goodwy.commons.extensions.slideLeft
import com.goodwy.commons.extensions.slideLeftReturn
import com.goodwy.commons.extensions.slideRight
import com.goodwy.commons.extensions.slideRightReturn
import com.mhw.phone.R
import com.mhw.phone.databinding.DialpadQuickConnectBinding
import com.mhw.phone.extensions.config
import com.mhw.phone.extensions.getAvailableSIMCardLabels
import com.mhw.phone.extensions.launchSendWhatsAppIntent
import com.mhw.phone.extensions.numberSim
import com.mhw.phone.extensions.setWidth
import com.mhw.phone.extensions.showSwipeActionsOnlyWhileSwiping
import com.mhw.phone.models.SIMAccount
import me.thanel.swipeactionview.SwipeActionView
import me.thanel.swipeactionview.SwipeDirection
import me.thanel.swipeactionview.SwipeGestureListener

/** Swipe actions the card can do with a bare number; the others (delete, block) need a saved contact or call. */
internal fun quickConnectSupports(action: Int) = action == SWIPE_ACTION_CALL || action == SWIPE_ACTION_MESSAGE ||
    whatsAppSwipeSim(action) != null

/**
 * The dialpad's typed number shown like a Recents row when no contact matches it. With two SIMs and a calling swipe
 * it has the same SIM picker: a tap picks the SIM for this call, and the swipe calls with it (in its colour).
 * Without a calling swipe a single call button takes the picker's place. A tap on the card calls when swipe actions
 * are off and otherwise opens "add to contact". [call] takes the SIM index (0 or 1), or -1 for the usual SIM choice;
 * [addContact] saves the number.
 */
class QuickConnectCard(
    private val activity: BaseSimpleActivity,
    private val binding: DialpadQuickConnectBinding,
    private val call: (simIndex: Int) -> Unit,
    private val addContact: () -> Unit
) {
    private var number = ""
    private var styled = false
    private var sims: List<SIMAccount> = emptyList()
    private var selectedSim: SIMAccount? = null
    private var pickedSim: SIMAccount? = null // chosen on the card; kept while it stays visible, never saved
    private var textColor = 0

    init {
        binding.quickConnectSwipe.setOnClickListener { if (activity.config.useSwipeToAction) addContact() else call(-1) }
        binding.quickConnectCall.setOnClickListener { call(-1) }
        binding.quickConnectSwipe.swipeGestureListener = object : SwipeGestureListener {
            override fun onSwipedLeft(swipeActionView: SwipeActionView): Boolean {
                perform(swipeAction(right = false))
                binding.quickConnectLeftIcon.slideLeftReturn(binding.quickConnectLeftHolder)
                return true
            }

            override fun onSwipedRight(swipeActionView: SwipeActionView): Boolean {
                perform(swipeAction(right = true))
                binding.quickConnectRightIcon.slideRightReturn(binding.quickConnectRightHolder)
                return true
            }

            override fun onSwipedActivated(swipedRight: Boolean) {
                if (swipedRight) binding.quickConnectRightIcon.slideRight(binding.quickConnectRightHolder)
                else binding.quickConnectLeftIcon.slideLeft()
            }

            override fun onSwipedDeactivated(swipedRight: Boolean) {
                if (swipedRight) binding.quickConnectRightIcon.slideRightReturn(binding.quickConnectRightHolder)
                else binding.quickConnectLeftIcon.slideLeftReturn(binding.quickConnectLeftHolder)
            }
        }
    }

    /** The theme, SIMs or swipe settings may have changed (back from Settings): style again on the next show. */
    fun restyle() {
        styled = false
    }

    fun hide() {
        pickedSim = null
        binding.root.beGone()
    }

    /**
     * Shows [displayNumber] (the dialpad text as typed) with [location] or "Not in contacts" under it; the actions use
     * [number], the same text without formatting.
     */
    fun show(displayNumber: String, number: String, location: String) {
        this.number = number
        if (!styled) style()
        binding.quickConnectNumber.text = displayNumber
        binding.quickConnectDetail.text = location.ifEmpty { activity.getString(R.string.not_in_contacts) }
        val swipeCalls = activity.config.useSwipeToAction &&
            (swipeAction(right = false) == SWIPE_ACTION_CALL || swipeAction(right = true) == SWIPE_ACTION_CALL)
        val showSimPicker = swipeCalls && sims.size > 1
        binding.quickConnectSimPicker.root.beVisibleIf(showSimPicker)
        binding.quickConnectCall.beVisibleIf(!swipeCalls)
        selectedSim = if (sims.size > 1) pickedSim ?: activity.numberSim(number, sims) else null
        if (showSimPicker) bindSimPicker()
        tintSwipes()
        binding.root.beVisible()
    }

    private fun style() {
        styled = true
        val config = activity.config
        textColor = activity.getProperTextColor()
        sims = activity.getAvailableSIMCardLabels().sortedBy { it.id }
        binding.apply {
            root.setupViewBackground(activity)
            quickConnectNumber.setTextColor(textColor)
            quickConnectDetail.setTextColor(textColor)
            // The unknown-caller placeholder, in the theme colour as in Recents
            val avatar = AppCompatResources.getDrawable(activity, R.drawable.placeholder_contact)?.mutate()
            (avatar as? LayerDrawable)?.findDrawableByLayerId(R.id.placeholder_contact_background)?.mutate()
                ?.applyColorFilter(activity.getProperPrimaryColor())
            quickConnectImage.setImageDrawable(avatar)
            quickConnectCall.backgroundTintList = ColorStateList.valueOf(config.simIconsColors[1])
            quickConnectCall.applyColorFilter(config.simIconsColors[1].getContrastColor())
            setupSwipe(swipeAction(right = true), quickConnectRightIcon, SwipeDirection.Right)
            setupSwipe(swipeAction(right = false), quickConnectLeftIcon, SwipeDirection.Left)
            quickConnectSwipe.showSwipeActionsOnlyWhileSwiping(quickConnectFrame, quickConnectLeftHolder, quickConnectRightHolder)
            val maxSwipeWidth = activity.resources.displayMetrics.widthPixels / config.swipeToActionWidth
            if (activity.resources.getDimension(com.goodwy.commons.R.dimen.swipe_width) > maxSwipeWidth) {
                quickConnectRightHolder.setWidth(maxSwipeWidth)
                quickConnectLeftHolder.setWidth(maxSwipeWidth)
            }
            quickConnectSwipe.useHapticFeedback = config.swipeVibration
        }
    }

    private fun bindSimPicker(): Unit = binding.quickConnectSimPicker.bindSims(sims, selectedSim, textColor) { sim ->
        pickedSim = sim
        selectedSim = sim
        bindSimPicker()
        tintSwipes()
    }

    private fun setupSwipe(action: Int, icon: ImageView, direction: SwipeDirection) {
        val enabled = activity.config.useSwipeToAction && quickConnectSupports(action)
        binding.quickConnectSwipe.setDirectionEnabled(direction, enabled)
        if (!enabled) return
        val whatsAppSim = whatsAppSwipeSim(action)
        icon.setImageResource(
            when {
                action == SWIPE_ACTION_MESSAGE -> R.drawable.ic_messages
                whatsAppSim != null -> whatsAppSwipeIcon(whatsAppSim, sims.size > 1)
                else -> R.drawable.ic_phone_vector
            }
        )
        icon.setColorFilter(activity.getProperPrimaryColor().getContrastColor())
    }

    // Calls show the SIM they will use, as on the Recents rows; per show, as the selected SIM can change
    private fun tintSwipes() {
        val right = swipeColor(swipeAction(right = true))
        val left = swipeColor(swipeAction(right = false))
        binding.quickConnectRightHolder.backgroundTintList = ColorStateList.valueOf(right)
        binding.quickConnectLeftHolder.backgroundTintList = ColorStateList.valueOf(left)
        if (activity.config.swipeRipple) {
            binding.quickConnectSwipe.setRippleColor(SwipeDirection.Right, right)
            binding.quickConnectSwipe.setRippleColor(SwipeDirection.Left, left)
        }
    }

    private fun swipeColor(action: Int): Int = when {
        action == SWIPE_ACTION_MESSAGE -> activity.getColor(R.color.ic_messages)
        whatsAppSwipeSim(action) != null -> activity.getColor(R.color.whatsapp_green)
        else -> selectedSim?.color ?: activity.config.simIconsColors[1]
    }

    // Swipe settings are stored for left-to-right layouts: mirrored in RTL, as on the contact rows
    private fun swipeAction(right: Boolean) = activity.config.run {
        if (right != activity.isRTLLayout) swipeRightAction else swipeLeftAction
    }

    private fun perform(action: Int) {
        val whatsAppSim = whatsAppSwipeSim(action)
        when {
            action == SWIPE_ACTION_MESSAGE -> activity.launchSendSMSIntent(number)
            whatsAppSim != null -> activity.launchSendWhatsAppIntent(number, whatsAppSim)
            action == SWIPE_ACTION_CALL -> call(sims.indexOfFirst { it.handle == selectedSim?.handle })
        }
    }
}
