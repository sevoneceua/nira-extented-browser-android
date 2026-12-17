package com.prirai.android.nira.browser.tabs

/**
 * The two native pages a tab can show instead of web content. Neither can be loaded by the
 * engine; the home view is drawn over it (see BrowserFragment.updateContentVisibility).
 *
 *  - [INFO]: the profile's control page. Always the first tab, cannot be closed, never navigates
 *    away, has no links: the profile card, the checks, the information block.
 *  - [NEW_TAB]: what every "new tab" shows: recent pages, shortcuts, library links. A tab like any
 *    other: it navigates in place and can be closed.
 */
object HomePages {
    const val NEW_TAB = "about:homepage"
    const val INFO = "about:info"

    fun isInfo(url: String?): Boolean = url == INFO

    /** Either native page: the engine view stays empty underneath. */
    fun isHome(url: String?): Boolean = url == NEW_TAB || url == INFO
}
