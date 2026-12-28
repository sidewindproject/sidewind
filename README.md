<p align="center"><img src="assets/sidewind/icon.svg" alt="Sidewind logo" width="120"></p>

# Sidewind

Sidewind is a free, private media app for Android, based on
[NewPipe](https://github.com/TeamNewPipe/NewPipe), with built-in
[SponsorBlock](https://sponsor.ajay.app/) support to skip sponsored segments,
intros, reminders to subscribe and similar parts of a video.

It aims to stay as close to NewPipe as possible. It adds SponsorBlock and a
few small features of its own, plus what is needed to ship as a separate app.
Everything else comes from NewPipe's releases. See
[what Sidewind takes on](.github/CONTRIBUTING.md#what-sidewind-takes-on) for
what is in scope and what is not planned.

> [!Note]
> Sidewind is an independent project. It is **not** made, endorsed or
> supported by the NewPipe team, and it is not affiliated with YouTube,
> Google or any other service the app can connect to. Please don't report
> Sidewind bugs to NewPipe.

## Features

Everything NewPipe offers, including:

- No account, no Google services, no ads, no tracking
- Background and popup playback
- Subscriptions, playlists and history, stored only on your device
- Import and export of your data

Plus SponsorBlock:

- Skips segments the SponsorBlock community has marked, by category
  (sponsor, intro, outro, self-promotion, interaction reminder, and more)
- Shows those segments as colored marks on the seek bar
- Per-category choice of skipping automatically or not, and custom colors
- A player button to turn skipping off for a video, and a long press to
  exclude a channel, so nothing is skipped in its videos
- Skips in background and popup playback too
- Works with the official SponsorBlock server out of the box, or a server of
  your choice

Plus a sleep timer:

- Pauses playback after 10 minutes to 2 hours, or at the end of the current
  video
- Lowers the volume over the last 30 seconds, so playback stops gently
- Keeps running in background playback; set it from the player's extra
  controls or the play queue screen's menu

Plus subscribing to single playlists (YouTube only):

- Shows only the playlists you pick from a channel in your feed, instead of
  everything it uploads
- One tap to subscribe: the button on a playlist's page, or the plus next to
  a playlist on a channel's page and in search results
- Works with feed groups and new-video notifications, like any subscription

Plus hiding the trending pages:

- One switch in Settings > Content takes trending, popular and featured pages
  out of the menu and off the main page, for every service
- Pages that only list what is new, local or live, such as media.ccc.de's
  conferences, stay in the menu

## Privacy

Sidewind collects nothing. There is no analytics or telemetry, nothing is
reported without you choosing to, and there is no Sidewind server.

The app only talks to:

- **The service you're using** (for example YouTube or PeerTube), directly
  from your phone, to load videos, just like NewPipe.
- **The SponsorBlock server**, only once you turn SponsorBlock on (it is off
  until you do), to fetch segments for a YouTube video you play, and for
  the ones before and after it in the queue, which the player loads ahead
  like NewPipe does. Only over HTTPS, and never on to another server it is
  redirected to. If the server can't be reached, the app tries twice more. The
  video ID is never sent: the app sends only the first 4 characters of its SHA-256
  hash and the categories you skip. Thousands of videos share each prefix, so
  the server can't tell which one you're watching. It sends back the
  segments of every video with that prefix, and the app picks out the right
  one on the device.
  Like any server, it sees your IP address. You can change the server in
  Settings > SponsorBlock.

Crash reports are never sent automatically. The error screen lets you copy a
report, which you can read in full and paste into an issue yourself.

## Installation

Download the APK from [Releases](https://github.com/sidewindproject/sidewind/releases)
and [verify it](#verifying-a-download) before installing.

<!-- TODO once listed: IzzyOnDroid and/or F-Droid instructions. -->

Sidewind installs next to NewPipe; it does not replace it. To move your data
over, use Settings > Backup and Restore > Export Database in NewPipe, then
Import Database in Sidewind.

## Verifying a download

Every release APK is signed with the same key. Before installing, check that
the certificate matches this SHA-256 fingerprint:

```
50:5E:B4:99:63:A8:BE:49:FA:65:BC:40:9C:03:C3:E8:09:8D:D6:DD:48:CB:61:0C:F9:4E:D4:74:01:6D:25:33
```

The certificate's name is `CN=Sidewind`. With the Android SDK build tools
(which print the same fingerprint in lowercase, without colons):

```sh
apksigner verify --print-certs sidewind_vX.Y.Z_N.apk | grep SHA-256
```

On the phone, [AppVerifier](https://github.com/soupslurpr/AppVerifier) can
check an APK, or the installed app, against this fingerprint.

After the first install, Android refuses any update signed with a different
key, so later updates are checked automatically, wherever they come from.

Each release also lists the SHA-256 checksum of the APK.

## Building

You need JDK 21. Then:

```sh
./gradlew assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/`. See
[doc/gradle.md](doc/gradle.md) for more, and [AGENTS.md](AGENTS.md) for the
rules that keep Sidewind easy to merge with NewPipe.

## Contributing

Bug reports, fixes and improvements to the SponsorBlock integration are
welcome. Please read [CONTRIBUTING](.github/CONTRIBUTING.md) first.

Some things belong upstream instead:

- A problem that also happens in NewPipe: report it to
  [NewPipe](https://github.com/TeamNewPipe/NewPipe/issues).
- Videos that fail to load: usually the extractor, which is NewPipe's
  [NewPipeExtractor](https://github.com/TeamNewPipe/NewPipeExtractor).
- Wrong or missing segments: those come from the SponsorBlock community and
  are fixed there.

### How upstream changes arrive

Once a week, a workflow checks for a new NewPipe release. If there is one, it
opens a pull request merging that release into `main`, and CI builds and
tests it before a maintainer merges it. Only NewPipe releases are taken,
never their development branch. [UPDATING.md](UPDATING.md) describes how a
release is taken and how Sidewind releases are made.

### Security

Please don't report security problems in public issues. See
[SECURITY.md](SECURITY.md).

## Credits

- [NewPipe](https://github.com/TeamNewPipe/NewPipe) and its contributors, who
  wrote nearly all of this app.
- polymorphicshade, who first wrote SponsorBlock support for NewPipe in 2020,
  in the fork now called [Tubular](https://github.com/polymorphicshade/Tubular),
  and those who added to it there.
- [BravePipe](https://github.com/bravepipeproject/BravePipe), which carried that
  work on and which Sidewind's SponsorBlock support was ported from.
- [SponsorBlock](https://sponsor.ajay.app/), whose segment data is provided by
  its community under
  [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/).

"NewPipe" is a registered word mark of NewPipe e.V. and is used here only to
describe where this project comes from.

## License

Sidewind is free software: you can redistribute it and/or modify it under the
terms of the [GNU General Public License](LICENSE) as published by the Free
Software Foundation, either version 3 of the License, or (at your option) any
later version.
