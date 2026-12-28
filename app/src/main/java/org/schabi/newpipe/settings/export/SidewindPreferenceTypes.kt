/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.settings.export

import android.content.SharedPreferences

/**
 * Settings the app stores as Long. A backup's preferences.json can't tell a
 * small Long from an Int, so on import these keys are restored as Long whatever
 * their size; otherwise reading one with getLong() crashes the app (e.g. at
 * start-up for kao_last_checked, which a settings migration sets to 0).
 *
 * SidewindPreferenceTypesTest fails if the app reads or writes a Long setting
 * that is missing here.
 */
internal val LONG_PREFERENCE_KEYS = setOf(
    "kao_last_checked",
    "screen_brightness_timestamp_key",
    "update_expiry_key"
)

/**
 * Puts back as Long any of [LONG_PREFERENCE_KEYS] that an import before the fix
 * saved as Int, which made the app crash at every start. Run at start-up,
 * before anything reads them.
 */
fun repairLongPreferences(preferences: SharedPreferences) {
    val all = preferences.all
    val broken = LONG_PREFERENCE_KEYS.filter { all[it] is Int }
    if (broken.isNotEmpty()) {
        val editor = preferences.edit()
        broken.forEach { editor.putLong(it, (all[it] as Int).toLong()) }
        editor.apply()
    }
}
