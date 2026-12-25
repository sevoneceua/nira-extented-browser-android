package com.prirai.android.nira.privacycheck

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.prirai.android.nira.BuildConfig
import com.prirai.android.nira.R
import com.prirai.android.nira.addons.BundledExtensions
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.browser.profile.ProfileRuntime
import com.prirai.android.nira.ext.components
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import mozilla.components.browser.state.selector.findTab
import mozilla.components.concept.engine.webextension.MessageHandler
import mozilla.components.concept.engine.webextension.Port
import mozilla.components.concept.engine.webextension.WebExtension
import com.prirai.android.nira.browser.profile.CrossProcessPrefs
import com.prirai.android.nira.browser.profile.realContext
import org.json.JSONArray
import org.json.JSONObject

enum class CheckStatus { OK, WARN, BAD, INFO }

data class CheckRow(val title: String, val value: String, val status: CheckStatus, val note: String = "")

sealed interface CheckState {
    data object Idle : CheckState
    data object Running : CheckState
    data class Done(val rows: List<CheckRow>, val atMillis: Long) : CheckState
    data class Failed(val reason: String) : CheckState
}

/** Where the check is, so a failure can be traced to its step. */
data class CheckStages(
    val extension: Boolean = false,
    val script: String = "-",
    val page: String = "-",
    val data: Boolean = false,
    val channel: String = "-",
) {
    fun describe() =
        "extension ${if (extension) "ok" else "NO"} · page $page · script $script · data ${if (data) "ok" else "NO"} · via $channel"
}

/**
 * Extended privacy check shown on the profile start page. The engine loads BrowserScan in a tab
 * (so the site sees exactly what any website would see: same proxy, same fingerprint); the
 * "niraex-check" built-in extension reads the finished result page and passes it here.
 *
 * Note: this reads a third-party page's text, so it can break when that site changes.
 *
 * Threading: everything that touches [_state] runs on the main looper. Every run gets a
 * [generation]; callbacks carrying an older generation are dropped, which is what makes a
 * restart safe (the watchdog/poller of the aborted run can no longer write the state).
 */
object PrivacyCheck {
    private const val TAG = "PrivacyCheck"
    private const val PORT_NAME = "niraex.check"
    const val EXTENSION_ID = "niraex-check@niraex.local"
    const val EXTENSION_URL = "resource://android/assets/extensions/niraex-check/"
    const val SCAN_URL = "https://www.browserscan.net/"

    /**
     * Two budgets instead of one, so a failure says which half of the chain is broken:
     * [CONTENT_BUDGET_MS] covers "the page loads and the content script says something",
     * [RESULT_BUDGET_MS] covers "the finished result reaches the app" once the script is alive.
     * [WATCHDOG_MS] stays the hard cap that always releases the buttons.
     */
    private const val CONTENT_BUDGET_MS = 45_000L
    private const val RESULT_BUDGET_MS = 20_000L
    private const val WATCHDOG_MS = 90_000L
    private const val POLL_MS = 1_000L

    /** The page tab has to disappear twice in a row before we call it closed (store lag). */
    private const val CLOSED_TABS_BEFORE_FAIL = 2

    private val _state = MutableStateFlow<CheckState>(CheckState.Idle)
    val state: StateFlow<CheckState> = _state.asStateFlow()
    private val _stages = MutableStateFlow(CheckStages())
    val stages: StateFlow<CheckStages> = _stages.asStateFlow()

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var generation = 0
    @Volatile private var startedAt = 0L
    @Volatile private var contentSeenAt = 0L
    @Volatile private var scanPort: Port? = null
    @Volatile private var finishedAt = 0L

    private var appContext: Context? = null
    private var scanTabId: String? = null
    private var closeTabAfter = true
    private var timeout: Runnable? = null
    private var poller: Runnable? = null

    @Volatile private var lastTabSummary = "-"
    @Volatile private var lastTitleSummary = "-"
    @Volatile private var missingTabs = 0

