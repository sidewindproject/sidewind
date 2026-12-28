/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.content.Context
import android.content.SharedPreferences.OnSharedPreferenceChangeListener
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Keeps [FollowedPlaylists] in the app's settings, not in the database: its structure has to stay
 * the same as NewPipe's. That way they are also part of a backup's settings.
 */
class FollowedPlaylistStore(context: Context) {
    private val preferences =
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)

    /** Cheap, as it is called for each playlist in a list and each channel in a feed refresh. */
    fun get(): FollowedPlaylists {
        val json = try {
            preferences.getString(KEY, null)
        } catch (e: ClassCastException) {
            // only from a backup that was tampered with; crashing would happen again and again
            null
        }
        lastRead?.let { (lastJson, followed) -> if (lastJson == json) return followed }
        return FollowedPlaylists.fromJson(json).also { lastRead = json to it }
    }

    fun update(change: (FollowedPlaylists) -> FollowedPlaylists) {
        synchronized(LOCK) {
            preferences.edit { putString(KEY, change(get()).toJson()) }
        }
    }

    /** From now on the channel is followed as a whole, if it is subscribed to. */
    fun removeChannel(serviceId: Int, channelUrl: String) {
        if (get().of(serviceId, channelUrl).isNotEmpty()) {
            update { it.withoutChannel(serviceId, channelUrl) }
        }
    }

    /** Calls [onChange] on the main thread after each change, for as long as the app runs. */
    fun observe(onChange: () -> Unit) {
        val listener = OnSharedPreferenceChangeListener { _, key ->
            // null means that all settings were cleared
            if (key == null || key == KEY) {
                onChange()
            }
        }
        observers.add(listener)
        preferences.registerOnSharedPreferenceChangeListener(listener)
    }

    companion object {
        /** The settings themselves only hold on to them weakly. */
        private val observers = CopyOnWriteArrayList<OnSharedPreferenceChangeListener>()

        private const val KEY = "followed_playlists"
        private val LOCK = Any()

        /** The JSON that was last read, and what is in it. */
        @Volatile
        private var lastRead: Pair<String?, FollowedPlaylists>? = null
    }
}
