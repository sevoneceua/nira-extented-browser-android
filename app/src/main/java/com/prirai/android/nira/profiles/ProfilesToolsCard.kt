package com.prirai.android.nira.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.BuildConfig
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.BrowserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * The block above the profile list: "is there a newer build" and the fast check of every profile
 * (internet through its chain + exit geo) without opening a single one. Both results are copyable,
 * because a screenshot of a phone is a worse bug report than six lines of text.
 */
@Composable
internal fun ProfilesToolsCard(
    profiles: List<BrowserProfile>,
    modifier: Modifier = Modifier,
    onResults: (Map<String, ProfileNetResult>) -> Unit = {},
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var update by remember { mutableStateOf<ReleaseProbe.Outcome?>(null) }
    var checking by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<Map<String, ProfileNetResult>>(emptyMap()) }
    var checkedAt by remember { mutableStateOf(0L) }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { update = ReleaseProbe.check(context) }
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
            // --- updates ---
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

            // --- profile connectivity + exit geo ---
            Text(stringResource(R.string.np_tools_profiles), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.np_tools_profiles_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = {
                    if (checking) return@Button
                    checking = true
                    results = emptyMap()
                    scope.launch {
                        val out = LinkedHashMap<String, ProfileNetResult>()
                        profiles.sortedBy { it.name.lowercase() }.forEach { p ->
                            // one chain at a time: parallel probes would race the same proxy
                            out[p.id] = withContext(Dispatchers.IO) { ProfilesQuickCheck.probe(p) }
                            results = out.toMap()
                            onResults(results)
                        }
                        checkedAt = System.currentTimeMillis()
                        checking = false
                    }
                }) {
                    Text(if (checking) stringResource(R.string.np_tools_checking) else stringResource(R.string.np_tools_check))
                }
                if (results.isNotEmpty()) {
                    IconButton(onClick = {
                        clipboard.setText(
                            AnnotatedString(
                                ProfilesQuickCheck.render(
                                    profiles.sortedBy { it.name.lowercase() },
                                    results,
                                    stringResource(R.string.np_tools_unreachable),
                                ),
                            ),
                        )
                        copied = true
                    }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = stringResource(R.string.np_chk_diag_copy),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            if (copied) {
                Text(stringResource(R.string.np_chk_diag_copied), style = MaterialTheme.typography.labelSmall)
            }
            if (results.isEmpty() && !checking) {
                Text(
                    stringResource(R.string.np_tools_never),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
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
            if (checkedAt > 0 && !checking) {
                Text(
                    stringResource(
                        R.string.np_tools_checked_at,
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(checkedAt)),
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        }
    }
}
