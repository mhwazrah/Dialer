package com.mhw.phone.wear

import android.content.Context
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import org.json.JSONObject

// Requests answered by the phone app's WearRequestService: keep the paths and replies in step with it.
const val PATH_FAVORITES = "/mhw/favorites"
const val PATH_RECENTS = "/mhw/recents"
const val PATH_SEARCH = "/mhw/search"
const val PATH_CALL = "/mhw/call"

/** Declared by the phone app (res/values/wear.xml), so only a phone running MHW Phone is asked. */
private const val PHONE_CAPABILITY = "mhw_phone_app"

const val CALL_OK = "ok"
const val CALL_CONFIRM = "confirm"
const val CALL_NEED_SIM = "need_sim"

/** A person to call, as the phone lists it; [detail] is the time of a recent call or the number. */
data class Entry(val name: String, val number: String, val detail: String)

/** Talks to MHW Phone on the paired phone. Replies arrive on the main thread; null means no phone answered. */
class PhoneLink(context: Context) {
    private val capabilities = Wearable.getCapabilityClient(context)
    private val messages = Wearable.getMessageClient(context)

    fun request(path: String, data: ByteArray, reply: (ByteArray?) -> Unit) {
        capabilities.getCapability(PHONE_CAPABILITY, CapabilityClient.FILTER_REACHABLE)
            .addOnSuccessListener { info ->
                val phone = info.nodes.firstOrNull { it.isNearby } ?: info.nodes.firstOrNull()
                if (phone == null) {
                    reply(null)
                } else {
                    messages.sendRequest(phone.id, path, data)
                        .addOnSuccessListener { reply(it) }
                        .addOnFailureListener { reply(null) }
                }
            }
            .addOnFailureListener { reply(null) }
    }

    fun entries(path: String, data: ByteArray = ByteArray(0), reply: (List<Entry>?) -> Unit) =
        request(path, data) { bytes -> reply(bytes?.let(::parseEntries)) }

    /**
     * [sim]: 0 or 1 for that SIM, -1 for the phone's usual choice; [confirmed]: the user confirmed on the watch. Replies
     * [CALL_OK], [CALL_CONFIRM], [CALL_NEED_SIM] or another status.
     */
    fun call(number: String, sim: Int, confirmed: Boolean, reply: (String?) -> Unit) {
        val request = JSONObject().put("number", number).put("sim", sim).put("confirmed", confirmed).toString().toByteArray()
        request(PATH_CALL, request) { bytes -> reply(bytes?.let { String(it) }) }
    }
}

internal fun parseEntries(bytes: ByteArray): List<Entry> {
    val items = JSONObject(String(bytes)).getJSONArray("items")
    return List(items.length()) { i ->
        val item = items.getJSONObject(i)
        val number = item.getString("number")
        Entry(item.getString("name"), number, item.optString("detail").ifEmpty { number })
    }
}
