/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.database

import android.content.Context
import androidx.room3.Room
import androidx.test.core.app.ApplicationProvider
import java.time.OffsetDateTime
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.schabi.newpipe.database.feed.model.FeedEntity
import org.schabi.newpipe.database.feed.model.FeedGroupEntity
import org.schabi.newpipe.database.stream.model.StreamEntity
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.stream.StreamType

/** The feed queries that following only some of a channel's playlists needs. */
class FollowedPlaylistsFeedTest {
    private lateinit var db: AppDatabase

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        db.subscriptionDAO().insertAll(
            listOf(1L, 2L).map { SubscriptionEntity(it, 0, "channel$it", "Channel $it") }
        )
        db.streamDAO().insertAll((1L..3L).map(::stream))
        // stream 2 is by channel 2, and also in a playlist of channel 1
        db.feedDAO().insertAll(
            listOf(FeedEntity(1, 1), FeedEntity(2, 1), FeedEntity(2, 2), FeedEntity(3, 2))
        )
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun aStreamOfTwoSubscriptionsIsInTheFeedOnce() {
        assertEquals(listOf(3L, 2L, 1L), feedStreamIds())
    }

    @Test
    fun streamsAreUnlinkedFromOneSubscriptionOnly() {
        assertEquals(setOf(url(1), url(2)), db.feedDAO().getStreamUrls(1).toSet())

        db.feedDAO().unlinkStreams(1, listOf(url(1), url(2), url(3)))

        assertEquals(emptyList<String>(), db.feedDAO().getStreamUrls(1))
        assertEquals(setOf(url(2), url(3)), db.feedDAO().getStreamUrls(2).toSet())
        assertEquals(listOf(3L, 2L), feedStreamIds())
    }

    private fun feedStreamIds() = db.feedDAO()
        .getStreams(
            FeedGroupEntity.GROUP_ALL_ID,
            includePlayed = true,
            includePartiallyPlayed = true,
            null
        )
        .blockingGet()!!
        .map { it.stream.uid }

    private fun url(id: Long) = "https://youtube.com/watch?v=$id"

    private fun stream(id: Long) = StreamEntity(
        uid = id,
        serviceId = 0,
        url = url(id),
        title = "Stream $id",
        streamType = StreamType.VIDEO_STREAM,
        duration = 100,
        uploader = "Uploader",
        uploadDate = OffsetDateTime.parse("2026-12-0${id}T00:00:00Z")
    )
}
