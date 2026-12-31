/*
 * SPDX-FileCopyrightText: 2026 NewPipe e.V. <https://newpipe-ev.de>
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package net.newpipe.app

object Constants {
    // Sidewind: the project's own pages. Donations and the FAQ still go to
    // NewPipe, who wrote nearly all of the app and whose FAQ applies to it.
    const val URL_GITHUB = BuildConfig.REPO_URL
    const val URL_DONATION = "https://newpipe.net/donate/"

    // no two may be the same, or the About page crashes: it tells its links apart by these
    const val URL_WEBSITE = "${BuildConfig.REPO_URL}#readme"
    const val URL_PRIVACY = "${BuildConfig.REPO_URL}#privacy"
    const val URL_FAQ = "https://newpipe.net/FAQ/"

    const val KEY_STREAMING_SERVICE = "service"
}
