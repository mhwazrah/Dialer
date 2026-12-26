package com.mhw.phone.activities

import android.annotation.SuppressLint
import android.app.SearchManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.Intent.ACTION_SEND
import android.content.pm.ShortcutInfo
import android.content.res.Configuration
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.provider.Settings
import android.speech.RecognizerIntent
import android.telecom.Call
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.content.res.AppCompatResources
import androidx.appcompat.widget.SearchView
import androidx.core.graphics.ColorUtils
import androidx.core.view.MenuItemCompat
import androidx.core.view.children
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.viewpager.widget.ViewPager
import com.behaviorule.arturdumchev.library.pixels
import com.goodwy.commons.dialogs.ConfirmationAdvancedDialog
import com.google.android.material.snackbar.Snackbar
import com.goodwy.commons.dialogs.ConfirmationDialog
import com.goodwy.commons.dialogs.RadioGroupDialog
import com.goodwy.commons.extensions.*
import com.goodwy.commons.helpers.*
import com.goodwy.commons.models.RadioItem
import com.goodwy.commons.models.contacts.Contact
import com.mhw.phone.BuildConfig
import com.mhw.phone.R
import com.mhw.phone.adapters.ViewPagerAdapter
import com.mhw.phone.databinding.ActivityMainBinding
import com.mhw.phone.dialogs.ChangeSortingDialog
import com.mhw.phone.dialogs.FilterContactSourcesDialog
import com.mhw.phone.extensions.*
import com.mhw.phone.fragments.ContactsFragment
import com.mhw.phone.fragments.FavoritesFragment
import com.mhw.phone.fragments.MyViewPagerFragment
import com.mhw.phone.fragments.RecentsFragment
import com.mhw.phone.helpers.*
import com.mhw.phone.models.AudioRoute
import com.mhw.phone.models.Events
import io.reactivex.rxjava3.disposables.Disposable
import com.mikhaellopez.rxanimation.RxAnimation
import com.mikhaellopez.rxanimation.fadeIn
import com.mikhaellopez.rxanimation.fadeOut
import com.mikhaellopez.rxanimation.scale
import org.greenrobot.eventbus.EventBus
import org.greenrobot.eventbus.Subscribe
import org.greenrobot.eventbus.ThreadMode
import me.grantland.widget.AutofitHelper
import java.util.Objects

class MainActivity : SimpleActivity() {
    override var isSearchBarEnabled = true

    private val binding by viewBinding(ActivityMainBinding::inflate)

    private var launchedDialer = false
    private var fragmentsInitialized = false
    private var callGlassAnimation: Disposable? = null
    private var isSearchOpen = false
    private var refreshPendingAfterSearch = false
    private var storedPermissionsKey: String? = null
    private var mSearchMenuItem: MenuItem? = null
    private var storedShowTabs = 0
    private var storedDisplaySettings = ""
    private var searchQuery = ""
    private var storedStartNameWithSurname = false
    private var storedShowPhoneNumbers = false
    private var storedBackgroundColor = 0
    // Immutable snapshots, replaced wholesale from background threads and read from others.
    @Volatile private var cachedFavorites: List<Contact> = emptyList()
    // What the dynamic shortcuts were last built from (id, name, photo per favourite): compared instead of whole contacts.
    @Volatile private var storedContactShortcuts: List<String> = emptyList()
    private var isSpeechToTextAvailable = false

    // Last ContactsRepository.version this screen rendered; a different value on resume means contacts or the call log changed.
    private var seenRepositoryVersion = ContactsRepository.version

    // The list-affecting settings the fragments were last refreshed for (see listSettingsKey).
    private var storedListSettings = ""
    private var glassSearchLight = false
    // The exact drawable styleGlassSearchField set: its constant state is no gate, a tinted view mutates it
    private var glassSearchBackground: Drawable? = null
    private var mainMenuPaintCleared = false
    private var appliedListInsets: ListInsets? = null
    private var appliedColorsKey: List<Int>? = null
    private var appliedSlideAnimation = -1

    // Fires (debounced) while resumed when contacts or the call log changed, e.g. the call-end entry landing after
    // CallService's RefreshCallLog: one refresh per burst.
    private val repositoryListener: () -> Unit = {
        if (!isDestroyed && !isFinishing) refreshAfterRepositoryChange()
    }

    @SuppressLint("MissingSuperCall")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        appLaunched(BuildConfig.APPLICATION_ID)

        val useBottomNavigationBar = config.bottomNavigationBar
        val oneTabs: Boolean = getAllFragments().size == 1 || !useBottomNavigationBar
        setupEdgeToEdge(
            padBottomImeAndSystem = listOf(binding.mainTabsContainer),
            moveBottomSystem = if (oneTabs) listOf(binding.mainDialpadGlass) else emptyList()
        )

        setupLiquidGlassLayout()
        setupOptionsMenu()
        refreshMenuItems()
        storeStateVariables()

        EventBus.getDefault().register(this)
        launchedDialer = savedInstanceState?.getBoolean(OPEN_DIAL_PAD_AT_LAUNCH) ?: false
        val properBackgroundColor = getProperBackgroundColor()

        if (isDefaultPhoneApp()) {
            checkContactPermissions()

            if (!config.wasOverlaySnackbarConfirmed && !Settings.canDrawOverlays(this)) {
                val snackbar = Snackbar.make(
                    binding.mainHolder,
                    R.string.allow_displaying_over_other_apps,
                    Snackbar.LENGTH_INDEFINITE
                ).setAction(R.string.ok) {
                    config.wasOverlaySnackbarConfirmed = true
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))
                }

