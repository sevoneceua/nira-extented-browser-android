package com.prirai.android.nira.browser.home.compose

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prirai.android.nira.R
import com.prirai.android.nira.privacycheck.CheckReport
import com.prirai.android.nira.privacycheck.CheckState
import com.prirai.android.nira.privacycheck.CheckStatus
import com.prirai.android.nira.privacycheck.PrivacyCheck

/**
 * The "check is running" indicator: one spinning arc drawn by Compose itself.
 *
 * A GIF used to be decoded here through `AnimatedImageDrawable`. That needed API 31 for the
 * asset source and had to be started before the view was attached, so on most devices it showed
 * a frozen first frame. A drawn arc animates everywhere and follows the theme colour.
 */
@Composable
private fun CheckingIndicator(modifier: Modifier = Modifier) {
    val spin = rememberInfiniteTransition(label = "checking")
    val angle by spin.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    val sweep by spin.animateFloat(
        initialValue = 55f,
        targetValue = 290f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "sweep",
    )
    val color = MaterialTheme.colorScheme.primary
    Canvas(modifier) {
        val stroke = size.minDimension / 7.5f
        val inset = stroke / 2f
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(size.width - 2f * inset, size.height - 2f * inset),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

/**
 * Extended privacy check under the profile card. It starts by itself when the start page opens
 * for the first time after the browser started. The details are a spoiler (collapsed by
 * default); the two buttons are always visible and always live: tapping one while a run is in
 * flight restarts it, so a stalled run can never lock the section.
 */
@Composable
fun PrivacyCheckSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val state by PrivacyCheck.state.collectAsState()
    val stages by PrivacyCheck.stages.collectAsState()
    var expanded by rememberSaveable { mutableStateOf(false) }
    var showDiag by rememberSaveable { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { PrivacyCheck.ensureStarted(context) }
    LaunchedEffect(copied) {
        if (copied) {
            kotlinx.coroutines.delay(2500)
            copied = false
        }
    }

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
            if (state == CheckState.Running) CheckingIndicator(Modifier.size(26.dp))
            Icon(
                if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
            )
        }

        // both buttons are always live; during a run they restart it
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { PrivacyCheck.start(context, foreground = false, restart = true) },
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    stringResource(if (state == CheckState.Running) R.string.np_chk_restart else R.string.np_chk_refresh),
                    fontSize = 13.sp,
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = { PrivacyCheck.start(context, foreground = true, restart = true) },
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
                // counts alone say nothing: name what exactly is a problem and what is fine
                CheckReport.problemLines(st.rows).forEach { (severity, titles) ->
                    Text(
                        stringResource(
                            if (severity == CheckStatus.BAD) R.string.np_chk_bad_label else R.string.np_chk_warn_label,
                        ) + ": " + titles,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (severity == CheckStatus.BAD) MaterialTheme.colorScheme.error else Color(0xFFD98A00),
                    )
                }
                val good = CheckReport.goodLine(st.rows)
                if (good.isNotBlank()) {
                    Text(
                        stringResource(R.string.np_chk_good_label) + ": " + good,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(PrivacyCheck.report(context)))
                        copied = true
                    },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(
                        if (copied) stringResource(R.string.np_chk_diag_copied) else stringResource(R.string.np_chk_copy_result),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // diagnostics: the text we need when a run does not finish on some device somewhere
        Row(
            modifier = Modifier.fillMaxWidth().clickable { showDiag = !showDiag },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                stringResource(R.string.np_chk_diag),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                if (showDiag) stringResource(R.string.np_chk_hide) else stringResource(R.string.np_chk_show),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            IconButton(
                onClick = {
                    clipboard.setText(AnnotatedString(PrivacyCheck.diagnostics(context)))
                    copied = true
                },
                modifier = Modifier.size(32.dp),
            ) {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = stringResource(R.string.np_chk_diag_copy),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
        AnimatedVisibility(visible = showDiag) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Text(
                    if (copied) stringResource(R.string.np_chk_diag_copied) + "\n" + PrivacyCheck.diagnostics(context)
                    else PrivacyCheck.diagnostics(context),
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(10.dp),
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
