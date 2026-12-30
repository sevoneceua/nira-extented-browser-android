package com.prirai.android.nira.profiles

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.proxy.ProxyEntry
import com.prirai.android.nira.proxy.ProxyTester
import com.prirai.android.nira.proxy.ProxyType
import com.prirai.android.nira.proxy.SsMethod
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** Measured proxies first (throughput, then latency), the unmeasured ones keep their order. */
private fun List<Pair<ProxyDraft, ProxySpeedStore.Entry?>>.sortedWithBy(): List<ProxyDraft> {
    val rank = { e: ProxySpeedStore.Entry? -> if (e == null) Double.MAX_VALUE else e.rank }
    return sortedBy { rank(it.second) }.map { it.first }
}

internal data class ProxyDraft(
    val id: String = UUID.randomUUID().toString(),
    val type: ProxyType = ProxyType.SOCKS5,
    val host: String = "",
    val port: String = "",
    val username: String = "",
    val password: String = "",
    val method: String = SsMethod.AES_256_GCM.wire,
    val name: String = "",
) {
    fun toEntry() = ProxyEntry(
        id = id,
        type = type,
        host = host.trim(),
        port = port.trim().toIntOrNull() ?: 0,
        username = username.ifBlank { null },
        password = password.ifEmpty { null },
        method = if (type == ProxyType.SHADOWSOCKS) method else null,
        name = name.trim(),
    )

    val portValid get() = port.trim().toIntOrNull()?.let { it in 1..65535 } == true
}

