package com.prirai.android.nira.profiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.prirai.android.nira.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * "Is there a newer NiraEx?" for the profile list screen.
 *
 * It cannot reuse [com.prirai.android.nira.update.UpdateChecker]: that one fetches through the
 * browser's HTTP client, and this screen runs in the ":profiles" process, where the browser
 * components are never created (BrowserApp.onCreate returns early). So this is a plain
 * HttpURLConnection against the same GitHub endpoint, with the version rule shared
 * ([isNewerVersion]) with the in-app updater.
 */
internal object ReleaseProbe {
    private const val TAG = "NiraReleaseProbe"
    const val RELEASES_API = "https://api.github.com/repos/sevoneceua/nira-extented-browser-android/releases/latest"
    const val RELEASES_PAGE = "https://github.com/sevoneceua/nira-extented-browser-android/releases/latest"

    data class Info(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

    /** Result of one probe. */
    sealed class Outcome {
        data object Current : Outcome()
        data class Newer(val info: Info) : Outcome()
        data class Error(val reason: String) : Outcome()
    }

    /**
     * Is [remote] newer than [local]? The version here is a *decimal*, not a pair of numbers:
     * "0.61" is the first fix of 0.6 and must sort below "0.7". So compare the values (the same
     * rule as `VERSION * 100` for versionCode in app/build.gradle); a three-part tag falls back to
     * component-wise compare.
     */
    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = remote.removePrefix("v").trim()
        val l = local.removePrefix("v").trim()
        val rv = runCatching { java.math.BigDecimal(r) }.getOrNull()
        val lv = runCatching { java.math.BigDecimal(l) }.getOrNull()
        if (rv != null && lv != null) return rv.compareTo(lv) > 0
        val ra = r.split('.')
        val la = l.split('.')
        for (i in 0 until maxOf(ra.size, la.size)) {
            val a = ra.getOrNull(i)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            val b = la.getOrNull(i)?.takeWhile { it.isDigit() }?.toIntOrNull() ?: 0
            if (a != b) return a > b
        }
        return false
    }

    suspend fun check(context: Context): Outcome = withContext(Dispatchers.IO) {
        try {
            val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Nira-browser-update-checker")
            }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }
                ?.also { conn.disconnect() }
            if (body == null || code !in 200..299) return@withContext Outcome.Error("http $code")
            val obj = JSONObject(body)
            val tag = obj.optString("tag_name")
            val version = tag.removePrefix("v")
            if (version.isBlank()) return@withContext Outcome.Error("empty tag")
            if (!isNewerVersion(version, BuildConfig.VERSION_NAME)) return@withContext Outcome.Current
            val assets: org.json.JSONArray? = obj.optJSONArray("assets")
            val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            var url = ""
            var size = 0L
            if (assets != null && abi.isNotBlank()) {
                for (i in 0 until assets.length()) {
                    val a = assets.optJSONObject(i) ?: continue
                    val name = a.optString("name")
                    if (name.contains(abi) && name.endsWith(".apk", ignoreCase = true)) {
                        url = a.optString("browser_download_url")
                        size = a.optLong("size")
                        break
                    }
                }
            }
            Outcome.Newer(Info(version, obj.optString("body"), url, size))
        } catch (t: Throwable) {
            Log.w(TAG, "release probe failed", t)
            Outcome.Error(t.javaClass.simpleName)
        }
    }

    fun openReleasePage(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
