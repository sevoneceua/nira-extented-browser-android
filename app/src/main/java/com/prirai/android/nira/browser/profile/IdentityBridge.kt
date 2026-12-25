package com.prirai.android.nira.browser.profile

import android.os.Handler
import android.os.Looper
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONObject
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

    private val _connected = MutableStateFlow(false)

    /** The extension's background page is connected to the app. */
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _stages = MutableStateFlow<Map<String, String>>(emptyMap())

    /** What the page-world script reported since the process started: stage -> detail. */
    val stages: StateFlow<Map<String, String>> = _stages.asStateFlow()

    /** Called once the built-in extension is installed. */
    fun attach(extension: WebExtension) {
        val handler = object : MessageHandler {
            override fun onPortConnected(port: Port) {
                // keep a reference: without it the port of a background script can be collected
                this@IdentityBridge.port = port
                _connected.value = true
                push()
            }

            override fun onPortDisconnected(port: Port) {
                if (this@IdentityBridge.port === port) {
                    this@IdentityBridge.port = null
                    _connected.value = false
                }
            }

            override fun onPortMessage(message: Any, port: Port) {
                val json = (message as? JSONObject) ?: runCatching { JSONObject(message.toString()) }.getOrNull() ?: return
                if (json.optString("type") != "status") return
                val stage = json.optString("stage")
                if (stage.isEmpty()) return
                _stages.update { it + (stage to json.optString("detail")) }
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
