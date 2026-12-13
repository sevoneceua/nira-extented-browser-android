package com.prirai.android.nira.profiles

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import com.prirai.android.nira.BuildConfig
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.ProxyType
import java.text.DateFormat
import java.util.Date

internal fun typeLabel(type: ProxyType): String = when (type) {
    ProxyType.SOCKS5 -> "SOCKS5"
    ProxyType.SOCKS4A -> "SOCKS4a"
    ProxyType.HTTP -> "HTTP"
    ProxyType.HTTPS -> "HTTPS"
    ProxyType.SHADOWSOCKS -> "Shadowsocks"
    ProxyType.XRAY -> "Xray"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfilesListScreen(
    profiles: List<BrowserProfile>,
    runningName: String?,
    onResumeRunning: () -> Unit,
    onExtensions: () -> Unit,
    onSettings: () -> Unit,
    onLaunch: (BrowserProfile) -> Unit,
    onEdit: (BrowserProfile) -> Unit,
    onAdd: () -> Unit,
) {
    var noteDialog by remember { mutableStateOf<BrowserProfile?>(null) }
    var results by remember { mutableStateOf<Map<String, ProfileNetResult>>(emptyMap()) }
    noteDialog?.let { p ->
        AlertDialog(
            onDismissRequest = { noteDialog = null },
            title = { Text(p.name) },
            text = { Text(p.note, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = { noteDialog = null }) { Text(stringResource(R.string.np_action_back)) } },
        )
    }
    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = { Text(stringResource(R.string.np_profiles_title)) },
                actions = {
                    androidx.compose.material3.IconButton(onClick = onSettings) {
                        Icon(
                            androidx.compose.ui.res.painterResource(R.drawable.ic_round_settings),
                            contentDescription = stringResource(R.string.np_settings_title),
                        )
                    }
                    androidx.compose.material3.IconButton(onClick = onExtensions) {
                        Icon(
                            androidx.compose.ui.res.painterResource(R.drawable.mozac_ic_extension_24),
                            contentDescription = stringResource(R.string.np_ext_title),
                        )
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.np_profiles_add))
            }
        },
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 96.dp),
        ) {
            if (runningName != null) {
                item(key = "running-banner") {
                    Card(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onResumeRunning),
                    ) {
                        Text(
                            stringResource(R.string.np_running_banner, runningName),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
            item(key = "tools-card") {
                ProfilesCheckCard(profiles) { results = it }
            }
            items(profiles, key = { it.id }) { profile ->
                ProfileRow(profile, onLaunch, onEdit, results[profile.id]) { noteDialog = it }
            }
            item(key = "updates-card") {
                ProfilesUpdatesCard()
            }
            }
            // Which build is running, visible before any profile is opened: the release the
            // updater offers and the one on the phone must be comparable by eye too.
            Text(
                "NiraEx ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 36.dp),
            )
        }
    }
}

/**
 * Line 1: name. Line 2 (smaller): proxy address, expandable when there are several.
 * Line 3: short note, expandable. Line 4: last launch. Tap = launch, long press = settings.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ProfileRow(
    profile: BrowserProfile,
    onLaunch: (BrowserProfile) -> Unit,
    onEdit: (BrowserProfile) -> Unit,
    check: ProfileNetResult? = null,
    onNoteClick: (BrowserProfile) -> Unit,
) {
    var proxiesOpen by rememberSaveable(profile.id) { mutableStateOf(false) }
    val proxies = profile.proxies

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = { onLaunch(profile) }, onLongClick = { onEdit(profile) }),
    ) {
        Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier.size(40.dp).clip(CircleShape).background(Color(profile.color)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = profile.name.firstOrNull()?.uppercase() ?: "?",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                // line 2: proxy address(es)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (proxies.isEmpty()) {
                            stringResource(R.string.np_no_proxy)
                        } else {
                            proxies.first().displayName + if (proxies.size > 1) "  +${proxies.size - 1}" else ""
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (proxies.size > 1) {
                        ExpandToggle(proxiesOpen) { proxiesOpen = !proxiesOpen }
                    }
                }
                AnimatedVisibility(visible = proxiesOpen && proxies.size > 1) {
                    Column {
                        proxies.forEachIndexed { i, p ->
                            Text(
                                text = "${i + 1}. ${typeLabel(p.type)}  ${p.displayName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // line 3: the result of the last fast check of all profiles, if there was one
                if (check != null) {
                    Text(
                        if (check.reachable) {
                            "✓ " + listOf(check.exitIp, check.country, check.city)
                                .filter { it.isNotBlank() }.joinToString(", ")
                        } else {
                            "✗ " + check.error.ifBlank { "?" }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (check.reachable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // line 4: description, up to 3 small lines; tap opens the full text
                if (profile.note.isNotBlank()) {
                    Text(
                        text = profile.note,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(top = 2.dp).clickable { onNoteClick(profile) },
                    )
                }

                // line 4: last launch
                Text(
                    text = if (profile.lastLaunchedAt > 0) {
                        stringResource(
                            R.string.np_last_launch,
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(profile.lastLaunchedAt)),
                        )
                    } else {
                        stringResource(R.string.np_never_launched)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

@Composable
private fun ExpandToggle(open: Boolean, onClick: () -> Unit) {
    Icon(
        imageVector = if (open) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
        contentDescription = stringResource(if (open) R.string.np_collapse else R.string.np_expand),
        modifier = Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onClick).padding(2.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
