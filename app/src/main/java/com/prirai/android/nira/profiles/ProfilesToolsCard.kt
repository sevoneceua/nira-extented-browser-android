package com.prirai.android.nira.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import android.os.Build

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.BuildConfig
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.SpeedServers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** The list rows and the check panel share one amber: pale enough to stay a background. */
internal fun niraAccentSurface(base: Color) = lerp(base, Color(0xFFFFC107), 0.16f)

/** What the update card says about the installed build; its background follows it. */
internal enum class UpdateTone { Unknown, Current, Outdated, Critical }

internal fun updateTone(outcome: ReleaseProbe.Outcome?): UpdateTone = when (outcome) {
    is ReleaseProbe.Outcome.Current -> UpdateTone.Current
    is ReleaseProbe.Outcome.Newer -> if (outcome.info.critical) UpdateTone.Critical else UpdateTone.Outdated
    // still checking, or no answer: say nothing with colour rather than something wrong
    is ReleaseProbe.Outcome.Error, null -> UpdateTone.Unknown
}

/** Light green = up to date, light amber = outdated, light red = critical; the same 16 % tint. */
internal fun updateSurface(base: Color, tone: UpdateTone): Color = when (tone) {
    UpdateTone.Current -> lerp(base, Color(0xFF4CAF50), 0.16f)
    UpdateTone.Outdated -> niraAccentSurface(base)
    UpdateTone.Critical -> lerp(base, Color(0xFFE53935), 0.16f)
    UpdateTone.Unknown -> base
}

/**
 * The check of every profile from the profile list: internet through its own chain and the exit
 * geo, without opening a single one. The last run is kept on disk, so leaving for a profile and
 * coming back does not cost the user the numbers he just paid a minute of waiting for.
 */
