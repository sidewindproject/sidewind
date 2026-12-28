/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.TooltipCompat
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import io.reactivex.rxjava3.android.schedulers.AndroidSchedulers
import io.reactivex.rxjava3.core.Completable
import io.reactivex.rxjava3.core.Single
import java.util.Collections
import java.util.WeakHashMap
import org.schabi.newpipe.R
import org.schabi.newpipe.error.ErrorInfo
import org.schabi.newpipe.error.ErrorUtil
import org.schabi.newpipe.error.UserAction
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo
import org.schabi.newpipe.extractor.playlist.PlaylistInfo.PlaylistType
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import org.schabi.newpipe.local.followedplaylists.PlaylistFollower.FollowResult
import org.schabi.newpipe.util.ThemeHelper

/**
 * Subscribes to a playlist, or unsubscribes from it: the wide button on a playlist's page, and the
 * icon on each playlist in a list. Only shown for playlists that can be followed. Only to be used
 * on the main thread.
 */
class FollowPlaylistButton private constructor(
    private val context: Context,
    private val view: View,
    private val isOnThumbnail: Boolean
) {
    private var playlist: PlaylistRef? = null

    init {
        observeStore(context)
        buttons.add(this)
        view.setOnClickListener { playlist?.let { onClick(it) } }
    }

    fun setPlaylist(info: PlaylistInfo) {
        // mixes are made up anew each time, and a playlist is followed through its channel
        val canBeFollowed = info.serviceId == ServiceList.YouTube.serviceId &&
            !info.uploaderUrl.isNullOrBlank() &&
            !YoutubeParsingHelper.isYoutubeMixId(info.id) &&
            !YoutubeParsingHelper.isYoutubeMusicMixId(info.id)
        show(PlaylistRef(info.serviceId, info.url, info.uploaderName), canBeFollowed)
    }

    fun setPlaylist(item: PlaylistInfoItem) {
        val canBeFollowed = item.serviceId == ServiceList.YouTube.serviceId &&
            item.playlistType == PlaylistType.NORMAL
        show(PlaylistRef(item.serviceId, item.url, item.uploaderName), canBeFollowed)
    }

    private fun show(shown: PlaylistRef, canBeFollowed: Boolean) {
        playlist = shown.takeIf { canBeFollowed || isFollowed(it) }
        update()
    }

    private fun isFollowed(playlist: PlaylistRef) = FollowedPlaylistStore(context).get()
        .channelOf(playlist.serviceId, playlist.url) != null

    private fun update() {
        val shown = playlist
        view.isVisible = shown != null
        if (shown == null) {
            return
        }

        val isBusy = shown.url in busyUrls
        view.isEnabled = !isBusy
        view.alpha = if (isBusy) BUSY_ALPHA else 1f

        val isFollowed = isFollowed(shown)
        val label = context.getString(
            if (isFollowed) R.string.follow_playlist_followed else R.string.follow_playlist
        )
        when (view) {
            is Button -> updateButton(view, label, isFollowed)
            is ImageButton -> updateIcon(view, label, isFollowed)
        }
    }

    /** Has the same colors as the button on a channel's page. */
    private fun updateButton(button: Button, label: String, isFollowed: Boolean) {
        val background = if (isFollowed) {
            ContextCompat.getColor(context, R.color.subscribed_background_color)
        } else {
            ThemeHelper.resolveColorFromAttr(context, R.attr.colorPrimary)
        }
        val text = if (isFollowed) R.color.subscribed_text_color else R.color.subscribe_text_color
        button.text = label
        button.setTextColor(ContextCompat.getColor(context, text))
        ViewCompat.setBackgroundTintList(button, ColorStateList.valueOf(background))
    }

    private fun updateIcon(icon: ImageButton, label: String, isFollowed: Boolean) {
        val tint = when {
            isOnThumbnail -> ContextCompat.getColor(context, R.color.white)
            isFollowed -> ThemeHelper.resolveColorFromAttr(context, android.R.attr.colorAccent)
            else -> ContextCompat.getColor(context, R.color.defaultIconTint)
        }
        icon.setImageResource(
            if (isFollowed) R.drawable.ic_done else R.drawable.ic_add_circle_outline
        )
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(tint))
        icon.contentDescription = label
        TooltipCompat.setTooltipText(icon, label)
    }

    private fun onClick(clicked: PlaylistRef) {
        val follower = PlaylistFollower(context)
        if (!isFollowed(clicked)) {
            follow(follower, clicked, false)
            return
        }
        run(clicked, follower.unfollow(clicked)) { isDone ->
            if (isDone) {
                toast(R.string.unfollow_playlist_done)
            } else {
                askAboutChannel(follower, clicked)
            }
        }
    }

    private fun follow(follower: PlaylistFollower, clicked: PlaylistRef, narrowChannel: Boolean) {
        toast(R.string.follow_playlist_loading)
        run(clicked, follower.follow(clicked, narrowChannel)) { result ->
            when (result) {
                FollowResult.FOLLOWED -> toast(R.string.follow_playlist_done)
                FollowResult.FOLLOWED_TOO_LONG -> toast(R.string.follow_playlist_done_too_long)
                FollowResult.HAS_NO_CHANNEL -> toast(R.string.follow_playlist_no_channel)
                FollowResult.WHOLE_CHANNEL_IS_FOLLOWED -> askToNarrowChannel(follower, clicked)
            }
        }
    }

    private fun askToNarrowChannel(follower: PlaylistFollower, clicked: PlaylistRef) {
        if (!canShowDialog()) {
            return
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.follow_playlist_narrow_title)
            .setMessage(
                context.getString(R.string.follow_playlist_narrow_message, channelName(clicked))
            )
            .setPositiveButton(R.string.follow_playlist_narrow_confirm) { _, _ ->
                follow(follower, clicked, true)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun askAboutChannel(follower: PlaylistFollower, clicked: PlaylistRef) {
        if (!canShowDialog()) {
            return
        }
        AlertDialog.Builder(context)
            .setTitle(R.string.unfollow_playlist_last_title)
            .setMessage(
                context.getString(R.string.unfollow_playlist_last_message, channelName(clicked))
            )
            .setPositiveButton(R.string.unsubscribe) { _, _ ->
                run(clicked, follower.unsubscribe(clicked), R.string.unfollow_playlist_done)
            }
            .setNeutralButton(R.string.unfollow_playlist_whole_channel) { _, _ ->
                run(
                    clicked,
                    follower.followWholeChannel(clicked),
                    R.string.unfollow_playlist_whole_done
                )
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** Not every list says whose playlists it shows. */
    private fun channelName(playlist: PlaylistRef) = playlist.channelName
        ?.takeIf { it.isNotBlank() }
        ?: context.getString(R.string.follow_playlist_this_channel)

    private fun run(clicked: PlaylistRef, action: Completable, @StringRes doneMessage: Int) {
        run(clicked, action.toSingleDefault(doneMessage)) { toast(it) }
    }

    /**
     * What was started goes on when the page is closed, so nothing is left half done. By the time
     * it is done, a button in a list may be showing another playlist.
     */
    private fun <T : Any> run(clicked: PlaylistRef, action: Single<T>, onDone: (T) -> Unit) {
        setBusy(clicked, true)
        action.observeOn(AndroidSchedulers.mainThread()).subscribe(
            { result ->
                setBusy(clicked, false)
                onDone(result)
            },
            { throwable ->
                setBusy(clicked, false)
                val errorInfo = ErrorInfo(
                    throwable,
                    UserAction.SUBSCRIPTION_CHANGE,
                    "Following playlist ${clicked.url}",
                    clicked.serviceId,
                    clicked.url
                )
                if (canShowDialog()) {
                    ErrorUtil.showSnackbar(context, errorInfo)
                } else {
                    ErrorUtil.createNotification(context.applicationContext, errorInfo)
                }
            }
        )
    }

    /** Also updates the other buttons, as more than one can be showing the same playlist. */
    private fun setBusy(clicked: PlaylistRef, isBusy: Boolean) {
        if (isBusy) {
            busyUrls.add(clicked.url)
        } else {
            busyUrls.remove(clicked.url)
        }
        updateAll()
    }

    private fun canShowDialog() = context is Activity && !context.isFinishing && !context.isDestroyed

    private fun toast(@StringRes message: Int) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        private const val BUSY_ALPHA = 0.4f

        /** Playlists that are being followed or unfollowed right now. */
        private val busyUrls = mutableSetOf<String>()
        private val buttons = Collections.newSetFromMap(WeakHashMap<FollowPlaylistButton, Boolean>())

        private var isObservingStore = false

        /**
         * Keeps the buttons right when something else changes what is followed, such as the
         * channel's own subscribe button above its list of playlists.
         */
        private fun observeStore(context: Context) {
            if (!isObservingStore) {
                isObservingStore = true
                FollowedPlaylistStore(context).observe(::updateAll)
            }
        }

        private fun updateAll() = buttons.toList().forEach { it.update() }

        /** @param header the header of a playlist's page, which has the button in its layout */
        @JvmStatic
        fun onPage(context: Context, header: View) = FollowPlaylistButton(context, header.findViewById(R.id.follow_playlist_button), false)

        /**
         * Adds the button to a playlist in a list: at the end of a row, or on the thumbnail where
         * the title is below it. Done here so that NewPipe's four layouts can stay as they are.
         */
        @JvmStatic
        fun inList(context: Context, itemView: View): FollowPlaylistButton {
            val item = itemView as ViewGroup
            val icon = LayoutInflater.from(item.context)
                .inflate(R.layout.followed_playlists_icon, item, false)
            val texts = listOf(R.id.itemTitleView, R.id.itemUploaderView)
                .map { item.findViewById<View>(it) }
            val isRow = texts.all {
                val params = it.layoutParams
                params is RelativeLayout.LayoutParams && params.getRule(RelativeLayout.RIGHT_OF) != 0
            }

            when (val params = icon.layoutParams) {
                is RelativeLayout.LayoutParams -> {
                    if (isRow) {
                        params.addRule(RelativeLayout.ALIGN_PARENT_RIGHT)
                        params.addRule(RelativeLayout.CENTER_VERTICAL)
                        texts.forEach {
                            val textParams = it.layoutParams as RelativeLayout.LayoutParams
                            textParams.addRule(RelativeLayout.LEFT_OF, icon.id)
                        }
                    } else {
                        params.addRule(RelativeLayout.ALIGN_LEFT, R.id.itemThumbnailView)
                        params.addRule(RelativeLayout.ALIGN_TOP, R.id.itemThumbnailView)
                    }
                }

                is ConstraintLayout.LayoutParams -> {
                    params.startToStart = R.id.itemThumbnailView
                    params.topToTop = R.id.itemThumbnailView
                }
            }
            if (!isRow) {
                icon.setBackgroundResource(R.drawable.followed_playlists_icon_background)
            }
            item.addView(icon)
            return FollowPlaylistButton(context, icon, !isRow)
        }
    }
}
