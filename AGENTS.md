# AGENTS.md

Sidewind is NewPipe (Android, GPL-3.0) with SponsorBlock and a few features
of its own added. It follows NewPipe's releases, so the main rule is: **change
NewPipe's files as little as possible**. Every edited line in a NewPipe file can
conflict with the next release. Put new code in new files and keep the hooks
into NewPipe's code small.

What features fit, and what is not planned, is in "What Sidewind takes on" in
`.github/CONTRIBUTING.md`. Check a feature against it before building it, and
keep it up to date when the project decides something new.

- Sidewind's own code: `util/SponsorBlock*.java`, `util/VideoSegment.java`,
  `views/MarkableSeekBar.java`, `views/SeekBarMarker.java`,
  `settings/SponsorBlock*`, `settings/custom/{EditColor,SponsorBlockApiUrl}Preference.java`,
  `res/**/*sponsor*`, `player/sleeptimer/`, `res/**/*sleep_timer*`,
  `local/followedplaylists/`, `res/**/*followed_playlists*`,
  `util/TrendingPages.kt`, `res/**/*trending_pages*`, and in `buildSrc/`
  `SidewindConfig.kt` and `SidewindRebrandStrings.kt`.
  The hooks are in `Player.java`, `VideoPlayerUi.java`, `MainPlayerUi.java`,
  `PopupPlayerUi.java`, `PlayQueueActivity.java`,
  `MediaSourceManager.java`, `PlayQueueItem.java`, `PlaylistFragment.java`,
  `PlaylistMiniInfoItemHolder.java`, `FeedLoadManager.kt`, `FeedDAO.kt`,
  `SubscriptionManager.kt`, `MainActivity.java`, `MainFragment.java` and
  `content_settings.xml`; keep them small.
- Sidewind's icons are in `app/src/sidewind/res`, layered over NewPipe's files
  of the same names at build time. `assets/sidewind/make_icons.py` makes them:
  change the script and run it again rather than editing the images. Never
  edit NewPipe's own icon files.
- Pure logic goes in `SponsorBlockSegments` (no Android types) so it is unit
  tested on the JVM in `SponsorBlockSegmentsTest`.
- YouTube often refuses CI, so `LocalVideoTest` (one of the emulator tests) plays
  a small video of our own as if it were from YouTube, and checks that SponsorBlock
  skips a segment of it. What needs a YouTube video to be playing can be tested the
  same way.
- Never edit NewPipe's string files (`strings.xml` in any language,
  `donottranslate.xml`). The app name is swapped in at build time by
  `SidewindRebrandStrings`; strings that must keep saying NewPipe are listed in
  `SIDEWIND_KEEP_NEWPIPE_STRINGS`, and links that point to Sidewind instead in
  `SIDEWIND_LINK_OVERRIDES`. Sidewind's own
  text goes in `values/strings_sponsorblock.xml` (English only for now).
- `SIDEWIND_APPLICATION_ID` and the version code formula in `SidewindConfig.kt`
  are permanent once released: changing them breaks updates for every user.
- Every change to a NewPipe file is listed in `PATCHES.md`, with a "remove
  when" for temporary ones. Update it in the same commit.
- If you delete or rewrite a file NewPipe also has, add a `removed` or `keep`
  rule to `.github/upstream-merge.txt`, or the weekly sync will conflict on it.
- No new network connections unless the user turns them on. Any request
  SponsorBlock makes goes through `SponsorBlockUtils.HTTP_CLIENT`, which must
  never carry the video service's cookies or headers. Update the README's
  Privacy section if what is sent changes.
- The release signing key never goes into CI or the repository.
- CI is the check. Push changes to a branch and open a pull request into `main`,
  never straight to `main`. CI runs on the pull request: Checkstyle, ktlint,
  the build, Android lint, the JVM unit tests, the emulator tests and
  Sidekick. Merge only once it passes.
- Sidekick (`.github/scripts/sidekick.py`) presses the app's buttons and rotates
  its screens on an emulator. It fails on a crash, a freeze, or a caught error
  that is a bug. Its report is on the CI run's page, its screenshots and logs in
  the `sidekick` artifacts. When you add or change a screen of Sidewind's own,
  add or change its guided check there. `ScreenReader.java` next to it reads the
  emulator's screen and is not part of the app. `test_sidekick.py` tests how it
  reads the log and presses its way through a made-up app; CI runs it first of
  all. The report says which checks were skipped as a website didn't answer, and
  which parts of the app it had no time to finish.
- A bug that is found but not fixed in the same pull request gets a GitHub
  issue, whoever found it, Sidekick's "Worth a look" list included. Check first
  that it is real (not, say, YouTube refusing CI) and that no issue has it yet.
  Give the steps, the stack trace, whose bug it is, whether NewPipe knows, and
  what has to be true to close it. Bugs in NewPipe's own code get the `newpipe`
  label. Reporting one to NewPipe is for a person to decide.
- Keep those issues true: add what is learned, and when it is reported to
  NewPipe, link the report. A pull request that fixes one says `Fixes #N` in its
  description, so that merging closes it. When NewPipe fixes one, that is the
  pull request that merges the release (see `UPDATING.md`). Close an issue only
  once the fix is in `main` and was checked, and say in it what fixed it.
- Building locally is optional. The machine this is usually built on has
  little memory to spare, so don't build there unless asked. If you do, set
  `sdk.dir` in `local.properties` (ignored by git) or `ANDROID_HOME`, and
  leave no daemons running:

  ```sh
  ./gradlew --no-daemon -Pkotlin.compiler.execution.strategy=in-process \
    :app:runCheckstyle :app:runKtlint :app:compileDebugJavaWithJavac :app:testDebugUnitTest
  ```
