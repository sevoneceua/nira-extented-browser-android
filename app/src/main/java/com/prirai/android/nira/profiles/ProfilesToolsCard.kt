package com.prirai.android.nira.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** The list rows and the check panel share one amber: pale enough to stay a background. */
internal fun niraAccentSurface(base: Color) = lerp(base, Color(0xFFFFC107), 0.16f)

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
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = withSpeed,
                        onCheckedChange = { on ->
                            withSpeed = on
                            servers = SpeedServers.list(context)
                            scope.launch(Dispatchers.IO) { SpeedServers.setEnabled(context, on) }
                        },
                    )
                    Text(
                        stringResource(R.string.np_speed_switch),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
                Button(onClick = {
                    if (checking) return@Button
                    checking = true
                    results = emptyMap()
                    // read again: the user may have edited the list in settings since this opened
                    val probes = if (withSpeed) SpeedServers.list(context).also { servers = it } else emptyList()
                    scope.launch {
                        val out = LinkedHashMap<String, ProfileNetResult>()
                        profiles.sortedBy { it.name.lowercase() }.forEach { p ->
                            // one chain at a time: parallel probes would race the same proxy
                            out[p.id] = withContext(Dispatchers.IO) { ProfilesQuickCheck.probe(p, probes.isNotEmpty(), probes) }
                            results = out.toMap()
                            onResults(results)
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
                        collapsed = false
                        checking = false
                    }
                }) {
                    Text(if (checking) stringResource(R.string.np_tools_checking) else stringResource(R.string.np_tools_check))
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
            if (copied) {
                Text(stringResource(R.string.np_chk_diag_copied), style = MaterialTheme.typography.labelSmall)
            }
            if (withSpeed && servers.isEmpty()) {
                Text(
                    stringResource(R.string.np_speed_no_servers),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            } else if (withSpeed) {
                Text(
                    stringResource(R.string.np_speed_hint, servers.size),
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
                            if (r.reachable) "✓" else "✗",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (r.reachable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        Column(modifier = Modifier.padding(start = 8.dp)) {
                            Text(p.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val detail = if (r.reachable) {
                                listOf(
                                    r.exitIp,
                                    listOf(r.country, r.city).filter { it.isNotBlank() }.joinToString(", "),
                                    if (r.millis > 0) "${r.millis} ms" else "",
                                    if (r.downloadMbps > 0) String.format("%.1f Mbit/s", r.downloadMbps) else "",
                                ).filter { it.isNotBlank() }.joinToString(" · ")
                            } else {
                                r.error.ifBlank { "" }
                            }
                            Text(
                                "${r.via} · $detail",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                    ) + if (stale) " · ${stringResource(R.string.np_tools_stale)}" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}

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
            containerColor = niraAccentSurface(MaterialTheme.colorScheme.surface),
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
            when (val u = update) {
                null -> Text(stringResource(R.string.np_tools_update_checking), style = MaterialTheme.typography.bodySmall)
                is ReleaseProbe.Outcome.Current -> Text(
                    stringResource(R.string.np_tools_update_current, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                is ReleaseProbe.Outcome.Newer -> Text(
                    stringResource(R.string.np_tools_update_newer, u.info.version),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )

                is ReleaseProbe.Outcome.Error -> Text(
                    stringResource(R.string.np_tools_update_error, u.reason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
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
