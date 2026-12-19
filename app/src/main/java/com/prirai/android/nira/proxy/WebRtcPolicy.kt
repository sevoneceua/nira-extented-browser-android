package com.prirai.android.nira.proxy

/**
 * What a profile does about WebRTC. WebRTC can tell a site the device's real address over UDP,
 * around any proxy, so each mode keeps the engine itself from using a direct path:
 *
 *  - [REPLACE]: WebRTC exists and works as far as a proxy allows (only through the proxy), and the
 *    addresses a page can read are the proxy's exit address instead of the real ones - a site
 *    that checks sees an ordinary browser behind that address, not a browser with WebRTC missing.
 *  - [DISABLED]: no WebRTC at all (the API is absent; some sites notice that).
 *  - [REAL]: the engine's own behaviour; with a proxy this reveals the real address.
 */
enum class WebRtcMode(val id: String) {
    REPLACE("replace"),
    DISABLED("disabled"),
    REAL("real"),
    ;

    companion object {
        fun of(id: String): WebRtcMode? = entries.firstOrNull { it.id == id }
    }
}

object WebRtcPolicy {
    /** The profile's choice; the default is "replace" for a profile with proxies, the engine's own without. */
    fun mode(setting: String, hasProxies: Boolean): WebRtcMode =
        WebRtcMode.of(setting) ?: if (hasProxies) WebRtcMode.REPLACE else WebRtcMode.REAL

    /** Engine preferences for the mode (merged into the Gecko config file at start). */
    fun prefs(mode: WebRtcMode, hasProxies: Boolean): Map<String, Any> = when (mode) {
        WebRtcMode.DISABLED -> mapOf("media.peerconnection.enabled" to false)
        WebRtcMode.REAL -> emptyMap()
        // Nothing the engine gathers can be a real address: no local addresses, one address only,
        // and everything through the proxy when there is one. What the page reads is made up in
        // the page (see assets/extensions/niraex-identity/webrtc.js).
        WebRtcMode.REPLACE -> if (hasProxies) {
            mapOf(
                "media.peerconnection.enabled" to true,
                "media.peerconnection.ice.default_address_only" to true,
                "media.peerconnection.ice.no_host" to true,
                "media.peerconnection.ice.proxy_only_if_behind_proxy" to true,
                "media.peerconnection.ice.obfuscate_host_addresses" to true,
            )
        } else {
            emptyMap()
        }
    }
}
