package com.prirai.android.nira.addons

import android.content.Context
import com.prirai.android.nira.browser.profile.CrossProcessPrefs
import com.prirai.android.nira.browser.profile.realContext
import org.json.JSONArray
import org.json.JSONObject

/** An extension the user added to the app-wide list (from addons.mozilla.org). */
data class CatalogExtension(val slug: String, val name: String)

/**
 * App-wide list of extensions available to profiles. Which profile gets which one is set in the
 * profile editor; the extension is installed into that profile's engine when the profile starts.
 * (uBlock Origin is not part of this list: it is bundled and always present.)
 */
object ExtensionCatalog {
    private const val STORE = "extension_catalog"
    private const val KEY = "items"

    private fun store(context: Context) = CrossProcessPrefs(context.realContext(), STORE)

    fun list(context: Context): List<CatalogExtension> {
        val raw = store(context).getString(KEY, "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val slug = o.optString("slug").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            CatalogExtension(slug, o.optString("name").ifBlank { slug })
        }
    }

    private fun save(context: Context, items: List<CatalogExtension>) {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("slug", it.slug).put("name", it.name)) }
        store(context).edit { putString(KEY, arr.toString()) }
    }

    /** Accepts an addons.mozilla.org link or a bare slug; returns the added entry or null if invalid. */
    fun add(context: Context, input: String): CatalogExtension? {
        val slug = parseSlug(input) ?: return null
        val items = list(context)
        if (items.any { it.slug == slug }) return items.first { it.slug == slug }
        val entry = CatalogExtension(slug, slug)
        save(context, items + entry)
        return entry
    }

    fun remove(context: Context, slug: String) {
        save(context, list(context).filterNot { it.slug == slug })
    }

    internal fun parseSlug(input: String): String? {
        val t = input.trim()
        if (t.isEmpty()) return null
        val fromUrl = Regex("addons\\.mozilla\\.org/(?:[A-Za-z\\-_]+/)?(?:firefox/)?addon/([^/?#]+)").find(t)?.groupValues?.get(1)
        val slug = (fromUrl ?: t).trim().trim('/')
        return slug.takeIf { Regex("^[A-Za-z0-9._~\\-]{1,100}$").matches(it) }
    }
}
