package com.prirai.android.nira.addons

import android.content.Context
import android.util.Log
import com.prirai.android.nira.browser.profile.ProfileRuntime
import com.prirai.android.nira.browser.profile.realContext
import com.prirai.android.nira.ext.components
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Installs the extensions chosen for the running profile into its engine (once; when one is
 * missing it is installed again at the next start). The install goes through the profile's own
 * proxy chain and the browser's normal permission prompt, so the user sees what is granted.
 */
object ProfileExtensions {
    private const val TAG = "ProfileExtensions"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private fun mapFile(context: Context, profileId: String): File {
        val dir = File(context.realContext().filesDir, "profiles/$profileId").apply { mkdirs() }
        return File(dir, "installed_extensions.json")
    }

    private fun load(file: File): JSONObject = try { JSONObject(file.readText()) } catch (_: Exception) { JSONObject() }

    fun ensureInstalled(context: Context) {
        val profile = ProfileRuntime.profile ?: return
        if (profile.extensions.isEmpty()) return
        val app = context.applicationContext
        scope.launch {
            val installedIds = withContext(Dispatchers.IO) {
                runCatching { app.components.addonManager.getAddons().filter { it.isInstalled() }.map { it.id }.toSet() }.getOrNull()
            } ?: return@launch
            val file = mapFile(app, profile.id)
            val map = load(file)
            for (slug in profile.extensions) {
                val guid = map.optString(slug)
                if (guid.isNotEmpty() && guid in installedIds) continue
                try {
                    app.components.engine.installWebExtension(
                        url = "https://addons.mozilla.org/firefox/downloads/latest/$slug/",
                        onSuccess = { ext ->
                            runCatching {
                                val m = load(file)
                                m.put(slug, ext.id)
                                file.writeText(m.toString())
                            }
                        },
                        onError = { e -> Log.w(TAG, "install of $slug failed", e) },
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "install of $slug threw", e)
                }
            }
        }
    }
}
