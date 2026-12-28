/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.content.Context
import androidx.preference.PreferenceManager
import androidx.room3.withWriteTransaction
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import io.reactivex.rxjava3.schedulers.Schedulers
import kotlinx.coroutines.runBlocking
import org.schabi.newpipe.NewPipeDatabase
import org.schabi.newpipe.database.subscription.SubscriptionEntity
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.channel.ChannelInfo
import org.schabi.newpipe.extractor.channel.tabs.ChannelTabInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.local.feed.FeedDatabaseManager
import org.schabi.newpipe.local.subscription.SubscriptionManager
import org.schabi.newpipe.util.ChannelTabHelper
import org.schabi.newpipe.util.ExtractorHelper

/** A playlist as far as it is known where it is shown, be it on its page or in a list. */
data class PlaylistRef(val serviceId: Int, val url: String, val channelName: String?)

/**
 * Starts and stops following playlists.
 *
 * What starts to be followed is loaded first, and saved only once that worked. Its current videos
 * go straight into the feed, so there are no notifications about all of them at the next refresh.
 */
class PlaylistFollower(context: Context) {
    private val appContext = context.applicationContext
    private val database = NewPipeDatabase.getInstance(appContext)
    private val subscriptionTable = database.subscriptionDAO()
    private val feedDatabaseManager = FeedDatabaseManager(appContext)
    private val store = FollowedPlaylistStore(appContext)
    private val loader = FollowedPlaylistLoader(appContext)

    enum class FollowResult {
        FOLLOWED,

        /** Followed, but it has more videos than are looked at. */
        FOLLOWED_TOO_LONG,

        /** Nothing changed: a playlist can only be followed through its channel. */
        HAS_NO_CHANNEL,

        /** Nothing changed: all of the channel is followed, so ask before narrowing it. */
        WHOLE_CHANNEL_IS_FOLLOWED
    }

    /**
     * Follows a playlist, and subscribes to its channel if needed.
     *
     * @param narrowChannel whether a channel that is followed as a whole may be narrowed down to
     * this playlist
     */
    fun follow(playlist: PlaylistRef, narrowChannel: Boolean): Single<FollowResult> = ExtractorHelper
        .getPlaylistInfo(playlist.serviceId, playlist.url, true)
        .flatMap { info ->
            if (info.uploaderUrl.isNullOrBlank()) {
                Single.just(FollowResult.HAS_NO_CHANNEL)
            } else {
                ExtractorHelper.getChannelInfo(info.serviceId, info.uploaderUrl, false)
                    .map { follow(info, it, narrowChannel) }
            }
        }
        .subscribeOn(Schedulers.io())

    private fun follow(
        playlist: PlaylistInfo,
        channel: ChannelInfo,
        narrowChannel: Boolean
    ): FollowResult {
        if (!narrowChannel && isWholeChannel(getSubscription(channel.serviceId, channel.url))) {
            return FollowResult.WHOLE_CHANNEL_IS_FOLLOWED
        }
        // not in the lock, as it can take a while
        val result = loader.read(playlist)
        return synchronized(LOCK) { save(playlist, channel, result, narrowChannel) }
    }

    /**
     * Looks up the subscription anew: while the playlist was loading, another one of the same
     * channel can have been followed, and that must not be undone.
     */
    private fun save(
        playlist: PlaylistInfo,
        channel: ChannelInfo,
        result: PlaylistReader.Result,
        narrowChannel: Boolean
    ): FollowResult {
        val subscription = getSubscription(channel.serviceId, channel.url)
        val channelUrl = subscription?.url ?: channel.url
        val isWholeChannel = isWholeChannel(subscription)
        if (isWholeChannel && !narrowChannel) {
            return FollowResult.WHOLE_CHANNEL_IS_FOLLOWED
        }

        store.update {
            // without a subscription, anything still saved for the channel is out of date
            val current = if (subscription == null) {
                it.withoutChannel(channel.serviceId, channelUrl)
            } else {
                it
            }
            current.with(
                channel.serviceId,
                channelUrl,
                FollowedPlaylist(playlist.url, playlist.name.orEmpty())
            )
        }
        val subscriptionId = subscription?.uid
            ?: subscriptionTable.upsertAll(listOf(SubscriptionEntity.from(channel))).first().uid
        if (isWholeChannel) {
            loader.removeOtherStreams(subscriptionId, result.streams)
        }
        addToFeed(subscriptionId, result.streams)

        return if (result.isTooLong) FollowResult.FOLLOWED_TOO_LONG else FollowResult.FOLLOWED
    }

