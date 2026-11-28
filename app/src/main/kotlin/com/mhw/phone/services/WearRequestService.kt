package com.mhw.phone.services

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.android.gms.wearable.WearableListenerService
import com.goodwy.commons.extensions.hasPermission
import com.goodwy.commons.extensions.telecomManager
import com.goodwy.commons.helpers.PERMISSION_CALL_PHONE
import com.goodwy.commons.helpers.PERMISSION_READ_CONTACTS
import com.goodwy.commons.helpers.PERMISSION_READ_PHONE_STATE
import com.goodwy.commons.helpers.ensureBackgroundThread
import com.goodwy.commons.models.contacts.Contact
import com.mhw.phone.extensions.config
import com.mhw.phone.extensions.getAvailableSIMCardLabels
import com.mhw.phone.extensions.isDefaultPhoneApp
import com.mhw.phone.extensions.listedContacts
import com.mhw.phone.helpers.ContactsRepository
import com.mhw.phone.helpers.DialpadT9
import com.mhw.phone.helpers.dialpadContactMatches
import com.mhw.phone.helpers.dialpadT9Language
import com.mhw.phone.widgets.readFavorites
import com.mhw.phone.widgets.readRecents
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator
import java.util.Locale

// Watch <-> phone requests (MessageClient.sendRequest). Keep in step with the wear module's PhoneLink.
private const val PATH_FAVORITES = "/mhw/favorites"
private const val PATH_RECENTS = "/mhw/recents"
private const val PATH_SEARCH = "/mhw/search"
private const val PATH_CALL = "/mhw/call"
private const val MAX_WATCH_ROWS = 50

private const val CALL_OK = "ok"
private const val CALL_CONFIRM = "confirm"
private const val CALL_NEED_SIM = "need_sim"
private const val CALL_NOT_ALLOWED = "not_allowed"

/** The SIM a watch call goes out on: [handle], or null to let Android use the only SIM; [needSim]: the watch must ask. */
internal data class CallSim<H>(val handle: H?, val needSim: Boolean = false)

/**
 * SIM for a call from the watch: the [requested] SIM index when valid, nothing to choose with one SIM, else the
 * number's [saved] SIM or the [default] outgoing one; with two SIMs and neither, the watch asks.
 */
internal fun <H : Any> chooseCallSim(requested: Int, sims: List<H>, saved: H?, default: H?): CallSim<H> = when {
    requested in sims.indices -> CallSim(sims[requested])
    sims.size <= 1 -> CallSim(null)
    else -> (saved ?: default)?.let { CallSim(it) } ?: CallSim(null, needSim = true)
}

// The visible contacts of the last snapshot searched: GMS creates the service for each request, the cache outlives it
@Volatile
private var listedCache: Pair<ContactsRepository.Snapshot, List<Contact>>? = null

/**
 * Answers the watch app: favourites, recents and dialpad search as JSON lists (the same entries the widgets and the
 * dialpad show), and places a call it asks for. Only paired watches running this app (same package and signing key)
 * can reach it, through Google Play services.
 */
class WearRequestService : WearableListenerService() {

    override fun onRequest(nodeId: String, path: String, data: ByteArray): Task<ByteArray> {
        val reply = TaskCompletionSource<ByteArray>()
        ensureBackgroundThread {
            // A bad request or a revoked permission fails this request only
            runCatching {
                when (path) {
                    PATH_FAVORITES -> reply.setResult(entriesJson(readFavorites(MAX_WATCH_ROWS).map { it.name to it.number }))
                    PATH_RECENTS -> reply.setResult(recentsJson())
                    PATH_SEARCH -> search(String(data)) { reply.setResult(it) }
                    PATH_CALL -> reply.setResult(call(JSONObject(String(data))).toByteArray())
                    else -> reply.setException(IllegalArgumentException(path))
                }
            }.onFailure { reply.trySetException(it as? Exception ?: RuntimeException(it)) }
        }
        return reply.task
    }

