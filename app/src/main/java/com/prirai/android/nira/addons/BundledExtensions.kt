package com.prirai.android.nira.addons

import android.content.Context
import com.prirai.android.nira.ext.components
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Extensions shipped inside the app (installed as built-ins into every profile's engine). */
object BundledExtensions {
    const val UBLOCK_ID = "uBlock0@raymondhill.net"
    const val UBLOCK_URL = "resource://android/assets/extensions/ublock-origin/"
    private const val UBLOCK_AMO_URL = "https://addons.mozilla.org/firefox/downloads/latest/ublock-origin/"

    private val _ublock = MutableStateFlow("starting")
    /** Human-readable install state of uBlock Origin, shown on the profile page. */
    val ublockStatus: StateFlow<String> = _ublock.asStateFlow()

    fun setUblock(text: String) {
        _ublock.value = text
    }

    /** Installs the bundled copy; if the engine refuses it, falls back to addons.mozilla.org. */
    suspend fun installUblock(context: Context) {
        val app = context.applicationContext
        setUblock("installing")
        try {
            app.components.engine.installBuiltInWebExtension(
                url = UBLOCK_URL,
                id = UBLOCK_ID,
                onSuccess = { setUblock("ok (built in)") },
                onError = { err ->
                    setUblock("built-in failed: ${err.javaClass.simpleName}: ${err.message?.take(140)}")
                    android.util.Log.e("uBlock", "built-in install failed", err)
                },
            )
        } catch (e: Exception) {
            setUblock("built-in failed: ${e.javaClass.simpleName}: ${e.message?.take(140)}")
        }
        // give a failed built-in install and the loading of installed extensions time to settle
        delay(10_000)
        if (_ublock.value.startsWith("built-in failed") && !app.components.store.state.extensions.containsKey(UBLOCK_ID)) {
            setUblock("installing from addons.mozilla.org")
            try {
                app.components.engine.installWebExtension(
                    url = UBLOCK_AMO_URL,
                    onSuccess = { setUblock("ok (installed from addons.mozilla.org)") },
                    onError = { err -> setUblock("install failed: ${err.javaClass.simpleName}: ${err.message?.take(140)}") },
                )
            } catch (e: Exception) {
                setUblock("install failed: ${e.javaClass.simpleName}")
            }
        }
    }
}
