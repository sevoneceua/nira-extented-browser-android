package com.prirai.android.nira.browser.home.compose

import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.prirai.android.nira.R
import com.prirai.android.nira.privacycheck.CheckState
import com.prirai.android.nira.privacycheck.CheckStatus
import com.prirai.android.nira.privacycheck.PrivacyCheck

/** Small animated emoji shown while the check runs (animated from Android 9, a still image before). */
@Composable
private fun CheckingEmoji(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        val drawable = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.assets, "animations/checking.gif"))
                        setImageDrawable(drawable)
                        (drawable as? AnimatedImageDrawable)?.apply {
                            repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                            start()
                        }
                    } else {
                        ctx.assets.open("animations/checking.gif").use { setImageBitmap(BitmapFactory.decodeStream(it)) }
                    }
                } catch (_: Throwable) {
                    // purely decorative
                }
            }
        },
    )
}

/**
 * Extended privacy check under the profile card. It starts by itself when the start page opens
 * for the first time after the browser started. The details are a spoiler (collapsed by
 * default); the two buttons are always visible.
 */
@Composable
fun PrivacyCheckSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val state by PrivacyCheck.state.collectAsState()
    val stages by PrivacyCheck.stages.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { PrivacyCheck.ensureStarted(context) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // header: tap to open / close the details
        Row(
            modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.np_chk_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (state == CheckState.Running) CheckingEmoji(Modifier.size(28.dp))
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }

        // both buttons are always there
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { PrivacyCheck.start(context, foreground = false) },
                enabled = state != CheckState.Running,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text(stringResource(R.string.np_chk_refresh), fontSize = 13.sp, maxLines = 1) }
            OutlinedButton(
                onClick = { PrivacyCheck.start(context, foreground = true) },
                enabled = state != CheckState.Running,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) { Text(stringResource(R.string.np_chk_full), fontSize = 13.sp, maxLines = 1) }
        }

        // one compact status line
        when (val st = state) {
            CheckState.Idle -> Unit
            CheckState.Running -> Text(
                stringResource(R.string.np_chk_running) + "\n" + stages.describe(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            is CheckState.Failed -> Text(
                stringResource(R.string.np_chk_failed, st.reason) + "\n" + stages.describe(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
            is CheckState.Done -> {
                val ok = st.rows.count { it.status == CheckStatus.OK }
                val warn = st.rows.count { it.status == CheckStatus.WARN }
                val bad = st.rows.count { it.status == CheckStatus.BAD }
                Text(
                    stringResource(R.string.np_chk_summary, ok, warn, bad),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (bad > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // the long list is a spoiler
        val done = state as? CheckState.Done
        AnimatedVisibility(visible = expanded && done != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                done?.rows?.forEach { row ->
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
