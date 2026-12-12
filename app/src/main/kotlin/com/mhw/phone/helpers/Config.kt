package com.mhw.phone.helpers

import android.content.Context
import com.mhw.phone.BuildConfig
import android.net.Uri
import android.graphics.Typeface
import android.media.RingtoneManager
import android.telecom.PhoneAccountHandle
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.goodwy.commons.extensions.getDefaultAlarmSound
import com.google.gson.reflect.TypeToken
import com.goodwy.commons.helpers.BaseConfig
import com.mhw.phone.extensions.getPhoneAccountHandleModel
import com.mhw.phone.extensions.putPhoneAccountHandle
import com.mhw.phone.models.RecentCall
import com.mhw.phone.models.SpeedDial
import androidx.core.content.edit
import com.goodwy.commons.helpers.ON_CONTACT_CLICK
import java.util.Locale

class Config private constructor(context: Context) : BaseConfig(context) {
    companion object {
        @Volatile
        private var instance: Config? = null

        // Created on first access, never in App.onCreate: direct-boot-aware components run before the user unlocks.
        fun getInstance(context: Context): Config =
            instance ?: synchronized(this) { instance ?: Config(context.applicationContext).also { instance = it } }

        /** Tests get a new Application (and prefs) each time; the cached instance would keep the previous one's. */
        @androidx.annotation.VisibleForTesting
        internal fun resetForTests() {
            instance = null
        }
    }

    // Read per call: the SIM / network country changes while the process lives.
    fun regionHint(): String {
        val telephonyManager = context.getSystemService(TelephonyManager::class.java)
        return listOf(
            telephonyManager?.simCountryIso,
            telephonyManager?.networkCountryIso,
            Locale.getDefault().country
        )
            .firstOrNull { !it.isNullOrBlank() }
            ?.uppercase(Locale.US)
            .orEmpty()
    }

    fun getSpeedDialValues(): ArrayList<SpeedDial> {
        val speedDialType = object : TypeToken<List<SpeedDial>>() {}.type
        val speedDialValues = gson.fromJson<ArrayList<SpeedDial>>(speedDial, speedDialType) ?: ArrayList(1)

        for (i in 1..9) {
            val speedDial = SpeedDial(i, "", "")
            if (speedDialValues.firstOrNull { it.id == i } == null) {
                speedDialValues.add(speedDial)
            }
        }

        return speedDialValues
    }

    fun saveCustomSIM(number: String, handle: PhoneAccountHandle) {
        prefs.edit {
            putPhoneAccountHandle(
                key = getKeyForCustomSIM(number),
                parcelable = handle
            )
        }
    }

    fun getCustomSIM(number: String): PhoneAccountHandle? {
        migrateLegacyCustomSIMKeys()
        return prefs.getPhoneAccountHandleModel(getKeyForCustomSIM(number), null)?.toPhoneAccountHandle()
    }

    // Old unstable keys (remember_sim_<raw number>) are rewritten to the normalized key once, then the flag stops further scans.
    @Synchronized
    private fun migrateLegacyCustomSIMKeys() {
        if (prefs.getBoolean(LEGACY_SIM_KEYS_MIGRATED, false)) return
        val legacyKeys = prefs.all.keys.filter { it.startsWith(REMEMBER_SIM_PREFIX) }
        prefs.edit {
            legacyKeys.forEach { legacyKey ->
                // A value that can't be read is left untouched rather than lost.
                val handle = prefs.getPhoneAccountHandleModel(legacyKey, null)?.toPhoneAccountHandle() ?: return@forEach
                val newKey = getKeyForCustomSIM(legacyKey.removePrefix(REMEMBER_SIM_PREFIX))
                if (newKey != legacyKey) remove(legacyKey)
                putPhoneAccountHandle(newKey, handle)
            }
            putBoolean(LEGACY_SIM_KEYS_MIGRATED, true)
        }
    }

    fun removeCustomSIM(number: String) {
        prefs.edit { remove(getKeyForCustomSIM(number)) }
    }

    private fun getKeyForCustomSIM(number: String): String {
        return REMEMBER_SIM_PREFIX + normalizeCustomSIMNumber(number)
    }