@Composable
internal fun ProfilesCheckCard(
    profiles: List<BrowserProfile>,
    modifier: Modifier = Modifier,
    onResults: (Map<String, ProfileNetResult>) -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var checking by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<Map<String, ProfileNetResult>>(emptyMap()) }
    var checkedAt by remember { mutableStateOf(0L) }
    var collapsed by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    var withSpeed by remember { mutableStateOf(SpeedServers.isEnabled(context)) }
    var servers by remember { mutableStateOf(SpeedServers.list(context)) }
    // What is being probed right now and how far the run got: a check that stays silent for half a
    // minute looks exactly like a check that is stuck, and the user cannot tell the two apart.
    var status by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    // resolved here: onClick lambdas are not composable context
    val unreachableLabel = stringResource(R.string.np_tools_unreachable)
    val report = {
        ProfilesQuickCheck.render(profiles.sortedBy { it.name.lowercase() }, results, unreachableLabel)
    }

    LaunchedEffect(Unit) {
        val snapshot = withContext(Dispatchers.IO) {
            ProfilesCheckStore.load(context) to ProfilesCheckStore.isCollapsed(context)
        }
        results = snapshot.first?.results ?: results
        checkedAt = snapshot.first?.checkedAt ?: checkedAt
        collapsed = snapshot.second
        snapshot.first?.results?.let(onResults)
    }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(2500)
            copied = false
        }
    }

    Card(modifier = modifier.fillMaxWidth().padding(vertical = 4.dp), shape = RoundedCornerShape(14.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.np_tools_profiles),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                if (results.isNotEmpty()) {
                    IconButton(onClick = {
                        collapsed = !collapsed
                        scope.launch(Dispatchers.IO) { ProfilesCheckStore.setCollapsed(context, collapsed) }
                    }) {
                        Icon(
                            if (collapsed) {
                                Icons.AutoMirrored.Filled.KeyboardArrowRight
                            } else {
                                Icons.Filled.KeyboardArrowDown
                            },
                            contentDescription = stringResource(
                                if (collapsed) R.string.np_tools_expand else R.string.np_tools_collapse,
                            ),
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.np_tools_profiles_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(
                    checked = withSpeed,
                    onCheckedChange = { on ->
                        withSpeed = on
                        scope.launch(Dispatchers.IO) { SpeedServers.setEnabled(context, on) }
                    },
                )
                Text(
                    stringResource(R.string.np_speed_switch),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (checking) return@Button
                    checking = true
                    results = emptyMap()
                    status = null
                    done = 0
                    scope.launch {
                        val ordered = profiles.sortedBy { it.name.lowercase() }
                        // read again: the list may have been edited in settings since this opened
                        val probes = withContext(Dispatchers.IO) { SpeedServers.list(context) }
                        servers = probes
                        val fallback = SpeedServers.FALLBACK
                        val out = LinkedHashMap<String, ProfileNetResult>()
                        total = ordered.size + if (withSpeed) ordered.sumOf { it.proxies.size.coerceAtLeast(1) } else 0
                        // 1. reachability of every profile at once: one yes/no per chain, and the
                        // chains are independent, so waiting for them in turn buys nothing
                        status = context.getString(R.string.np_tools_reaching)
                        ordered.chunked(REACH_PARALLELITY).forEach { group ->
                            val settled = coroutineScope {
                                group.map { p -> async(Dispatchers.IO) { p.id to ProfilesQuickCheck.reachability(p) } }.awaitAll()
                            }
                            settled.forEach { (id, r) -> out[id] = r }
                            done += settled.size
                            results = out.toMap()
                            onResults(results)
                        }
                        // 2. speed, strictly one chain at a time: several downloads at once measure
                        // the access point rather than the proxies, and the proxies of one profile
                        // share a chain anyway
                        if (withSpeed) {
                            ordered.forEach { p ->
                                val base = out[p.id]
                                done += 1
                                if (base == null) return@forEach
                                if (!base.reachable && p.proxies.isNotEmpty()) return@forEach
                                val rows = ArrayList<ProxySpeed>(p.proxies.size)
                                if (p.proxies.isEmpty()) {
                                    status = context.getString(R.string.np_tools_measuring_direct, p.name)
                                    rows += withContext(Dispatchers.IO) { ProfilesQuickCheck.measureDirect(probes, fallback) }
                                } else {
                                    p.proxies.forEach { entry ->
                                        status = context.getString(R.string.np_tools_measuring, p.name, entry.displayName)
                                        rows += withContext(Dispatchers.IO) { ProfilesQuickCheck.measureProxy(entry, probes, fallback) }
                                        done += 1
                                    }
                                }
                                out[p.id] = ProfilesQuickCheck.withSpeed(base, p, rows)
                                results = out.toMap()
                                onResults(results)
                            }
                        }
                        val at = System.currentTimeMillis()
                        checkedAt = at
                        val finished = results
                        withContext(Dispatchers.IO) {
                            // a finished run unfolds the panel again; that is the only thing that
                            // ever unfolds it
                            ProfilesCheckStore.save(context, at, finished)
                            ProfilesCheckStore.setCollapsed(context, false)
                            ProxySpeedStore.remember(context, ProfilesQuickCheck.measurements(finished, at))
                        }
                        status = null
                        collapsed = false
                        checking = false
                    }
                }) {
                    Text(if (checking) stringResource(R.string.np_tools_checking) else stringResource(R.string.np_tools_check))
                }
                if (checking) {
                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
                    Text("$done / $total", style = MaterialTheme.typography.labelMedium)
                }
                if (results.isNotEmpty() && !collapsed) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(report()))
                        copied = true
                    }) {
                        Text(
                            stringResource(R.string.np_chk_diag_copy),
                            fontSize = MaterialTheme.typography.labelMedium.fontSize,
                        )
                    }
                }
            }
            status?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (copied) {
                Text(stringResource(R.string.np_chk_diag_copied), style = MaterialTheme.typography.labelSmall)
            }
            if (withSpeed) {
                Text(
                    if (servers.isEmpty()) {
                        stringResource(R.string.np_speed_only_fallback)
                    } else {
                        stringResource(R.string.np_speed_hint, servers.size)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (results.isEmpty() && !checking) {
                Text(
                    stringResource(R.string.np_tools_never),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
            if (!collapsed || checking) {
                profiles.sortedBy { it.name.lowercase() }.forEach { p ->
                    val r = results[p.id] ?: return@forEach
                    Row(verticalAlignment = Alignment.Top) {
                        Text(
                            if (r.reachable) "\u2713" else "\u2717",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.reachable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            // ping and the GEO lookup time are different numbers: only the first is
                            // comparable with a speed test on the PC, so the second says so itself
                            val latency = when {
                                r.pingMs > 0 -> "${r.pingMs} ms" + (if (r.jitterMs > 0) "\u00b1${r.jitterMs}" else "")
                                r.millis > 0 -> "${r.millis} ms geo"
                                else -> ""
                            }
                            val detail = if (r.reachable) {
                                listOf(
                                    r.exitIp,
                                    listOf(r.country, r.city).filter { it.isNotBlank() }.joinToString(", "),
                                    latency,
                                    if (r.downloadMbps > 0) String.format("%.1f Mbit/s", r.downloadMbps) else "",
                                ).filter { it.isNotBlank() }.joinToString(" \u00b7 ")
                            } else {
                                r.error.ifBlank { "" }
                            }
                            Text(
                                "${r.via} \u00b7 $detail",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            r.proxies.sortedBy { it.rank }.forEach { row ->
                                // three states, and only one of them is an error: a proxy that
                                // carries traffic but whose test point refused to answer works
                                val (line, tone) = when {
                                    !row.reachable -> row.error.ifBlank { unreachableLabel } to 1
                                    row.pingMs > 0 || row.downloadMbps > 0 ->
                                        listOf(row.renderMetrics(), row.server, row.error)
                                            .filter { it.isNotBlank() }.joinToString(" \u00b7 ") to 0
                                    else -> stringResource(R.string.np_chk_row_notmeasured, row.error) to 2
                                }
                                Text(
                                    "      " + row.label + ": " + line,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when (tone) {
                                        0 -> MaterialTheme.colorScheme.onSurfaceVariant
                                        1 -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.outline
                                    },
                                )
                            }
                            if (withSpeed && r.proxies.isEmpty() && r.reachable) {
                                Text(
                                    "      " + stringResource(R.string.np_chk_row_waiting),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                )
                            }
                        }
                    }
                }
            }
            if (checkedAt > 0 && !checking) {
                val stale = ProfilesCheckStore.isStale(checkedAt)
                Text(
                    stringResource(
                        R.string.np_tools_checked_at,
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(checkedAt)),
                    ) + if (stale) " \u00b7 ${stringResource(R.string.np_tools_stale)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

/** How many profiles answer the reachability question at the same time. */
private const val REACH_PARALLELITY = 4

/**
 * The update block: installed build, whether a newer one exists, and the way to the releases page.
 * It sits under the profile list, because that is where the user looks after the profiles are
 * done with.
 */
@Composable
internal fun ProfilesUpdatesCard(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var update by remember { mutableStateOf<ReleaseProbe.Outcome?>(null) }

    LaunchedEffect(Unit) { update = ReleaseProbe.check(context) }

    Card(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = updateSurface(MaterialTheme.colorScheme.surface, updateTone(update)),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.np_tools_updates),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "NiraEx ${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val cacheMark = stringResource(R.string.np_tools_update_cached)
            when (val u = update) {
                null -> Text(stringResource(R.string.np_tools_update_checking), style = MaterialTheme.typography.bodySmall)
                is ReleaseProbe.Outcome.Current -> Text(
                    stringResource(R.string.np_tools_update_current, BuildConfig.VERSION_NAME) +
                        if (u.cached) cacheMark else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                is ReleaseProbe.Outcome.Newer -> {
                    Text(
                        stringResource(R.string.np_tools_update_newer, u.info.version) +
                            if (u.cached) cacheMark else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    // "newer" and "installable" are not the same thing: the workflow attaches the
                    // APKs after publishing, and an ABI we do not build for has no file at all
                    if (u.info.uploading) {
                        Text(
                            stringResource(R.string.np_tools_update_uploading),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    } else if (u.info.missingAbi) {
                        Text(
                            stringResource(
                                R.string.np_tools_update_missing_abi,
                                Build.SUPPORTED_ABIS.firstOrNull() ?: "?",
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    } else if (u.info.sizeBytes > 0) {
                        Text(
                            String.format("%.0f MB", u.info.sizeBytes / 1048576.0),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }

                is ReleaseProbe.Outcome.Error -> {
                    Text(
                        stringResource(R.string.np_tools_update_error, u.reason),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    if (u.hint.isNotBlank()) {
                        Text(
                            u.hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.outline,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = { scope.launch { update = ReleaseProbe.check(context) } }) {
                    Text(stringResource(R.string.np_tools_update_again), fontSize = MaterialTheme.typography.labelMedium.fontSize)
                }
                TextButton(onClick = { ReleaseProbe.openReleasePage(context) }) {
                    Text(stringResource(R.string.np_tools_open_releases), fontSize = MaterialTheme.typography.labelMedium.fontSize)
                }
            }
        }
    }
}
