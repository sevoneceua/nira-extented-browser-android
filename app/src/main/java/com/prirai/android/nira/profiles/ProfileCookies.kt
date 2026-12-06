package com.prirai.android.nira.profiles

import android.content.Context
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.prirai.android.nira.R
import com.prirai.android.nira.browser.profile.ProfileRuntime
import com.prirai.android.nira.ext.components
import mozilla.components.concept.engine.Engine

/** Clear the cookies of the profile that is running (its engine only holds this profile's data). */
object ProfileCookies {
    fun confirmAndClear(context: Context) {
        val name = ProfileRuntime.profile?.name ?: return
        AlertDialog.Builder(context)
            .setTitle(R.string.np_clear_cookies_title)
            .setMessage(context.getString(R.string.np_clear_cookies_text, name))
            .setPositiveButton(R.string.np_action_confirm_delete) { _, _ ->
                context.components.engine.clearData(
                    Engine.BrowsingData.select(Engine.BrowsingData.COOKIES),
                    onSuccess = {
                        Toast.makeText(context, R.string.np_clear_cookies_done, Toast.LENGTH_SHORT).show()
                    },
                    onError = {},
                )
            }
            .setNegativeButton(R.string.np_action_cancel, null)
            .show()
    }

    /** Removes cached pages and images only; cookies, logins and extension data stay. */
    fun clearCache(context: Context) {
        context.components.engine.clearData(
            Engine.BrowsingData.select(Engine.BrowsingData.NETWORK_CACHE, Engine.BrowsingData.IMAGE_CACHE),
            onSuccess = { Toast.makeText(context, R.string.np_clear_cache_done, Toast.LENGTH_SHORT).show() },
            onError = {},
        )
    }
}
