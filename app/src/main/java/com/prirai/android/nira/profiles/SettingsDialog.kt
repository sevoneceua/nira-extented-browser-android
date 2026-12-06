package com.prirai.android.nira.profiles

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** App-wide settings: for now the page-cache size per profile. */
@Composable
internal fun SettingsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var cache by remember { mutableIntStateOf(AppSettings.cacheMb(context)) }
    var usedMb by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        usedMb = withContext(Dispatchers.IO) { File(context.filesDir, "profiles").walkTopDown().filter { it.isFile }.sumOf { it.length() } / 1_048_576 }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.np_settings_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.np_settings_cache), style = MaterialTheme.typography.titleSmall)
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
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.np_action_back)) } },
    )
}