    /** Called once the built-in extension is installed. */
    fun attach(extension: WebExtension) {
        _stages.update { it.copy(extension = true) }
        val handler = object : MessageHandler {
            override fun onPortConnected(port: Port) {
                // keep a reference: without it the port of a background script can be collected
                scanPort = port
                contentSeenAt = System.currentTimeMillis()
                _stages.update { it.copy(channel = "port") }
                Log.i(TAG, "extension port connected")
            }

            override fun onPortDisconnected(port: Port) {
                if (scanPort === port) scanPort = null
            }

            override fun onPortMessage(message: Any, port: Port) {
                val json = (message as? JSONObject) ?: runCatching { JSONObject(message.toString()) }.getOrNull()
                if (json == null) {
                    Log.w(TAG, "message of unexpected type ${message.javaClass.name}")
                    return
                }
                if (json.optString("type") != "niraex.check.result") return
                val result = json.optJSONObject("result") ?: return
                contentSeenAt = System.currentTimeMillis()
                _stages.update { it.copy(channel = "port") }
                val gen = generation
                main.post { finish(gen, result) }
            }
        }
        extension.registerBackgroundMessageHandler(PORT_NAME, handler)
    }

    /**
     * Called whenever the start page shows. Runs the check only when [CheckSchedule] says it is
     * due (profile changed, last check an hour old, or none); otherwise the stored result of the
     * last check is shown, also after the browser was restarted. Never while a run is in flight.
     */
    fun ensureStarted(context: Context) {
        if (_state.value == CheckState.Running) return
        val app = context.applicationContext
        val saved = recall(app)
        if (saved != null && !CheckSchedule.due(System.currentTimeMillis(), saved.at, saved.signature, currentSignature())) {
            if (_state.value == CheckState.Idle) _state.value = saved.state
            return
        }
        start(context, foreground = false)
    }

    /** What decides whether the last check still describes this profile. */
    private fun currentSignature(): String {
        val p = ProfileRuntime.profile
        return CheckSchedule.signature(p?.id, p?.proxies, p?.language, p?.timezone, p?.detectedTimezone, p?.extensions, BuildConfig.VERSION_NAME)
    }

    private class Saved(val at: Long, val signature: String, val state: CheckState)

    private fun store(context: Context) = CrossProcessPrefs(context.realContext(), "niraex_check")

    /** The last finished (or failed) check of the running profile, or null. */
    private fun recall(context: Context): Saved? = runCatching {
        val id = ProfileRuntime.profile?.id ?: return null
        val o = JSONObject(store(context).getString("last.$id", null) ?: return null)
        val at = o.getLong("at")
        val state: CheckState = if (o.has("failed")) {
            CheckState.Failed(o.getString("failed"))
        } else {
            val arr = o.getJSONArray("rows")
            CheckState.Done(
                List(arr.length()) { i ->
                    val r = arr.getJSONObject(i)
                    CheckRow(r.getString("t"), r.getString("v"), CheckStatus.valueOf(r.getString("s")), r.optString("n"))
                },
                at,
            )
        }
        Saved(at, o.getString("sig"), state)
    }.getOrNull()

    /** Keeps a finished or failed check for the next time the start page shows. */
    private fun remember(context: Context, state: CheckState) {
        runCatching {
            val id = ProfileRuntime.profile?.id ?: return
            val o = JSONObject().put("at", System.currentTimeMillis()).put("sig", currentSignature())
            when (state) {
                is CheckState.Done -> o.put(
                    "rows",
                    JSONArray(state.rows.map { JSONObject().put("t", it.title).put("v", it.value).put("s", it.status.name).put("n", it.note) }),
                )
                is CheckState.Failed -> o.put("failed", state.reason)
                else -> return
            }
            store(context).edit { putString("last.$id", o.toString()) }
        }
    }

    /** True while a run is in flight; the UI uses it for the "restart" wording. */
    val isRunning: Boolean get() = _state.value == CheckState.Running

