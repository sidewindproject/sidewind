/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.content.Context
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.reactivex.rxjava3.core.Single
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.extractor.ServiceList

@RunWith(AndroidJUnit4::class)
class PlaylistFollowerTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val store = FollowedPlaylistStore(context)
    private val follower = PlaylistFollower(context)

    @Before
    @After
    fun forgetChannel() {
        store.removeChannel(YOUTUBE, CHANNEL_URL)
    }

    @Test
    fun unfollowingAllPlaylistsAtOnceLeavesTheLastOne() {
        repeat(20) {
            val playlists = (1..4).map { PlaylistRef(YOUTUBE, "$CHANNEL_URL/playlist$it", null) }
            playlists.forEach { playlist ->
                store.update {
                    it.with(YOUTUBE, CHANNEL_URL, FollowedPlaylist(playlist.url, "Playlist"))
                }
            }

            val isDone = Single.merge(playlists.map { follower.unfollow(it) }).toList().blockingGet()

            // with none left, all of the channel would be followed without having asked
            assertEquals(listOf(false, true, true, true), isDone.sorted())
            assertEquals(1, store.get().of(YOUTUBE, CHANNEL_URL).size)
        }
    }

    @Test
    fun unfollowingWhatIsNotFollowedChangesNothing() {
        assertTrue(follower.unfollow(PlaylistRef(YOUTUBE, "$CHANNEL_URL/other", null)).blockingGet())
        assertTrue(store.get().of(YOUTUBE, CHANNEL_URL).isEmpty())
    }

    @Test
    fun aSettingOfTheWrongTypeIsIgnored() {
        val preferences = PreferenceManager.getDefaultSharedPreferences(context)
        val before = preferences.getString(KEY, null)
        try {
            preferences.edit { putInt(KEY, 1) }
            assertNull(store.get().channelOf(YOUTUBE, "$CHANNEL_URL/playlist1"))
        } finally {
            preferences.edit { putString(KEY, before) }
        }
    }

    companion object {
        private const val KEY = "followed_playlists"
        private const val CHANNEL_URL = "https://www.youtube.com/channel/playlist-follower-test"
        private val YOUTUBE = ServiceList.YouTube.serviceId
    }
}
