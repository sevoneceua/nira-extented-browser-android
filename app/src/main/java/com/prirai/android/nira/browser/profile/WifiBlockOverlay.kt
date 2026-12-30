package com.prirai.android.nira.browser.profile

import android.content.Intent
import android.provider.Settings
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.prirai.android.nira.BrowserApp
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.tabs.HomePages
import com.prirai.android.nira.profiles.ProfilesActivity
import mozilla.components.browser.state.selector.selectedTab

/**
 * The page that covers the browser while a profile limited to some Wi-Fi networks is on another
 * one (or on none). The gateway already refuses every connection; this says why, and offers the
 * two ways out. It is a view on top of everything, so no tab, menu or page can show through.
 */
object WifiBlockOverlay {
    fun install(activity: ComponentActivity) {
        if (ProfileRuntime.profile?.wifiOnly != true) return
        val view = ComposeView(activity).apply { setContent { Content(activity) } }
        activity.addContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    @Composable
    private fun Content(activity: ComponentActivity) {
        val state by WifiGuard.state.collectAsState()
        val blocked = state as? WifiGuard.State.Blocked

        // back on an allowed network: the page that failed meanwhile is loaded again
        LaunchedEffect(blocked == null) {
            if (blocked == null && state is WifiGuard.State.Allowed) {
                val components = (activity.application as BrowserApp).components
                val url = components.store.state.selectedTab?.content?.url
                if (url != null && !HomePages.isHome(url) && url != "about:blank") components.sessionUseCases.reload()
            }
        }

        if (blocked == null) return
        val allowed = ProfileRuntime.profile?.allowedWifi.orEmpty()
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.np_wifi_blocked_title), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    when (blocked.reason) {
                        WifiRules.Reason.NO_WIFI -> stringResource(R.string.np_wifi_blocked_no_wifi)
                        WifiRules.Reason.NAME_UNREADABLE -> stringResource(R.string.np_wifi_blocked_unreadable)
                        WifiRules.Reason.NOT_ALLOWED -> stringResource(R.string.np_wifi_blocked_not_allowed, blocked.ssid.orEmpty())
                        WifiRules.Reason.MOBILE_DATA -> stringResource(R.string.np_wifi_blocked_mobile)
                    },
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.np_wifi_allowed_list, allowed.joinToString(", ")), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(24.dp))
                Button(onClick = { activity.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS)) }) {
                    Text(stringResource(R.string.np_wifi_open_settings))
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { activity.startActivity(Intent(activity, ProfilesActivity::class.java)) }) {
                    Text(stringResource(R.string.np_wifi_open_profiles))
                }
            }
        }
    }
}