    private fun normalizeCustomSIMNumber(number: String): String {
        val decoded = Uri.decode(number).removePrefix("tel:")
        val formatted = PhoneNumberUtils.formatNumberToE164(decoded, regionHint())
        return formatted ?: PhoneNumberUtils.normalizeNumber(decoded)
    }

    var appTheme: Int
        get() = prefs.getInt(APP_THEME, APP_THEME_SYSTEM)
        set(appTheme) = prefs.edit { putInt(APP_THEME, appTheme) }

    var showTabs: Int
        get() = prefs.getInt(SHOW_TABS, ALL_TABS_MASK)
        set(showTabs) = prefs.edit { putInt(SHOW_TABS, showTabs) }

    var groupSubsequentCalls: Boolean
        get() = prefs.getBoolean(GROUP_SUBSEQUENT_CALLS, true)
        set(groupSubsequentCalls) = prefs.edit { putBoolean(GROUP_SUBSEQUENT_CALLS, groupSubsequentCalls) }

    var openDialPadAtLaunch: Boolean
        get() = prefs.getBoolean(OPEN_DIAL_PAD_AT_LAUNCH, false)
        set(openDialPad) = prefs.edit { putBoolean(OPEN_DIAL_PAD_AT_LAUNCH, openDialPad) }

    var disableProximitySensor: Boolean
        get() = prefs.getBoolean(DISABLE_PROXIMITY_SENSOR, false)
        set(disableProximitySensor) = prefs.edit { putBoolean(DISABLE_PROXIMITY_SENSOR, disableProximitySensor) }

    var flipToSilence: Boolean
        get() = prefs.getBoolean(FLIP_TO_SILENCE, false)
        set(flipToSilence) = prefs.edit { putBoolean(FLIP_TO_SILENCE, flipToSilence) }

    var announceCallerName: Boolean
        get() = prefs.getBoolean(ANNOUNCE_CALLER_NAME, false)
        set(announceCallerName) = prefs.edit { putBoolean(ANNOUNCE_CALLER_NAME, announceCallerName) }

    var blockedCallsLog: String
        get() = prefs.getString(BLOCKED_CALLS_LOG, "")!!
        set(blockedCallsLog) = prefs.edit { putString(BLOCKED_CALLS_LOG, blockedCallsLog) }

    var announceOnlyWithHeadset: Boolean
        get() = prefs.getBoolean(ANNOUNCE_ONLY_WITH_HEADSET, false)
        set(announceOnlyWithHeadset) = prefs.edit { putBoolean(ANNOUNCE_ONLY_WITH_HEADSET, announceOnlyWithHeadset) }

    var disableSwipeToAnswer: Boolean
        get() = prefs.getBoolean(DISABLE_SWIPE_TO_ANSWER, true)
        set(disableSwipeToAnswer) = prefs.edit { putBoolean(DISABLE_SWIPE_TO_ANSWER, disableSwipeToAnswer) }

