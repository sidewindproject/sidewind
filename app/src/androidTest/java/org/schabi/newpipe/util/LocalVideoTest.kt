/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.View
import androidx.core.content.edit
import androidx.preference.PreferenceManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.MainActivity
import org.schabi.newpipe.NewPipeDatabase
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.stream.StreamExtractor
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import org.schabi.newpipe.player.Player
import org.schabi.newpipe.player.PlayerService
import org.schabi.newpipe.player.helper.PlayerHolder

/**
 * Plays a small video that comes with the tests as if it were from YouTube, which often refuses
 * CI, and SponsorBlock works with YouTube's videos only. The video and its segments are put
 * where the app keeps those it loaded before, so nobody is asked for them.
 *
 * test_video.mp4 is a test picture and a tone, both made by ffmpeg:
 * ffmpeg -f lavfi -i testsrc=size=160x90:rate=10:duration=40
 * -f lavfi -i sine=frequency=440:duration=40 -c:v libx264 -profile:v baseline -pix_fmt yuv420p
 * -g 10 -crf 38 -c:a aac -ac 1 -b:a 16k -ar 22050 -movflags +faststart test_video.mp4
 */
@RunWith(AndroidJUnit4::class)
class LocalVideoTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = PreferenceManager.getDefaultSharedPreferences(context)
    private val videoFile = File(context.cacheDir, "test_video.mp4")
    private var activity: MainActivity? = null

    private val settings = mapOf(
        R.string.sponsor_block_enable_key to true,
        // if the segments were not found in the cache, this must not reach a real server
        R.string.sponsor_block_api_url_key to "https://sponsorblock.invalid/",
        R.string.autoplay_key to context.getString(R.string.autoplay_always_key),
        // these would load something from YouTube
        R.string.hide_trending_pages_key to true,
        R.string.show_comments_key to false,
        R.string.show_next_video_key to false,
        // an earlier run must not make the video start elsewhere
        R.string.enable_watch_history_key to false
    ).mapKeys { context.getString(it.key) }

    @Before
    fun prepare() {
        // other tests leave their own database there, closed: the app has to open its own again
        NewPipeDatabase.close()
        prefs.edit(commit = true) {
            settings.forEach { (key, value) ->
                if (value is Boolean) putBoolean(key, value) else putString(key, value as String)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // else the app asks for it, on top of the video
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS
            )
        }

        instrumentation.context.assets.open("test_video.mp4").use { asset ->
            videoFile.outputStream().use { asset.copyTo(it) }
        }
        InfoCache.getInstance().putInfo(YOUTUBE, URL, streamInfo(), InfoCache.Type.STREAM)
    }

    @After
    fun cleanUp() {
        instrumentation.runOnMainSync {
            PlayerHolder.getInstance().stopService()
            activity?.finish()
        }
        InfoCache.getInstance().removeInfo(YOUTUBE, URL, InfoCache.Type.STREAM)
        prefs.edit(commit = true) { settings.keys.forEach { remove(it) } }
        videoFile.delete()
    }

    @Test
    fun playsAndSkipsTheSegment() {
        SponsorBlockUtils.cacheSegments(
            context,
            prefs,
            VIDEO_ID,
            arrayOf(VideoSegment(SEGMENT_START.toDouble(), SEGMENT_END.toDouble(), "sponsor"))
        )

        activity = instrumentation.startActivitySync(
            NavigationHelper.getStreamIntent(context, YOUTUBE, URL, TITLE)
        ) as MainActivity

        waitFor("The video plays", 60) { player()?.isPlaying == true }
        assertEquals(TITLE, onMain { player()?.videoTitle })
        assertEquals(
            "The SponsorBlock button is in the player's controls",
            View.VISIBLE,
            onMain { activity?.findViewById<View>(R.id.switchSponsorBlocking)?.visibility }
        )

        val positions = mutableListOf<Long>()
        waitFor("The video gets past the segment", 30) {
            val position = player()?.exoPlayer?.currentPosition ?: 0L
            positions += position
            position >= SEGMENT_END
        }
        // a check can come a little late, but playing through the segment takes much longer
        val inside = positions.filter { it in SEGMENT_START + 2_000 until SEGMENT_END }
        assertTrue("Played inside the segment: $inside", inside.isEmpty())
        // it skipped to the segment's end and not to somewhere after it
        assertTrue("Went on at ${positions.last()}", positions.last() < SEGMENT_END + 5_000)
        waitFor("The video goes on after the segment", 30) {
            player()?.let { it.isPlaying && it.exoPlayer.currentPosition > positions.last() } == true
        }
    }

    private fun streamInfo() = StreamInfo(
        YOUTUBE,
        URL,
        URL,
        StreamType.VIDEO_STREAM,
        VIDEO_ID,
        TITLE,
        StreamExtractor.NO_AGE_LIMIT
    ).apply {
        duration = VIDEO_SECONDS
        uploaderName = "Sidewind"
        videoStreams = listOf(
            VideoStream.Builder()
                .setId("test")
                .setContent(Uri.fromFile(videoFile).toString(), true)
                .setMediaFormat(MediaFormat.MPEG_4)
                .setResolution("144p")
                .setIsVideoOnly(false)
                .build()
        )
    }

    // the app has no need to hand out its player, so there is no other way to it
    private fun player(): Player? {
        val service = PlayerHolder::class.java.getDeclaredField("playerService")
            .apply { isAccessible = true }
            .get(PlayerHolder.getInstance()) as PlayerService?
        return service?.player
    }

    private fun <T> onMain(get: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(get) }
        return result!!.getOrThrow()
    }

    private fun waitFor(what: String, seconds: Long, condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (!onMain(condition)) {
            assertTrue("$what: not so after $seconds s", SystemClock.elapsedRealtime() < end)
            SystemClock.sleep(50)
        }
    }

    companion object {
        private val YOUTUBE = ServiceList.YouTube.serviceId
        private const val VIDEO_ID = "local_video"
        private const val URL = "https://www.youtube.com/watch?v=$VIDEO_ID"
        private const val TITLE = "A local video"
        private const val VIDEO_SECONDS = 40L

        // in milliseconds
        private const val SEGMENT_START = 5_000L
        private const val SEGMENT_END = 30_000L
    }
}
