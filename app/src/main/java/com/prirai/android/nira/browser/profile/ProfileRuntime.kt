package com.prirai.android.nira.browser.profile

import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Process
import com.prirai.android.nira.proxy.AllUpstreamsDownException
import com.prirai.android.nira.proxy.GeckoProxyPrefs
import com.prirai.android.nira.proxy.GeoInfo
import com.prirai.android.nira.proxy.GeoLookup
import com.prirai.android.nira.proxy.Tunnel
import com.prirai.android.nira.proxy.WebRtcPolicy
import com.prirai.android.nira.proxy.PoolEvent
import com.prirai.android.nira.proxy.ProfileGateway
import com.prirai.android.nira.proxy.Socks5Server
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.mozilla.geckoview.GeckoRuntimeSettings
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

/** Live state of the running profile's proxy chain, for the profile page. */
data class GatewayStatus(
    val currentProxyId: String? = null,
    val downProxyIds: Set<String> = emptySet(),
    val allDown: Boolean = false,
    val lastSwitch: String? = null,
)

/**
 * The profile this (main) process runs. One process = one profile: the profile is chosen before
 * the engine is created, and switching profiles means killing this process and starting a new one.
 */
object ProfileRuntime {
    const val RUNNING_FILE = "running_profile.txt"

    private val _profile = MutableStateFlow<BrowserProfile?>(null)
    val profileFlow: StateFlow<BrowserProfile?> = _profile.asStateFlow()
    val profile: BrowserProfile? get() = _profile.value

    /** Re-reads the running profile (e.g. after its note was edited). */
    fun reloadProfile(context: Context) {
        val cur = _profile.value ?: return
        ProfileManager.getInstance(context).getAllProfiles().firstOrNull { it.id == cur.id }?.let { _profile.value = it }
    }

    @Volatile private var gateway: ProfileGateway? = null
    @Volatile private var denyServer: Socks5Server? = null
    @Volatile private var gatewayPort: Int = 0
    @Volatile private var cacheMb: Int = AppSettings.DEFAULT_CACHE_MB

    /** Exit IP found by our own lookup (compared with what BrowserScan sees). */
    @Volatile var lastKnownExitIp: String? = null
        private set

    private val _status = MutableStateFlow(GatewayStatus())
    val status: StateFlow<GatewayStatus> = _status.asStateFlow()

    /** A profile is a persistent identity: do not wipe its cookies/session when the engine stops. */
    private val persistencePrefs: Map<String, Any> = mapOf(
        "privacy.clearOnShutdown.cookies" to false,
        "privacy.clearOnShutdown.sessions" to false,
        // Privacy: never expose the phone's real location. Websites get no geolocation API until
        // the proxy-location answer (planned) is in place.
        "geo.enabled" to false,
    )

    /** Fixed page-cache size per profile (the engine's "smart" size would grow with free space). */
    private fun cachePrefs(): Map<String, Any> = mapOf(
        "browser.cache.disk.smart_size.enabled" to false,
        "browser.cache.disk.capacity" to cacheMb * 1024,
    )

    /** Called once when Components is created: picks the profile, starts its gateway, returns the storage context. */
    fun contextFor(app: Application): Context {
        val p = ProfileManager.getInstance(app).getActiveProfile()
        _profile.value = p
        cacheMb = AppSettings.cacheMb(app)
        startNetwork(p)
        WifiGuard.start(app, p)
        runCatching { File(app.filesDir, RUNNING_FILE).writeText("${p.id}\n${Process.myPid()}\n") }
        return if (p.isDefault) app else ProfileContext(app, p)
    }

    private fun startNetwork(p: BrowserProfile) {
        // a profile without proxies is intentionally direct - unless it is limited to Wi-Fi networks:
        // then it goes through the gateway too, which can refuse and cut connections
        if (p.proxies.isEmpty() && !p.wifiOnly) return
        _status.value = GatewayStatus(currentProxyId = p.proxies.firstOrNull()?.id)
        try {
            val g = ProfileGateway(
                p.proxies,
                listener = ::onPoolEvent,
                direct = p.proxies.isEmpty(),
                gate = { WifiGuard.blockReason() },
            )
            gatewayPort = g.start()
            gateway = g
        } catch (e: Exception) {
            // Invalid proxy configuration: fail closed (everything is refused), never go direct.
            val s = Socks5Server { _, _ -> throw AllUpstreamsDownException("invalid proxy configuration") }
            gatewayPort = s.start()
            denyServer = s
            _status.update { it.copy(allDown = true) }
        }
    }

