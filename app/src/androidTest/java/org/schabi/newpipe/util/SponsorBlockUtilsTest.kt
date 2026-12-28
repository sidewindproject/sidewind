/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util

import android.content.Context
import android.graphics.Color
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.schabi.newpipe.R

@RunWith(AndroidJUnit4::class)
class SponsorBlockUtilsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    // not the app's own settings
    private val prefs = context.getSharedPreferences("sponsor_block_test", Context.MODE_PRIVATE)
    private val sponsor = VideoSegment(1000.0, 2000.0, "sponsor")

    @Before
    @After
    fun clearSettings() = prefs.edit(commit = true) { clear() }

    @Test
    fun readsColors() {
        assertEquals(Color.GREEN, SponsorBlockUtils.parseColor("#FF00FF00"))
        assertEquals(Color.GREEN, SponsorBlockUtils.parseColor(" #00FF00 "))
    }

    @Test
    fun refusesWhatIsNotAColor() {
        listOf(null, "", "  ", "#", "#12", "#GGGGGG", "not a color").forEach {
            assertNull("\"$it\"", SponsorBlockUtils.parseColor(it))
        }
    }

    @Test
    fun aBrokenColorFallsBackToTheDefault() {
        val category = SponsorBlockCategory.SPONSOR
        val default = ContextCompat.getColor(context, category.defaultColor)
        listOf("", "not a color").forEach {
            prefs.edit(commit = true) { putString(context.getString(category.colorKey), it) }
            assertEquals(default, SponsorBlockUtils.getCategoryColor(context, prefs, category))
        }
    }

    @Test
    fun skipsOnlyWhatIsSwitchedOnNow() {
        val enabled = context.getString(R.string.sponsor_block_enable_key)
        assertFalse(SponsorBlockUtils.shouldSkip(context, prefs, sponsor))

        prefs.edit(commit = true) { putBoolean(enabled, true) }
        assertTrue(SponsorBlockUtils.shouldSkip(context, prefs, sponsor))
        assertFalse(SponsorBlockUtils.shouldSkip(context, prefs, VideoSegment(1.0, 2.0, "intro")))
        assertFalse(SponsorBlockUtils.shouldSkip(context, prefs, VideoSegment(1.0, 2.0, "new")))

        val category = context.getString(SponsorBlockCategory.SPONSOR.enabledKey)
        prefs.edit(commit = true) { putBoolean(category, false) }
        assertFalse(SponsorBlockUtils.shouldSkip(context, prefs, sponsor))
    }
}
