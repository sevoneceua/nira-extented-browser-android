package com.prirai.android.nira.browser.tabs

/**
 * The two native pages a tab can show instead of web content. Neither is ever loaded by the
 * engine (it does not know them): the tab only carries the URL in its state and the home view is
 * drawn over the empty engine view (see BrowserFragment.updateContentVisibility).
 *
 *  - [INFO]: the profile's control page. Always the first tab, exactly one, cannot be closed,
 *    never navigates away, has no links: the profile card, the checks, the information block.
 *  - [NEW_TAB]: what every "new tab" shows: recent pages, shortcuts, library links. A tab like any
 *    other: it navigates in place and can be closed.
 */
object HomePages {
    const val NEW_TAB = "about:homepage"
    const val INFO = "about:info"

    fun isInfo(url: String?): Boolean = url == INFO

    /** Either native page: the engine view stays empty underneath. */
    fun isHome(url: String?): Boolean = url == NEW_TAB || url == INFO

    private val ABOUT_URL = Regex("^about:[a-z0-9._-]+(\\?.*)?(#.*)?$", RegexOption.IGNORE_CASE)

    /**
     * What typed (or pasted) text means when it names one of our native pages: the canonical URL
     * [INFO] or [NEW_TAB], otherwise null. Case, surrounding blanks and a trailing slash do not
     * matter; "about:home" and "about:newtab" are the names people (and Firefox) know for the new
     * tab page.
     */
    fun parse(input: String?): String? {
        val text = input?.trim()?.trimEnd('/')?.lowercase() ?: return null
        return when (text) {
            INFO -> INFO
            NEW_TAB, "about:home", "about:newtab" -> NEW_TAB
            else -> null
        }
    }

    /**
     * The container (contextId) the Info tab must carry. The tab list of a profile shows only the
     * tabs of that profile's container, so the Info tab must be in the one the other tabs are in -
     * whatever the profile object says: a tab in another container exists in the store but is not
     * in the list ("the Info page is gone"). [others] are the containers of the profile's other
     * normal tabs; the most common one wins (ties: the first seen); with no other tab, [fallback].
     */
    fun containerFor(others: List<String?>, fallback: String?): String? {
        if (others.isEmpty()) return fallback
        val counts = LinkedHashMap<String?, Int>()
        for (c in others) counts[c] = (counts[c] ?: 0) + 1
        return counts.maxByOrNull { it.value }!!.key
    }

    /**
     * An "about:something" address typed or pasted into the address bar. It is an address, never
     * a search: it is loaded as typed (adding "https://" in front would break it).
     */
    fun isAboutAddress(input: String?): Boolean = input != null && ABOUT_URL.matches(input.trim())
}
