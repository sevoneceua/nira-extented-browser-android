package com.prirai.android.nira.profiles

import android.app.Activity
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.prirai.android.nira.browser.profile.BrowserProfile
import com.prirai.android.nira.browser.profile.ProfileManager
import com.prirai.android.nira.proxy.ProxyTester

/**
 * Start screen: the list of profiles. It runs in its own ":profiles" process so it never starts
 * the browser engine; the browser (main process) is started from here for exactly one profile.
 */
class ProfilesActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleCloseRequest(intent)
        setContent {
            ProfilesTheme {
                ProfilesApp(resumeTick.intValue)
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleCloseRequest(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }

    /** "Close profile" in the browser menu: end the running browser session, stay on the list. */
    private fun handleCloseRequest(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(EXTRA_CLOSE_PROFILE, false) != true) return
        intent.removeExtra(EXTRA_CLOSE_PROFILE)
        ProfileLauncher.closeRunning(this) { resumeTick.intValue++ }
    }

    companion object {
        const val EXTRA_CLOSE_PROFILE = "close_profile"
    }
}

@Composable
private fun ProfilesTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
private fun ProfilesApp(resumeTick: Int) {
    val context = LocalContext.current
    val activity = context as Activity
    val manager = remember { ProfileManager.getInstance(context) }
    var version by remember { mutableIntStateOf(0) }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var showExtensions by rememberSaveable { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    // profile to launch (second = the running browser must be replaced), and a pending "switch?" question
    var launchTarget by remember { mutableStateOf<Pair<BrowserProfile, Boolean>?>(null) }
    var switchTarget by remember { mutableStateOf<BrowserProfile?>(null) }

    val profiles = remember(version) { manager.getAllProfiles().sortedBy { it.name.lowercase() } }
    val runningId = remember(resumeTick, version, launchTarget) { ProfileLauncher.runningProfileId(context) }
    val runningName = profiles.firstOrNull { it.id == runningId }?.name ?: runningId

    fun launch(profile: BrowserProfile, replaceRunning: Boolean) {
        // Fail closed: profiles with proxies are launched only after at least one proxy answered.
        if (profile.proxies.isEmpty()) {
            ProfileLauncher.start(activity, profile, replaceRunning)
        } else {
            launchTarget = profile to replaceRunning
        }
    }

    if (showExtensions) {
        BackHandler { showExtensions = false }
        ExtensionsScreen(onClose = { showExtensions = false; version++ })
    } else if (creating || editingId != null) {
        BackHandler { creating = false; editingId = null }
        val existing = editingId?.let { id -> profiles.firstOrNull { it.id == id } }
        ProfileEditScreen(
            profile = existing,
            onSave = { saved ->
                if (existing == null) manager.addProfile(saved) else manager.updateProfile(saved)
                creating = false; editingId = null; version++
            },
            // the running profile cannot be deleted
            onDelete = existing?.takeIf { !it.isDefault && it.id != runningId }?.let { p ->
                {
                    manager.deleteProfile(p.id)
                    creating = false; editingId = null; version++
                }
            },
            onClose = { creating = false; editingId = null },
        )
    } else {
        ProfilesListScreen(
            profiles = profiles,
            runningName = runningName,
            onResumeRunning = { ProfileLauncher.resume(activity) },
            onExtensions = { showExtensions = true },
            onSettings = { showSettings = true },
            onLaunch = { p ->
                when {
                    runningId == null -> launch(p, replaceRunning = false)
                    runningId == p.id -> ProfileLauncher.resume(activity)
                    else -> switchTarget = p
                }
            },
            onEdit = { editingId = it.id },
            onAdd = { creating = true },
        )
    }

    if (showSettings) SettingsDialog(onClose = { showSettings = false })

    switchTarget?.let { target ->
        SwitchProfileDialog(
            runningName = runningName ?: "",
            targetName = target.name,
            onCloseAndOpen = { switchTarget = null; launch(target, replaceRunning = true) },
            onReturn = { switchTarget = null; ProfileLauncher.resume(activity) },
            onCancel = { switchTarget = null },
        )
    }

    launchTarget?.let { (target, replace) ->
        LaunchCheckDialog(
            profile = target,
            onProceed = { results ->
                var p = target
                // the first working proxy is the one the profile starts on: its exit is what a page sees
                val firstGeo = p.proxies.firstNotNullOfOrNull { (results[it.id] as? ProxyTester.Result.Ok)?.geo }
                if (firstGeo != null && firstGeo.ip.isNotBlank()) p = p.copy(detectedExitIp = firstGeo.ip)
                if (p.followsExitIp) {
                    // time zone of the exit IP of the first working proxy
                    val tz = p.proxies.firstNotNullOfOrNull {
                        (results[it.id] as? ProxyTester.Result.Ok)?.geo?.timezone?.takeIf { z -> z.isNotBlank() }
                    }
                    if (tz != null) p = p.copy(detectedTimezone = tz)
                }
                launchTarget = null
                ProfileLauncher.start(activity, p, replace)
            },
            onCancel = { launchTarget = null },
        )
    }
}
