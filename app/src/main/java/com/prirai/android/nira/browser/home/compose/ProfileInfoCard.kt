package com.prirai.android.nira.browser.home.compose

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.proxy.GeoInfo
import com.prirai.android.nira.profiles.summaryText
import com.prirai.android.nira.addons.BundledExtensions
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.browser.profile.ProfileRuntime
import com.prirai.android.nira.proxy.GatewayDiagnostics
import com.prirai.android.nira.proxy.ProxyTester
import com.prirai.android.nira.proxy.ProxyType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.TimeZone

private const val GEO_MS = 20_000L
private const val PROXY_TEST_MS = 20_000L

private fun typeName(t: ProxyType) = when (t) {
    ProxyType.SOCKS5 -> "SOCKS5"
    ProxyType.SOCKS4A -> "SOCKS4a"
    ProxyType.HTTP -> "HTTP"
    ProxyType.HTTPS -> "HTTPS"
    ProxyType.SHADOWSOCKS -> "Shadowsocks"
    ProxyType.XRAY -> "Xray"
}

/**
 * Profile page shown at the top of the home page: name, exit IP and country (looked up through
 * the profile's own proxy chain), proxies with a fresh availability check, note, time zone and
 * language. Values the engine really presents to sites are added in the next version.
 */
@Composable
fun ProfileInfoCard(modifier: Modifier = Modifier) {
    val profile by ProfileRuntime.profileFlow.collectAsState()
    val p = profile ?: return
    val status by ProfileRuntime.status.collectAsState()

    var exit by remember(p.id) { mutableStateOf<GeoInfo?>(null) }
    var exitDone by remember(p.id) { mutableStateOf(false) }
    var checks by remember(p.id) { mutableStateOf<Map<String, ProxyTester.Result?>>(p.proxies.associate { it.id to null }) }
    var noteOpen by remember { mutableStateOf(false) }
    var diag by remember { mutableStateOf(GatewayDiagnostics.snapshot()) }
    if (p.proxies.isNotEmpty()) {
        LaunchedEffect(p.id) {
            while (true) {
                diag = GatewayDiagnostics.snapshot()
                delay(1000)
            }
        }
    }

    // Runs every time the home page of this profile opens. Every call is capped: a black-holed
    // proxy or a DNS that never answers must not leave the card on "…" forever.
    LaunchedEffect(p.id) {
        exitDone = false
        checks = p.proxies.associate { it.id to null }
        coroutineScope {
            val exitJob = async(Dispatchers.IO) { withTimeoutOrNull(GEO_MS) { ProfileRuntime.fetchGeo() } }
            val proxyJobs = p.proxies.map { pe ->
                async(Dispatchers.IO) { pe.id to withTimeoutOrNull(PROXY_TEST_MS) { ProxyTester.test(pe) } }
            }
            proxyJobs.forEach { j ->
                val (id, r) = j.await()
                checks = checks + (id to (r ?: ProxyTester.Result.Failed("no answer in ${PROXY_TEST_MS / 1000} s")))
            }
            exit = withContext(Dispatchers.IO) { exitJob.await() }
            exitDone = true
        }
    }

    Card(modifier = modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium)

            InfoLine(
                stringResource(R.string.np_info_exit_ip),
                when {
                    exit != null -> exit!!.ip
                    exitDone -> stringResource(R.string.np_info_unavailable)
                    else -> stringResource(R.string.np_info_loading)
                },
            )
            InfoLine(
                stringResource(R.string.np_info_country),
                when {
                    exit != null -> exit!!.countryLabel()
                    exitDone -> stringResource(R.string.np_info_unavailable)
                    else -> stringResource(R.string.np_info_loading)
                },
            )

            Text(stringResource(R.string.np_info_proxies), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p.proxies.isEmpty()) {
                Text(stringResource(R.string.np_info_direct), style = MaterialTheme.typography.bodySmall)
            } else {
                p.proxies.forEachIndexed { i, pe ->
                    val r = checks[pe.id]
                    val mark = when (r) {
                        null -> "…"
                        is ProxyTester.Result.Ok -> r.summaryText()
                        is ProxyTester.Result.Failed -> "✗ ${r.reason}"
                    }
                    val active = if (status.currentProxyId == pe.id) "  ● " + stringResource(R.string.np_info_active) else ""
                    Text(
                        "${i + 1}. ${typeName(pe.type)} ${pe.displayName}  $mark$active",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (r is ProxyTester.Result.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }

            if (p.proxies.isNotEmpty()) {
                Text(
                    stringResource(R.string.np_info_gateway, diag.listen, diag.accepted, diag.opened, diag.failed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                diag.lastError?.let {
                    Text(
                        stringResource(R.string.np_info_gateway_error, it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }

            InfoLine(
                stringResource(R.string.np_info_timezone),
                when {
                    p.followsExitIp -> stringResource(R.string.np_tz_auto_value, p.effectiveTimezone)
                    p.timezone.isBlank() || p.timezone == BrowserProfile.AUTO_TIMEZONE ->
                        stringResource(R.string.np_info_device_default, TimeZone.getDefault().id)
                    else -> p.timezone
                },
            )
            InfoLine(
                stringResource(R.string.np_info_language),
                p.language.ifBlank { stringResource(R.string.np_info_device_default, java.util.Locale.getDefault().toLanguageTag()) },
            )

            InfoLine(
                stringResource(R.string.np_info_webrtc),
                when (com.prirai.android.nira.proxy.WebRtcPolicy.mode(p.webrtc, p.proxies.isNotEmpty())) {
                    com.prirai.android.nira.proxy.WebRtcMode.REPLACE -> stringResource(R.string.np_webrtc_replace)
                    com.prirai.android.nira.proxy.WebRtcMode.DISABLED -> stringResource(R.string.np_webrtc_disabled)
                    com.prirai.android.nira.proxy.WebRtcMode.REAL -> stringResource(R.string.np_webrtc_real)
                },
            )
            run {
                val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.prirai.android.nira.BrowserApp
                InfoLine(
                    stringResource(R.string.np_info_guard),
                    com.prirai.android.nira.browser.tabs.StartPageLockMiddleware.describe(app.components.store),
                )
            }
            run {
                val connected by com.prirai.android.nira.browser.profile.IdentityBridge.connected.collectAsState()
                val stages by com.prirai.android.nira.browser.profile.IdentityBridge.stages.collectAsState()
                val summary = com.prirai.android.nira.browser.profile.IdentityStatus.summarize(
                    com.prirai.android.nira.proxy.WebRtcPolicy.mode(p.webrtc, p.proxies.isNotEmpty()),
                    connected,
                    stages,
                )
                InfoLine(stringResource(R.string.np_info_webrtc_script), summary.text)
            }
            InfoLine(
                stringResource(R.string.np_info_useragent),
                com.prirai.android.nira.browser.profile.UserAgents.preset(p.uaPreset)?.let { "${it.group}: ${it.label}" }
                    ?: if (p.uaPreset == com.prirai.android.nira.browser.profile.UserAgents.CUSTOM) p.uaCustom.take(80) else stringResource(R.string.np_ua_default),
            )

            InfoLine(
                stringResource(R.string.np_info_wifi),
                if (p.wifiOnly) {
                    val now by com.prirai.android.nira.browser.profile.WifiGuard.state.collectAsState()
                    p.allowedWifi.joinToString(", ") + " · " + when (now) {
                        is com.prirai.android.nira.browser.profile.WifiGuard.State.Allowed -> stringResource(R.string.np_wifi_state_ok)
                        else -> stringResource(R.string.np_wifi_state_blocked)
                    }
                } else {
                    stringResource(R.string.np_wifi_any)
                },
            )

            val ublock by BundledExtensions.ublockStatus.collectAsState()
            // The raw engine status is a debugging string ("ok (built in)", "built-in failed:
            // ..."); show it only when something is wrong, and a plain state otherwise.
            val ublockLabel = when {
                ublock.startsWith("ok") -> stringResource(R.string.np_ublock_on)
                ublock.startsWith("installing") -> stringResource(R.string.np_info_loading)
                else -> ublock
            }
            InfoLine("uBlock Origin", ublockLabel)

            if (p.note.isNotBlank()) {
                Text(
                    p.note,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().clickable { noteOpen = true },
                )
            }
        }
    }

    if (noteOpen) {
        AlertDialog(
            onDismissRequest = { noteOpen = false },
            title = { Text(p.name) },
            text = { Text(p.note) },
            confirmButton = { TextButton(onClick = { noteOpen = false }) { Text(stringResource(R.string.np_action_back)) } },
        )
    }
}

@Composable
private fun InfoLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("$label:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun GeoInfo.countryLabel(): String {
    val name = java.util.Locale("", countryCode).displayCountry.ifBlank { country }
    val place = if (city.isNotBlank()) "$name, $city" else name
    return if (countryCode.isBlank()) place else "$place ($countryCode)"
}
