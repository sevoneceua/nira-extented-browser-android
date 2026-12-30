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
import android.os.Handler
import android.os.Looper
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
    @Volatile private var defaultCellular = false
    private val wifi = HashMap<Network, String?>()
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var defaultCallback: ConnectivityManager.NetworkCallback? = null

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

        // Where Android actually sends the traffic: an allowed Wi-Fi without internet makes the
        // phone fall back to mobile data, which is a way out of the limit.
        val defaultCb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                defaultCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                recompute()
            }

            override fun onLost(network: Network) {
                defaultCellular = false
                recompute()
            }
        }
        defaultCallback = defaultCb
        try {
            cm.registerDefaultNetworkCallback(defaultCb)
        } catch (e: Exception) {
            // the Wi-Fi callback alone still guards the profile
        }
    }

    private fun recompute() {
        val connected = synchronized(wifi) { wifi.values.toList() }
        val next: State = when (val d = WifiRules.decide(allowed, connected, defaultCellular)) {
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

    class SsidReading(val ssid: String?, val details: String)

    /**
     * The name of the Wi-Fi network the phone is on now, asked the way Android 12+ wants it (a
     * network callback that is allowed to see location-sensitive fields), with the old call as a
     * fallback. [onResult] is called once, on the main thread; when the name cannot be read it says why.
     */
    fun readCurrentSsid(context: Context, timeoutMs: Long = 2500, onResult: (SsidReading) -> Unit) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val finished = java.util.concurrent.atomic.AtomicBoolean(false)
        var cb: ConnectivityManager.NetworkCallback? = null
        var lastRaw = ""

        fun finish(ssid: String?) {
            if (!finished.compareAndSet(false, true)) return
            cb?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
            main.post { onResult(SsidReading(ssid, if (ssid != null) "" else explain(app, lastRaw))) }
        }

        fun look(caps: NetworkCapabilities) {
            val fromCaps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) (caps.transportInfo as? WifiInfo)?.ssid else null
            val legacy = legacySsid(app)
            lastRaw = "caps=$fromCaps, legacy=$legacy"
            val ssid = WifiRules.normalizeSsid(fromCaps) ?: WifiRules.normalizeSsid(legacy)
            if (ssid != null) finish(ssid)
        }

        val callbackObject: ConnectivityManager.NetworkCallback = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = look(caps)
            }
        } else {
            object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = look(caps)
            }
        }
        cb = callbackObject
        try {
            cm.registerNetworkCallback(
                NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(),
                callbackObject,
            )
        } catch (e: Exception) {
            lastRaw = "callback: ${e.javaClass.simpleName}: ${e.message}"
            // the old call may still work
            val ssid = WifiRules.normalizeSsid(legacySsid(app))
            main.post { finish(ssid) }
            return
        }
        main.postDelayed({ finish(null) }, timeoutMs)
    }

    private fun explain(context: Context, raw: String): String {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val wifiNetworks = try {
            @Suppress("DEPRECATION")
            cm.allNetworks.count { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true }
        } catch (e: Exception) {
            -1
        }
        val locationOn: Boolean? = try {
            val lm = context.getSystemService(Context.LOCATION_SERVICE) as android.location.LocationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lm.isLocationEnabled else null
        } catch (e: Exception) {
            null
        }
        return WifiRules.explainUnreadable(
            sdk = Build.VERSION.SDK_INT,
            fineLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED,
            coarseLocation = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED,
            locationOn = locationOn,
            wifiStatePermission = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_WIFI_STATE) == PackageManager.PERMISSION_GRANTED,
            wifiNetworks = wifiNetworks,
            raw = raw,
        )
    }

    /**
     * Names of the Wi-Fi networks the phone has seen in its last scan, strongest first. A normal
     * app cannot read the phone's list of SAVED networks (Android closed that in version 10); the
     * networks in range are what it can offer. Needs the location permission.
     */
    @Suppress("DEPRECATION")
    fun nearbySsids(context: Context): List<String> = try {
        val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        try { wm.startScan() } catch (_: Exception) {} // throttled by Android; the last result is read anyway
        wm.scanResults.sortedByDescending { it.level }.mapNotNull { WifiRules.normalizeSsid(it.SSID) }.distinct()
    } catch (e: Exception) {
        emptyList()
    }
}