    /**
     * Runs the check.
     *
     * [foreground] = open the BrowserScan page in a tab the user can see (and keep); otherwise a
     * background tab is used and closed afterwards. [restart] = take over from a run that is
     * already in flight instead of doing nothing: without it a stuck run blocks every later
     * attempt until the watchdog fires.
     */
    fun start(context: Context, foreground: Boolean, restart: Boolean = true) {
        if (_state.value == CheckState.Running) {
            if (!restart) return
            abortRun("restarted")
        }
        appContext = context.applicationContext
        val gen = ++generation
        startedAt = System.currentTimeMillis()
        contentSeenAt = 0L
        finishedAt = 0L
        missingTabs = 0
        closeTabAfter = !foreground
        scanTabId = null
        lastTabSummary = "starting"
        lastTitleSummary = "-"
        _stages.update { CheckStages(extension = it.extension) }
        _state.value = CheckState.Running
        try {
            val comps = context.applicationContext.components
            val contextId = ProfileRuntime.profile?.let { BrowserProfile.contextIdFor(profile = it, isPrivate = false) }
            scanTabId = comps.tabsUseCases.addTab.invoke(url = SCAN_URL, selectTab = foreground, contextId = contextId)
        } catch (t: Throwable) {
            Log.w(TAG, "could not open the scan tab", t)
            fail(gen, "could not open the page: ${t.javaClass.simpleName}")
            return
        }
        schedulePoll(gen)
        scheduleWatchdog(gen)
    }

    /** Ends the current run without producing a result. */
    fun stop(reason: String = "stopped") {
        generation++
        clearCallbacks()
        closeScanTab()
        if (_state.value == CheckState.Running) {
            _state.value = CheckState.Failed(reason)
            finishedAt = System.currentTimeMillis()
        }
    }

    private fun abortRun(reason: String) = stop(reason)

    private fun schedulePoll(gen: Int) {
        poller?.let { main.removeCallbacks(it) }
        val tick = object : Runnable {
            override fun run() {
                if (gen != generation || _state.value != CheckState.Running) return
                val id = scanTabId
                val tab = id?.let { runCatching { appContext?.components?.store?.state?.findTab(it) }.getOrNull() }
                lastTabSummary = when {
                    id == null -> "no tab"
                    tab == null -> "tab closed"
                    tab.content.loading -> "loading ${tab.content.progress}%"
                    else -> "loaded"
                }
                _stages.update { it.copy(page = lastTabSummary) }
                if (id != null && tab == null) {
                    if (++missingTabs >= CLOSED_TABS_BEFORE_FAIL) {
                        fail(gen, "the page was closed before the result arrived")
                        return
                    }
                } else {
                    missingTabs = 0
                }
                if (tab != null && !tab.content.loading) {
                    contentSeenAt = if (contentSeenAt == 0L) System.currentTimeMillis() else contentSeenAt
                }
                val now = System.currentTimeMillis()
                if (contentSeenAt == 0L) {
                    if (now - startedAt > CONTENT_BUDGET_MS) {
                        fail(gen, "no data from the page within ${CONTENT_BUDGET_MS / 1000}s · ${_stages.value.describe()}")
                        return
                    }
                } else if (now - contentSeenAt > RESULT_BUDGET_MS) {
                    fail(gen, "result not delivered within ${RESULT_BUDGET_MS / 1000}s of the page loading · ${_stages.value.describe()}")
                    return
                }
                // the content script reports through the tab title (see content.js)
                val title = tab?.content?.title.orEmpty()
                if (title.isNotEmpty()) lastTitleSummary = title.take(90)
                when (CheckChannel.kind(title)) {
                    CheckChannel.Kind.RESULT -> {
                        val json = CheckChannel.resultJson(title)
                        val parsed = json?.let { runCatching { JSONObject(it) }.getOrNull() }
                        if (parsed != null) {
                            contentSeenAt = System.currentTimeMillis()
                            _stages.update { it.copy(channel = "title") }
                            finish(gen, parsed)
                            return
                        }
                        // most likely a title that Gecko or the site cut short
                        _stages.update { it.copy(script = "result unreadable (${json?.length ?: 0} chars)") }
                    }

                    CheckChannel.Kind.PROGRESS -> {
                        contentSeenAt = System.currentTimeMillis()
                        _stages.update { it.copy(script = CheckChannel.progressOf(title), channel = "title") }
                    }

                    CheckChannel.Kind.NONE -> Unit
                }
                main.postDelayed(this, POLL_MS)
            }
        }
        poller = tick
        main.postDelayed(tick, POLL_MS)
    }

