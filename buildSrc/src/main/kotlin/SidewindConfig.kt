/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

// Sidewind's own identity, kept apart from ProjectConfig.kt so NewPipe's
// changes to that file merge cleanly. The Java/Kotlin package stays
// org.schabi.newpipe; only the installed app's ID and name differ.
const val SIDEWIND_APP_NAME = "Sidewind"

// The project's home. The app takes every link from here; only the docs and
// .github/ISSUE_TEMPLATE/config.yml carry the address too.
const val SIDEWIND_REPO_URL = "https://github.com/sidewindproject/sidewind"

// NewPipe's links (in its donottranslate.xml) that point to Sidewind instead.
// Donations and the YouTube FAQ still go to NewPipe, on purpose.
val SIDEWIND_LINK_OVERRIDES = mapOf(
    "github_url" to SIDEWIND_REPO_URL,
    "website_url" to SIDEWIND_REPO_URL,
    "privacy_policy_url" to "$SIDEWIND_REPO_URL#privacy",
    "faq_url" to "$SIDEWIND_REPO_URL#readme",
)

// Permanent: changing it later means users can't update, only reinstall.
const val SIDEWIND_APPLICATION_ID = "io.github.sidewindproject"

// Sidewind's release number on top of the NewPipe version it is built on, like
// a package revision: 0.29.3:2 is the second Sidewind release on NewPipe 0.29.3.
// Raise it for a Sidewind-only release; set it back to 1 with each NewPipe
// release merged (forgetting is harmless: the version code still goes up).
const val SIDEWIND_REVISION = 3

// Written upstream:revision. Git tags and file names can't hold a colon, so
// they use an underscore: tag v0.29.3_2.
const val SIDEWIND_VERSION_NAME = "$NEWPIPE_VERSION_NAME:$SIDEWIND_REVISION"

// Every update needs a higher version code than the installed one. NewPipe's
// code times 100, plus the revision, stays higher for both kinds of release.
// Permanent once released: it can never go down, so keep this formula.
const val SIDEWIND_VERSION_CODE = NEWPIPE_VERSION_CODE * 100 + SIDEWIND_REVISION

// Strings that keep saying NewPipe when the app is rebranded (see
// SidewindRebrandStrings): ones about NewPipe's own versions, or that send
// people to NewPipe on purpose.
val SIDEWIND_KEEP_NEWPIPE_STRINGS = listOf(
    // "deprecated since NewPipe 0.27.0" is a NewPipe version.
    "import_settings_vulnerable_format",
    // The Donate menu still opens NewPipe's donation page.
    "donation_encouragement",
)
