package com.prirai.android.nira.browser.tabs

import android.os.Handler
import android.os.Looper
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.browser.state.state.createTab
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps the Info page ([HomePages.INFO], the profile's control page) where it belongs. It is the
 * one thing the user must always find in a profile, so the rules are not left to the callers:
 *
 *  - **There is exactly one and it is first.** After every change of the tab list (and of a tab's
 *    URL) the store is checked: a missing Info tab is created, a second one is removed, and it is
 *    moved to the front of the normal tabs. Needs [arm] first, so that nothing is created before
 *    the saved tabs are restored (they may contain it).
 *  - **It cannot be closed.** Removing it - alone, in a group of tabs, or with "close all" - leaves
 *    it in the store; the rest is removed as asked.
 *  - **It never navigates.** Whatever is loaded while it is selected (address bar, search, a link)
 *    opens in a NEW tab and the page stays.
 *  - **The engine never sees it.** The engine does not know the page; a load of [HomePages.INFO] is
 *    dropped (from another tab it selects the Info tab instead). The tab exists only in the state.
 *
 * Applies to normal tabs of every profile, including the default one; private tabs are untouched.
 * The New Tab page ([HomePages.NEW_TAB]) is an ordinary tab and is not affected.
 */
class StartPageLockMiddleware(
    private val openInNewTab: (url: String, contextId: String?) -> Unit,
    private val contextIdForInfoTab: () -> String?,
) : Middleware<BrowserState, BrowserAction> {

    private val main = Handler(Looper.getMainLooper())
    private val enforcePending = AtomicBoolean(false)

    @Volatile private var armed = false

    /** The id of an Info tab that is being replaced on purpose (its removal is let through). */
    @Volatile private var replacing: String? = null

    private val events = java.util.concurrent.ConcurrentLinkedDeque<String>()

    private fun log(message: String) {
        events.addLast(java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + message)
        while (events.size > 12) events.pollFirst()
    }

    init {
        instance = this
    }

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        when (action) {
            is EngineAction.LoadUrlAction -> {
                val tab = store.state.findTab(action.tabId)
                if (action.url == START_URL) {
                    // Never to the engine. From the Info tab itself it is its own initial load,
                    // from any other tab it is somebody asking for the Info page.
                    if (tab != null && !isInfoTab(store.state, tab.id)) main.post { showInfo(store) }
                    return
                }
                if (tab != null && isInfoTab(store.state, tab.id)) {
                    val target = action.url
                    val contextId = tab.contextId
                    // do the work outside of the store's dispatch
                    main.post { openInNewTab(target, contextId) }
                    return
                }
            }

            is TabListAction.RemoveTabAction -> if (action.tabId != replacing && isInfoTab(store.state, action.tabId)) return

            is TabListAction.RemoveTabsAction -> {
                val kept = action.tabIds.filterNot { isInfoTab(store.state, it) }
                if (kept.size != action.tabIds.size) {
                    if (kept.isNotEmpty()) next(action.copy(tabIds = kept))
                    return
                }
            }

            is TabListAction.RemoveAllNormalTabsAction -> {
                val info = primaryInfoId(store.state)
                if (info != null) {
                    val others = store.state.tabs.filter { !it.content.private && it.id != info }
                    if (others.isNotEmpty()) next(TabListAction.RemoveTabsAction(others.map { it.id }))
                    return
                }
            }

            is TabListAction.RemoveAllTabsAction -> {
                val info = primaryInfoId(store.state)
                if (info != null) {
                    val others = store.state.tabs.filter { it.id != info }
                    if (others.isNotEmpty()) next(TabListAction.RemoveTabsAction(others.map { it.id }))
                    return
                }
            }

            else -> Unit
        }
        next(action)
        if (action is TabListAction || action is ContentAction.UpdateUrlAction) scheduleEnforce(store)
    }

    /** The one Info tab: the first normal tab at [HomePages.INFO]. Any further one is a duplicate. */
    private fun primaryInfoId(state: BrowserState): String? =
        state.tabs.firstOrNull { !it.content.private && HomePages.isInfo(it.content.url) }?.id

    private fun isInfoTab(state: BrowserState, tabId: String): Boolean = tabId == primaryInfoId(state)

    private fun scheduleEnforce(store: Store<BrowserState, BrowserAction>) {
        if (armed && enforcePending.compareAndSet(false, true)) {
            main.post {
                enforcePending.set(false)
                enforce(store)
            }
        }
    }

    private fun enforce(store: Store<BrowserState, BrowserAction>) {
        if (!armed) return
        val state = store.state
        val normal = state.tabs.filter { !it.content.private }
        val infos = normal.filter { HomePages.isInfo(it.content.url) }
        // the container the profile's tab list shows: that of the other tabs
        val container = HomePages.containerFor(
            normal.filter { !HomePages.isInfo(it.content.url) }.map { it.contextId },
            contextIdForInfoTab(),
        )
        if (infos.isNotEmpty() && infos.first().contextId != container) {
            // an Info tab in another container is not in this profile's tab list: replace it
            log("Info tab was in container ${infos.first().contextId}, the tabs are in $container: replaced")
            val wrong = infos.first().id
            val wasSelected = state.selectedTabId == wrong
            replacing = wrong
            try {
                store.dispatch(TabListAction.RemoveTabAction(wrong))
            } finally {
                replacing = null
            }
            enforce(store)
            if (wasSelected) main.post { showInfo(store) }
            return
        }
        if (infos.isEmpty()) {
            val tab = createTab(url = START_URL, private = false, contextId = container)
            log("created the Info tab (${normal.size} other tabs, container $container)")
            store.dispatch(TabListAction.AddTabAction(tab, select = state.selectedTabId == null))
            normal.firstOrNull()?.let { first ->
                store.dispatch(TabListAction.MoveTabsAction(listOf(tab.id), first.id, false))
            }
            return
        }
        // a duplicate is not the primary one, so the removal guard lets it go
        if (infos.size > 1) log("removed ${infos.size - 1} extra Info tab(s)")
        infos.drop(1).forEach { store.dispatch(TabListAction.RemoveTabAction(it.id)) }
        val first = normal.first()
        if (first.id != infos.first().id) {
            log("moved the Info tab to the front")
            store.dispatch(TabListAction.MoveTabsAction(listOf(infos.first().id), first.id, false))
        }
    }

    private fun diagnose(store: Store<BrowserState, BrowserAction>): String {
        val normal = store.state.tabs.filter { !it.content.private }
        val index = normal.indexOfFirst { HomePages.isInfo(it.content.url) }
        val infos = normal.count { HomePages.isInfo(it.content.url) }
        val where = if (index < 0) "MISSING" else "tab ${index + 1} of ${normal.size}" + if (infos > 1) ", $infos copies" else ""
        val infoContainer = normal.firstOrNull { HomePages.isInfo(it.content.url) }?.contextId
        val others = normal.filter { !HomePages.isInfo(it.content.url) }.groupingBy { it.contextId }.eachCount()
        return "rules ${if (armed) "on" else "OFF"}; Info page: $where, container $infoContainer, other tabs $others; " +
            events.joinToString(" | ").ifEmpty { "no events" }
    }

    private fun showInfo(store: Store<BrowserState, BrowserAction>): Boolean {
        if (primaryInfoId(store.state) == null) {
            // somebody asks for it while the rules are not on yet: switch them on and create it
            if (!armed) log("armed by a request for the Info page")
            armed = true
            enforce(store)
        }
        val id = primaryInfoId(store.state) ?: return false
        if (store.state.selectedTabId != id) store.dispatch(TabListAction.SelectTabAction(id))
        return store.state.selectedTabId == id
    }

    companion object {
        const val START_URL = HomePages.INFO

        @Volatile private var instance: StartPageLockMiddleware? = null

        /**
         * Switches the guarantees on (call once the saved tabs are restored, on the main thread)
         * and applies them at once: creates the Info tab when it is missing.
         */
        fun arm(store: Store<BrowserState, BrowserAction>) {
            val m = instance ?: return
            m.armed = true
            m.log("rules on")
            m.enforce(store)
        }

        /** Selects the Info tab (creating it if it is somehow missing). Main thread. True if it is shown. */
        fun showInfoPage(store: Store<BrowserState, BrowserAction>): Boolean = instance?.showInfo(store) ?: false

        /** A line for the event log (used by the code around: a failed restore). */
        fun note(message: String) {
            instance?.log(message)
        }

        /** A one-line account of the guard's state, for the profile card and for errors. */
        fun describe(store: Store<BrowserState, BrowserAction>): String = instance?.diagnose(store) ?: "rules not created"
    }
}
