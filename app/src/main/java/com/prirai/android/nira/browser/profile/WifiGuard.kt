package com.prirai.android.nira.browser.profile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Keeps a profile that is limited to some Wi-Fi networks inside them: while the phone is not on one
 * of the profile's networks, the gateway refuses every connection (and the open ones are cut), and
 * the browser shows a blocking page. Starts blocked, so nothing passes before the first answer
 * about the network. Runs in the profile's process.
 *
 * Reading a network's name needs the location permission (and Location switched on): without it
 * the name is unreadable and the profile stays blocked, which is the safe side.
 */
object WifiGuard {
    sealed interface State {
        /** The profile is not limited to Wi-Fi networks. */
        data object Unrestricted : State
        data class Allowed(val ssid: String) : State
        data class Blocked(val reason: WifiRules.Reason, val ssid: String?) : State
    }

    private val _state = MutableStateFlow<State>(State.Unrestricted)
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile private var allowed: List<String> = emptyList()
    private val wifi = HashMap<Network, String?>()
    private var callback: ConnectivityManager.NetworkCallback? = null

    /** Why a connection is refused right now, or null when it may pass. */
    fun blockReason(): String? = (state.value as? State.Blocked)?.let { "not on an allowed Wi-Fi network (${it.reason})" }

    fun start(context: Context, profile: BrowserProfile) {
        if (!profile.wifiOnly) return
        val app = context.applicationContext
        allowed = profile.allowedWifi
        _state.value = State.Blocked(WifiRules.Reason.NO_WIFI, null) // closed until the first answer
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        fun update(network: Network, caps: NetworkCapabilities?) {
            synchronized(wifi) { wifi[network] = ssidOf(app, caps) }
            recompute()
        }

        fun lost(network: Network) {
            synchronized(wifi) { wifi.remove(network) }
            recompute()
        }

        val cb: ConnectivityManager.NetworkCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update(network, caps)
                override fun onLost(network: Network) = lost(network)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = update(network, caps)
                override fun onLost(network: Network) = lost(network)
            }
        }
        callback = cb
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                cb,
            )
        } catch (e: Exception) {
            // no way to tell where the phone is: stay blocked
        }
    }

    private fun recompute() {
        val connected = synchronized(wifi) { wifi.values.toList() }
        val next: State = when (val d = WifiRules.decide(allowed, connected)) {
            is WifiRules.Decision.Allowed -> State.Allowed(d.ssid)
            is WifiRules.Decision.Blocked -> State.Blocked(d.reason, d.ssid)
        }
        val was = _state.value
        _state.value = next
        // the network changed to one that is not allowed: connections already open are cut
        if (next is State.Blocked && was !is State.Blocked) ProfileRuntime.dropConnections()
    }

    private fun ssidOf(context: Context, caps: NetworkCapabilities?): String? {
        val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) (caps?.transportInfo as? WifiInfo)?.ssid else null
        return WifiRules.normalizeSsid(fromCaps) ?: WifiRules.normalizeSsid(legacySsid(context))
    }

    @Suppress("DEPRECATION")
    private fun legacySsid(context: Context): String? = try {
        (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).connectionInfo?.ssid
    } catch (e: Exception) {
        null
    }

    fun hasLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** The name of the Wi-Fi network the phone is on now (for the "add current network" button), or null. */
    fun currentSsid(context: Context): String? =
        if (hasLocationPermission(context)) WifiRules.normalizeSsid(legacySsid(context)) else null
}
