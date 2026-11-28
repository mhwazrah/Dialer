package com.mhw.phone.helpers

import com.goodwy.commons.models.PhoneNumber
import com.goodwy.commons.models.contacts.Contact
import com.goodwy.commons.models.contacts.Organization
import com.mhw.phone.helpers.ContactsRepository.SearchKeys
import org.junit.Assert.assertEquals
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.text.Collator
import java.util.Locale

/** The dialpad search shared by the dialpad and the watch: what matches and in which order. */
@RunWith(RobolectricTestRunner::class)
class DialpadSearchTest {

    companion object {
        @BeforeClass
        @JvmStatic
        fun loadLanguages() {
            DialpadT9.readFromJson(File("src/main/res/raw/t9languages.json").readText())
        }
    }

    private fun contact(id: Int, first: String, number: String) = Contact(
        id = id, prefix = "", firstName = first, middleName = "", surname = "", suffix = "", nickname = "",
        photoUri = "", phoneNumbers = arrayListOf(PhoneNumber(number, 0, "", number, false)),
        emails = ArrayList(), addresses = ArrayList(), events = ArrayList(), source = "", starred = 0, contactId = id,
        thumbnailUri = "", photo = null, notes = "", groups = ArrayList(), organization = Organization("", ""),
        websites = ArrayList(), relations = ArrayList(), IMs = ArrayList(), mimetype = "", ringtone = ""
    )

    private fun search(contacts: List<Contact>, text: String, callCounts: Map<String, Int> = emptyMap()) =
        dialpadContactMatches(
            contacts, contacts.associateWith { SearchKeys.of(it, LOCALE_EN) }, text, callCounts, Collator.getInstance(Locale.ENGLISH)
        ).map { it.firstName }

    private val ahmed = contact(1, "Ahmed", "0501110000")
    private val bader = contact(2, "Bader", "0502220000")
    private val zahid = contact(3, "Zahid", "0503330000")

    @Test
    fun matchesByNumberOrByT9Name() {
        assertEquals(listOf("Bader"), search(listOf(ahmed, bader, zahid), "050222"))
        assertEquals(listOf("Ahmed"), search(listOf(ahmed, bader, zahid), "246")) // A-H-M
    }

    @Test
    fun namesStartingWithTheDigitsComeBeforeOtherMatches() {
        // "24" starts Ahmed (A-H) and appears inside Zahid (z-A-H-i-d)
        assertEquals(listOf("Ahmed", "Zahid"), search(listOf(zahid, ahmed), "24"))
    }

    @Test
    fun mostCalledComesFirst() {
        assertEquals(listOf("Zahid", "Ahmed"), search(listOf(ahmed, zahid), "24", mapOf("0503330000" to 3)))
    }
}
