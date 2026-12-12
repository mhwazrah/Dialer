package com.mhw.phone.helpers

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.net.toUri

/** Opened when no app is chosen for the SIM (or the chosen one is gone): WhatsApp first, then WhatsApp Business. */
internal val DEFAULT_WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")

/** The SIM (0 or 1) a WhatsApp swipe action opens the chat with, or null for any other action. */
internal fun whatsAppSwipeSim(action: Int): Int? = when (action) {
    SWIPE_ACTION_WHATSAPP -> 0
    SWIPE_ACTION_WHATSAPP_SIM_2 -> 1
    else -> null
}

/** Swipe icon of a WhatsApp action: badged with its SIM when two SIMs can tell them apart. */
internal fun whatsAppSwipeIcon(sim: Int, multipleSims: Boolean) = when {
    !multipleSims -> com.mhw.phone.R.drawable.ic_whatsapp_mono_vector
    sim == 1 -> com.mhw.phone.R.drawable.ic_whatsapp_sim_2
    else -> com.mhw.phone.R.drawable.ic_whatsapp_sim_1
}

/**
 * Package to open a WhatsApp chat in, for the app [chosen] in Settings (a package, [WHATSAPP_APP_ASK] or "" for the
 * automatic choice). Null means no package: Android picks the app or asks, which is also how a second copy in a
 * hidden profile (Samsung Dual Messenger) can be reached.
 */
internal fun whatsAppPackage(chosen: String, isInstalled: (String) -> Boolean): String? = when {
    chosen == WHATSAPP_APP_ASK -> null
    chosen.isNotEmpty() && isInstalled(chosen) -> chosen
    else -> DEFAULT_WHATSAPP_PACKAGES.firstOrNull(isInstalled)
}

/** Installed apps that open WhatsApp chats (WhatsApp, Business and clones), as package to label, by label. */
fun Context.whatsAppApps(): List<Pair<String, String>> {
    val handlers = packageManager.queryIntentActivities(Intent(Intent.ACTION_VIEW, "whatsapp://send".toUri()), 0)
        .map { it.activityInfo.packageName }
    val defaults = DEFAULT_WHATSAPP_PACKAGES.filter { isInstalled(it) }
    return (defaults + handlers).distinct()
        .map { it to appLabel(it) }
        .sortedBy { it.second.lowercase() }
}

private fun Context.isInstalled(pkg: String) = try {
    packageManager.getPackageInfo(pkg, 0)
    true
} catch (_: PackageManager.NameNotFoundException) {
    false
}

private fun Context.appLabel(pkg: String): String = try {
    packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
} catch (_: PackageManager.NameNotFoundException) {
    pkg
}
