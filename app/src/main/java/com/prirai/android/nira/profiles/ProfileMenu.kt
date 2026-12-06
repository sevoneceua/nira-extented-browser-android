package com.prirai.android.nira.profiles

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import com.prirai.android.nira.R

/** The "Profiles" entry of the browser menu: one list instead of several menu items. */
object ProfileMenu {
    fun show(context: Context) {
        val labels = arrayOf(
            context.getString(R.string.np_menu_to_profiles),
            context.getString(R.string.np_menu_profile_note),
            context.getString(R.string.np_menu_clear_cookies),
            context.getString(R.string.np_menu_clear_cache),
            context.getString(R.string.np_menu_close_profile),
        )
        AlertDialog.Builder(context)
            .setTitle(R.string.np_menu_profiles)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> context.startActivity(Intent(context, ProfilesActivity::class.java))
                    1 -> ProfileNoteDialog.show(context)
                    2 -> ProfileCookies.confirmAndClear(context)
                    3 -> ProfileCookies.clearCache(context)
                    4 -> context.startActivity(
                        Intent(context, ProfilesActivity::class.java)
                            .putExtra(ProfilesActivity.EXTRA_CLOSE_PROFILE, true)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
                    )
                }
            }
            .setNegativeButton(R.string.np_action_cancel, null)
            .show()
    }
}
