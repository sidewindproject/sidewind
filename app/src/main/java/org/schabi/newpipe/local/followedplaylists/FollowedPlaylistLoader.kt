/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.content.Context
import java.io.IOException
import org.schabi.newpipe.NewPipeDatabase
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.local.feed.FeedDatabaseManager
import org.schabi.newpipe.local.feed.service.FeedUpdateInfo

/** Loads the feed of channels that are followed only through some of their playlists. */
class FollowedPlaylistLoader(context: Context) {
    private val store = FollowedPlaylistStore(context)
    private val feedTable = NewPipeDatabase.getInstance(context).feedDAO()

    /**
     * Wraps what went wrong with one playlist. For a bare ContentNotAvailableException the feed
     * says the channel is gone and offers to unsubscribe, but here only a playlist is.
     */
    class PlaylistException(playlist: FollowedPlaylist, cause: Throwable) : Exception("Could not load the playlist \"${playlist.name}\" (${playlist.url})", cause)

    /**
     * Called on a background thread for each channel when the feed is refreshed.
     *
     * @return the new videos in the channel's followed playlists, or null if the channel is
     * followed as a whole
     */
    fun load(subscription: SubscriptionEntity): FeedUpdateInfo? {
        val channelUrl = subscription.url ?: return null
        val playlists = store.get().of(subscription.serviceId, channelUrl)
        if (playlists.isEmpty()) {
            return null
        }

        val streams = ArrayList<StreamInfoItem>()
        val errors = ArrayList<Throwable>()
        var isAnyEmpty = false
        for (playlist in playlists) {
            // one playlist that is gone must not keep the others from loading
            try {
                val result = read(subscription.serviceId, playlist.url)
                streams.addAll(result.streams)
                result.errors.mapTo(errors) { PlaylistException(playlist, it) }
                isAnyEmpty = isAnyEmpty || result.isEmpty
            } catch (e: Exception) {
                errors.add(PlaylistException(playlist, e))
                if (e is IOException || e is ReCaptchaException) {
                    // no connection, or too many requests: the others would fail as well, each
                    // after a long wait, and the channel is tried again at the next refresh
                    break
                }
            }
        }

        val uniqueStreams = streams.distinctBy { it.url }
        // A playlist that suddenly has no videos is more likely a hiccup than emptied. Taking its
        // videos out would also bring notifications about all of them once they are back.
        if (errors.isEmpty() && !isAnyEmpty) {
            removeOtherStreams(subscription.uid, uniqueStreams)
        }
        return FeedUpdateInfo(
            uid = subscription.uid,
            notificationMode = subscription.notificationMode,
            name = subscription.name.orEmpty(),
            avatarUrl = subscription.avatarUrl,
            url = channelUrl,
            serviceId = subscription.serviceId,
            description = null,
            subscriberCount = null,
            streams = uniqueStreams,
            errors = errors
        )
    }

    /** Reads a playlist from the service, on the calling thread. */
    private fun read(serviceId: Int, playlistUrl: String): PlaylistReader.Result = read(PlaylistInfo.getInfo(NewPipe.getService(serviceId), playlistUrl))

    /**
     * Reads the rest of a playlist from the service, on the calling thread.
     *
     * @param info the playlist with its first page, just loaded
     */
    fun read(info: PlaylistInfo): PlaylistReader.Result {
        val service = NewPipe.getService(info.serviceId)
        return PlaylistReader.read(
            InfoItemsPage(info.relatedItems, info.nextPage, info.errors),
            FeedDatabaseManager.FEED_OLDEST_ALLOWED_DATE
        ) { PlaylistInfo.getMoreItems(service, info.url, it) }
    }

    /**
     * Takes videos out of the channel's feed that aren't in its followed playlists (any more),
     * such as the ones from when all of the channel was followed.
     */
    fun removeOtherStreams(subscriptionId: Long, streams: List<StreamInfoItem>) {
        val urls = streams.mapTo(HashSet()) { it.url }
        feedTable.getStreamUrls(subscriptionId)
            .filter { it !in urls }
            .chunked(MAX_QUERY_VARIABLES)
            .forEach { feedTable.unlinkStreams(subscriptionId, it) }
    }

    companion object {
        /** Older Android versions allow no more than 999 in a query. */
        private const val MAX_QUERY_VARIABLES = 500
    }
}
