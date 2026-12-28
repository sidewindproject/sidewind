/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.local.followedplaylists

import java.time.Duration
import java.time.OffsetDateTime
import org.schabi.newpipe.extractor.ListExtractor.InfoItemsPage
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType

/**
 * Finds the videos of a playlist that are new enough for the feed. Without Android types so it
 * can be unit tested on the JVM.
 *
 * New videos can be anywhere in a playlist, and are often at the very end, so all its pages are
 * read, up to [MAX_PAGES]. Only a playlist that is clearly sorted from newest to oldest, such as
 * a channel's list of uploads, is read no further than needed.
 */
object PlaylistReader {
    /** YouTube has up to 100 videos on a page. */
    const val MAX_PAGES = 10

    /** Dates are worked out from texts such as "2 days ago", so close ones count as equal. */
    private val SAME_DATE = Duration.ofHours(1)

    /**
     * @property streams the videos new enough for the feed, each only once
     * @property errors what went wrong with single videos, while the playlist could be read
     * @property isTooLong whether there was more to read after [MAX_PAGES]
     * @property isEmpty whether the playlist had no videos at all, not even older ones
     */
    class Result(
        val streams: List<StreamInfoItem>,
        val errors: List<Throwable>,
        val isTooLong: Boolean,
        val isEmpty: Boolean
    )

    /**
     * @param firstPage the playlist's first page
     * @param oldestAllowedDate the feed doesn't keep videos uploaded before this
     * @param loadPage loads one of the next pages
     */
    fun read(
        firstPage: InfoItemsPage<StreamInfoItem>,
        oldestAllowedDate: OffsetDateTime,
        loadPage: (Page) -> InfoItemsPage<StreamInfoItem>
    ): Result {
        val items = ArrayList(firstPage.items)
        val errors = ArrayList(firstPage.errors)
        var nextPage = firstPage.nextPage
        var pages = 1
        while (Page.isValid(nextPage) && !hasOnlyOlderNext(items, oldestAllowedDate)) {
            if (pages == MAX_PAGES) {
                return Result(recent(items, oldestAllowedDate), errors, true, items.isEmpty())
            }
            val page = loadPage(nextPage!!)
            items.addAll(page.items)
            errors.addAll(page.errors)
            nextPage = page.nextPage
            pages++
        }
        return Result(recent(items, oldestAllowedDate), errors, false, items.isEmpty())
    }

    /** The same rule as in FeedDatabaseManager.upsertAll(), which would drop the others anyway. */
    private fun recent(items: List<StreamInfoItem>, oldestAllowedDate: OffsetDateTime) = items
        .filter {
            val date = it.uploadDate?.offsetDateTime()
            if (date == null) it.streamType == StreamType.LIVE_STREAM else date >= oldestAllowedDate
        }
        .distinctBy { it.url }

    /**
     * @return whether the playlist goes from newest to oldest and is already past the oldest
     * allowed date. If all dates are equal, the order isn't known.
     */
    private fun hasOnlyOlderNext(
        items: List<StreamInfoItem>,
        oldestAllowedDate: OffsetDateTime
    ): Boolean {
        val dates = items.mapNotNull { it.uploadDate?.offsetDateTime() }
        if (dates.isEmpty() || dates.last() >= oldestAllowedDate) {
            return false
        }
        val steps = dates.zipWithNext { date, next -> Duration.between(date, next) }
        return steps.none { it > SAME_DATE } && steps.any { it < SAME_DATE.negated() }
    }
}