private val EDITABLE_TYPES = listOf(
    ProxyType.SOCKS5, ProxyType.SOCKS4A, ProxyType.HTTP, ProxyType.HTTPS, ProxyType.SHADOWSOCKS,
)
private val IPV4_REGEX = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProfileEditScreen(
    profile: BrowserProfile?,
    onSave: (BrowserProfile) -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var name by rememberSaveable(profile?.id) { mutableStateOf(profile?.name ?: "") }
    var note by rememberSaveable(profile?.id) { mutableStateOf(profile?.note ?: "") }
    var language by rememberSaveable(profile?.id) { mutableStateOf(profile?.language ?: "") }
    var timezone by rememberSaveable(profile?.id) { mutableStateOf(profile?.timezone ?: BrowserProfile.AUTO_TIMEZONE) }
    var webrtc by rememberSaveable(profile?.id) { mutableStateOf(profile?.webrtc ?: "") }
    var uaPreset by rememberSaveable(profile?.id) { mutableStateOf(profile?.uaPreset ?: "") }
    var uaCustom by rememberSaveable(profile?.id) { mutableStateOf(profile?.uaCustom ?: "") }
    var wifiOnly by rememberSaveable(profile?.id) { mutableStateOf(profile?.wifiOnly ?: false) }
    val allowedWifi = remember(profile?.id) { mutableStateListOf<String>().apply { addAll(profile?.allowedWifi ?: emptyList()) } }
    var wifiInput by rememberSaveable { mutableStateOf("") }
    var wifiNote by remember { mutableStateOf<String?>(null) }
    val proxies: SnapshotStateList<ProxyDraft> = remember(profile?.id) {
        mutableStateListOf<ProxyDraft>().apply {
            profile?.proxies?.forEach {
                add(
                    ProxyDraft(
                        id = it.id,
                        type = it.type,
                        host = it.host,
                        port = it.port.toString(),
                        username = it.username ?: "",
                        password = it.password ?: "",
                        method = it.method ?: SsMethod.AES_256_GCM.wire,
                        name = it.name,
                    ),
                )
            }
        }
    }
    val catalog = remember { com.prirai.android.nira.addons.ExtensionCatalog.list(context) }
    val selectedExt = remember(profile?.id) { mutableStateListOf<String>().apply { addAll(profile?.extensions ?: emptyList()) } }
    var error by remember { mutableStateOf<String?>(null) }
    var speedNote by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }

    fun validate(): String? {
        if (name.isBlank()) return context.getString(R.string.np_err_name)
        proxies.forEachIndexed { i, d ->
            val n = i + 1
            if (d.host.isBlank()) return context.getString(R.string.np_err_proxy_host, n)
            if (!d.portValid) return context.getString(R.string.np_err_proxy_port, n)
            if (d.type == ProxyType.SHADOWSOCKS) {
                if (d.password.isEmpty()) return context.getString(R.string.np_err_ss_password, n)
                val m = SsMethod.parse(d.method)
                if (m == null || !m.isAvailable) return context.getString(R.string.np_err_ss_method, n)
            }
        }
        if (timezone.isNotBlank() && timezone != BrowserProfile.AUTO_TIMEZONE &&
            timezone.trim() !in java.util.TimeZone.getAvailableIDs()
        ) {
            return context.getString(R.string.np_err_timezone)
        }
        if (uaPreset == com.prirai.android.nira.browser.profile.UserAgents.CUSTOM && uaCustom.isBlank()) {
            return context.getString(R.string.np_err_ua_custom)
        }
        if (wifiOnly && allowedWifi.isEmpty()) return context.getString(R.string.np_err_wifi_empty)
        return null
    }

    fun save() {
        val problem = validate()
        if (problem != null) {
            error = problem
            return
        }
        val base = profile ?: BrowserProfile(
            name = name.trim(),
            color = BrowserProfile.PROFILE_COLORS.random(),
            emoji = BrowserProfile.getEmojiForIndex(0),
        )
        onSave(
            base.copy(
                name = if (base.isDefault) base.name else name.trim(),
                note = note.trim(),
                language = language.trim(),
                timezone = timezone.trim(),
                webrtc = webrtc,
                uaPreset = uaPreset,
                uaCustom = uaCustom.trim(),
                wifiOnly = wifiOnly,
                allowedWifi = allowedWifi.toList(),
                proxies = proxies.map { it.toEntry() },
                extensions = selectedExt.filter { slug -> catalog.any { it.slug == slug } },
            ),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(stringResource(if (profile == null) R.string.np_edit_title_new else R.string.np_edit_title))
                },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.np_action_back))
                    }
                },
                actions = {
                    TextButton(onClick = { save() }) { Text(stringResource(R.string.np_action_save)) }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it; error = null },
                label = { Text(stringResource(R.string.np_field_name)) },
                singleLine = true,
                enabled = profile?.isDefault != true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = note,
                onValueChange = { note = it },
                label = { Text(stringResource(R.string.np_field_note)) },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            val languages = remember { languageOptions(context) }
            val hasProxies = proxies.isNotEmpty()
            val zones = remember(hasProxies) { timezoneOptions(context, withDevice = !hasProxies) }
            // empty means "auto" on a profile with proxies
            val shownZone = if (timezone.isBlank() && hasProxies) BrowserProfile.AUTO_TIMEZONE else timezone
            var showLanguage by remember { mutableStateOf(false) }
            var showZone by remember { mutableStateOf(false) }
            PickerField(
                label = stringResource(R.string.np_field_language),
                value = languages.firstOrNull { it.value == language }?.label ?: language,
                onClick = { showLanguage = true },
            )
            PickerField(
                label = stringResource(R.string.np_field_timezone),
                value = zones.firstOrNull { it.value == shownZone }?.label ?: shownZone,
                onClick = { showZone = true },
            )
            if (showLanguage) {
                OptionPickerDialog(
                    title = stringResource(R.string.np_field_language),
                    options = languages,
                    selected = language,
                    onSelect = { language = it; showLanguage = false; error = null },
                    onDismiss = { showLanguage = false },
                )
            }
            if (showZone) {
                OptionPickerDialog(
                    title = stringResource(R.string.np_field_timezone),
                    options = zones,
                    selected = shownZone,
                    onSelect = { timezone = it; showZone = false; error = null },
                    onDismiss = { showZone = false },
                )
            }

            val webrtcOptions = remember(hasProxies) { webRtcOptions(context, hasProxies) }
            val uaOptions = remember { userAgentOptions(context) }
            var showWebrtc by remember { mutableStateOf(false) }
            var showUa by remember { mutableStateOf(false) }
            PickerField(
                label = stringResource(R.string.np_field_webrtc),
                value = webrtcOptions.firstOrNull { it.value == webrtc }?.label ?: webrtc,
                onClick = { showWebrtc = true },
            )
            PickerField(
                label = stringResource(R.string.np_field_useragent),
                value = uaOptions.firstOrNull { it.value == uaPreset }?.label ?: uaPreset,
                onClick = { showUa = true },
            )
            if (uaPreset == com.prirai.android.nira.browser.profile.UserAgents.CUSTOM) {
                OutlinedTextField(
                    value = uaCustom,
                    onValueChange = { uaCustom = it.replace("\n", "").replace("\r", ""); error = null },
                    label = { Text(stringResource(R.string.np_field_ua_custom)) },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (uaPreset.isNotEmpty()) {
                Text(stringResource(R.string.np_ua_hint), style = MaterialTheme.typography.bodySmall)
            }
            if (showWebrtc) {
                OptionPickerDialog(
                    title = stringResource(R.string.np_field_webrtc),
                    options = webrtcOptions,
                    selected = webrtc,
                    onSelect = { webrtc = it; showWebrtc = false },
                    onDismiss = { showWebrtc = false },
                )
            }
            if (showUa) {
                OptionPickerDialog(
                    title = stringResource(R.string.np_field_useragent),
                    options = uaOptions,
                    selected = uaPreset,
                    onSelect = { uaPreset = it; showUa = false; error = null },
                    onDismiss = { showUa = false },
                )
            }

            Text(stringResource(R.string.np_section_wifi), style = MaterialTheme.typography.titleMedium)
            val unreadable = stringResource(R.string.np_wifi_unreadable)
            fun addCurrentNetwork() {
                wifiNote = null
                com.prirai.android.nira.browser.profile.WifiGuard.readCurrentSsid(context) { reading ->
                    val current = reading.ssid
                    if (current == null) {
                        wifiNote = unreadable + " (" + reading.details + ")"
                    } else {
                        if (current !in allowedWifi) allowedWifi.add(current)
                        error = null
                    }
                }
            }
            var nearby by remember { mutableStateOf<List<String>>(emptyList()) }
            var showNearby by remember { mutableStateOf(false) }
            val askLocation = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { granted -> if (granted) addCurrentNetwork() else wifiNote = unreadable }
            val askNearby = androidx.activity.compose.rememberLauncherForActivityResult(
                androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
            ) { granted ->
                if (granted) {
                    nearby = com.prirai.android.nira.browser.profile.WifiGuard.nearbySsids(context)
                    showNearby = true
                } else {
                    wifiNote = unreadable
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.np_wifi_only), modifier = Modifier.weight(1f))
                androidx.compose.material3.Switch(checked = wifiOnly, onCheckedChange = { wifiOnly = it; error = null })
            }
            if (wifiOnly) {
                Text(stringResource(R.string.np_wifi_only_hint), style = MaterialTheme.typography.bodySmall)
                allowedWifi.toList().forEach { ssid ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(ssid, modifier = Modifier.weight(1f))
                        IconButton(onClick = { allowedWifi.remove(ssid) }) {
                            Icon(Icons.Filled.Delete, contentDescription = null)
                        }
                    }
                }
                OutlinedTextField(
                    value = wifiInput,
                    onValueChange = { wifiInput = it.replace("\n", "") },
                    label = { Text(stringResource(R.string.np_wifi_add_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val name = wifiInput.trim()
                            if (name.isNotEmpty() && name !in allowedWifi) allowedWifi.add(name)
                            wifiInput = ""
                            error = null
                        },
                    ) { Text(stringResource(R.string.np_wifi_add)) }
                    OutlinedButton(
                        onClick = {
                            if (com.prirai.android.nira.browser.profile.WifiGuard.hasLocationPermission(context)) {
                                addCurrentNetwork()
                            } else {
                                askLocation.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
                            }
                        },
                    ) { Text(stringResource(R.string.np_wifi_add_current)) }
                }
                OutlinedButton(
                    onClick = {
                        if (com.prirai.android.nira.browser.profile.WifiGuard.hasLocationPermission(context)) {
                            nearby = com.prirai.android.nira.browser.profile.WifiGuard.nearbySsids(context)
                            showNearby = true
                        } else {
                            askNearby.launch(android.Manifest.permission.ACCESS_FINE_LOCATION)
                        }
                    },
                ) { Text(stringResource(R.string.np_wifi_nearby)) }
                if (showNearby) {
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = { showNearby = false },
                        confirmButton = {
                            androidx.compose.material3.TextButton(onClick = { showNearby = false }) {
                                Text(stringResource(android.R.string.ok))
                            }
                        },
                        title = { Text(stringResource(R.string.np_wifi_nearby_title)) },
                        text = {
                            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                                if (nearby.isEmpty()) {
                                    Text(stringResource(R.string.np_wifi_nearby_empty))
                                } else {
                                    nearby.forEach { ssid ->
                                        androidx.compose.material3.TextButton(
                                            onClick = {
                                                if (ssid !in allowedWifi) allowedWifi.add(ssid)
                                                showNearby = false
                                                error = null
                                            },
                                        ) { Text(ssid) }
                                    }
                                }
                            }
                        },
                    )
                }
                wifiNote?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }

            Text(stringResource(R.string.np_section_proxies), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.np_proxies_optional), style = MaterialTheme.typography.bodySmall)
            Text(
                stringResource(R.string.np_proxy_failover_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            proxies.forEachIndexed { index, draft ->
                key(draft.id) {
                    ProxyCard(
                        index = index,
                        count = proxies.size,
                        draft = draft,
                        onChange = { proxies[index] = it; error = null },
                        onMoveUp = { if (index > 0) proxies.add(index - 1, proxies.removeAt(index)) },
                        onMoveDown = { if (index < proxies.lastIndex) proxies.add(index + 1, proxies.removeAt(index)) },
                        onDelete = { proxies.removeAt(index) },
                    )
                }
            }
            OutlinedButton(onClick = { proxies.add(ProxyDraft()) }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Text(stringResource(R.string.np_proxy_add), modifier = Modifier.padding(start = 8.dp))
            }
            // The order of this list is the failover order, so putting the measured fastest proxy
            // on top is the whole point of measuring them. Manual arrows stay available: the
            // numbers are one run's opinion, not a fact.
            if (proxies.size > 1) {
                OutlinedButton(onClick = {
                    val measured = ProxySpeedStore.all(context)
                    val scored = proxies.map { it to measured[it.id]?.takeIf { e -> e.usable } }
                    if (scored.none { it.second != null }) {
                        speedNote = context.getString(R.string.np_speed_sort_none)
                        return@OutlinedButton
                    }
                    val sorted = scored.sortedWithBy()
                    proxies.clear()
                    proxies.addAll(sorted)
                    val top = measured[sorted.first().id]
                    speedNote = top?.render()?.takeIf { it.isNotBlank() }
                        ?: context.getString(R.string.np_speed_sort_none)
                }) {
                    Icon(Icons.Default.Refresh, contentDescription = null)
                    Text(stringResource(R.string.np_speed_sort), modifier = Modifier.padding(start = 8.dp))
                }
                speedNote?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (catalog.isNotEmpty()) {
                Text(stringResource(R.string.np_ext_section), style = MaterialTheme.typography.titleMedium)
                catalog.forEach { ext ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(
                            checked = ext.slug in selectedExt,
                            onCheckedChange = { on -> if (on) selectedExt.add(ext.slug) else selectedExt.remove(ext.slug) },
                        )
                        Text(ext.name, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }

            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }

            if (onDelete != null) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text(stringResource(R.string.np_action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
            Spacer(Modifier.height(48.dp))
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.np_delete_title)) },
            text = { Text(stringResource(R.string.np_delete_text, name)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; onDelete() }) {
                    Text(stringResource(R.string.np_action_confirm_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.np_action_cancel)) }
            },
        )
    }
}

