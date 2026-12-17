package com.prirai.android.nira.browser.tabs

import android.os.Handler
import android.os.Looper
import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.EngineAction
import mozilla.components.browser.state.action.TabListAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/**
 * The Info page ([HomePages.INFO], the profile's control page) is pinned:
 *  - anything the user opens from it (address bar, search, bookmark, link) opens in a NEW tab and
 *    the page stays where it is;
 *  - it cannot be closed: removing it - alone, in a group of tabs, or with "close all" - leaves it
 *    in the store, and the rest is removed as asked.
 * Applies to normal tabs of every profile, including the default one; private tabs are untouched.
 * The New Tab page ([HomePages.NEW_TAB]) is an ordinary tab and is not affected.
 */
class StartPageLockMiddleware(
    private val openInNewTab: (url: String, contextId: String?) -> Unit,
) : Middleware<BrowserState, BrowserAction> {

    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        when (action) {
            is EngineAction.LoadUrlAction -> {
                val tab = store.state.findTab(action.tabId)
                if (tab != null && !tab.content.private && HomePages.isInfo(tab.content.url) && action.url != START_URL) {
                    val target = action.url
                    val contextId = tab.contextId
                    // do the work outside of the store's dispatch
                    Handler(Looper.getMainLooper()).post { openInNewTab(target, contextId) }
                    return
                }
            }

            is TabListAction.RemoveTabAction -> if (isInfoTab(store.state, action.tabId)) return

            is TabListAction.RemoveTabsAction -> {
                val kept = action.tabIds.filterNot { isInfoTab(store.state, it) }
                if (kept.size != action.tabIds.size) {
                    if (kept.isNotEmpty()) next(action.copy(tabIds = kept))
                    return
                }
            }

            is TabListAction.RemoveAllNormalTabsAction -> {
                val others = store.state.tabs.filter { !it.content.private && !HomePages.isInfo(it.content.url) }
                if (others.size != store.state.tabs.count { !it.content.private }) {
                    if (others.isNotEmpty()) next(TabListAction.RemoveTabsAction(others.map { it.id }))
                    return
                }
            }

            is TabListAction.RemoveAllTabsAction -> {
                val others = store.state.tabs.filter { !HomePages.isInfo(it.content.url) }
                if (others.size != store.state.tabs.size) {
                    if (others.isNotEmpty()) next(TabListAction.RemoveTabsAction(others.map { it.id }))
                    return
                }
            }

            else -> Unit
        }
        next(action)
    }

    private fun isInfoTab(state: BrowserState, tabId: String): Boolean {
        val tab = state.findTab(tabId) ?: return false
        return !tab.content.private && HomePages.isInfo(tab.content.url)
    }

    companion object {
        const val START_URL = HomePages.INFO
    }
}