    private fun onPoolEvent(e: PoolEvent) {
        _status.update { s ->
            when (e) {
                is PoolEvent.Switched -> s.copy(currentProxyId = e.toId, lastSwitch = "${e.fromId} -> ${e.toId}", allDown = false)
                is PoolEvent.UpstreamDown -> s.copy(downProxyIds = s.downProxyIds + e.id)
                is PoolEvent.Recovered -> s.copy(downProxyIds = s.downProxyIds - e.id, allDown = false)
                PoolEvent.AllDown -> s.copy(allDown = true)
            }
        }
    }

    /** Cuts the connections that are open (the phone left the profile's Wi-Fi networks). */
    fun dropConnections() {
        gateway?.dropConnections()
    }

    /** Extra engine preferences for this profile (merged into the Gecko config file). */
    fun extraPrefs(): Map<String, Any> {
        val p = profile ?: return persistencePrefs + cachePrefs()
        val m = LinkedHashMap<String, Any>(persistencePrefs)
        m.putAll(cachePrefs())
        if (p.proxies.isNotEmpty() || p.wifiOnly) m.putAll(GeckoProxyPrefs.forGateway(gatewayPort))
        // WebRTC is UDP and would go around the gateway, and with it around the Wi-Fi limit
        if (p.wifiOnly) m["media.peerconnection.ice.proxy_only_if_behind_proxy"] = true
        if (p.language.isNotBlank()) m["intl.accept_languages"] = acceptLanguages(p.language)
        m.putAll(WebRtcPolicy.prefs(WebRtcPolicy.mode(p.webrtc, p.proxies.isNotEmpty()), p.proxies.isNotEmpty()))
        val engineMajor = UserAgents.majorOf(org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION)
        if (engineMajor != null) {
            UserAgents.resolve(p.uaPreset, p.uaCustom, engineMajor)?.let { m.putAll(UserAgents.prefs(it)) }
        }
        return m
    }

    /** Own engine data directory for non-default profiles, plus the (experimental) time zone. */
    fun applyTo(builder: GeckoRuntimeSettings.Builder, context: Context) {
        val p = profile ?: return
        (context as? ProfileContext)?.let {
            builder.arguments(arrayOf("-profile", it.geckoProfileDir().absolutePath))
        }
        val tz = p.effectiveTimezone
        if (tz.isNotBlank()) {
            // Experiment: Gecko reads TZ from its environment at startup.
            builder.extras(Bundle().apply { putString("env0", "TZ=${tz.trim()}") })
        }
    }

    private fun acceptLanguages(tag: String): String {
        val t = tag.trim()
        val base = t.substringBefore('-')
        return if (base.equals(t, ignoreCase = true)) t else "$t, $base"
    }

    /**
     * Exit IP, country, time zone and coordinates as seen from outside, looked up through the
     * profile's own proxy chain (or directly if the profile intentionally has no proxy).
     * Blocking: call off the main thread.
     */
    fun fetchGeo(): GeoInfo? {
        val p = profile ?: return null
        if (denyServer != null) return null
        return try {
            if (p.proxies.isNotEmpty()) {
                val pool = gateway?.pool ?: return null
                GeoLookup.lookup { host, port -> pool.connect(host, port) }?.also {
                    lastKnownExitIp = it.ip
                    IdentityBridge.push()
                }
            } else {
                GeoLookup.lookup { host, port ->
                    val s = Socket()
                    s.connect(InetSocketAddress(host, port), 8000)
                    s.soTimeout = 8000
                    Tunnel(s.getInputStream(), s.getOutputStream(), s)
                }
            }
        } catch (_: Exception) {
            null
        }
    }
}
