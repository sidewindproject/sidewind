/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package org.schabi.newpipe.util

import android.content.Context
import android.view.Menu
import androidx.core.view.children
import androidx.fragment.app.FragmentManager
import androidx.preference.PreferenceManager
import androidx.viewpager.widget.ViewPager
import org.schabi.newpipe.R
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.settings.tabs.Tab

/** Takes the services' trending pages out of the menu and off the main page, if the user wants. */
object TrendingPages {
    /** Pages of what is popular or featured, by the ids that the extractor gives them. */
    private val TRENDING_IDS = setOf("Trending", "Top 50", "New & hot", "Most liked", "Featured")

    @JvmStatic
    fun areHidden(context: Context): Boolean = PreferenceManager
        .getDefaultSharedPreferences(context)
        .getBoolean(context.getString(R.string.hide_trending_pages_key), false)

    /** Shows or hides the trending pages of the current service in the menu. */
    @JvmStatic
    fun updateMenu(menu: Menu, context: Context) {
        val hidden = areHidden(context)
        val serviceId = ServiceHelper.getSelectedServiceId(context)
        // MainActivity numbers its menu items in this order
        val kioskIds = NewPipe.getService(serviceId).kioskList.availableKiosks.toList()
        menu.children.filter { it.groupId == R.id.menu_kiosks_group }.forEach { item ->
            val kioskId = kioskIds.getOrNull(item.itemId)
            item.isVisible = !(hidden && kioskId != null && isTrending(serviceId, kioskId))
        }
    }

    /** The tabs to show on the main page. The user's own choice of tabs stays as it is. */
    @JvmStatic
    fun visibleTabs(context: Context, tabs: List<Tab>): List<Tab> {
        return if (areHidden(context)) withoutTrending(tabs) else tabs
    }

    /**
     * Removes the main page's tabs, to add them anew after the setting changed. When Android
     * restores the main page, after another page was on top or the screen was rotated, it puts the
     * old tabs' pages back by their position. They would then be behind the icons of other tabs.
     */
    @JvmStatic
    fun removePages(pager: ViewPager, pages: FragmentManager) {
        pager.adapter = null
        val removal = pages.beginTransaction()
        pages.fragments.forEach { removal.remove(it) }
        removal.commitNowAllowingStateLoss()
    }

    fun withoutTrending(tabs: List<Tab>): List<Tab> = tabs
        .filterNot { tab ->
            // the default kiosk goes for every service, even one where it isn't a trending page:
            // the main page can't restore its tabs if they change along with the service
            tab is Tab.DefaultKioskTab ||
                (tab is Tab.KioskTab && isTrending(tab.kioskServiceId, tab.kioskId))
        }
        .ifEmpty { listOf(Tab.Type.BLANK.tab) } // the main page needs at least one

    fun isTrending(serviceId: Int, kioskId: String): Boolean {
        return kioskId in TRENDING_IDS ||
            kioskId.startsWith("trending_") ||
            // YouTube's are its trending livestreams, media.ccc.de's are the talks on right now
            (kioskId == "live" && serviceId == ServiceList.YouTube.serviceId)
    }
}
