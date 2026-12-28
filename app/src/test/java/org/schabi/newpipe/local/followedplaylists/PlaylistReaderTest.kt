/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.localization.DateWrapper
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

class PlaylistReaderTest {
    private var pagesRead = 0

    @Test
    fun `new videos at the end of a long playlist are found`() {
        val result = read(listOf(900, 800), listOf(700, 600), listOf(500, 3))
        assertEquals(listOf("2-1"), result.names())
        assertEquals(3, pagesRead)
        assertFalse(result.isTooLong)
    }

    @Test
    fun `a playlist in no order is read to the end`() {
        val result = read(listOf(5, 900, 300), listOf(400, 10), listOf(800))
        assertEquals(listOf("0-0", "1-1"), result.names())
        assertEquals(3, pagesRead)
    }

    @Test
    fun `a newest-first playlist is read until its videos are too old`() {
        val result = read(listOf(1, 20), listOf(40, 200), listOf(300, 400))
        assertEquals(listOf("0-0", "0-1", "1-0"), result.names())
        assertEquals(2, pagesRead)
        assertFalse(result.isTooLong)
    }

    @Test
    fun `equal dates don't count as newest first`() {
        val result = read(listOf(730, 730), listOf(730, 2))
        assertEquals(listOf("1-1"), result.names())
    }

    @Test
    fun `an ongoing live stream doesn't hide that a playlist is newest first`() {
        val result = read(listOf(null, 1, 200), listOf(300))
        assertEquals(listOf("0-0", "0-1"), result.names())
        assertEquals(1, pagesRead)
    }

    @Test
    fun `reading stops at the page limit`() {
        val pages = Array(PlaylistReader.MAX_PAGES + 1) { listOf<Int?>(900, 1) }
        val result = read(*pages)
        assertEquals(PlaylistReader.MAX_PAGES, pagesRead)
        assertEquals(PlaylistReader.MAX_PAGES, result.streams.size)
        assertTrue(result.isTooLong)
        assertFalse(read(*pages.copyOf(PlaylistReader.MAX_PAGES).requireNoNulls()).isTooLong)
    }

    @Test
    fun `a video that is in the playlist twice is found once`() {
        val twice = InfoItemsPage(listOf(stream("same", 1), stream("same", 1)), null, emptyList())
        assertEquals(1, PlaylistReader.read(twice, OLDEST) { error("no next page") }.streams.size)
    }

    @Test
    fun `a video without a date is left out unless it is live`() {
        val video = StreamInfoItem(0, "video", "video", StreamType.VIDEO_STREAM)
        val page = InfoItemsPage(listOf(video, stream("live", null)), null, emptyList())
        assertEquals(
            listOf("live"),
            PlaylistReader.read(page, OLDEST) { error("no next page") }.names()
        )
    }

    @Test
    fun `a playlist with only old videos is not empty`() {
        val old = InfoItemsPage(listOf(stream("old", 900)), null, emptyList())
        val none = InfoItemsPage(emptyList<StreamInfoItem>(), null, emptyList())
        assertFalse(PlaylistReader.read(old, OLDEST) { error("no next page") }.isEmpty)
        assertTrue(PlaylistReader.read(none, OLDEST) { error("no next page") }.isEmpty)
    }

    @Test
    fun `errors of all pages are kept`() {
        val errors = listOf(Exception("first"), Exception("second"))
        val first = InfoItemsPage(listOf(stream("a", 900)), Page("1"), listOf<Throwable>(errors[0]))
        val second = InfoItemsPage(listOf(stream("b", 1)), null, listOf<Throwable>(errors[1]))
        val result = PlaylistReader.read(first, OLDEST) { second }
        assertSame(errors[0], result.errors[0])
        assertSame(errors[1], result.errors[1])
    }

    private fun PlaylistReader.Result.names() = streams.map { it.name }

    /** @param pages for each page, how many days ago its videos were uploaded; null is live now */
    private fun read(vararg pages: List<Int?>): PlaylistReader.Result {
        fun page(index: Int): InfoItemsPage<StreamInfoItem> {
            pagesRead++
            val streams = pages[index].mapIndexed { i, daysAgo -> stream("$index-$i", daysAgo) }
            val next = if (index < pages.lastIndex) Page("${index + 1}") else null
            return InfoItemsPage(streams, next, emptyList())
        }
        pagesRead = 0
        return PlaylistReader.read(page(0), OLDEST) { page(it.url.toInt()) }
    }

    private fun stream(name: String, daysAgo: Int?): StreamInfoItem {
        val type = if (daysAgo == null) StreamType.LIVE_STREAM else StreamType.VIDEO_STREAM
        return StreamInfoItem(0, "https://youtube.com/watch?v=$name", name, type).apply {
            daysAgo?.let { uploadDate = DateWrapper(NOW.minusDays(it.toLong())) }
        }
    }

    companion object {
        private val NOW = OffsetDateTime.parse("2026-12-22T12:00:00Z")
        private val OLDEST = NOW.minusWeeks(13)
    }
}
