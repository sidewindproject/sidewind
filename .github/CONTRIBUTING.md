# Contributing to Sidewind

Thanks for helping. Sidewind is NewPipe with SponsorBlock and a few
features of its own, kept as close to NewPipe as possible so each NewPipe
release merges cleanly. That one goal shapes most of what follows, including
[what Sidewind takes on](#what-sidewind-takes-on).

## Where a report or change belongs

| What | Where |
|---|---|
| Something about SponsorBlock or another Sidewind feature, the Sidewind name, or a bug that only happens in Sidewind | Here |
| A feature idea that every NewPipe user would want | Usually [NewPipe](https://github.com/TeamNewPipe/NewPipe/issues) first: see [below](#upstream-first) |
| A bug that also happens in [NewPipe](https://github.com/TeamNewPipe/NewPipe/releases/latest) | [NewPipe's issues](https://github.com/TeamNewPipe/NewPipe/issues), not here |
| Videos, channels or search that fail to load | Usually [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor/issues) |
| A segment that is wrong, missing or in the wrong category | The [SponsorBlock](https://sponsor.ajay.app/) community, not here |
| A security problem | Privately, as described in [SECURITY.md](../SECURITY.md) |

Please don't send NewPipe's maintainers reports about Sidewind. If you're not
sure, check whether the latest NewPipe has the same problem first.

## What Sidewind takes on

Each feature has to keep working through every NewPipe release, by people
with little time. So a feature fits when it is useful, small enough to keep
up, and can live mostly in its own files.

### In scope

- **SponsorBlock**: new categories, better skipping, clearer controls,
  anything that makes segments more useful.
- **Player and playback conveniences** NewPipe doesn't have, such as the
  sleep timer, holding to play faster, or other gestures.
- **Filtering what you already see**: hiding watched videos on channel
  pages, hiding Shorts, hiding channels or words you don't want to see,
  hiding the trending pages, following only some of a channel's playlists.
- **Keeping your data safe**, such as automatic backups that use NewPipe's
  own export.
- **Bugs that only happen in Sidewind.**

### Open an issue first

These can fit, but only in the right shape, so agree on it before writing
code:

- **Anything that contacts a new server** (for example DeArrow or dislike
  counts). It has to be off until the user turns it on, go only to the
  server the user chose, and be described in the README's Privacy section.
- **Changes to how NewPipe's own screens look or behave**, beyond adding a
  button or a setting.
- **Changes to downloads**, such as cutting SponsorBlock segments out of a
  finished download.
- **A fix for a NewPipe bug that NewPipe hasn't fixed yet**: only for crashes
  or lost data, reported to NewPipe first, and listed in `PATCHES.md` with
  when to remove it.

### Not planned

Requests for these are closed as "not planned", with a link here:

- **Anything that changes the database's structure**, such as playlist
  folders or new kinds of lists. Our database would stop matching NewPipe's,
  its next migration would clash with ours, and backups could no longer move
  between the two apps.
- **New services or service features**, such as Rumble or BitChute, signing
  in to an account, or sorting comments. Those belong in
  [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor) or in
  forks made for them, such as
  [BravePipe](https://github.com/bravepipeproject/BravePipe).
- **Anything that needs Google Play services or closed-source code**, such
  as Chromecast.
- **Analytics, telemetry, ads, or anything sent without the user choosing
  to.**
- **Big rewrites of NewPipe's code**, such as Android Auto or a new
  downloader. They would conflict with every NewPipe release.
- **Rebranding or reworking NewPipe's look**, such as a new theme colour,
  beyond Sidewind's own name and icon.
- **New translations of NewPipe's text.** Those are done in
  [NewPipe's Weblate](https://hosted.weblate.org/projects/newpipe/).

"Not planned" can change: if NewPipe makes something easier to do, or
someone offers to keep a feature up to date, ask again.

### Upstream first

If every NewPipe user would want a feature and it doesn't touch SponsorBlock,
suggest it to [NewPipe](https://github.com/TeamNewPipe/NewPipe/issues) first.
If NewPipe takes it, Sidewind gets it with the next release and nobody has
to keep a copy up to date. Sidewind is the place for what NewPipe has turned
down or isn't planning, and for what only makes sense with SponsorBlock.

Before suggesting something, it helps to check:

1. Does the latest NewPipe already have it, or is NewPipe working on it?
2. Can most of it go in new files, with only small changes to NewPipe's?
3. Does it change the database, or contact a new server?
4. Who keeps it working when NewPipe changes the code around it?

## Reporting a bug

- Search the open and closed issues first.
- One problem per issue, in English.
- If the app crashed, use the error screen's "Copy formatted report" and paste
  it into the issue. You can see everything in it before you send it. Remove
  anything you don't want to share.

## Changing the code

### Ground rules

- **Touch NewPipe's code as little as possible.** Put new code in new files
  where you can, and keep edits to NewPipe's files small and easy to spot.
  Every changed line in a NewPipe file can conflict with a future release.
- **Never edit NewPipe's string files** (`strings.xml` in any language,
  `donottranslate.xml`) to change wording, including the app name. Those come
  from NewPipe's translators. The name is swapped in at build time (see
  `buildSrc/src/main/kotlin/SidewindRebrandStrings.kt`), links are set in
  `SidewindConfig.kt`, and Sidewind's own text lives in separate files such as
  `strings_sponsorblock.xml`.
- **Deleting or replacing a file NewPipe also has?** Add it to
  `.github/upstream-merge.txt`, or every NewPipe release that touches it will
  conflict.
- **No new network connections unless the user turns them on.** No analytics,
  crash reporters, ads or trackers. If a change makes the app contact a new
  server, it has to be off by default, and the README's Privacy section has
  to say what is sent.
- **Free software only.** No closed-source libraries or binary blobs, in line
  with the [F-Droid inclusion policy](https://f-droid.org/docs/Inclusion_Policy/).
- **Don't bump dependencies on their own.** They arrive with NewPipe releases.
  Bumping them separately makes those merges conflict.

### Making a pull request

1. Open an issue first for anything bigger than a small fix, so we can agree
   on the approach before you spend time on it.
2. Branch off `main` with a short, meaningful name, and open the pull request
   against `main`.
3. Keep each pull request to one change. Add or update unit tests where the
   code can be tested on the JVM (see `SponsorBlockSegmentsTest`).
4. Build and test before pushing:

   ```sh
   ./gradlew assembleDebug testDebugUnitTest
   ```

   This also runs checkstyle and ktlint, the same checks as CI. CI must pass
   before a pull request is merged. CI also runs Sidekick
   (`.github/scripts/sidekick.py`), which presses the app's buttons on an
   emulator: the CI run's page shows its report, and the `sidekick` artifacts
   have screenshots and logs.
5. Say how you tested it: which device or emulator, which Android version,
   and what you did.

Using AI tools is fine, as long as you have read, understood and tested
everything you submit and can answer questions about it. You are responsible
for the change, not the tool.

### Licence

Sidewind is licensed under the [GNU GPL v3 or later](../LICENSE). By sending
a pull request you agree that your contribution is licensed the same way,
and you confirm you have the right to contribute it.

## Building in Android Studio

Clone the repository and open the folder in
[Android Studio](https://developer.android.com/studio). Build and run it like
any other app.

The checkstyle and ktlint rules are in `checkstyle/`. The CheckStyle-IDEA
and Ktlint plugins can show problems in the editor as you type.