    private fun scheduleWatchdog(gen: Int) {
        timeout?.let { main.removeCallbacks(it) }
        val r = Runnable {
            if (gen != generation) return@Runnable
            fail(gen, "watchdog: still running after ${WATCHDOG_MS / 1000}s · ${_stages.value.describe()}")
        }
        timeout = r
        main.postDelayed(r, WATCHDOG_MS)
    }

    private fun clearCallbacks() {
        timeout?.let { main.removeCallbacks(it) }
        poller?.let { main.removeCallbacks(it) }
        timeout = null
        poller = null
    }

    private fun finish(gen: Int, result: JSONObject) {
        if (gen != generation) return
        val ctx = appContext ?: return
        clearCallbacks()
        _stages.update { it.copy(data = true) }
        val rows = try {
            summarize(ctx, result)
        } catch (t: Throwable) {
            Log.w(TAG, "could not read the result", t)
            _state.value = CheckState.Failed("unreadable result")
            finishedAt = System.currentTimeMillis()
            closeScanTab()
            return
        }
        _state.value = CheckState.Done(rows, System.currentTimeMillis())
        finishedAt = System.currentTimeMillis()
        remember(ctx, _state.value)
        closeScanTab()
    }

    private fun fail(gen: Int, reason: String) {
        if (gen != generation) return
        clearCallbacks()
        closeScanTab()
        if (_state.value == CheckState.Running) {
            _state.value = CheckState.Failed(reason)
            finishedAt = System.currentTimeMillis()
            appContext?.let { remember(it, _state.value) }
        }
    }

    private fun closeScanTab() {
        val id = scanTabId
        scanTabId = null
        if (id != null && closeTabAfter) {
            runCatching { appContext?.components?.tabsUseCases?.removeTab?.invoke(id) }
        }
    }

    /**
     * Plain-text state of everything the check touches, for the "copy diagnostics" button on the
     * start page. Deliberately free of proxy hosts and credentials: only types and counts.
     */
    fun diagnostics(context: Context): String {
        val app = context.applicationContext
        val profile = ProfileRuntime.profile
        val gateway = runCatching { ProfileRuntime.status.value }.getOrNull()
        val extInstalled = runCatching { app.components.store.state.extensions.containsKey(EXTENSION_ID) }.getOrNull()
        val elapsed = when {
            _state.value == CheckState.Running && startedAt != 0L -> (System.currentTimeMillis() - startedAt) / 1000
            finishedAt != 0L && startedAt != 0L -> (finishedAt - startedAt) / 1000
            else -> 0L
        }
        return buildString {
            appendLine("NiraEx ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · android ${Build.VERSION.SDK_INT}")
            appendLine("profile: ${profile?.name ?: "?"} · ${if (profile?.isDefault == true) "default" else "isolated"} · chosen extensions ${profile?.extensions?.size ?: 0}")
            appendLine("proxies: ${profile?.proxies?.joinToString { it.type.name } ?: "direct"} · active ${gateway?.currentProxyId ?: "-"} · allDown ${gateway?.allDown}")
            appendLine("exit ip: ${ProfileRuntime.lastKnownExitIp ?: "-"} · ublock: ${BundledExtensions.ublockStatus.value}")
            appendLine("check: ${_state.value.describeForDiagnostics()} · generation $generation · ${elapsed}s")
            appendLine("stages: ${_stages.value.describe()}")
            appendLine("scan: url $SCAN_URL · tab ${scanTabId ?: "-"} · $lastTabSummary · keep ${if (closeTabAfter) "no" else "yes"}")
            append("page title: $lastTitleSummary")
        }
    }

    private fun CheckState.describeForDiagnostics() = when (this) {
        is CheckState.Idle -> "idle"
        is CheckState.Running -> "running"
        is CheckState.Done -> "done (${rows.size} rows)"
        is CheckState.Failed -> "failed: $reason"
    }

