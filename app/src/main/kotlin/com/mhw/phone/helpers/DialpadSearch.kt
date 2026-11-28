package com.mhw.phone.helpers

import android.content.Context
import com.goodwy.commons.extensions.normalizePhoneNumber
import com.goodwy.commons.models.contacts.Contact
import com.mhw.phone.extensions.config
import java.text.Collator
import java.util.Locale

/** The T9 secondary language the dialpad search uses: the chosen one, or the system language when it is supported. */
fun Context.dialpadT9Language(): String {
    val langPref = config.dialpadSecondaryLanguage ?: ""
    val langLocale = Locale.getDefault().language
    val isAutoLang = DialpadT9.getSupportedSecondaryLanguages().contains(langLocale) && langPref == LANGUAGE_SYSTEM
    return if (isAutoLang) langLocale else langPref
}

/**
 * Dialpad search: the [contacts] whose number contains [text] or whose T9 keys do, most-called first (by
 * [callCounts], keyed by normalised number), then names starting with [text], then by name. Background thread.
 */
internal fun dialpadContactMatches(
    contacts: List<Contact>,
    keysByContact: Map<Contact, ContactsRepository.SearchKeys>,
    text: String,
    callCounts: Map<String, Int>,
    collator: Collator
): ArrayList<Contact> {
    class Match(val contact: Contact, val callCount: Int, val startsWithText: Boolean, val name: String)

    val matches = ArrayList<Match>()
    for (contact in contacts) {
        val keys = keysByContact[contact] ?: continue
        val matched = contact.doesContainPhoneNumber(text, convertLetters = true, search = true)
            || keys.matchKeys.any { it.contains(text, true) }
        if (matched) {
            val callCount = contact.phoneNumbers.maxOfOrNull { callCounts[it.value.normalizePhoneNumber()] ?: 0 } ?: 0
            matches.add(Match(contact, callCount, keys.displayNameDigits.startsWith(text), contact.getNameToDisplay()))
        }
    }
    matches.sortWith(
        compareByDescending<Match> { it.callCount }
            .thenByDescending { it.startsWithText }
            .thenBy(collator) { it.name }
    )
    return matches.mapTo(ArrayList(matches.size)) { it.contact }
}
