package com.prirai.android.nira.profiles

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.BrowserProfile
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

internal data class Option(val value: String, val label: String)

/** "" = device default, then every language/region the system knows, sorted by name. */
internal fun languageOptions(context: Context): List<Option> {
    val device = Locale.getDefault().toLanguageTag()
    val list = Locale.getAvailableLocales()
        .filter { it.language.isNotEmpty() && it.script.isEmpty() && it.variant.isEmpty() && it.country.length != 3 }
        .map { Option(it.toLanguageTag(), "${it.getDisplayName(Locale.getDefault()).replaceFirstChar { c -> c.uppercase() }} — ${it.toLanguageTag()}") }
        .distinctBy { it.value }
        .sortedBy { it.label.lowercase() }
    return listOf(Option("", context.getString(R.string.np_info_device_default, device))) + list
}

private fun offsetLabel(tz: TimeZone): String {
    val minutes = tz.getOffset(System.currentTimeMillis()) / 60000
    val sign = if (minutes < 0) "-" else "+"
    return "UTC%s%02d:%02d".format(sign, abs(minutes) / 60, abs(minutes) % 60)
}

/** Device default, "by proxy" (auto), whole-hour UTC offsets, then every IANA zone with its offset. */
internal fun timezoneOptions(context: Context, withDevice: Boolean = true): List<Option> {
    val out = ArrayList<Option>()
    if (withDevice) out += Option("", context.getString(R.string.np_info_device_default, TimeZone.getDefault().id))
    out += Option(BrowserProfile.AUTO_TIMEZONE, context.getString(R.string.np_tz_auto))
    for (h in -12..14) {
        val id = when {
            h == 0 -> "Etc/UTC"
            h > 0 -> "Etc/GMT-$h" // POSIX-style names are inverted: Etc/GMT-3 is UTC+3
            else -> "Etc/GMT+${-h}"
        }
        out += Option(id, "UTC" + (if (h >= 0) "+" else "-") + abs(h))
    }
    val iana = TimeZone.getAvailableIDs()
        .filter { Regex("^[A-Za-z]+/[A-Za-z_\\-]+(/[A-Za-z_\\-]+)?$").matches(it) && !it.startsWith("Etc/") && !it.startsWith("SystemV/") }
        .map { it to TimeZone.getTimeZone(it) }
        .sortedWith(compareBy({ it.second.getOffset(System.currentTimeMillis()) }, { it.first }))
        .map { (id, tz) -> Option(id, "(${offsetLabel(tz)}) $id") }
    return out + iana
}

/** Read-only field that opens a picker when tapped. */
@Composable
internal fun PickerField(label: String, value: String, onClick: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = value,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Box(modifier = Modifier.matchParentSize().clickable(onClick = onClick))
    }
}

@Composable
internal fun OptionPickerDialog(
    title: String,
    options: List<Option>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, options) {
        if (query.isBlank()) options
        else options.filter { it.label.contains(query, ignoreCase = true) || it.value.contains(query, ignoreCase = true) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.np_search)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().height(360.dp).padding(top = 8.dp)) {
                    items(filtered, key = { it.value }) { o ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSelect(o.value) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = o.value == selected, onClick = null)
                            Text(o.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.np_action_cancel)) } },
    )
}

/** WebRTC choices; the first (empty) one is the default and says what that means for this profile. */
internal fun webRtcOptions(context: Context, hasProxies: Boolean): List<Option> = listOf(
    Option(
        "",
        context.getString(if (hasProxies) R.string.np_webrtc_default_proxy else R.string.np_webrtc_default_direct),
    ),
    Option("replace", context.getString(R.string.np_webrtc_replace)),
    Option("disabled", context.getString(R.string.np_webrtc_disabled)),
    Option("real", context.getString(R.string.np_webrtc_real)),
)

/** "" = the engine's own, then the Firefox-family presets by group, then a free text one. */
internal fun userAgentOptions(context: Context): List<Option> {
    val out = ArrayList<Option>()
    out += Option("", context.getString(R.string.np_ua_default))
    for (p in com.prirai.android.nira.browser.profile.UserAgents.PRESETS) out += Option(p.id, "${p.group}: ${p.label}")
    out += Option(com.prirai.android.nira.browser.profile.UserAgents.CUSTOM, context.getString(R.string.np_ua_custom))
    return out
}
