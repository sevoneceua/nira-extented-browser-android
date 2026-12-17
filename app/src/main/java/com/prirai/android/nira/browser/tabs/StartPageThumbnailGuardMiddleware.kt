package com.prirai.android.nira.browser.tabs

import mozilla.components.browser.state.action.BrowserAction
import mozilla.components.browser.state.action.ContentAction
import mozilla.components.browser.state.selector.findTab
import mozilla.components.browser.state.state.BrowserState
import mozilla.components.lib.state.Middleware
import mozilla.components.lib.state.Store

/**
 * Keeps other tabs' pictures out of the start page's thumbnail.
 *
 * The stock `BrowserThumbnails` feature screenshots whatever the engine view shows and files the
 * bitmap under *whatever tab is selected when the screenshot comes back*. The start page
 * (about:homepage) is native UI with no engine content of its own, so while it is selected the
 * engine view still holds the page of the tab the user came from - and that page became the start
 * page's thumbnail: "a screenshot of some arbitrary other tab".
 *
 * Every store-dispatched [ContentAction.UpdateThumbnailAction] for a start page is therefore
 * dropped here, before the thumbnails middleware sees it. The start page's own thumbnail is drawn
 * from its native view and saved straight to the thumbnail storage (ComposeHomeFragment), which
 * does not go through the store and so is not affected.
 */
class StartPageThumbnailGuardMiddleware : Middleware<BrowserState, BrowserAction> {
    override fun invoke(
        store: Store<BrowserState, BrowserAction>,
        next: (BrowserAction) -> Unit,
        action: BrowserAction,
    ) {
        if (action is ContentAction.UpdateThumbnailAction) {
            val tab = store.state.findTab(action.sessionId)
            if (tab != null && tab.content.url == StartPageLockMiddleware.START_URL) return
        }
        next(action)
    }
}