    /**
     * The readable report of the finished check: the same lines the user sees, as text, with a
     * short header. This is what the "copy result" button puts on the clipboard.
     */
    fun report(context: Context): String {
        val rows = (_state.value as? CheckState.Done)?.rows ?: return diagnostics(context)
        val app = context.applicationContext
        val profile = ProfileRuntime.profile
        val header = buildString {
            appendLine("NiraEx ${BuildConfig.VERSION_NAME} · ${if (profile != null) "profile " + profile.name else "no profile"}")
            append("exit ip ${ProfileRuntime.lastKnownExitIp ?: "-"} · checked at ")
            appendLine(java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT).format(java.util.Date(finishedAt)))
        }
        return CheckReport.text(header, rows)
    }

    /** Port of the page checks (status colours and consistency rules). */
    internal fun summarize(context: Context, r: JSONObject): List<CheckRow> {
        val s = r.optJSONObject("summary") ?: JSONObject()
        val sections = r.optJSONObject("sections") ?: JSONObject()
        val ip = sections.optJSONObject("IP address") ?: JSONObject()
        val sw = sections.optJSONObject("Software") ?: JSONObject()
        val hw = sections.optJSONObject("Hardware") ?: JSONObject()
        fun str(o: JSONObject, k: String) = o.optString(k, "")
        val rows = ArrayList<CheckRow>()
        fun add(titleRes: Int, value: String, status: CheckStatus, note: String = "") =
            rows.add(CheckRow(context.getString(titleRes), value.ifBlank { "—" }, status, note))
        val no = Regex("^no$", RegexOption.IGNORE_CASE)

        add(R.string.np_chk_ip, CheckRules.joinParts(" — ", str(s, "ip"), str(s, "place")), CheckStatus.INFO)
        // does BrowserScan see the same IP as our own lookup through the proxy chain?
        val ours = ProfileRuntime.lastKnownExitIp
        if (ours != null && str(s, "ip").isNotBlank()) {
            val same = ours == str(s, "ip")
            add(R.string.np_chk_same_ip, ours, if (same) CheckStatus.OK else CheckStatus.WARN,
                if (same) "" else context.getString(R.string.np_chk_same_ip_note))
        }
        add(R.string.np_chk_isp, str(s, "ISP"), CheckStatus.INFO)
        // A profile that is *meant* to go through a proxy must not be scored down for the scan
        // site noticing exactly that.
        val proxyValue = str(s, "Proxy")
        val proxyFlagged = !no.matches(proxyValue)
        val viaProxy = runCatching { ProfileRuntime.profile?.proxies?.isNotEmpty() == true }.getOrDefault(false)
        add(
            R.string.np_chk_proxy, proxyValue,
            if (proxyFlagged && !viaProxy) CheckStatus.WARN else CheckStatus.OK,
            if (proxyFlagged && viaProxy) context.getString(R.string.np_chk_proxy_expected) else "",
        )
        // "disabled" is the goal, not a leak; only a different address is
        val webrtcOk = CheckRules.webrtcOk(str(ip, "WebRTC"), str(s, "ip"))
        add(R.string.np_chk_webrtc, str(ip, "WebRTC").ifBlank { "—" }, if (webrtcOk) CheckStatus.OK else CheckStatus.BAD,
            if (webrtcOk) "" else context.getString(R.string.np_chk_webrtc_note))
        val dns = str(s, "DNS Leak")
        val more = Regex("(\\d+) more").find(dns)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        add(R.string.np_chk_dns, dns, CheckStatus.INFO, context.getString(R.string.np_chk_dns_note, 1 + more))
        val tzIp = str(s, "IP Time Zone")
        val tzBrowser = str(sw, "Time Zone")
        val tzStatus = CheckRules.timezoneStatus(tzIp, tzBrowser)
        add(R.string.np_chk_timezone, CheckRules.joinParts(" / ", tzIp, tzBrowser), tzStatus,
            if (tzStatus == CheckStatus.BAD) context.getString(R.string.np_chk_timezone_note) else "")

        // What the page's own JavaScript reads as the browser's identity, against the profile's setting
        r.optJSONObject("nav")?.let { nav ->
            val major = com.prirai.android.nira.browser.profile.UserAgents.majorOf(org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION)
            val profile = ProfileRuntime.profile
            val spec = if (major != null && profile != null) {
                com.prirai.android.nira.browser.profile.UserAgents.resolve(profile.uaPreset, profile.uaCustom, major)
            } else {
                null
            }
            val ua = nav.optString("ua")
            val platform = nav.optString("platform")
            val status = CheckRules.uaStatus(ua, spec?.userAgent, platform, spec?.platform)
            add(
                R.string.np_chk_useragent,
                CheckRules.joinParts(" · ", ua, platform),
                status,
                if (status == CheckStatus.BAD) context.getString(R.string.np_chk_useragent_note) else "",
            )
        }

        // Does the page-side WebRTC script run? (reported by the script itself, through the app)
        ProfileRuntime.profile?.let { prof ->
            val mode = com.prirai.android.nira.proxy.WebRtcPolicy.mode(prof.webrtc, prof.proxies.isNotEmpty())
            if (mode == com.prirai.android.nira.proxy.WebRtcMode.REPLACE) {
                val sum = com.prirai.android.nira.browser.profile.IdentityStatus.summarize(
                    mode,
                    com.prirai.android.nira.browser.profile.IdentityBridge.connected.value,
                    com.prirai.android.nira.browser.profile.IdentityBridge.stages.value,
                )
                add(
                    R.string.np_chk_webrtcscript,
                    sum.text,
                    when (sum.level) {
                        com.prirai.android.nira.browser.profile.IdentityStatus.Level.OK -> CheckStatus.OK
                        com.prirai.android.nira.browser.profile.IdentityStatus.Level.WARN -> CheckStatus.WARN
                        com.prirai.android.nira.browser.profile.IdentityStatus.Level.BAD -> CheckStatus.BAD
                        com.prirai.android.nira.browser.profile.IdentityStatus.Level.INFO -> CheckStatus.INFO
                    },
                )
            }
        }

        // What the page's own JavaScript says about time (Date / Intl): the thing detectors compare
        // with the exit IP. Read by the check script from inside the page, not taken from BrowserScan.
        r.optJSONObject("jsTime")?.let { js ->
            val epoch = js.optLong("epoch", System.currentTimeMillis())
            val offset = js.optInt("offset", 0)
            val expectedId = ProfileRuntime.profile?.effectiveTimezone.orEmpty()
            val expectedOffset = expectedId.takeIf { it.isNotBlank() }
                ?.let { java.util.TimeZone.getTimeZone(it).getOffset(epoch) / 60_000 }
            val deviceOffset = java.util.TimeZone.getDefault().getOffset(epoch) / 60_000
            val status = CheckRules.jsTimeStatus(offset, expectedOffset)
            val note = when {
                status != CheckStatus.BAD -> ""
                offset == deviceOffset -> context.getString(R.string.np_chk_jstime_device)
                else -> context.getString(R.string.np_chk_jstime_note, expectedId)
            }
            add(
                R.string.np_chk_jstime,
                CheckRules.joinParts(" · ", js.optString("tz"), CheckRules.utcLabel(offset), CheckRules.clock(epoch, offset)),
                status,
                note,
            )
        }
        val langs = str(sw, "Languages")
        add(R.string.np_chk_language, str(s, "language").let { l -> if (langs.isBlank()) l else "$l ($langs)" }, CheckStatus.INFO)
        add(R.string.np_chk_browser, CheckRules.joinParts(", ", str(s, "Browser"), str(s, "Platform")), CheckStatus.INFO)
        add(R.string.np_chk_screen, CheckRules.joinParts(", ", str(hw, "Screen Resolution"), str(hw, "Touch Support")), CheckStatus.INFO)
        add(R.string.np_chk_gpu, str(hw, "Unmasked Renderer"), CheckStatus.INFO)
        add(R.string.np_chk_bot, str(s, "Bot Detection"), CheckRules.botStatus(str(s, "Bot Detection")))
        val a = str(s, "authenticity").filter { it.isDigit() }.toIntOrNull()
        add(R.string.np_chk_authenticity, str(s, "authenticity"),
            when {
                a == null -> CheckStatus.INFO
                a >= 90 -> CheckStatus.OK
                a >= 70 -> CheckStatus.WARN
                else -> CheckStatus.BAD
            })
        return rows
    }
}
