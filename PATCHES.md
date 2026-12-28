# Changes to NewPipe's files

Every file of NewPipe's that Sidewind changes, and why. New files are
Sidewind's own (see AGENTS.md) and aren't listed. Keep this up to date with
each change, and check it with each NewPipe release: a temporary change can
go once NewPipe has fixed the problem itself.

To see exactly what changed in a file:
`git diff <NewPipe tag> -- <file>`.

## Temporary: remove when no longer needed

| Change | Files | Remove when |
| --- | --- | --- |
| Settings in a backup's `preferences.json` are restored as the right type: small Long values were restored as Int (the app then crashed at every start, from `kao_last_checked`), and decimals (playback speed, pitch, popup size, brightness) were dropped. | `settings/export/ImportExportManager.kt`, with `settings/export/SidewindPreferenceTypes.kt` and its test | NewPipe fixes the import. Not yet reported to NewPipe. |
| Rotating the screen just as a video fails to load, or just after touching the Background or Popup button, no longer crashes the app: two animations used the page's views after they were gone. | `fragments/detail/VideoDetailFragment.java` (`setErrorImage`, `initListeners`) | NewPipe fixes [its issue 13796](https://github.com/TeamNewPipe/NewPipe/issues/13796). |
| At start-up, Long settings that an import before the fix saved as Int are converted back. | `App.kt` (`repairLongPreferences`) | Only test copies from before the first public release need it, so it can be removed. Keep `SidewindPreferenceTypes.kt` while the import fix is still needed. |

## SponsorBlock

| Change | Files |
| --- | --- |
| Fetch segments when a stream loads, store them on the queue item | `player/playback/MediaSourceManager.java`, `player/playqueue/PlayQueueItem.java` |
| Skip segments, rewind past them, the per-video mode (kept when the video is reloaded), the timed check | `player/Player.java` |
| The SponsorBlock button and the segment marks on the seek bar | `player/ui/VideoPlayerUi.java`, `res/layout/player.xml` |
| No SponsorBlock button in the small pop-up player | `player/ui/PopupPlayerUi.java` |
| Segment marks on the play queue screen's seek bar | `player/PlayQueueActivity.java`, `res/layout/activity_player_queue_control.xml`, `res/layout-land/activity_player_queue_control.xml` |
| Seek bars that can draw marks | `views/FocusAwareSeekBar.java` (now extends `MarkableSeekBar`) |
| The SponsorBlock settings screens | `res/xml/main_settings.xml`, `settings/SettingsResourceRegistry.java` |

## Sleep timer

The timer itself is in Sidewind's own `player/sleeptimer/`.

| Change | Files |
| --- | --- |
| The player owns the timer, hands it each new ExoPlayer, and stops it when it is destroyed | `player/Player.java` |
| The sleep timer button, and showing whether the timer is on | `player/ui/VideoPlayerUi.java`, `res/layout/player.xml` |
| The button opens the dialog from the main player's activity | `player/ui/MainPlayerUi.java` |
| No sleep timer button in the small pop-up player | `player/ui/PopupPlayerUi.java` |
| Sleep timer in the play queue screen's menu, for background playback | `player/PlayQueueActivity.java` |

## Following only some of a channel's playlists

The feature itself is in Sidewind's own `local/followedplaylists/`. Which
playlists are followed is kept in the settings, so the database's structure
stays the same as NewPipe's.

| Change | Files |
| --- | --- |
| "Subscribe to playlist" button on the playlist's page | `fragments/list/playlist/PlaylistFragment.java`, `res/layout/playlist_header.xml` |
| The same button on each playlist in a list, such as a channel's playlists or search results | `info_list/holder/PlaylistMiniInfoItemHolder.java` |
| A channel followed through playlists loads those instead of its tabs | `local/feed/service/FeedLoadManager.kt` |
| Subscribing or unsubscribing forgets the channel's followed playlists | `local/subscription/SubscriptionManager.kt` |
| A video that belongs to two subscriptions is in the feed once (`DISTINCT`), and queries to take videos out of one channel's feed | `database/feed/dao/FeedDAO.kt` |

## Hiding the trending pages

Which pages count as trending is in Sidewind's own `util/TrendingPages.kt`. The
user's choice of tabs isn't changed, so they come back with the switch off.

| Change | Files |
| --- | --- |
| "Hide trending pages" switch | `res/xml/content_settings.xml` |
| The menu leaves them out, also right after the switch is changed | `MainActivity.java` |
| The main page leaves out their tabs, and builds its tabs anew after the switch is changed | `fragments/MainFragment.java` |

## Sidewind's name, links and versions

| Change | Files |
| --- | --- |
| App ID, name, version, link overrides, the build-time renaming of NewPipe's strings, Sidewind's icons layered over NewPipe's (`app/src/sidewind/res`) | `app/build.gradle.kts` (the values are in `buildSrc/.../SidewindConfig.kt`) |
| About screen: version and project links | `shared/build.gradle.kts`, `shared/.../net/newpipe/app/Constants.kt` |
| The blank start page's title said "NewPipe" | `fragments/BlankFragment.java`, `settings/tabs/Tab.java` |
| The crash screen: no NewPipe e-mail address, issues go to Sidewind | `error/ErrorActivity.kt` |
| Download folder named after Sidewind | `settings/NewPipeSettings.java`, and for NewPipe's newer settings screens, which nothing opens yet, `shared/.../platform/AndroidDownloadStorageActions.kt` |
| Backups and exported subscriptions named after Sidewind. The `newpipe.db` inside a backup keeps its name, so that backups work in both apps. | `settings/BackupRestoreSettingsFragment.java`, `local/subscription/SubscriptionsImportExportHelper.kt`, and for the newer screens `settings/ComposeBackupRestoreHost.kt` |

## Repository files

Sidewind's own versions of `README.md`, `.github/CONTRIBUTING.md`, the issue
and pull request templates and the `ci.yml` and `build-release-apk.yml`
workflows, plus NewPipe files deleted here (translated READMEs, donation
assets, bot workflows). `.github/upstream-merge.txt` lists them all, so a
NewPipe release never conflicts on them.
