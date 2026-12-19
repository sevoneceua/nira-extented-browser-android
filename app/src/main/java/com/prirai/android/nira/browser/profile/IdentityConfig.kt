package com.prirai.android.nira.browser.profile

import com.prirai.android.nira.proxy.WebRtcMode
import com.prirai.android.nira.proxy.WebRtcPolicy
import org.json.JSONObject

/**
 * What the identity extension (assets/extensions/niraex-identity) is told about the profile: the
 * WebRTC mode and the address a page is to see, so the pages' values and the profile's proxy agree.
 */
object IdentityConfig {
    fun build(profile: BrowserProfile?, liveExitIp: String?): JSONObject {
        val hasProxies = profile?.proxies?.isNotEmpty() == true
        val mode = WebRtcPolicy.mode(profile?.webrtc.orEmpty(), hasProxies)
        // the live lookup is newer than the one done at launch
        val ip = (liveExitIp ?: profile?.detectedExitIp).orEmpty()
        return JSONObject().apply {
            put("type", "config")
            put(
                "webrtc",
                JSONObject().apply {
                    // without a proxy the exit address is the real one: nothing to substitute
                    put("mode", if (mode == WebRtcMode.REPLACE && !hasProxies) WebRtcMode.REAL.id else mode.id)
                    put("ip", ip)
                },
            )
        }
    }
}
