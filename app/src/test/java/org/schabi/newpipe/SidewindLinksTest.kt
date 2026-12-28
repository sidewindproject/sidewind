/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe

import net.newpipe.app.Constants
import org.junit.Assert.assertEquals
import org.junit.Test

class SidewindLinksTest {
    /** The About page uses them as keys of a list, and crashes if two are the same. */
    @Test
    fun `The links on the About page are all different`() {
        val links = listOf(
            Constants.URL_FAQ,
            Constants.URL_GITHUB,
            Constants.URL_DONATION,
            Constants.URL_WEBSITE,
            Constants.URL_PRIVACY
        )
        assertEquals(links, links.distinct())
    }
}
