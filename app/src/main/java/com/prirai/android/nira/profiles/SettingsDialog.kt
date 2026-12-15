package com.prirai.android.nira.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.AppSettings
import com.prirai.android.nira.proxy.SpeedServers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** App-wide settings: for now the page-cache size per profile. */
@Composable
internal fun SettingsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cache by remember { mutableIntStateOf(AppSettings.cacheMb(context)) }
    var usedMb by remember { mutableStateOf<Long?>(null) }
    var speedOn by remember { mutableStateOf(SpeedServers.isEnabled(context)) }
    var rotateOn by remember { mutableStateOf(AppSettings.fullscreenRotate(context)) }
    var servers by remember { mutableStateOf(SpeedServers.text(context)) }
    LaunchedEffect(Unit) {
        usedMb = withContext(Dispatchers.IO) { File(context.filesDir, "profiles").walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576 }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.np_settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable {
                        rotateOn = !rotateOn
                        AppSettings.setFullscreenRotate(context, rotateOn)
                    }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Switch(checked = rotateOn, onCheckedChange = {
                        rotateOn = it
                        AppSettings.setFullscreenRotate(context, it)
                    })
                    Text(
                        stringResource(R.string.np_rotate_fullscreen),
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
                Text(
                    stringResource(R.string.np_rotate_fullscreen_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    stringResource(R.string.np_speed_servers_title),
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = 12.dp),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = speedOn,
                        onCheckedChange = {
                            speedOn = it
                            scope.launch(Dispatchers.IO) { SpeedServers.setEnabled(context, it) }
                        },
                    )
                    Text(
                        stringResource(R.string.np_speed_switch),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                TextField(
                    value = servers,
                    onValueChange = {
                        servers = it
                    },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodySmall,
                    singleLine = false,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Default),
                )
                Text(
                    stringResource(R.string.np_speed_servers_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = {
                        SpeedServers.resetToBuiltIn(context)
                        servers = SpeedServers.BUILT_IN.joinToString("\n") { "${it.label}|${it.base}|${it.pingPath}|${it.downloadPath}" }
                    },
                ) { Text(stringResource(R.string.np_speed_servers_reset)) }
                Text(
                    stringResource(R.string.np_settings_cache),
                    style = MaterialTheme.typography.titleSmall,
                )
                AppSettings.CACHE_OPTIONS_MB.forEach { mb ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { cache = mb; AppSettings.setCacheMb(context, mb) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = cache == mb, onClick = null)
                        Text(
                            "$mb MB" + if (mb == AppSettings.DEFAULT_CACHE_MB) " — " + stringResource(R.string.np_settings_recommended) else "",
                            modifier = Modifier.padding(start = 12.dp),
                        )
                    }
                }
                Text(stringResource(R.string.np_settings_cache_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                usedMb?.let {
                    Text(stringResource(R.string.np_settings_used, it), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                scope.launch(Dispatchers.IO) {
                    SpeedServers.setList(context, servers)
                    SpeedServers.setEnabled(context, speedOn)
                }
                onClose()
            }) { Text(stringResource(R.string.np_action_back)) }
        },
    )
}
