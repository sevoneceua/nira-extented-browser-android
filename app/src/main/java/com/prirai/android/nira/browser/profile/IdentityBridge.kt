package com.prirai.android.nira.browser.profile

import android.os.Handler
import android.os.Looper
import android.util.Log
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension

/**
 * Hands the profile's configuration (WebRTC mode and the exit address a page is to see) to the
 * `niraex-identity` built-in extension over its native port, whenever the port connects and
 * whenever the exit address is found again.
 */
object IdentityBridge {
    const val EXTENSION_ID = "niraex-identity@niraex.local"
    const val EXTENSION_URL = "resource://android/assets/extensions/niraex-identity/"
    private const val PORT_NAME = "niraex.identity"
    private const val TAG = "IdentityBridge"

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var port: Port? = null

    /** Called once the built-in extension is installed. */
    fun attach(extension: WebExtension) {
        val handler = object : MessageHandler {
            override fun onPortConnected(port: Port) {
                // keep a reference: without it the port of a background script can be collected
                this@IdentityBridge.port = port
                push()
            }

            override fun onPortDisconnected(port: Port) {
                if (this@IdentityBridge.port === port) this@IdentityBridge.port = null
            }
        }
        extension.registerBackgroundMessageHandler(PORT_NAME, handler)
    }

    /** Sends the current configuration; a no-op until the extension has connected. Any thread. */
    fun push() {
        main.post {
            val p = port ?: return@post
            try {
                p.postMessage(IdentityConfig.build(ProfileRuntime.profile, ProfileRuntime.lastKnownExitIp))
            } catch (t: Throwable) {
                Log.w(TAG, "postMessage failed", t)
            }
        }
    }
}
