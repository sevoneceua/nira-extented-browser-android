package com.prirai.android.nira.browser.home.compose

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.privacycheck.CheckState
import com.prirai.android.nira.privacycheck.CheckStatus
import com.prirai.android.nira.privacycheck.PrivacyCheck

/**
 * Extended privacy check under the profile card. It starts by itself when the start page opens
 * for the first time after the browser started; "Refresh" runs it again.
 */
@Composable
fun PrivacyCheckSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by PrivacyCheck.state.collectAsState()
    val stages by PrivacyCheck.stages.collectAsState()
    LaunchedEffect(Unit) { PrivacyCheck.ensureStarted(context) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.np_chk_title), style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { PrivacyCheck.start(context, foreground = false) },
                    enabled = state != CheckState.Running,
                ) { Text(stringResource(R.string.np_chk_refresh)) }
                OutlinedButton(
                    onClick = { PrivacyCheck.start(context, foreground = true) },
                    enabled = state != CheckState.Running,
                ) { Text(stringResource(R.string.np_chk_full)) }
            }
        }
        if (state == CheckState.Running || state is CheckState.Failed) {
            Text(
                stages.describe(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        when (val st = state) {
            CheckState.Idle -> Unit
            CheckState.Running -> Text(
                stringResource(R.string.np_chk_running),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is CheckState.Failed -> Text(
                stringResource(R.string.np_chk_failed, st.reason),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            is CheckState.Done -> {
                val ok = st.rows.count { it.status == CheckStatus.OK }
                val warn = st.rows.count { it.status == CheckStatus.WARN }
                val bad = st.rows.count { it.status == CheckStatus.BAD }
                Text(
                    stringResource(R.string.np_chk_summary, ok, warn, bad),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                st.rows.forEach { row ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.height(IntrinsicSize.Min)) {
                            Box(
                                modifier = Modifier.width(6.dp).fillMaxHeight().background(
                                    when (row.status) {
                                        CheckStatus.OK -> Color(0xFF1A9D55)
                                        CheckStatus.WARN -> Color(0xFFD98A00)
                                        CheckStatus.BAD -> Color(0xFFD93025)
                                        CheckStatus.INFO -> MaterialTheme.colorScheme.outline
                                    },
                                ),
                            )
                            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                Text(row.title, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                Text(row.value, style = MaterialTheme.typography.bodyMedium)
                                if (row.note.isNotBlank()) {
                                    Text(row.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
