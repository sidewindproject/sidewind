/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.StreamingService
import org.schabi.newpipe.settings.tabs.Tab

class TrendingPagesTest {
    private val youtube = ServiceList.YouTube.serviceId
    private val mediaCcc = ServiceList.MediaCCC.serviceId

    // these ask the extractor, so that a page it adds or renames is noticed here

    @Test
    fun `all of YouTube's pages are trending pages`() {
        assertTrue(ServiceList.YouTube.kioskList.availableKiosks.isNotEmpty())
        assertEquals(emptySet<String>(), pagesLeft(ServiceList.YouTube))
    }

    @Test
    fun `pages that aren't about what is popular stay`() {
        assertEquals(emptySet<String>(), pagesLeft(ServiceList.SoundCloud))
        assertEquals(setOf("conferences", "recent", "live"), pagesLeft(ServiceList.MediaCCC))
        assertEquals(setOf("Recently added", "Local"), pagesLeft(ServiceList.PeerTube))
        assertEquals(setOf("Radio"), pagesLeft(ServiceList.Bandcamp))
    }

    @Test
    fun `only the trending tabs are left out, and the others keep their order`() {
        val feed = Tab.Type.FEED.tab
        val conferences = Tab.KioskTab(mediaCcc, "conferences")
        val bookmarks = Tab.Type.BOOKMARKS.tab
        val tabs = listOf(
            Tab.Type.DEFAULT_KIOSK.tab,
            feed,
            Tab.KioskTab(youtube, "trending_music"),
            conferences,
            Tab.KioskTab(youtube, "live"),
            bookmarks
        )
        assertEquals(listOf(feed, conferences, bookmarks), TrendingPages.withoutTrending(tabs))
    }

    @Test
    fun `the main page is blank if it only had trending tabs`() {
        val tabs = listOf(Tab.Type.DEFAULT_KIOSK.tab, Tab.KioskTab(youtube, "live"))
        assertEquals(listOf(Tab.Type.BLANK.tab), TrendingPages.withoutTrending(tabs))
    }

    private fun pagesLeft(service: StreamingService): Set<String> = service.kioskList
        .availableKiosks
        .filterNot { TrendingPages.isTrending(service.serviceId, it) }
        .toSet()
}