    /**
     * Stops following a playlist, unless it is the last one its channel is followed through:
     * without any, all of the channel would be followed. Its videos leave the feed when the
     * channel is next refreshed, except those that are in another followed playlist.
     *
     * @return whether the playlist is no longer followed; if not, it is the channel's last one
     */
    fun unfollow(playlist: PlaylistRef): Single<Boolean> = Single
        .fromCallable { synchronized(LOCK) { unfollowUnlessLast(playlist) } }
        .subscribeOn(Schedulers.io())

    private fun unfollowUnlessLast(playlist: PlaylistRef): Boolean {
        val followed = store.get()
        val channelUrl = followed.channelOf(playlist.serviceId, playlist.url) ?: return true
        if (followed.of(playlist.serviceId, channelUrl).size == 1) {
            return false
        }
        store.update { it.without(playlist.serviceId, channelUrl, playlist.url) }
        getSubscription(playlist.serviceId, channelUrl)?.let {
            feedDatabaseManager.markAsOutdated(it.uid)
        }
        return true
    }

    /** Stops following a playlist, and unsubscribes from its channel if it is the last one. */
    fun unsubscribe(playlist: PlaylistRef): Completable = unfollow(playlist)
        .flatMapCompletable { isDone ->
            val channelUrl = store.get().channelOf(playlist.serviceId, playlist.url)
            if (isDone || channelUrl == null) {
                Completable.complete()
            } else {
                // this also forgets the channel's followed playlists
                SubscriptionManager(appContext)
                    .deleteSubscription(playlist.serviceId, channelUrl)
            }
        }

    /** Follows all of the channel that a followed playlist is followed through. */
    fun followWholeChannel(playlist: PlaylistRef): Completable = Completable
        .fromAction {
            val channelUrl = store.get().channelOf(playlist.serviceId, playlist.url)
                ?: return@fromAction
            val service = NewPipe.getService(playlist.serviceId)
            val preferences = PreferenceManager.getDefaultSharedPreferences(appContext)
            val streams = ChannelInfo.getInfo(service, channelUrl).tabs
                .filter { ChannelTabHelper.fetchFeedChannelTab(appContext, preferences, it) }
                .flatMap { ChannelTabInfo.getInfo(service, it).relatedItems }
                .filterIsInstance<StreamInfoItem>()

            synchronized(LOCK) {
                store.removeChannel(playlist.serviceId, channelUrl)
                getSubscription(playlist.serviceId, channelUrl)?.let { addToFeed(it.uid, streams) }
            }
        }
        .subscribeOn(Schedulers.io())

    private fun isWholeChannel(subscription: SubscriptionEntity?): Boolean {
        val channelUrl = subscription?.url ?: return false
        return store.get().of(subscription.serviceId, channelUrl).isEmpty()
    }

    private fun getSubscription(serviceId: Int, channelUrl: String): SubscriptionEntity? = subscriptionTable.getSubscription(serviceId, channelUrl).blockingGet()

    private fun addToFeed(subscriptionId: Long, streams: List<StreamInfoItem>) {
        runBlocking {
            database.withWriteTransaction {
                feedDatabaseManager.upsertAll(subscriptionId, streams)
            }
        }
    }

    companion object {
        /** Several playlists can be followed at once, each with a tap in a list. */
        private val LOCK = Any()
    }
}
