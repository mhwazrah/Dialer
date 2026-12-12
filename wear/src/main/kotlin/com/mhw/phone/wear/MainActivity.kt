package com.mhw.phone.wear

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.LinearLayoutManager
import com.mhw.phone.wear.databinding.ActivityMainBinding

private const val SEARCH_DELAY_MS = 300L

/**
 * Favourites, recent calls and a dialpad that searches the phone's contacts. A tap asks the phone to call, after a
 * confirmation on the watch when the phone app shows call confirmations, and a SIM choice when it needs one.
 */
@Suppress("TooManyFunctions") // one small screen: tabs, list, keypad and the call prompt
class MainActivity : Activity() {
    private enum class Tab { FAVORITES, RECENTS, KEYPAD, MATCHES }

    private lateinit var binding: ActivityMainBinding
    private lateinit var link: PhoneLink
    private val adapter = EntryAdapter { call(it, sim = -1, confirmed = false) }
    private val handler = Handler(Looper.getMainLooper())
    private val searchRunnable = Runnable { search() }
    private var tab = Tab.FAVORITES
    private var matches: List<Entry> = emptyList()
    private var callPending = false // a second tap must not place a second call

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        link = PhoneLink(applicationContext) // the clients must not hold the activity

        binding.list.layoutManager = LinearLayoutManager(this)
        binding.list.adapter = adapter
        binding.tabFavorites.setOnClickListener { show(Tab.FAVORITES) }
        binding.tabRecents.setOnClickListener { show(Tab.RECENTS) }
        binding.tabKeypad.setOnClickListener { show(Tab.KEYPAD) }
        val rows = List(binding.keys.childCount) { binding.keys.getChildAt(it) as ViewGroup }
        val keys = rows.flatMap { row -> List(row.childCount) { row.getChildAt(it) as TextView } }
        keys.forEach { key -> key.setOnClickListener { typeDigit(key.text) } }
        keys.first { it.text == "0" }.setOnLongClickListener { typeDigit("+"); true }
        binding.deleteDigit.setOnClickListener { binding.digits.text = binding.digits.text.dropLast(1); scheduleSearch() }
        binding.deleteDigit.setOnLongClickListener { binding.digits.text = ""; scheduleSearch(); true }
        binding.callDigits.setOnClickListener {
            val number = binding.digits.text.toString()
            if (number.isNotEmpty()) call(Entry(number, number, number), sim = -1, confirmed = false)
        }
        binding.showMatches.setOnClickListener { if (matches.isNotEmpty()) show(Tab.MATCHES) }
        binding.prompt.setOnClickListener { binding.prompt.visibility = View.GONE }
    }

    // Lists are reloaded each time the app comes back, so new calls and favourites show up
    override fun onResume() {
        super.onResume()
        show(tab)
    }

    override fun onDestroy() {
        handler.removeCallbacks(searchRunnable)
        super.onDestroy()
    }

    private fun show(newTab: Tab) {
        tab = newTab
        val keypad = newTab == Tab.KEYPAD
        binding.keypad.visibility = if (keypad) View.VISIBLE else View.GONE
        binding.list.visibility = if (keypad) View.GONE else View.VISIBLE
        if (!keypad) binding.list.requestFocus() // the rotary crown scrolls the list
        val tabs = listOf(binding.tabFavorites to Tab.FAVORITES, binding.tabRecents to Tab.RECENTS, binding.tabKeypad to Tab.KEYPAD)
        tabs.forEach { (view, t) ->
            view.alpha = if (t == newTab || (t == Tab.KEYPAD && newTab == Tab.MATCHES)) 1f else 0.5f
        }
        when (newTab) {
            Tab.FAVORITES -> load(PATH_FAVORITES, Tab.FAVORITES, R.string.no_favorites)
            Tab.RECENTS -> load(PATH_RECENTS, Tab.RECENTS, R.string.no_recents)
            Tab.MATCHES -> showEntries(matches, R.string.no_matches)
            Tab.KEYPAD -> binding.status.visibility = View.GONE
        }
    }

    private fun load(path: String, forTab: Tab, emptyText: Int) {
        adapter.entries = emptyList()
        setStatus(getString(R.string.loading))
        link.entries(path) { entries ->
            if (isDestroyed || tab != forTab) return@entries
            if (entries == null) setStatus(getString(R.string.phone_not_connected)) else showEntries(entries, emptyText)
        }
    }

    private fun showEntries(entries: List<Entry>, emptyText: Int) {
        adapter.entries = entries
        if (entries.isEmpty()) setStatus(getString(emptyText)) else binding.status.visibility = View.GONE
    }

    private fun setStatus(text: String) {
        binding.status.text = text
        binding.status.visibility = View.VISIBLE
    }

    private fun typeDigit(digit: CharSequence) {
        binding.digits.append(digit)
        scheduleSearch()
    }

    private fun scheduleSearch() {
        handler.removeCallbacks(searchRunnable)
        handler.postDelayed(searchRunnable, SEARCH_DELAY_MS)
    }

    private fun search() {
        val text = binding.digits.text.toString()
        if (text.isEmpty()) {
            updateMatches(emptyList())
            return
        }
        link.entries(PATH_SEARCH, text.toByteArray()) { entries ->
            if (!isDestroyed && binding.digits.text.toString() == text) updateMatches(entries.orEmpty())
        }
    }

    private fun updateMatches(entries: List<Entry>) {
        matches = entries
        binding.showMatches.text = if (entries.isEmpty()) "" else entries.size.toString()
        binding.showMatches.alpha = if (entries.isEmpty()) 0.5f else 1f
    }

    private fun call(entry: Entry, sim: Int, confirmed: Boolean) {
        if (callPending) return
        callPending = true
        link.call(entry.number, sim, confirmed) { status ->
            callPending = false
            if (!isDestroyed) handleCallStatus(status, entry, sim)
        }
    }

    private fun handleCallStatus(status: String?, entry: Entry, sim: Int) {
        when (status) {
            CALL_OK -> toast(R.string.calling)
            CALL_CONFIRM -> prompt(entry.name, entry.number, getString(R.string.call_number), getString(android.R.string.cancel)) {
                if (it == 0) call(entry, sim, confirmed = true)
            }
            CALL_NEED_SIM -> prompt(getString(R.string.choose_sim), entry.number, getString(R.string.sim_1), getString(R.string.sim_2)) {
                call(entry, sim = it, confirmed = true)
            }
            null -> toast(R.string.phone_not_connected)
            else -> toast(R.string.call_not_allowed)
        }
    }

    /** Overlay with two choices; [onChoice] gets 0 or 1, and a tap outside them dismisses it. */
    private fun prompt(title: String, detail: String, first: String, second: String, onChoice: (Int) -> Unit) {
        binding.promptTitle.text = title
        binding.promptDetail.text = detail
        binding.promptFirst.text = first
        binding.promptSecond.text = second
        listOf(binding.promptFirst, binding.promptSecond).forEachIndexed { index, button ->
            button.setOnClickListener {
                binding.prompt.visibility = View.GONE
                onChoice(index)
            }
        }
        binding.prompt.visibility = View.VISIBLE
    }

    private fun toast(text: Int) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
}