    private fun recentsJson(): ByteArray {
        val recents = readRecents(MAX_WATCH_ROWS).filter { it.number.isNotEmpty() }
        return entriesJson(recents.map { it.name to it.number }, recents.map { it.detail })
    }

    // ponytail: no call-count ranking on the watch (empty counts); add the call-log counts if the order feels off
    private fun search(text: String, done: (ByteArray) -> Unit) {
        if (text.isBlank() || !hasPermission(PERMISSION_READ_CONTACTS)) {
            done(entriesJson(emptyList()))
            return
        }
        ContactsRepository.ensureLoaded(this) { snapshot ->
            ensureBackgroundThread {
                // Always answer: a failed search shows no matches instead of leaving the watch waiting
                val rows = runCatching {
                    DialpadT9.ensureInitialized(applicationContext)
                    val language = dialpadT9Language()
                    val collator = Collator.getInstance(Locale.getDefault())
                    val matches = dialpadContactMatches(listed(snapshot), snapshot.searchKeys(language), text, emptyMap(), collator)
                    numberRows(matches, text)
                }.getOrDefault(emptyList())
                done(entriesJson(rows))
            }
        }
    }

    private fun listed(snapshot: ContactsRepository.Snapshot): List<Contact> =
        listedCache?.takeIf { it.first === snapshot }?.second ?: listedContacts(snapshot.contacts).also { listedCache = snapshot to it }

    /** One row per number, so the right one is called: each contact's numbers containing the typed digits first. */
    private fun numberRows(matches: List<Contact>, text: String): List<Pair<String, String>> =
        matches.asSequence().flatMap { contact ->
            val numbers = contact.phoneNumbers.map { it.value }.distinct()
            val (typed, others) = numbers.partition { number -> number.filter { it.isDigit() }.contains(text) }
            (typed + others).map { contact.getNameToDisplay() to it }
        }.take(MAX_WATCH_ROWS).toList()

    /** {"items":[{"name","number","detail"?}]} for the name/number [entries], with the matching [details] if given. */
    private fun entriesJson(entries: List<Pair<String, String>>, details: List<String>? = null): ByteArray {
        val items = JSONArray()
        entries.forEachIndexed { i, (name, number) ->
            items.put(JSONObject().put("name", name).put("number", number).apply { details?.getOrNull(i)?.let { put("detail", it) } })
        }
        return JSONObject().put("items", items).toString().toByteArray()
    }

    /**
     * Places the call on the phone. "sim" is 0 or 1, or -1 for the usual choice ([chooseCallSim]). With "Show call
     * confirmation" on, the watch confirms first and sends "confirmed".
     */
    private fun call(request: JSONObject): String {
        val number = request.optString("number")
        return when {
            number.isBlank() || !hasPermission(PERMISSION_CALL_PHONE) || !isDefaultPhoneApp() -> CALL_NOT_ALLOWED
            config.showCallConfirmation && !request.optBoolean("confirmed") -> CALL_CONFIRM
            else -> placeCall(number, request.optInt("sim", -1))
        }
    }

    @SuppressLint("MissingPermission") // call() checked the permission
    private fun placeCall(number: String, sim: Int): String {
        val sims = if (hasPermission(PERMISSION_READ_PHONE_STATE)) {
            getAvailableSIMCardLabels().sortedBy { it.id }.map { it.handle }
        } else {
            emptyList()
        }
        val defaultSim = telecomManager.getDefaultOutgoingPhoneAccount(PhoneAccount.SCHEME_TEL)
        val choice = chooseCallSim(sim, sims, config.getCustomSIM(number), defaultSim)
        if (choice.needSim) return CALL_NEED_SIM
        val extras = choice.handle?.let { Bundle().apply { putParcelable(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, it) } }
        telecomManager.placeCall(Uri.fromParts(PhoneAccount.SCHEME_TEL, number, null), extras)
        return CALL_OK
    }
}
