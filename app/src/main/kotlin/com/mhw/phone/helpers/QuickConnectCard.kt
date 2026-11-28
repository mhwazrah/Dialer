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
import com.mhw.phone.extensions.launchSendWhatsAppIntent
import com.mhw.phone.extensions.showSwipeActionsOnlyWhileSwiping
import me.thanel.swipeactionview.SwipeActionView
import me.thanel.swipeactionview.SwipeDirection
import me.thanel.swipeactionview.SwipeGestureListener

/** Swipe actions the card can do with a bare number; the others (delete, block) need a saved contact or call. */
internal fun quickConnectSupports(action: Int) = action == SWIPE_ACTION_CALL || action == SWIPE_ACTION_MESSAGE ||
    action == SWIPE_ACTION_WHATSAPP

/**
 * The dialpad's typed number shown like a contact row when no contact matches it. As on the contact rows, a tap calls
 * when swipe actions are off and otherwise opens "add to contact"; the SIM buttons call on that SIM and the swipes
 * follow the contact-row settings. [call] takes the SIM index (0 or 1), or -1 for the usual SIM choice; [addContact]
 * saves the number.
 */
class QuickConnectCard(
    private val activity: BaseSimpleActivity,
    private val binding: DialpadQuickConnectBinding,
    private val call: (simIndex: Int) -> Unit,
    private val addContact: () -> Unit
) {
    private var number = ""
    private var styled = false

    init {
        binding.quickConnectSwipe.setOnClickListener { if (activity.config.useSwipeToAction) addContact() else call(-1) }
        binding.quickConnectSimOne.setOnClickListener { call(0) }
        binding.quickConnectSimTwo.setOnClickListener { call(1) }
        binding.quickConnectSwipe.swipeGestureListener = object : SwipeGestureListener {
            override fun onSwipedLeft(swipeActionView: SwipeActionView): Boolean {
                perform(leftAction())
                binding.quickConnectLeftIcon.slideLeftReturn(binding.quickConnectLeftHolder)
                return true
            }

            override fun onSwipedRight(swipeActionView: SwipeActionView): Boolean {
                perform(rightAction())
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

    /** The theme, SIM colours or swipe settings may have changed (back from Settings): style again on the next show. */
    fun restyle() {
        styled = false
    }

    fun hide() = binding.root.beGone()

    /**
     * Shows [displayNumber] (the dialpad text as typed) with [location] or "Not in contacts" under it; the actions use
     * [number], the same text without formatting.
     */
    fun show(displayNumber: String, number: String, location: String, multipleSims: Boolean) {
        this.number = number
        if (!styled) style()
        binding.quickConnectNumber.text = displayNumber
        binding.quickConnectDetail.text = location.ifEmpty { activity.getString(R.string.not_in_contacts) }
        // One SIM: a single plain call button; two: one per SIM in its colour
        binding.quickConnectSimOne.setImageResource(if (multipleSims) R.drawable.ic_phone_one_vector else R.drawable.ic_phone_vector)
        binding.quickConnectSimTwo.beVisibleIf(multipleSims)
        binding.root.beVisible()
    }

    private fun style() {
        styled = true
        val config = activity.config
        val textColor = activity.getProperTextColor()
        binding.apply {
            root.setupViewBackground(activity)
            quickConnectNumber.setTextColor(textColor)
            quickConnectDetail.setTextColor(textColor)
            // The unknown-caller placeholder, in the theme colour as in Recents
            val avatar = AppCompatResources.getDrawable(activity, R.drawable.placeholder_contact)?.mutate()
            (avatar as? LayerDrawable)?.findDrawableByLayerId(R.id.placeholder_contact_background)?.mutate()
                ?.applyColorFilter(activity.getProperPrimaryColor())
            quickConnectImage.setImageDrawable(avatar)
            simButton(quickConnectSimOne, config.simIconsColors[1])
            simButton(quickConnectSimTwo, config.simIconsColors[2])
            setupSwipe(rightAction(), quickConnectRightHolder, quickConnectRightIcon, SwipeDirection.Right)
            setupSwipe(leftAction(), quickConnectLeftHolder, quickConnectLeftIcon, SwipeDirection.Left)
            quickConnectSwipe.showSwipeActionsOnlyWhileSwiping(quickConnectFrame, quickConnectLeftHolder, quickConnectRightHolder)
            quickConnectSwipe.useHapticFeedback = config.swipeVibration
        }
    }

    private fun simButton(button: ImageView, color: Int) {
        button.backgroundTintList = ColorStateList.valueOf(color)
        button.applyColorFilter(color.getContrastColor())
    }

    private fun setupSwipe(action: Int, holder: View, icon: ImageView, direction: SwipeDirection) {
        val enabled = activity.config.useSwipeToAction && quickConnectSupports(action)
        binding.quickConnectSwipe.setDirectionEnabled(direction, enabled)
        if (!enabled) return
        icon.setImageResource(
            when (action) {
                SWIPE_ACTION_MESSAGE -> R.drawable.ic_messages
                SWIPE_ACTION_WHATSAPP -> R.drawable.ic_whatsapp_mono_vector
                else -> R.drawable.ic_phone_vector
            }
        )
        icon.setColorFilter(activity.getProperPrimaryColor().getContrastColor())
        val color = when (action) {
            SWIPE_ACTION_MESSAGE -> activity.getColor(R.color.ic_messages)
            SWIPE_ACTION_WHATSAPP -> activity.getColor(R.color.whatsapp_green)
            else -> activity.config.simIconsColors[1]
        }
        holder.backgroundTintList = ColorStateList.valueOf(color)
    }

    // Swipe settings are stored for left-to-right layouts: mirrored in RTL, as on the contact rows
    private fun leftAction() = activity.config.run { if (activity.isRTLLayout) swipeRightAction else swipeLeftAction }

    private fun rightAction() = activity.config.run { if (activity.isRTLLayout) swipeLeftAction else swipeRightAction }

    private fun perform(action: Int) {
        when (action) {
            SWIPE_ACTION_MESSAGE -> activity.launchSendSMSIntent(number)
            SWIPE_ACTION_WHATSAPP -> activity.launchSendWhatsAppIntent(number)
            SWIPE_ACTION_CALL -> call(-1)
        }
    }
}
