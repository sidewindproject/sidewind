/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import androidx.appcompat.view.ContextThemeWrapper
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.internal.runner.junit4.statement.UiThreadStatement
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.R
import org.schabi.newpipe.databinding.PlaylistHeaderBinding
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.playlist.PlaylistInfo.PlaylistType
import org.schabi.newpipe.extractor.playlist.PlaylistInfoItem
import org.schabi.newpipe.info_list.InfoItemBuilder
import org.schabi.newpipe.info_list.holder.PlaylistCardInfoItemHolder
import org.schabi.newpipe.info_list.holder.PlaylistGridInfoItemHolder
import org.schabi.newpipe.info_list.holder.PlaylistInfoItemHolder
import org.schabi.newpipe.info_list.holder.PlaylistMiniInfoItemHolder

private typealias CreateHolder = (InfoItemBuilder, ViewGroup) -> PlaylistMiniInfoItemHolder

@RunWith(AndroidJUnit4::class)
class FollowPlaylistButtonTest {
    private val context: Context =
        ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.LightTheme)
    private val store = FollowedPlaylistStore(context)

    private val rows: List<CreateHolder> =
        listOf(::PlaylistMiniInfoItemHolder, ::PlaylistInfoItemHolder)
    private val thumbnailsAbove: List<CreateHolder> =
        listOf(::PlaylistGridInfoItemHolder, ::PlaylistCardInfoItemHolder)

    @Before
    @After
    fun forgetChannel() {
        store.removeChannel(YOUTUBE, CHANNEL_URL)
    }

    @Test
    fun everyListLayoutShowsWhetherThePlaylistIsFollowed() = onUiThread {
        (rows + thumbnailsAbove).forEach { create ->
            forgetChannel()
            val icon = icon(itemView(create, playlist()))
            assertEquals(View.VISIBLE, icon.visibility)
            assertEquals(context.getString(R.string.follow_playlist), icon.contentDescription)

            follow()
            val followedIcon = icon(itemView(create, playlist()))
            assertEquals(
                context.getString(R.string.follow_playlist_followed),
                followedIcon.contentDescription
            )
        }
    }

    @Test
    fun playlistsThatCannotBeFollowedHaveNoButton() = onUiThread {
        val mix = playlist().apply { playlistType = PlaylistType.MIX_STREAM }
        val otherService = playlist(ServiceList.SoundCloud.serviceId)
        (rows + thumbnailsAbove).forEach { create ->
            listOf(mix, otherService).forEach {
                assertEquals(View.GONE, icon(itemView(create, it)).visibility)
            }
        }
    }

    @Test
    fun theTitleOfARowEndsWhereTheButtonStarts() = onUiThread {
        rows.forEach { create ->
            val item = itemView(create, playlist())
            val title = item.findViewById<View>(R.id.itemTitleView)
            assertTrue(title.width > 0)
            assertTrue(title.right <= icon(item).left)
            assertTrue(icon(item).right <= item.width)

            // without the button, the title has all the space it has in NewPipe
            val mix = itemView(create, playlist().apply { playlistType = PlaylistType.MIX_STREAM })
            assertEquals(
                mix.width - mix.paddingRight,
                mix.findViewById<View>(R.id.itemTitleView).right
            )
        }
    }

    @Test
    fun theButtonIsOnTheThumbnailWhenTheTitleIsBelowIt() = onUiThread {
        thumbnailsAbove.forEach { create ->
            val item = itemView(create, playlist())
            val thumbnail = item.findViewById<View>(R.id.itemThumbnailView)
            assertEquals(thumbnail.left, icon(item).left)
            assertEquals(thumbnail.top, icon(item).top)
            assertTrue(icon(item).bottom <= thumbnail.bottom)
        }
    }

    @Test
    fun thePlaylistPageHasTheButton() = onUiThread {
        val header = PlaylistHeaderBinding.inflate(LayoutInflater.from(context)).root
        val button = header.findViewById<Button>(R.id.follow_playlist_button)
        assertEquals(View.GONE, button.visibility)

        FollowPlaylistButton.onPage(context, header).setPlaylist(playlist())
        assertEquals(View.VISIBLE, button.visibility)
        assertEquals(context.getString(R.string.follow_playlist), button.text)

        follow()
        FollowPlaylistButton.onPage(context, header).setPlaylist(playlist())
        assertEquals(context.getString(R.string.follow_playlist_followed), button.text)
    }

    @Test
    fun aButtonOnTheScreenShowsWhatIsChangedElsewhere() = onUiThread {
        val item = itemView(rows.first(), playlist())
        follow()
        assertEquals(
            context.getString(R.string.follow_playlist_followed),
            icon(item).contentDescription
        )

        // such as with the subscribe button on the channel's page
        store.removeChannel(YOUTUBE, CHANNEL_URL)
        assertEquals(context.getString(R.string.follow_playlist), icon(item).contentDescription)
    }

    private fun follow() = store.update {
        it.with(YOUTUBE, CHANNEL_URL, FollowedPlaylist(PLAYLIST_URL, "Playlist"))
    }

    private fun playlist(serviceId: Int = YOUTUBE) = PlaylistInfoItem(serviceId, PLAYLIST_URL, "A playlist with quite a long name, to fill the row").apply {
        uploaderName = "Channel"
        streamCount = 12
        playlistType = PlaylistType.NORMAL
    }

    /** @return the laid out view of a playlist in a list */
    private fun itemView(create: CreateHolder, playlist: PlaylistInfoItem): View {
        val holder = create(InfoItemBuilder(context), FrameLayout(context))
        holder.updateFromItem(playlist, null)
        val width = (360 * context.resources.displayMetrics.density).toInt()
        return holder.itemView.apply {
            measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            )
            layout(0, 0, measuredWidth, measuredHeight)
        }
    }

    private fun icon(item: View): View = item.findViewById(R.id.follow_playlist_icon)

    private fun onUiThread(test: () -> Unit) = UiThreadStatement.runOnUiThread(test)

    companion object {
        private val YOUTUBE = ServiceList.YouTube.serviceId
        private const val CHANNEL_URL = "https://www.youtube.com/channel/follow-button-test"
        private const val PLAYLIST_URL = "https://www.youtube.com/playlist?list=PLfollowButtonTest"
    }
}