    var wasOverlaySnackbarConfirmed: Boolean
        get() = prefs.getBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, false)
        set(wasOverlaySnackbarConfirmed) = prefs.edit { putBoolean(WAS_OVERLAY_SNACKBAR_CONFIRMED, wasOverlaySnackbarConfirmed) }

    var dialpadVibration: Boolean
        get() = prefs.getBoolean(DIALPAD_VIBRATION, true)
        set(dialpadVibration) = prefs.edit { putBoolean(DIALPAD_VIBRATION, dialpadVibration) }

    var hideDialpadNumbers: Boolean
        get() = prefs.getBoolean(HIDE_DIALPAD_NUMBERS, false)
        set(hideDialpadNumbers) = prefs.edit { putBoolean(HIDE_DIALPAD_NUMBERS, hideDialpadNumbers) }

    var dialpadSecondaryLanguage: String
        get() = prefs.getString(DIALPAD_SECONDARY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_NONE
        set(dialpadSecondaryLanguage) = prefs.edit { putString(DIALPAD_SECONDARY_LANGUAGE, dialpadSecondaryLanguage) }

    var dialpadBeeps: Boolean
        get() = prefs.getBoolean(DIALPAD_BEEPS, false)
        set(dialpadBeeps) = prefs.edit { putBoolean(DIALPAD_BEEPS, dialpadBeeps) }

    //Goodwy
    var showIncomingCallsFullScreen: Boolean
        get() = prefs.getBoolean(SHOW_INCOMING_CALLS_FULL_SCREEN, true)
        set(showIncomingCallsFullScreen) = prefs.edit { putBoolean(SHOW_INCOMING_CALLS_FULL_SCREEN, showIncomingCallsFullScreen) }

    var transparentCallScreen: Boolean  //not used
        get() = prefs.getBoolean(TRANSPARENT_CALL_SCREEN, false)
        set(transparentCallScreen) = prefs.edit { putBoolean(TRANSPARENT_CALL_SCREEN, transparentCallScreen) }

    var missedCallNotifications: Boolean
        get() = prefs.getBoolean(MISSED_CALL_NOTIFICATIONS, false)
        set(missedCallNotifications) = prefs.edit { putBoolean(MISSED_CALL_NOTIFICATIONS, missedCallNotifications) }

    var hideDialpadLetters: Boolean
        get() = prefs.getBoolean(HIDE_DIALPAD_LETTERS, false)
        set(hideDialpadLetters) = prefs.edit { putBoolean(HIDE_DIALPAD_LETTERS, hideDialpadLetters) }

    var backgroundCallScreen: Int
        get() = prefs.getInt(BACKGROUND_CALL_SCREEN, BLUR_AVATAR)
        set(backgroundCallScreen) = prefs.edit { putInt(BACKGROUND_CALL_SCREEN, backgroundCallScreen) }

    var dialpadStyle: Int
        get() = prefs.getInt(DIALPAD_STYLE, DIALPAD_ORIGINAL)
        set(dialpadStyle) = prefs.edit { putInt(DIALPAD_STYLE, dialpadStyle) }

    var dialpadSize: Int
        get() = prefs.getInt(DIALPAD_SIZE, 100)
        set(dialpadSize) = prefs.edit { putInt(DIALPAD_SIZE, dialpadSize) }

    var dialpadNumberFontSize: Int
        get() = prefs.getInt(DIALPAD_NUMBER_FONT_SIZE, 100)
        set(value) = prefs.edit { putInt(DIALPAD_NUMBER_FONT_SIZE, value) }

    var dialpadBottomMargin: Int
        get() = prefs.getInt(DIALPAD_BOTTOM_MARGIN, 0)
        set(dialpadBottomMargin) = prefs.edit { putInt(DIALPAD_BOTTOM_MARGIN, dialpadBottomMargin) }

    var callButtonPrimarySize: Int
        get() = prefs.getInt(CALL_BUTTON_PRIMARY_SIZE, 100)
        set(callButtonPrimarySize) = prefs.edit { putInt(CALL_BUTTON_PRIMARY_SIZE, callButtonPrimarySize) }

    var callButtonSecondarySize: Int
        get() = prefs.getInt(CALL_BUTTON_SECONDARY_SIZE, 100)
        set(callButtonSecondarySize) = prefs.edit { putInt(CALL_BUTTON_SECONDARY_SIZE, callButtonSecondarySize) }

    var answerStyle: Int
        get() = prefs.getInt(ANSWER_STYLE, ANSWER_BUTTON)
        set(answerStyle) = prefs.edit { putInt(ANSWER_STYLE, answerStyle) }

    var showCallerDescription: Int
        get() = prefs.getInt(SHOW_CALLER_DESCRIPTION, SHOW_CALLER_COMPANY)
        set(showCallerDescription) = prefs.edit { putInt(SHOW_CALLER_DESCRIPTION, showCallerDescription) }

    var showWarningAnonymousCall: Boolean
        get() = prefs.getBoolean(SHOW_WARNING_ANONYMOUS_CALL, true)
        set(showWarningAnonymousCall) = prefs.edit { putBoolean(SHOW_WARNING_ANONYMOUS_CALL, showWarningAnonymousCall) }

    var callVibration: Boolean
        get() = prefs.getBoolean(CALL_VIBRATION, true)
        set(callVibration) = prefs.edit { putBoolean(CALL_VIBRATION, callVibration) }

    var callStartEndVibration: Boolean
        get() = prefs.getBoolean(CALL_START_END_VIBRATION, true)
        set(callStartEndVibration) = prefs.edit { putBoolean(CALL_START_END_VIBRATION, callStartEndVibration) }

    var toneVolume: Int
        get() = prefs.getInt(TONE_VOLUME, toneVolumeFor(FEEDBACK_MEDIUM)).coerceIn(0, 100) // an imported value may be anything
        set(toneVolume) = prefs.edit { putInt(TONE_VOLUME, toneVolume) }

    var dialpadVibrationStrength: Int
        get() = prefs.getInt(DIALPAD_VIBRATION_STRENGTH, FEEDBACK_MEDIUM).coerceIn(FEEDBACK_LOW, FEEDBACK_HIGH)
        set(value) = prefs.edit { putInt(DIALPAD_VIBRATION_STRENGTH, value) }

    var groupAllCalls: Boolean
        get() = prefs.getBoolean(GROUP_ALL_CALLS, false)
        set(groupAllCalls) = prefs.edit { putBoolean(GROUP_ALL_CALLS, groupAllCalls) }

    var showRecentCallsOnDialpad: Boolean
        get() = prefs.getBoolean(SHOW_RECENT_CALLS_ON_DIALPAD, true)
        set(showRecentCallsOnDialpad) = prefs.edit { putBoolean(SHOW_RECENT_CALLS_ON_DIALPAD, showRecentCallsOnDialpad) }

    var blockCallFromAnotherApp: Boolean
        get() = prefs.getBoolean(BLOCK_CALL_FROM_ANOTHER_APP, false)
        set(blockCallFromAnotherApp) = prefs.edit { putBoolean(BLOCK_CALL_FROM_ANOTHER_APP, blockCallFromAnotherApp) }

    var needUpdateRecents: Boolean
        get() = prefs.getBoolean(NEED_UPDATE_RECENTS, false)
        set(needUpdateRecents) = prefs.edit { putBoolean(NEED_UPDATE_RECENTS, needUpdateRecents) }

    // Own file so rewriting the 200-row blob never rewrites the main prefs. Opened lazily: direct-boot components never touch it.
    private val recentsCachePrefs by lazy {
        context.getSharedPreferences(RECENTS_CACHE_FILE, Context.MODE_PRIVATE).also {
            // The cache used to live in the main prefs.
            prefs.edit { remove(RECENT_CALL).remove(RECENT_CALL_CACHE_VERSION) }
        }
    }

    // The cache is Gson-serialized RecentCall rows: a cache written by another app version may lack fields, so it is ignored.
    var recentCallsCache: String
        get() = if (recentsCachePrefs.getInt(RECENT_CALL_CACHE_VERSION, 0) == BuildConfig.VERSION_CODE) recentsCachePrefs.getString(RECENT_CALL, "")!! else ""
        set(recentCallsCache) = recentsCachePrefs.edit {
            putString(RECENT_CALL, recentCallsCache)
            putInt(RECENT_CALL_CACHE_VERSION, BuildConfig.VERSION_CODE)
        }

    fun saveRecentCallsCache(calls: List<RecentCall>) {
        recentCallsCache = gson.toJson(calls.take(RECENT_CALL_CACHE_SIZE))
    }

    fun parseRecentCallsCache(): ArrayList<RecentCall> {
        val listType = object : TypeToken<List<RecentCall>>() {}.type
        return gson.fromJson<ArrayList<RecentCall>>(recentCallsCache, listType) ?: ArrayList(1)
    }

    var queryLimitRecent: Int
        get() = prefs.getInt(QUERY_LIMIT_RECENT, QUERY_LIMIT_MEDIUM_VALUE)
        set(queryLimitRecent) = prefs.edit { putInt(QUERY_LIMIT_RECENT, queryLimitRecent) }

    var callButtonStyle: Int
        get() = prefs.getInt(CALL_BUTTON_STYLE, IOS16)
        set(callButtonStyle) = prefs.edit { putInt(CALL_BUTTON_STYLE, callButtonStyle) }

    var quickAnswers: ArrayList<String>
        get(): ArrayList<String> {
            val defaultList = arrayListOf(
                ContextCompat.getString(context, com.mhw.phone.R.string.message_call_later),
                ContextCompat.getString(context, com.mhw.phone.R.string.message_on_my_way),
                ContextCompat.getString(context, com.mhw.phone.R.string.message_cant_talk_right_now)
            )
            // Never saved: the defaults. Saved empty: the user removed every reply.
            val saved = prefs.getString(QUICK_ANSWERS, null) ?: return defaultList
            return ArrayList(saved.lines().filter { it.isNotBlank() })
        }
        set(quickAnswers) = prefs.edit { putString(QUICK_ANSWERS, quickAnswers.joinToString(separator = "\n") { it.replace('\n', ' ') }) }

    var callUsingSameSim: Boolean
        get() = prefs.getBoolean(CALL_USING_SAME_SIM, false)
        set(callUsingSameSim) = prefs.edit { putBoolean(CALL_USING_SAME_SIM, callUsingSameSim) }

    var showVoicemailIcon: Boolean
        get() = prefs.getBoolean(SHOW_VOICEMAIL_ICON, false)
        set(showVoicemailIcon) = prefs.edit { putBoolean(SHOW_VOICEMAIL_ICON, showVoicemailIcon) }

    var simDialogStyle: Int
        get() = prefs.getInt(SIM_DIALOG_STYLE, SIM_DIALOG_STYLE_LIST)
        set(simDialogStyle) = prefs.edit { putInt(SIM_DIALOG_STYLE, simDialogStyle) }

    var dialpadSecondaryTypeface: Int
        get() = prefs.getInt(DIALPAD_SECONDARY_TYPEFACE, Typeface.NORMAL)
        set(dialpadSecondaryTypeface) = prefs.edit { putInt(DIALPAD_SECONDARY_TYPEFACE, dialpadSecondaryTypeface) }

    var dialpadHashtagLongClick: Int
        get() = prefs.getInt(DIALPAD_HASHTAG_LONG_CLICK, DIALPAD_LONG_CLICK_WAIT)
        set(dialpadHashtagLongClick) = prefs.edit { putInt(DIALPAD_HASHTAG_LONG_CLICK, dialpadHashtagLongClick) }

    var dialpadClearWhenStartCall: Boolean
        get() = prefs.getBoolean(DIALPAD_CLEAR_WHEN_START_CALL, false)
        set(dialpadClearWhenStartCall) = prefs.edit {
            putBoolean(DIALPAD_CLEAR_WHEN_START_CALL, dialpadClearWhenStartCall)
        }

    var searchContactsInDialpad: Boolean
        get() = prefs.getBoolean(SEARCH_CONTACT_IN_DIALPAD, true)
        set(searchContactsInDialpad) = prefs.edit {
            putBoolean(SEARCH_CONTACT_IN_DIALPAD, searchContactsInDialpad)
        }

    var callerNotes: String
        get() = prefs.getString(CALLER_NOTES, "")!!
        set(callerNotes) = prefs.edit { putString(CALLER_NOTES, callerNotes) }

    // Last caller-notes text that failed to parse, kept so a format problem never silently erases the notes.
    var callerNotesBackup: String
        get() = prefs.getString(CALLER_NOTES_BACKUP, "")!!
        set(backup) = prefs.edit { putString(CALLER_NOTES_BACKUP, backup) }

    var backPressedEndCall: Boolean
        get() = prefs.getBoolean(BACK_PRESSED_END_CALL, false)
        set(backPressedEndCall) = prefs.edit { putBoolean(BACK_PRESSED_END_CALL, backPressedEndCall) }

    var callBlockButton: Boolean
        get() = prefs.getBoolean(CALL_BLOCK_BUTTON, false)
        set(callBlockButton) = prefs.edit { putBoolean(CALL_BLOCK_BUTTON, callBlockButton) }

    var keepCallsInPopUp: Boolean
        get() = prefs.getBoolean(KEEP_CALLS_IN_POPUP, false)
        set(keepCallsInPopUp) = prefs.edit { putBoolean(KEEP_CALLS_IN_POPUP, keepCallsInPopUp) }

    var turnOnSpeakerInPopup: Boolean
        get() = prefs.getBoolean(TURN_ON_SPEAKER_IN_POPUP, false)
        set(turnOnSpeakerInPopup) = prefs.edit { putBoolean(TURN_ON_SPEAKER_IN_POPUP, turnOnSpeakerInPopup) }

    var initCallBlockingSetup: Boolean
        get() = prefs.getBoolean(INIT_CALL_BLOCKING_SETUP, true)
        set(initCallBlockingSetup) = prefs.edit { putBoolean(INIT_CALL_BLOCKING_SETUP, initCallBlockingSetup) }

    var recentOutgoingNumbers: MutableSet<String>
        get() = HashSet(prefs.getStringSet(RECENT_OUTGOING_NUMBERS, hashSetOf("."))!!)
        set(recentOutgoingNumbers) = prefs.edit {
            remove(RECENT_OUTGOING_NUMBERS).putStringSet(RECENT_OUTGOING_NUMBERS, recentOutgoingNumbers)
        }

    var onRecentClick: Int
        get() = prefs.getInt(ON_RECENT_CLICK, SWIPE_ACTION_CALL)
        set(onRecentClick) = prefs.edit { putInt(ON_RECENT_CLICK, onRecentClick) }

    var onContactClick: Int
        get() = prefs.getInt(ON_CONTACT_CLICK, SWIPE_ACTION_CALL)
        set(onContactClick) = prefs.edit { putInt(ON_CONTACT_CLICK, onContactClick) }

    var onFavoriteClick: Int
        get() = prefs.getInt(ON_FAVORITE_CLICK, SWIPE_ACTION_CALL)
        set(onContactClick) = prefs.edit { putInt(ON_FAVORITE_CLICK, onContactClick) }

    var filterRecentCalls: Int
        get() = prefs.getInt(FILTER_RECENT_CALLS, FILTER_RECENT_CALLS_ALL) //Calls.MISSED_TYPE
        set(filterRecentCalls) = prefs.edit { putInt(FILTER_RECENT_CALLS, filterRecentCalls) }

    //Timer
    var timerMaxReminderSecs: Int
        get() = prefs.getInt(TIMER_MAX_REMINDER_SECS, DEFAULT_MAX_TIMER_REMINDER_SECS)
        set(timerMaxReminderSecs) = prefs.edit {
            putInt(TIMER_MAX_REMINDER_SECS, timerMaxReminderSecs)
        }

    //Swipe
    var swipeRightAction: Int
        get() = prefs.getInt(SWIPE_RIGHT_ACTION, SWIPE_ACTION_CALL)
        set(swipeRightAction) = prefs.edit { putInt(SWIPE_RIGHT_ACTION, swipeRightAction) }

    var swipeLeftAction: Int
        get() = prefs.getInt(SWIPE_LEFT_ACTION, SWIPE_ACTION_MESSAGE)
        set(swipeLeftAction) = prefs.edit { putInt(SWIPE_LEFT_ACTION, swipeLeftAction) }

    var swipeVibration: Boolean
        get() = prefs.getBoolean(SWIPE_VIBRATION, true)
        set(swipeVibration) = prefs.edit { putBoolean(SWIPE_VIBRATION, swipeVibration) }

    var swipeRipple: Boolean
        get() = prefs.getBoolean(SWIPE_RIPPLE, false)
        set(swipeRipple) = prefs.edit { putBoolean(SWIPE_RIPPLE, swipeRipple) }

    var whatsAppAppSim1: String
        get() = prefs.getString(WHATSAPP_APP_SIM_1, "")!!
        set(whatsAppAppSim1) = prefs.edit { putString(WHATSAPP_APP_SIM_1, whatsAppAppSim1) }

    var whatsAppAppSim2: String
        get() = prefs.getString(WHATSAPP_APP_SIM_2, "")!!
        set(whatsAppAppSim2) = prefs.edit { putString(WHATSAPP_APP_SIM_2, whatsAppAppSim2) }

    var contactsFavoritesExpanded: Boolean
        get() = prefs.getBoolean(CONTACTS_FAVORITES_EXPANDED, true)
        set(expanded) = prefs.edit { putBoolean(CONTACTS_FAVORITES_EXPANDED, expanded) }
}

