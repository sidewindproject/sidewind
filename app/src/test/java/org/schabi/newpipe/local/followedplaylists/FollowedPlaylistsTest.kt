/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowedPlaylistsTest {
    private val first = FollowedPlaylist("https://youtube.com/playlist?list=1", "First")
    private val second = FollowedPlaylist("https://youtube.com/playlist?list=2", "Second: \"é\"")

    @Test
    fun `a channel without playlists is followed as a whole`() {
        assertTrue(FollowedPlaylists.EMPTY.of(0, CHANNEL).isEmpty())
        assertNull(FollowedPlaylists.EMPTY.channelOf(0, first.url))
    }

    @Test
    fun `playlists are kept per channel and service`() {
        val followed = FollowedPlaylists.EMPTY
            .with(0, CHANNEL, first)
            .with(0, CHANNEL, second)
            .with(0, OTHER_CHANNEL, FollowedPlaylist("https://youtube.com/playlist?list=3", ""))
        assertEquals(listOf(first, second), followed.of(0, CHANNEL))
        assertTrue(followed.of(1, CHANNEL).isEmpty())
        assertEquals(CHANNEL, followed.channelOf(0, second.url))
        assertNull(followed.channelOf(1, second.url))
    }

    @Test
    fun `following a playlist again only updates its name`() {
        val renamed = first.copy(name = "Renamed")
        val followed = FollowedPlaylists.EMPTY.with(0, CHANNEL, first).with(0, CHANNEL, renamed)
        assertEquals(listOf(renamed), followed.of(0, CHANNEL))
    }

    @Test
    fun `removing the last playlist removes the channel`() {
        val followed = FollowedPlaylists.EMPTY.with(0, CHANNEL, first).with(0, CHANNEL, second)
            .without(0, CHANNEL, first.url)
        assertEquals(listOf(second), followed.of(0, CHANNEL))
        assertEquals("{}", followed.without(0, CHANNEL, second.url).toJson())
        assertEquals("{}", followed.withoutChannel(0, CHANNEL).toJson())
    }

    @Test
    fun `JSON round trip keeps everything`() {
        val followed = FollowedPlaylists.EMPTY
            .with(0, CHANNEL, first)
            .with(0, CHANNEL, second)
            .with(3, OTHER_CHANNEL, first)
        val restored = FollowedPlaylists.fromJson(followed.toJson())
        assertEquals(listOf(first, second), restored.of(0, CHANNEL))
        assertEquals(listOf(first), restored.of(3, OTHER_CHANNEL))
    }

    @Test
    fun `JSON that can't be read is left out`() {
        for (json in listOf(null, "", "not JSON", "[]", "{\"0:$CHANNEL\": []}", "{\"0:$CHANNEL\": 1}")) {
            assertEquals("{}", FollowedPlaylists.fromJson(json).toJson())
        }
        // deeper than the parser's recursion can go
        assertEquals("{}", FollowedPlaylists.fromJson("{\"a\":".repeat(200_000)).toJson())
        val partly = "{\"0:$CHANNEL\": [{\"name\": \"no URL\"}, 5, {\"url\": \"${first.url}\"}]}"
        assertEquals(
            listOf(FollowedPlaylist(first.url, "")),
            FollowedPlaylists.fromJson(partly).of(0, CHANNEL)
        )
    }

    companion object {
        private const val CHANNEL = "https://youtube.com/channel/1"
        private const val OTHER_CHANNEL = "https://youtube.com/channel/2"
    }
}