@Composable
private fun ProxyCard(
    index: Int,
    count: Int,
    draft: ProxyDraft,
    onChange: (ProxyDraft) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPassword by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    val hostLooksLikeName = draft.host.isNotBlank() && !IPV4_REGEX.matches(draft.host.trim()) && !draft.host.contains(':')

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${index + 1}.", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(end = 8.dp))
                DropdownField(
                    label = stringResource(R.string.np_proxy_type),
                    value = typeLabel(draft.type),
                    options = EDITABLE_TYPES.map { it to typeLabel(it) },
                    onSelect = { onChange(draft.copy(type = it)) },
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onMoveUp, enabled = index > 0) {
                    Icon(Icons.Default.KeyboardArrowUp, contentDescription = stringResource(R.string.np_proxy_move_up))
                }
                IconButton(onClick = onMoveDown, enabled = index < count - 1) {
                    Icon(Icons.Default.KeyboardArrowDown, contentDescription = stringResource(R.string.np_proxy_move_down))
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.np_proxy_delete))
                }
            }
            OutlinedTextField(
                value = draft.name,
                onValueChange = { onChange(draft.copy(name = it)) },
                label = { Text(stringResource(R.string.np_proxy_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = draft.host,
                onValueChange = { onChange(draft.copy(host = it)) },
                label = { Text(stringResource(R.string.np_proxy_host)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            if (hostLooksLikeName) {
                Text(
                    stringResource(R.string.np_proxy_host_warning),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = draft.port,
                onValueChange = { onChange(draft.copy(port = it.filter(Char::isDigit).take(5))) },
                label = { Text(stringResource(R.string.np_proxy_port)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(),
            )
            if (draft.type != ProxyType.SHADOWSOCKS) {
                OutlinedTextField(
                    value = draft.username,
                    onValueChange = { onChange(draft.copy(username = it)) },
                    label = { Text(stringResource(R.string.np_proxy_user)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (draft.type != ProxyType.SOCKS4A) {
                OutlinedTextField(
                    value = draft.password,
                    onValueChange = { onChange(draft.copy(password = it)) },
                    label = { Text(stringResource(R.string.np_proxy_password)) },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = null,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (draft.type == ProxyType.SHADOWSOCKS) {
                DropdownField(
                    label = stringResource(R.string.np_proxy_method),
                    value = draft.method,
                    options = SsMethod.entries.map { m ->
                        m.wire to if (m.isAvailable) m.wire else stringResource(R.string.np_cipher_unavailable, m.wire)
                    },
                    onSelect = { onChange(draft.copy(method = it)) },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    enabled = !testing && draft.host.isNotBlank() && draft.portValid,
                    onClick = {
                        testing = true
                        testResult = null
                        scope.launch {
                            val result = withContext(Dispatchers.IO) { ProxyTester.test(draft.toEntry()) }
                            testResult = when (result) {
                                is ProxyTester.Result.Ok -> result.summary()
                                is ProxyTester.Result.Failed ->
                                    context.getString(R.string.np_proxy_test_failed, result.reason)
                            }
                            testing = false
                        }
                    },
                ) { Text(stringResource(if (testing) R.string.np_proxy_testing else R.string.np_proxy_test)) }
                testResult?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
private fun <T> DropdownField(label: String, value: String, options: List<Pair<T, String>>, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text("$label: $value") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (v, text) ->
                DropdownMenuItem(text = { Text(text) }, onClick = { onSelect(v); open = false })
            }
        }
    }
}
