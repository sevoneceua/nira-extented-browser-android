package com.prirai.android.nira.profiles

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import com.prirai.android.nira.BuildConfig
import com.prirai.android.nira.browser.profile.CrossProcessPrefs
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
 *
 * The GitHub API is anonymous here, which means sixty requests an hour per IP address - and a
 * phone on a provider's shared address shares that quota with strangers. So the probe caches what
 * it last read and re-asks with `If-None-Match`: a hit answers 304 without touching the quota, and
 * a 403/429 still shows the last known state instead of turning the card into an error.
 */
internal object ReleaseProbe {
    private const val TAG = "NiraReleaseProbe"
    const val RELEASES_API = "https://api.github.com/repos/sevoneceua/nira-extented-browser-android/releases/latest"
    const val RELEASES_PAGE = "https://github.com/sevoneceua/nira-extented-browser-android/releases/latest"
    private const val STORE = "niraex_updates"
    private const val KEY_ETAG = "etag"
    private const val KEY_BODY = "body"
    private const val KEY_AT = "at"
    private const val CONNECT_MS = 5000
    private const val READ_MS = 6000
    private const val MAX_CACHED_BODY = 20000

    data class Info(
        val version: String,
        val notes: String,
        val apkUrl: String,
        val sizeBytes: Long,
        /** The release exists but its APKs are not attached yet: the workflow is still running. */
        val uploading: Boolean = false,
        /** No asset for this device's ABI. */
        val missingAbi: Boolean = false,
        /** The update is flagged critical: the update card turns light red (see [isCritical]). */
        val critical: Boolean = false,
    )

    /** Result of one probe. [cached] means "this is what we last read from GitHub", not "brand new". */
    sealed class Outcome {
        data class Current(val cached: Boolean = false) : Outcome()
        data class Newer(val info: Info, val cached: Boolean = false) : Outcome()
        data class Error(val reason: String, val hint: String = "") : Outcome()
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

    /**
     * Is this release a critical update (the update card gets a light red background)?
     *
     * Deliberately always false for now: how a release is marked critical (a line in the release
     * notes, a flag file, a minimum supported version) is still to be decided. Only this function
     * has to change when it is; the card already renders [UpdateTone.Critical].
     */
    @Suppress("UNUSED_PARAMETER")
    fun isCritical(release: JSONObject): Boolean = false

    /** The APK of this release built for the running device, or "". */
    fun pickAsset(json: JSONObject): Pair<String, Long> {
        val abi = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
        val assets = json.optJSONArray("assets") ?: return "" to 0L
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (abi.isNotBlank() && name.contains(abi) && name.endsWith(".apk", ignoreCase = true)) {
                return a.optString("browser_download_url") to a.optLong("size")
            }
        }
        return "" to 0L
    }

    suspend fun check(context: Context): Outcome = withContext(Dispatchers.IO) {
        val prefs = store(context)
        val attempt = fetch(prefs.getString(KEY_ETAG, null))
        when {
            attempt.status < 0 -> failed(prefs, "network: ${attempt.rateHint.ifBlank { "unreachable" }}")

            attempt.status == HttpURLConnection.HTTP_OK -> {
                val text = attempt.body
                if (text.isNullOrBlank()) return@withContext failed(prefs, "empty response")
                prefs.edit {
                    putString(KEY_ETAG, attempt.etag.orEmpty())
                    putString(KEY_BODY, text.take(MAX_CACHED_BODY))
                    putString(KEY_AT, System.currentTimeMillis().toString())
                }
                interpret(text, cached = false)
            }

            // 304 costs no quota and is still an answer about the newest release
            attempt.status == HttpURLConnection.HTTP_NOT_MODIFIED -> failed(prefs, "github says nothing changed")

            // anonymous quota: the cache is the answer until the window rolls over
            attempt.status == 403 || attempt.status == 429 ->
                failed(prefs, "github quota (http ${attempt.status})").let {
                    if (it is Outcome.Error) it.copy(hint = attempt.rateHint) else it
                }

            else -> failed(prefs, "http ${attempt.status}")
        }
    }

    private fun store(context: Context) = CrossProcessPrefs(context.applicationContext, STORE)

    /** A previously read release is worth more than a fresh error. */
    private fun failed(prefs: CrossProcessPrefs, why: String): Outcome {
        val body = prefs.getString(KEY_BODY, null)
        val at = prefs.getString(KEY_AT, null)?.toLongOrNull() ?: 0L
        if (body.isNullOrBlank() || at == 0L) return Outcome.Error(why)
        val outcome = interpret(body, cached = true)
        return if (outcome is Outcome.Error) Outcome.Error(why) else outcome
    }

    private fun interpret(body: String, cached: Boolean): Outcome {
        val obj = runCatching { JSONObject(body) }.getOrNull()
            ?: return Outcome.Error("bad json")
        val version = obj.optString("tag_name").removePrefix("v")
        if (version.isBlank()) return Outcome.Error("empty tag")
        if (!isNewerVersion(version, BuildConfig.VERSION_NAME)) return Outcome.Current(cached)
        val (url, size) = pickAsset(obj)
        val anyAsset = (obj.optJSONArray("assets")?.length() ?: 0) > 0
        return Outcome.Newer(
            Info(
                critical = isCritical(obj),
                version = version,
                notes = obj.optString("body"),
                apkUrl = url,
                sizeBytes = size,
                uploading = !anyAsset,
                missingAbi = anyAsset && url.isBlank(),
            ),
            cached,
        )
    }

    private class Attempt(
        val status: Int,
        val body: String? = null,
        val etag: String? = null,
        val rateHint: String = "",
    )

    private fun fetch(ifNoneMatch: String?): Attempt {
        return try {
            val conn = (URL(RELEASES_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_MS
                readTimeout = READ_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "Nira-browser-update-checker")
                if (!ifNoneMatch.isNullOrBlank()) setRequestProperty("If-None-Match", ifNoneMatch)
            }
            val status = conn.responseCode
            val hint = if (status == 403 || status == 429) {
                val left = conn.getHeaderField("X-RateLimit-Remaining")
                val reset = conn.getHeaderField("X-RateLimit-Reset")?.toLongOrNull()
                val waitMin = if (reset != null) ((reset * 1000 - System.currentTimeMillis()) / 60000).coerceAtLeast(0) else -1
                listOfNotNull(
                    left?.let { "осталось запросов: $it" },
                    if (waitMin >= 0) "окно обновится через ~${waitMin} мин" else null,
                ).joinToString(", ")
            } else {
                ""
            }
            val body = if (status in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            Attempt(status, body, conn.getHeaderField("ETag"), hint).also { conn.disconnect() }
        } catch (t: Throwable) {
            Log.w(TAG, "release probe failed", t)
            Attempt(-1, rateHint = t.javaClass.simpleName)
        }
    }

    /** When GitHub was last actually read, for the "проверено …" line; 0 if never. */
    fun lastSeen(context: Context): Long =
        store(context).getString(KEY_AT, null)?.toLongOrNull() ?: 0L

    fun openReleasePage(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(RELEASES_PAGE))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