                snackbar.setBackgroundTint(properBackgroundColor.darkenColor())
                val properTextColor = getProperTextColor()
                snackbar.setTextColor(properTextColor)
                snackbar.setActionTextColor(properTextColor)
                val snackBarView: View = snackbar.view
                snackBarView.translationY = -pixels(R.dimen.snackbar_bottom_margin)
                snackbar.show()
            }

            handleFullScreenNotificationsPermission { granted ->
                if (!granted) {
                    toast(R.string.notifications_disabled)
                } else {
                    checkWhatsNewDialog()
                }
            }
        } else {
            launchSetDefaultDialerIntent()
        }

        if (isQPlus() && (baseConfig.blockUnknownNumbers || baseConfig.blockHiddenNumbers)) {
            setDefaultCallerIdApp()
        }

        binding.mainMenu.apply {
            updateTitle(getAppLauncherName())
            searchBeVisibleIf(useBottomNavigationBar && config.showSearchBar)
        }

        if (!useBottomNavigationBar) {
            setupTopTabs()
        } else {
            setupTabs()
        }
        Contact.sorting = config.sorting

        binding.mainTopTabsContainer.beGoneIf(binding.mainTopTabsHolder.tabCount == 1 || useBottomNavigationBar)

        setupSecondaryLanguage()

        // At the first launch, enable the general blocking if at least one blocking was enabled
        if (config.initCallBlockingSetup) {
            config.initCallBlockingSetup = false
            ensureBackgroundThread {
                val hasBlockedNumbers = try {
                    getBlockedNumbers().isNotEmpty()
                } catch (_: SecurityException) {
                    false
                }
                if (hasBlockedNumbers || baseConfig.blockUnknownNumbers || baseConfig.blockHiddenNumbers) {
                    baseConfig.blockingEnabled = true
                }
            }
        }

        CallManager.addListener(callCallback)
        binding.mainCallButton.setOnClickListener { startActivity(Intent(this, CallActivity::class.java)) }
    }

    override fun onResume() {
        super.onResume()
        // Checking for active calls
        if (CallManager.getPhoneState() == NoCall) {
            // If there are no calls, delete the call notification.
            CallNotificationManager(this).cancelNotification()
        }

        ContactsRepository.registerObservers(this)
        ContactsRepository.addListener(repositoryListener)
        // Changed while we were away: the lists are refreshed below (one snapshot load at most)
        val repositoryChanged = seenRepositoryVersion != ContactsRepository.version
        if (repositoryChanged) {
            seenRepositoryVersion = ContactsRepository.version
            config.needUpdateRecents = true
        }

        val tabsChanged = storedShowTabs != config.showTabs || storedShowPhoneNumbers != config.showPhoneNumbers
        @SuppressLint("UnsafeIntentLaunch")
        if (tabsChanged || config.needRestart || storedBackgroundColor != getProperBackgroundColor()) {
            config.lastUsedViewPagerPage = 0
            finish()
            startActivity(intent)
            return
        }

        val properTextColor = getProperTextColor()
        val properPrimaryColor = getProperPrimaryColor()
        val dialpadIcon = resources.getColoredDrawableWithColor(this, R.drawable.ic_dialpad_vector, properPrimaryColor.getContrastColor())
        binding.mainDialpadButton.setImageDrawable(dialpadIcon)

        updateTextColors(binding.mainHolder)
        // Solid fill (glass rule: never see-through) — a translucent tint let the FAB's own
        // shadow show through as an octagon/square patch.
        val fabTint = ColorStateList.valueOf(properPrimaryColor)
        binding.mainDialpadButton.backgroundTintList = fabTint
        binding.mainCallButton.backgroundTintList = fabTint
        binding.mainCallButton.imageTintList = ColorStateList.valueOf(properPrimaryColor.getContrastColor())
        setupTabColors()
        updatePageTitle()
        binding.mainMenu.updateColors(
            background = getStartRequiredStatusBarColor(),
            scrollOffset = scrollingView?.computeVerticalScrollOffset() ?: 0
        )
        clearMainMenuPaint()
        styleGlassSearchField()

        val configStartNameWithSurname = config.startNameWithSurname
        if (storedStartNameWithSurname != configStartNameWithSurname) {
            config.sorting = if (configStartNameWithSurname) SORT_BY_SURNAME else SORT_BY_FIRST_NAME
            storedStartNameWithSurname = configStartNameWithSurname
        }

        if (binding.viewPager.adapter != null && !config.bottomNavigationBar) {

            if (config.needRestart) {
                if (config.useIconTabs) {
                    binding.mainTopTabsHolder.getTabAt(0)?.text = null
                    binding.mainTopTabsHolder.getTabAt(1)?.text = null
                    binding.mainTopTabsHolder.getTabAt(2)?.text = null
                } else {
                    binding.mainTopTabsHolder.getTabAt(0)?.icon = null
                    binding.mainTopTabsHolder.getTabAt(1)?.icon = null
                    binding.mainTopTabsHolder.getTabAt(2)?.icon = null
                }
            }

            getInactiveTabIndexes(binding.viewPager.currentItem).forEach {
                binding.mainTopTabsHolder.getTabAt(it)?.icon?.applyColorFilter(properTextColor)
                binding.mainTopTabsHolder.getTabAt(it)?.icon?.alpha = 220 // max 255
                binding.mainTopTabsHolder.setTabTextColors(properTextColor, properPrimaryColor)
            }

            binding.mainTopTabsHolder.getTabAt(binding.viewPager.currentItem)?.icon?.applyColorFilter(properPrimaryColor)
            binding.mainTopTabsHolder.getTabAt(binding.viewPager.currentItem)?.icon?.alpha = 220 // max 255
            binding.mainTopTabsHolder.setTabTextColors(properTextColor, properPrimaryColor)
            setupFragmentColors(properTextColor, properPrimaryColor)
        } else if (binding.viewPager.adapter != null && config.bottomNavigationBar) {
            setupFragmentColors(properTextColor, properPrimaryColor)
        }

        // Nothing is reloaded unless the data or a list-affecting setting changed since the lists were last filled.
        val listSettings = listSettingsKey()
        // A permission granted or revoked outside the app (system Settings) while we were away: observe the newly
        // readable data, reload it, and let each fragment re-pick its placeholder text.
        val permissionsKey = "${hasPermission(PERMISSION_READ_CONTACTS)}|${hasPermission(PERMISSION_READ_CALL_LOG)}"
        val permissionsChanged = storedPermissionsKey != null && storedPermissionsKey != permissionsKey
        storedPermissionsKey = permissionsKey
        if (permissionsChanged) {
            ContactsRepository.onPermissionGranted(this)
            config.needUpdateRecents = true
            getAllFragments().forEach { it?.setupFragment() }
        }
        // The page listeners are normally added from the contacts-permission callback, which never fires when that
        // dialog is dismissed without an answer; without them, switching tabs leaves a stale title and menu.
        // (Idempotent: initFragments runs its setup only once.)
        if (isDefaultPhoneApp()) initFragments()
        val privateContactsStale = ContactsRepository.invalidateIfHoldsPrivateContacts()
        val listsOutdated = binding.viewPager.adapter == null || repositoryChanged || privateContactsStale || permissionsChanged ||
            config.needUpdateRecents || listSettings != storedListSettings
        if (listsOutdated) {
            if (isFiltering()) {
                refreshDuringSearch() // calls made while away must reach Recents even with the last search still open
            } else {
                storedListSettings = listSettings
                refreshItems()
            }
        }
        getRecentsFragment()?.rebindRows()

        applyDisplaySettings()

        invalidateOptionsMenu()

        //Screen slide animation
        val slideAnimation = config.screenSlideAnimation
        if (slideAnimation != appliedSlideAnimation) {
            appliedSlideAnimation = slideAnimation
            val animation = when (slideAnimation) {
                1 -> ZoomOutPageTransformer()
                2 -> DepthPageTransformer()
                else -> null
            }
            binding.viewPager.setPageTransformer(true, animation)
        }
        binding.viewPager.setPagingEnabled(!config.useSwipeToAction)

        // transparent so the liquid backdrop shows through
        getAllFragments().forEach {
            it?.setBackgroundColor(Color.TRANSPARENT)
        }
        if (getCurrentFragment() is RecentsFragment) clearMissedCalls()

        // The call listener only reports changes: show the return-to-call button if a call is already in progress
        updateState()

        checkShortcuts()
        checkErrorDialog()
    }

    override fun onPause() {
        super.onPause()
        ContactsRepository.removeListener(repositoryListener)
        storeStateVariables()
        config.lastUsedViewPagerPage = binding.viewPager.currentItem
    }

    private fun storeStateVariables() {
        config.apply {
            storedShowTabs = showTabs
            storedStartNameWithSurname = startNameWithSurname
            storedShowPhoneNumbers = showPhoneNumbers
            needRestart = false
        }
        storedBackgroundColor = getProperBackgroundColor()
    }

    @Deprecated("Deprecated in Java")
    @SuppressLint("MissingSuperCall")
    override fun onActivityResult(requestCode: Int, resultCode: Int, resultData: Intent?) {
        super.onActivityResult(requestCode, resultCode, resultData)
        // we don't really care about the result, the app can work without being the default Dialer too
        if (requestCode == REQUEST_CODE_SET_DEFAULT_DIALER) {
            checkContactPermissions()
        } else if (requestCode == REQUEST_CODE_SET_DEFAULT_CALLER_ID && resultCode != RESULT_OK) {
            toast(R.string.must_make_default_caller_id_app, length = Toast.LENGTH_LONG)
            baseConfig.blockUnknownNumbers = false
            baseConfig.blockHiddenNumbers = false
        } else if (requestCode == REQUEST_CODE_SPEECH_INPUT && resultCode == RESULT_OK) {
            if (resultData != null) {
                val res: ArrayList<String> =
                    resultData.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS) as ArrayList<String>

                val speechToText =  Objects.requireNonNull(res)[0]
                if (speechToText.isNotEmpty()) {
                    binding.mainMenu.setText(speechToText)
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(OPEN_DIAL_PAD_AT_LAUNCH, launchedDialer)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
    }

    override fun onBackPressedCompat(): Boolean {
        return when {
            binding.mainMenu.isSearchOpen -> {
                binding.mainMenu.closeSearch()
                true
            }

            isSearchOpen && mSearchMenuItem != null -> {
                mSearchMenuItem!!.collapseActionView()
                true
            }

            else -> {
                false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        callGlassAnimation?.dispose()
        CallManager.removeListener(callCallback)
        EventBus.getDefault().unregister(this)
    }

    private fun refreshMenuItems() {
        val currentFragment = getCurrentFragment()
        val getRecentsFragment = getRecentsFragment()
        val getFavoritesFragment = getFavoritesFragment()
        binding.mainMenu.requireToolbar().menu.apply {
            findItem(R.id.search).isVisible = !config.bottomNavigationBar
            findItem(R.id.clear_call_history).isVisible = currentFragment == getRecentsFragment
            findItem(R.id.sort).isVisible = currentFragment != getRecentsFragment
            findItem(R.id.filter).isVisible = currentFragment != getRecentsFragment
            findItem(R.id.create_new_contact).isVisible = currentFragment == getContactsFragment()
            findItem(R.id.change_view_type).isVisible = currentFragment == getFavoritesFragment
            findItem(R.id.column_count).isVisible = currentFragment == getFavoritesFragment && config.viewType == VIEW_TYPE_GRID
            findItem(R.id.show_blocked_numbers).isVisible = currentFragment == getRecentsFragment
            findItem(R.id.show_blocked_numbers).title =
                if (config.showBlockedNumbers) getString(R.string.hide_blocked_numbers) else getString(R.string.show_blocked_numbers)
        }
    }

    private fun setupOptionsMenu() {
        binding.mainMenu.apply {
            requireToolbar().inflateMenu(R.menu.menu)
//            toggleHideOnScroll(false)
            if (config.bottomNavigationBar) {
                if (baseConfig.useSpeechToText) {
                    isSpeechToTextAvailable = isSpeechToTextAvailable()
                    showSpeechToText = isSpeechToTextAvailable
                }

                setupMenu()

                onSpeechToTextClickListener = {
                    speechToText()
                }

                onSearchClosedListener = {
                    getAllFragments().forEach {
                        it?.onSearchQueryChanged("")
                    }
                    applyRefreshPendingAfterSearch()
                }

                onSearchTextChangedListener = { text ->
                    getCurrentFragment()?.onSearchQueryChanged(text)
                    clearSearch()
                    if (text.isEmpty()) applyRefreshPendingAfterSearch() // cleared, not closed: the full lists show again
                }
            } else setupSearch(requireToolbar().menu)

            requireToolbar().setOnMenuItemClickListener { menuItem ->
                when (menuItem.itemId) {
                    R.id.show_blocked_numbers -> showBlockedNumbers()
                    R.id.clear_call_history -> clearCallHistory()
                    R.id.create_new_contact -> launchCreateNewContactIntent()
                    R.id.sort -> showSortingDialog(showCustomSorting = getCurrentFragment() is FavoritesFragment)
                    R.id.filter -> showFilterDialog()
                    R.id.settings -> launchSettings()
                    R.id.about -> launchAbout()
                    R.id.call_statistics -> startActivity(Intent(this@MainActivity, StatisticsActivity::class.java))
                    R.id.change_view_type -> changeViewType()
                    R.id.column_count -> changeColumnCount()
                    else -> return@setOnMenuItemClickListener false
                }
                return@setOnMenuItemClickListener true
            }
        }
    }

    private fun changeColumnCount() {
        val items = ArrayList<RadioItem>()
        for (i in 1..CONTACTS_GRID_MAX_COLUMNS_COUNT) {
            items.add(RadioItem(i, resources.getQuantityString(R.plurals.column_counts, i, i)))
        }

        val currentColumnCount = config.contactsGridColumnCount
        RadioGroupDialog(this, ArrayList(items), currentColumnCount, R.string.column_count) {
            val newColumnCount = it as Int
            if (currentColumnCount != newColumnCount) {
                config.contactsGridColumnCount = newColumnCount
                getFavoritesFragment()?.columnCountChanged()
            }
        }
    }

    private fun changeViewType() {
        config.viewType = if (config.viewType == VIEW_TYPE_LIST) VIEW_TYPE_GRID else VIEW_TYPE_LIST
        refreshMenuItems()
        getFavoritesFragment()?.refreshItems()
    }

    private fun checkContactPermissions() {
        val alreadyGranted = hasPermission(PERMISSION_READ_CONTACTS)
        handlePermission(PERMISSION_READ_CONTACTS) {
            // Only a fresh grant invalidates the data; an existing one just makes sure the observers are on.
            if (it && !alreadyGranted) ContactsRepository.onPermissionGranted(this)
            else if (it) ContactsRepository.registerObservers(this)
            initFragments()
        }
    }

    private fun setupSearch(menu: Menu) {
        updateMenuItemColors(menu)
        val searchManager = getSystemService(SEARCH_SERVICE) as SearchManager
        mSearchMenuItem = menu.findItem(R.id.search)
        (mSearchMenuItem!!.actionView as SearchView).apply {
            val textColor = getProperTextColor()
            findViewById<TextView>(androidx.appcompat.R.id.search_src_text).apply {
                setTextColor(textColor)
                setHintTextColor(textColor)
            }
            findViewById<ImageView>(androidx.appcompat.R.id.search_close_btn).apply {
                setImageResource(com.goodwy.commons.R.drawable.ic_clear_round)
                setColorFilter(textColor)
            }
            findViewById<View>(androidx.appcompat.R.id.search_plate)?.apply { // search underline
                background.setColorFilter(Color.TRANSPARENT, PorterDuff.Mode.MULTIPLY)
            }
            setIconifiedByDefault(false)
            findViewById<ImageView>(androidx.appcompat.R.id.search_mag_icon).apply {
                setColorFilter(textColor)
            }

            setSearchableInfo(searchManager.getSearchableInfo(componentName))
            isSubmitButtonEnabled = false
            queryHint = getString(R.string.search)
            setOnQueryTextListener(object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String) = false

                override fun onQueryTextChange(newText: String): Boolean {
                    if (isSearchOpen) {
                        searchQuery = newText
                        getCurrentFragment()?.onSearchQueryChanged(newText)
                        if (newText.isEmpty()) applyRefreshPendingAfterSearch()
                    }
                    return true
                }
            })
        }

        @Suppress("DEPRECATION")
        MenuItemCompat.setOnActionExpandListener(mSearchMenuItem, object : MenuItemCompat.OnActionExpandListener {
            override fun onMenuItemActionExpand(item: MenuItem?): Boolean {
                isSearchOpen = true
                binding.mainDialpadGlass.beGone()
                return true
            }

            override fun onMenuItemActionCollapse(item: MenuItem?): Boolean {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchClosed()
                }

                isSearchOpen = false
                binding.mainDialpadGlass.beVisible()
                applyRefreshPendingAfterSearch()
                return true
            }
        })
    }

    private fun showBlockedNumbers() {
        config.showBlockedNumbers = !config.showBlockedNumbers
        binding.mainMenu.requireToolbar().menu.findItem(R.id.show_blocked_numbers).title =
            if (config.showBlockedNumbers) getString(R.string.hide_blocked_numbers) else getString(R.string.show_blocked_numbers)
        config.needUpdateRecents = true
        runOnUiThread {
            getRecentsFragment()?.refreshItems()
        }
    }

    private fun clearCallHistory() {
        val confirmationText = "${getString(R.string.clear_history_confirmation)}\n\n${getString(R.string.cannot_be_undone)}"
        ConfirmationDialog(this, confirmationText) {
            RecentsHelper(this).removeAllRecentCalls(this) {
                runOnUiThread {
                    getRecentsFragment()?.refreshItems(invalidate = true)
                }
            }
        }
    }

    @SuppressLint("NewApi")
    private fun checkShortcuts() {
        val iconColor = getProperPrimaryColor()
        if (config.lastHandledShortcutColor != iconColor) {
            val launchDialpad = getLaunchDialpadShortcut(iconColor)

            try {
                shortcutManager.dynamicShortcuts = listOf(launchDialpad)
                config.lastHandledShortcutColor = iconColor
            } catch (_: Exception) {
            }
        }
    }

    @SuppressLint("NewApi")
    private fun getLaunchDialpadShortcut(iconColor: Int): ShortcutInfo {
        val newEvent = getString(R.string.dialpad)
        val drawable = AppCompatResources.getDrawable(this, R.drawable.shortcut_dialpad)
        (drawable as LayerDrawable).findDrawableByLayerId(R.id.shortcut_dialpad_background).applyColorFilter(iconColor)
        val bmp = drawable.convertToBitmap()

        val intent = Intent(this, DialpadActivity::class.java)
        intent.action = Intent.ACTION_VIEW
        return ShortcutInfo.Builder(this, "launch_dialpad")
            .setShortLabel(newEvent)
            .setLongLabel(newEvent)
            .setIcon(Icon.createWithBitmap(bmp))
            .setIntent(intent)
            .build()
    }

    private fun createContactShortcuts() {
        ensureBackgroundThread {
            if (isRPlus() && shortcutManager.isRequestPinShortcutSupported) {
                val starred = cachedFavorites.filter { it.phoneNumbers.isNotEmpty() }.take(3)
                val shortcutKeys = starred.map { "${it.id}|${it.getNameToDisplay()}|${it.photoUri}" }
                if (storedContactShortcuts != shortcutKeys) {
                    val allShortcuts = shortcutManager.dynamicShortcuts.filter { it.id != "launch_dialpad" }.map { it.id }
                    shortcutManager.removeDynamicShortcuts(allShortcuts)

                    storedContactShortcuts = shortcutKeys

                    starred.reversed().forEach { contact ->
                        val name = contact.getNameToDisplay()
                        getShortcutImageNeedBackground(contact.photoUri, name) { image ->
                            this.runOnUiThread {
                                val number = if (contact.phoneNumbers.size == 1) {
                                    contact.phoneNumbers[0].normalizedNumber
                                } else {
                                    contact.phoneNumbers.firstOrNull { it.isPrimary }?.normalizedNumber
                                }

                                if (number != null) {
                                    val hasPermission = hasPermission(PERMISSION_CALL_PHONE)
//                                    this.handlePermission(PERMISSION_CALL_PHONE) { hasPermission ->
                                        val action = if (hasPermission) Intent.ACTION_CALL else Intent.ACTION_DIAL
                                        val intent = Intent(action).apply {
                                            data = Uri.fromParts("tel", number, null)
                                            putExtra(IS_RIGHT_APP, BuildConfig.RIGHT_APP_KEY)
                                        }

                                        val shortcut = ShortcutInfo.Builder(this, "contact_${contact.id}")
                                            .setShortLabel(name)
                                            .setIcon(Icon.createWithAdaptiveBitmap(image))
                                            .setIntent(intent)
                                            .build()
                                        this.shortcutManager.pushDynamicShortcut(shortcut)
//                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun setupTabColors() {
        val properPrimaryColor = getProperPrimaryColor()
        // bottom tab bar
        if (config.bottomNavigationBar) {
            val activeView = binding.mainTabsHolder.getTabAt(binding.viewPager.currentItem)?.customView
            updateBottomTabItemColors(activeView, true, getSelectedTabDrawableIds()[binding.viewPager.currentItem])

            getInactiveTabIndexes(binding.viewPager.currentItem).forEach { index ->
                val inactiveView = binding.mainTabsHolder.getTabAt(index)?.customView
                updateBottomTabItemColors(inactiveView, false, getDeselectedTabDrawableIds()[index])
            }

            // the glass pill behind the tabs is the bar background
            binding.mainTabsHolder.setBackgroundColor(Color.TRANSPARENT)
        } else {
            // top tab bar
            val lastUsedPage = getDefaultTab()
            val properTextColor = getProperTextColor()
            binding.mainTopTabsHolder.apply {
                //background = ColorDrawable(getProperBackgroundColor())
                setSelectedTabIndicatorColor(getProperBackgroundColor())
                getTabAt(lastUsedPage)?.select()
                getTabAt(lastUsedPage)?.icon?.applyColorFilter(properPrimaryColor)
                getTabAt(lastUsedPage)?.icon?.alpha = 220 // max 255

                getInactiveTabIndexes(lastUsedPage).forEach {
                    getTabAt(it)?.icon?.applyColorFilter(properTextColor)
                    getTabAt(it)?.icon?.alpha = 220 // max 255
                }
            }
        }
    }

    private fun getInactiveTabIndexes(activeIndex: Int) = (0 until binding.mainTabsHolder.tabCount).filter { it != activeIndex }

    private fun getSelectedTabDrawableIds(): List<Int> {
        val showTabs = config.showTabs
        val icons = mutableListOf<Int>()

        if (showTabs and TAB_FAVORITES != 0) {
            icons.add(R.drawable.ic_star_vector_scaled)
        }

        if (showTabs and TAB_CALL_HISTORY != 0) {
            icons.add(R.drawable.ic_clock_filled_scaled)
        }

        if (showTabs and TAB_CONTACTS != 0) {
            icons.add(R.drawable.ic_person_rounded_scaled)
        }

        return icons
    }

    private fun getDeselectedTabDrawableIds(): ArrayList<Int> {
        val showTabs = config.showTabs
        val icons = ArrayList<Int>()

        if (showTabs and TAB_FAVORITES != 0) {
            icons.add(R.drawable.ic_star_vector)
        }

        if (showTabs and TAB_CALL_HISTORY != 0) {
            icons.add(R.drawable.ic_clock_filled_vector)
        }

        if (showTabs and TAB_CONTACTS != 0) {
            icons.add(R.drawable.ic_person_rounded)
        }

        return icons
    }

    @Suppress("DEPRECATION")
    private fun initFragments() {
        // Called on every contacts-permission grant; the page listeners must be added only once
        if (fragmentsInitialized) return
        fragmentsInitialized = true
        binding.viewPager.offscreenPageLimit = 2
        binding.viewPager.addOnPageChangeListener(object : ViewPager.OnPageChangeListener {
            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager.SCROLL_STATE_IDLE && config.bottomNavigationBar && config.changeColourTopBar) scrollChange()
            }

            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) {}

            override fun onPageSelected(position: Int) {
                if (config.bottomNavigationBar) {
                    binding.mainTabsHolder.getTabAt(position)?.select()
                } else binding.mainTopTabsHolder.getTabAt(position)?.select()

                getAllFragments().forEach {
                    it?.finishActMode()
                }
                refreshMenuItems()
                updatePageTitle()
                if (getCurrentFragment() == getRecentsFragment()) {
                    clearMissedCalls()
                }
                if (config.bottomNavigationBar && config.changeColourTopBar) scrollChange()
            }
        })



        binding.mainDialpadButton.setOnClickListener {
            launchDialpad()
        }

        binding.viewPager.onGlobalLayout {
            refreshMenuItems()
            if (config.bottomNavigationBar && config.changeColourTopBar) scrollChange()
        }

        // Opened from a missed-call notification (ACTION_VIEW): the user came for Recents, not the dialpad
        if (config.openDialPadAtLaunch && !launchedDialer && intent.action != Intent.ACTION_VIEW) {
            launchDialpad()
            launchedDialer = true
        }
    }

    private fun scrollChange() {
        val myRecyclerView = getCurrentFragment()?.myRecyclerView()
        scrollingView = myRecyclerView

        val scrollingViewOffset = scrollingView?.computeVerticalScrollOffset() ?: 0

        val useSurfaceColor = isDynamicTheme() && !isSystemInDarkMode()
        val backgroundColor = if (useSurfaceColor) getSurfaceColor() else getProperBackgroundColor()
        val statusBarColor = if (config.changeColourTopBar) getRequiredStatusBarColor(useSurfaceColor) else backgroundColor

        binding.mainMenu.updateColors(statusBarColor, scrollingViewOffset)
        setupSearchMenuScrollListener(
            scrollingView = myRecyclerView,
            searchMenu = binding.mainMenu,
            surfaceColor = useSurfaceColor
        )
        clearMainMenuPaint()
        styleGlassSearchField()
    }

    // Commons repaints the search menu with opaque colours (also while scrolling); strip them so the glass
    // pill behind shows, and keep list padding in step with the floating bars.
    private fun setupLiquidGlassLayout() {
        binding.mainMenu.viewTreeObserver.addOnPreDrawListener {
            clearMainMenuPaint()
            styleGlassSearchField()
            true
        }
        binding.mainHolder.viewTreeObserver.addOnGlobalLayoutListener { updateListInsets() }
    }

    // Commons' updateColors resets the holder to a tinted search_bg, so a foreign background means it just ran
    // and the glass styling must be re-applied. The gate also keeps this safe to call from the pre-draw listener.
    private fun styleGlassSearchField() {
        val light = isLiquidLightTheme()
        val holder = binding.mainMenu.binding.topToolbarSearchHolder
        // Cheap gate for the per-frame call: still our drawable means nothing repainted the holder. Re-applying when
        // nothing changed would invalidate every frame and keep the screen redrawing while idle.
        if (glassSearchBackground != null && glassSearchLight == light && holder.background === glassSearchBackground) return
        val glassBackground = getDrawable(if (light) R.drawable.bg_glass_search_light else R.drawable.bg_glass_search_dark)
        glassSearchLight = light

        fun color(light_: Int, dark: Int) = getColor(if (light) light_ else dark)
        val iconColor = color(R.color.glass_search_icon_light, R.color.glass_search_icon_dark)
        val cursorColor = color(R.color.glass_search_cursor_light, R.color.glass_search_cursor_dark)

        holder.backgroundTintList = null
        holder.background = glassBackground
        glassSearchBackground = holder.background
        binding.mainMenu.binding.apply {
            topToolbarSearch.setColors(color(R.color.glass_search_text_light, R.color.glass_search_text_dark), cursorColor, cursorColor)
            topToolbarSearch.setHintTextColor(color(R.color.glass_search_hint_light, R.color.glass_search_hint_dark))
            listOf(topToolbarSearchIcon, topToolbarSearchClear, topToolbarSearchSpeechToText).forEach {
                it.alpha = 1f
                it.applyColorFilter(iconColor)
            }
        }
    }

    private fun clearMainMenuPaint() {
        // Commons' updateColors always paints the menu itself, so a bare menu means nothing was repainted
        if (mainMenuPaintCleared && binding.mainMenu.background == null) return
        mainMenuPaintCleared = true
        fun clear(view: View) {
            if (view.background is ColorDrawable) view.background = null
            if (view is ViewGroup) view.children.forEach(::clear)
        }
        // The menu is an AppBarLayout: its own surface is a MaterialShapeDrawable, not a colour.
        if (binding.mainMenu.background != null) binding.mainMenu.background = null
        clear(binding.mainMenu)
    }

    // Skips no-op writes: setting layout params always requests a layout, which would loop the layout listener.
    private fun setTopMargin(view: View, margin: Int) {
        if ((view.layoutParams as ViewGroup.MarginLayoutParams).topMargin != margin) {
            view.updateLayoutParams<ViewGroup.MarginLayoutParams> { topMargin = margin }
        }
    }

    // Lists fill the screen and scroll under the floating bars: pad them by the bar sizes.
    private fun updateListInsets() {
        val glassTop = binding.mainMenuGlass.bottom
        val tabsVisible = binding.mainTabsContainer.isVisible
        val topTabsVisible = binding.mainTopTabsContainer.isVisible
        val bottom = (if (tabsVisible) binding.mainHolder.height - binding.mainTabsContainer.top else 0) +
            (72 * resources.displayMetrics.density).toInt() // room for the FAB
        val top = if (topTabsVisible) 0 else glassTop
        if (topTabsVisible) setTopMargin(binding.mainTopTabsContainer, glassTop)
        val filtersHeight = getRecentsFragment()?.findViewById<View>(R.id.recents_filters_appbar)?.let { filters ->
            setTopMargin(filters, top)
            filters.height
        } ?: 0
        val favoritesHeight = getContactsFragment()?.findViewById<View>(R.id.contacts_favorites_header)
            ?.takeIf { it.isVisible }?.let { strip ->
                setTopMargin(strip, top)
                strip.height
            } ?: 0
        val fragments = getAllFragments()
        val insets = ListInsets(top, bottom, filtersHeight, favoritesHeight, fragments.toList())
        if (insets == appliedListInsets) return
        appliedListInsets = insets
        fragments.forEach { fragment ->
            val extraTop = when (fragment) {
                is RecentsFragment -> filtersHeight
                is ContactsFragment -> favoritesHeight
                else -> 0
            }
            fragment?.myRecyclerView()?.let { list ->
                // A list at the top keeps its first row's old offset when the top padding grows (e.g. the
                // favourites strip expands), so the row would slide under the strip: re-pin it to the top.
                val repin = list.paddingTop != top + extraTop && !list.canScrollVertically(-1)
                list.updatePadding(top = top + extraTop, bottom = bottom)
                if (repin) list.scrollToPosition(0)
            }
            // Empty-state text (and the action below it) must clear the floating bars too.
            fragment?.findViewById<View>(
                if (fragment is RecentsFragment) R.id.recents_placeholder else R.id.fragment_placeholder
            )?.let { setTopMargin(it, top + extraTop) }
            // The full-width top bar would cover the letter scroller (its thumb is aligned to it)
            fragment?.findViewById<View>(R.id.letter_fastscroller)?.let { setTopMargin(it, top) }
        }
    }

    private data class ListInsets(
        val top: Int,
        val bottom: Int,
        val filtersHeight: Int,
        val favoritesHeight: Int,
        val fragments: List<MyViewPagerFragment<*>?>
    )

    // Fragments only need re-colouring when the colours or the fragment set changed
    private fun setupFragmentColors(textColor: Int, primaryColor: Int) {
        val accentColor = getProperAccentColor()
        val fragments = getAllFragments()
        val key = listOf(textColor, primaryColor, accentColor, getProperBackgroundColor(), fragments.hashCode())
        if (key == appliedColorsKey) return
        appliedColorsKey = key
        fragments.forEach { it?.setupColors(textColor, primaryColor, accentColor) }
    }

    private fun setupTopTabs() {
        // top tab bar
        binding.mainTabsContainer.beGone()
        val selectedTabIndex = binding.mainTopTabsHolder.selectedTabPosition
        binding.viewPager.adapter = null
        binding.mainTopTabsHolder.removeAllTabs()
        var skippedTabs = 0
        var isAnySelected = false

        val properTextColor = getProperTextColor()
        val properPrimaryColor = getProperPrimaryColor()
        tabsList.forEachIndexed { index, value ->
            if (config.showTabs and value == 0) {
                skippedTabs++
            } else {
                val tab =
                    if (config.useIconTabs) binding.mainTopTabsHolder.newTab().setIcon(getTabIcon(index))
                    else binding.mainTopTabsHolder.newTab().setText(getTabLabel(index))
                tab.contentDescription = getTabContentDescription(index)
                val wasAlreadySelected = selectedTabIndex > -1 && selectedTabIndex == index - skippedTabs
                val shouldSelect = !isAnySelected && wasAlreadySelected
                if (shouldSelect) {
                    isAnySelected = true
                }
                binding.mainTopTabsHolder.addTab(tab, index - skippedTabs, shouldSelect)
                binding.mainTopTabsHolder.setTabTextColors(
                    properTextColor,
                    properPrimaryColor
                )
            }
        }

        binding.mainTopTabsHolder.onTabSelectionChanged(
            tabUnselectedAction = {
                it.icon?.applyColorFilter(properTextColor)
                it.icon?.alpha = 220 // max 255
                getFavoritesFragment()?.refreshItems() //to save sorting
            },
            tabSelectedAction = {
                if (config.closeSearch) {
                    closeSearch()
                } else {
                    //On tab switch, the search string is not deleted
                    //It should not start on the first startup
                    if (isSearchOpen) getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }

                binding.viewPager.currentItem = it.position
                it.icon?.applyColorFilter(properPrimaryColor)
                it.icon?.alpha = 220 // max 255

//                val lastPosition = binding.mainTopTabsHolder.tabCount - 1
//                if (it.position == lastPosition && config.showTabs and TAB_CALL_HISTORY > 0) {
//                    clearMissedCalls()
//                }

                if (config.openSearch) {
                    if (getCurrentFragment() is ContactsFragment) {
                        mSearchMenuItem!!.expandActionView()
                    }
                }
            }
        )
        if (!isAnySelected) {
            binding.mainTopTabsHolder.selectTab(binding.mainTopTabsHolder.getTabAt(getDefaultTab()))
        }
        storedShowTabs = config.showTabs
        config.needRestart = false
    }

    private fun setupTabs() {
        // bottom tab bar
        binding.mainTopTabsHolder.beGone()
        binding.viewPager.adapter = null
        binding.mainTabsHolder.removeAllTabs()
        tabsList.forEachIndexed { index, value ->
            if (config.showTabs and value != 0) {
                binding.mainTabsHolder.newTab().setCustomView(R.layout.bottom_tablayout_item).apply {
                    customView?.findViewById<ImageView>(R.id.tab_item_icon)?.setImageDrawable(getTabIcon(index))
                    // The bottom bar always shows its labels; "Use tab icons" only applies to the top tabs
                    customView?.findViewById<TextView>(R.id.tab_item_label)?.text = getTabLabel(index)
                    AutofitHelper.create(customView?.findViewById(R.id.tab_item_label))
                    binding.mainTabsHolder.addTab(this)
                }
            }
        }

        binding.mainTabsHolder.onTabSelectionChanged(
            tabUnselectedAction = {
                updateBottomTabItemColors(it.customView, false, getDeselectedTabDrawableIds()[it.position])
            },
            tabSelectedAction = {
                if (config.closeSearch) {
                    binding.mainMenu.closeSearch()
                } else {
                    //On tab switch, the search string is not deleted
                    //It should not start on the first startup
                    if (binding.mainMenu.isSearchOpen) getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }

                binding.viewPager.currentItem = it.position
                updateBottomTabItemColors(it.customView, true, getSelectedTabDrawableIds()[it.position])

//                val lastPosition = binding.mainTabsHolder.tabCount - 1
//                if (it.position == lastPosition && config.showTabs and TAB_CALL_HISTORY > 0) {
//                    clearMissedCalls()
//                }

                if (config.openSearch && config.showSearchBar) {
                    if (getCurrentFragment() is ContactsFragment) {
                        binding.mainMenu.requestFocusAndShowKeyboard()
                    }
                }
            }
        )

        binding.mainTabsContainer.beGoneIf(binding.mainTabsHolder.tabCount == 1)
        storedShowTabs = config.showTabs
        storedStartNameWithSurname = config.startNameWithSurname
        storedShowPhoneNumbers = config.showPhoneNumbers
    }

    // The top bar shows the current page's name rather than the app name. Resolved from the
    // fragment type, so it stays right when some tabs are hidden.
    private fun updatePageTitle() {
        val titleId = when (getCurrentFragment() ?: return) {
            is FavoritesFragment -> R.string.favorites_tab
            is RecentsFragment -> R.string.recents
            else -> R.string.contacts_tab
        }
        binding.mainMenu.updateTitle(getString(titleId))
    }

    private fun getTabLabel(position: Int): String {
        val stringId = when (position) {
            0 -> R.string.favorites_tab
            1 -> R.string.recents
            else -> R.string.contacts_tab
        }

        return resources.getString(stringId)
    }

    private fun getTabIcon(position: Int): Drawable {
        val drawableId = when (position) {
            0 -> R.drawable.ic_star_vector
            1 -> R.drawable.ic_clock_filled_vector
            else -> R.drawable.ic_person_rounded
        }
        return resources.getColoredDrawableWithColor(this@MainActivity, drawableId, getProperTextColor())!!
    }

    private fun getTabContentDescription(position: Int): String {
        val stringId = when (position) {
            0 -> R.string.favorites_tab
            1 -> R.string.call_history_tab
            else -> R.string.contacts_tab
        }

        return resources.getString(stringId)
    }

    private fun refreshItems() {
        if (isDestroyed || isFinishing) {
            return
        }

        binding.apply {
            if (viewPager.adapter == null) {
                viewPager.adapter = ViewPagerAdapter(this@MainActivity)
                // Select the wanted page and its tab together, before the first layout: no timer needed
                val wantedTab = getWantedTab()
                viewPager.setCurrentItem(wantedTab, false)
                val tabsHolder = if (config.bottomNavigationBar) mainTabsHolder else mainTopTabsHolder
                tabsHolder.getTabAt(wantedTab)?.select()
                viewPager.onGlobalLayout {
                    refreshFragments()
                    // Fragments exist only after the first layout: the menu and title of the initially selected tab
                    // can only be derived now (the old delayed tab selection used to refresh them).
                    refreshMenuItems()
                    updatePageTitle()
                }
            } else {
                refreshFragments()
            }
        }
    }

    private fun launchDialpad() {
        Intent(applicationContext, DialpadActivity::class.java).apply {
            startActivity(this)
        }
    }

    fun refreshFragments() {
        getContactsFragment()?.refreshItems()
        getFavoritesFragment()?.refreshItems()
        getRecentsFragment()?.refreshItems()
    }

    private fun getAllFragments(): ArrayList<MyViewPagerFragment<*>?> {
        val showTabs = config.showTabs
        val fragments = arrayListOf<MyViewPagerFragment<*>?>()

        if (showTabs and TAB_FAVORITES > 0) {
            fragments.add(getFavoritesFragment())
        }

        if (showTabs and TAB_CALL_HISTORY > 0) {
            fragments.add(getRecentsFragment())
        }

        if (showTabs and TAB_CONTACTS > 0) {
            fragments.add(getContactsFragment())
        }

        return fragments
    }

    private fun getCurrentFragment(): MyViewPagerFragment<*>? = getAllFragments().getOrNull(binding.viewPager.currentItem)

    private fun getContactsFragment(): ContactsFragment? = findViewById(R.id.contacts_fragment)

    private fun getFavoritesFragment(): FavoritesFragment? = findViewById(R.id.favorites_fragment)

    private fun getRecentsFragment(): RecentsFragment? = findViewById(R.id.recents_fragment)

    private fun getWantedTab(): Int {
        // open the Recents tab if we got here by clicking a missed call notification
        if (intent.action == Intent.ACTION_VIEW && config.showTabs and TAB_CALL_HISTORY > 0) {
            return if (config.showTabs and TAB_FAVORITES > 0) 1 else 0 // Recents follows Favorites, if shown
        }
        return getDefaultTab()
    }

    private fun getDefaultTab(): Int {
        val showTabsMask = config.showTabs
        val mainTabsHolder = if (config.bottomNavigationBar) binding.mainTabsHolder else binding.mainTopTabsHolder
        return when (config.defaultTab) {
            TAB_LAST_USED -> if (config.lastUsedViewPagerPage < mainTabsHolder.tabCount) config.lastUsedViewPagerPage else 0
            TAB_FAVORITES -> 0
            TAB_CALL_HISTORY -> if (showTabsMask and TAB_FAVORITES > 0) 1 else 0
            else -> {
                if (showTabsMask and TAB_CONTACTS > 0) {
                    if (showTabsMask and TAB_FAVORITES > 0) {
                        if (showTabsMask and TAB_CALL_HISTORY > 0) {
                            2
                        } else {
                            1
                        }
                    } else {
                        if (showTabsMask and TAB_CALL_HISTORY > 0) {
                            1
                        } else {
                            0
                        }
                    }
                } else {
                    0
                }
            }
        }
    }

    private fun launchSettings() {
        binding.mainMenu.closeSearch()
        closeSearch()
        hideKeyboard()
        startActivity(Intent(applicationContext, SettingsActivity::class.java))
    }

    private fun showSortingDialog(showCustomSorting: Boolean) {
        ChangeSortingDialog(this, showCustomSorting) {
            getFavoritesFragment()?.refreshItems {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    private fun showFilterDialog() {
        FilterContactSourcesDialog(this) {
            getFavoritesFragment()?.refreshItems {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            getContactsFragment()?.refreshItems {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }

            config.needUpdateRecents = true
            getRecentsFragment()?.refreshItems {
                if (isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(searchQuery)
                }
                if (binding.mainMenu.isSearchOpen) {
                    getCurrentFragment()?.onSearchQueryChanged(binding.mainMenu.getCurrentQuery())
                }
            }
        }
    }

    fun cacheFavorites(contacts: List<Contact>) {
        cachedFavorites = ArrayList(contacts)
        createContactShortcuts()
    }

    private fun setupSecondaryLanguage() {
        DialpadT9.ensureInitialized(this)
    }

    @Subscribe(threadMode = ThreadMode.MAIN)
    fun refreshCallLog(event: Events.RefreshCallLog) {
        // The call-log entry is written a moment after this event: the repository debounces it with the observer's
        // notification and the listener (or the next resume) does the single refresh.
        ContactsRepository.markDirty(contactsChanged = false)
    }

    private fun refreshAfterRepositoryChange() {
        seenRepositoryVersion = ContactsRepository.version
        config.needUpdateRecents = true
        if (isFiltering()) refreshDuringSearch() else refreshFragments()
    }

    // A search with text in it. An open but empty one (the Contacts tab focuses it on open) filters nothing, so the lists
    // must not wait for it to be closed or cleared.
    private fun isFiltering(): Boolean =
        (binding.mainMenu.isSearchOpen && binding.mainMenu.getCurrentQuery().isNotEmpty()) || (isSearchOpen && searchQuery.isNotEmpty())

    // An open search keeps its filtered contact lists; only the recents reload (and re-run the query). The rest is
    // applied once the search is closed or cleared.
    private fun refreshDuringSearch() {
        getRecentsFragment()?.refreshItems(needUpdate = true)
        refreshPendingAfterSearch = true
    }

    // A change that arrived during a search is applied once the search closes.
    private fun applyRefreshPendingAfterSearch() {
        applyDisplaySettings()
        if (!refreshPendingAfterSearch) return
        refreshPendingAfterSearch = false
        refreshFragments()
    }

    // Settings the row adapters are built from (see displaySettingsKey): when one changed in Settings the adapters are
    // rebuilt; the data, the open tab and the scroll position stay. Deferred while a search is open.
    private fun applyDisplaySettings() {
        if (binding.mainMenu.isSearchOpen || isSearchOpen) return
        val key = displaySettingsKey()
        if (key == storedDisplaySettings) return
        val changed = storedDisplaySettings.isNotEmpty()
        storedDisplaySettings = key
        if (changed) getAllFragments().forEach { it?.rebuildAdapter() }
    }

    // Settings that change what the contact lists contain or how they are ordered, without a restart.
    private fun listSettingsKey(): String = with(config) {
        "$sorting|$startNameWithSurname|$mergeDuplicateContacts|$showNicknameInsteadNames|$sortingSymbolsFirst|$ignoredContactSources"
    }

    private fun closeSearch() {
        if (isSearchOpen) {
            getAllFragments().forEach {
                it?.onSearchQueryChanged("")
            }
            mSearchMenuItem?.collapseActionView()
        }
    }

    private fun checkWhatsNewDialog() {
        whatsNewList().apply {
            checkWhatsNew(this, BuildConfig.VERSION_CODE)
        }
    }

    private val callCallback = object : CallManagerListener {
        override fun onStateChanged() {
            updateState()
        }

        override fun onAudioStateChanged(audioState: AudioRoute) {
        }

        override fun onPrimaryCallChanged(call: Call) {
            updateState()
        }

        override fun onMuteChanged(isMuted: Boolean) {
        }
    }

    private fun updateState() {
        val phoneState = CallManager.getPhoneState()
        binding.mainCallButton.isClickable = phoneState !is NoCall
        callGlassAnimation?.dispose()
        when (phoneState) {
            is SingleCall -> {
                callGlassAnimation = RxAnimation.together(
                    binding.mainCallGlass.scale(1.1f),
                    binding.mainCallGlass.fadeIn(duration = 260),
                ).andThen(
                    binding.mainCallGlass.scale(1f)
                ).subscribe()
//                val state = phoneState.call.getStateCompat()
//                if (state == Call.STATE_RINGING) {
//                }
            }

            is TwoCalls -> { }

            else -> {
                callGlassAnimation = RxAnimation.together(
                    binding.mainCallGlass.scale(0.6f),
                    binding.mainCallGlass.fadeOut(duration = 360),
                ).subscribe()
            }
        }
    }

    private fun checkErrorDialog() {
        if (baseConfig.showErrorDialog) {
            if (baseConfig.lastError != "") {
                ConfirmationAdvancedDialog(
                    this,
                    "An error occurred while the application was running. Please send us this error so we can fix it.",
                    positive = R.string.send_email,
                    negative = R.string.do_not_show_again,
                ) {
                    if (it) {
                        val appName = getString(R.string.app_name)
                        val versionName = BuildConfig.VERSION_NAME
                        val body = "$appName($versionName) : LastError"
                        val address = getMyMailString()
                        val lastError = baseConfig.lastError

                        val emailIntent = Intent(ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
                            putExtra(Intent.EXTRA_SUBJECT, body)
                            putExtra(Intent.EXTRA_TEXT, lastError)

                            // set the type for better compatibility
                            type = "message/rfc822"
                        }

                        try {
                            startActivity(Intent.createChooser(emailIntent, "Send email"))
                        } catch (_: ActivityNotFoundException) {
                            toast(R.string.no_app_found)
                        } catch (e: Exception) {
                            showErrorToast(e)
                        }

                        baseConfig.lastError = ""
                    } else {
                        baseConfig.showErrorDialog = false
                    }
                }
            }
        }
    }
}
