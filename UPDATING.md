# Updating and releasing

## A new NewPipe release

The **Upstream sync** workflow checks for a new NewPipe release every Monday
(or run it by hand under Actions). It merges the release on a branch,
`upstream-sync/vX.Y.Z`, applying the rules in `.github/upstream-merge.txt`
(Sidewind's own files and the files it removed stay as they are), and opens a
pull request. CI runs on it.

To take it:

1. Read NewPipe's changelog for the release.
2. Read the pull request's notes. They list the fork-owned files NewPipe
   changed, whose changes were not taken, and any new or changed upstream
   workflow, which would run in this repository once merged.
3. Check `PATCHES.md`: drop any temporary change that the release has made
   unnecessary.
4. Check that the Settings button still opens the old settings: `openSettings`
   in `NavigationHelper.java` should start `SettingsActivity`. NewPipe plans to
   switch it to its new Compose screens (`Destination.Settings`), which don't
   have Sidewind's SponsorBlock settings or "Hide trending pages". If it has
   switched, either add them to the new screens in the same pull request, or
   keep the button on the old settings until that is done, and list that in
   `PATCHES.md`. CI won't notice the switch: Sidekick opens the old settings
   directly, not through the button.
5. Go through the open issues with the `newpipe` label, which the pull request
   lists. For each, check whether the release fixes it: look at the code and
   NewPipe's changelog, and try the steps. If it does, add `Fixes #N` to the
   pull request's description, so that merging closes the issue, say there what
   fixed it, and drop Sidewind's own fix if there is one. If not, leave it open.
6. Wait for CI, look through the screenshots in its `sidekick` artifacts, and
   try the APK it builds.
7. Merge with a **merge commit**, never squash or rebase, or the next sync
   will see the whole history again.
8. Set `SIDEWIND_REVISION` in `buildSrc/src/main/kotlin/SidewindConfig.kt`
   back to `1`, then release.

If the merge conflicts, the workflow opens an issue instead, with the commands
to finish it by hand.

## Releasing

Versions are NewPipe's version plus Sidewind's revision, with a colon between
them: `0.29.3:1` is the first Sidewind release on NewPipe 0.29.3. Raise
`SIDEWIND_REVISION` for a release with only Sidewind changes. Git tags and
file names can't hold a colon, so they use an underscore: the tag for
`0.29.3:1` is `v0.29.3_1`.

1. Get the version change into `main` through a pull request.
2. Tag the merge with `v` and the version, colon as underscore, and push the tag:

   ```sh
   git tag -a v0.29.3_1 -m "Sidewind 0.29.3:1"
   git push origin v0.29.3_1
   ```

   The **Build unsigned release APK** workflow checks that the tag matches
   the app's version, builds the APK and lists its SHA-256 checksum.
3. On the workflow run's page, download the `release-unsigned` artifact. It
   holds the APK and CI's checksum. Unpack it into a new folder for the
   version, outside the repository, then sign the APK on the computer that
   holds the key:

   ```sh
   unzip release-unsigned.zip -d ~/sidewind-releases/v0.29.3_1
   .github/scripts/sign-release.sh ~/Keys/sidewind-release.p12 \
     ~/sidewind-releases/v0.29.3_1/sidewind_v0.29.3_1-unsigned.apk
   ```

   It stops if the APK doesn't match what CI built, or if the key isn't the
   one in `.github/release-cert-sha256.txt` (which would make the update
   impossible to install).
4. Check the APK on a phone.
5. Create the GitHub release for the tag, titled with the version
   (`0.29.3:1`), with the signed APK and
   `SHA256SUMS.signed` renamed to `SHA256SUMS`, and NewPipe's changelog plus Sidewind's changes as notes.

## The signing key

Create it once, on a computer you trust, and keep it off GitHub and CI:

```sh
keytool -genkeypair -v -storetype PKCS12 \
  -keystore ~/Keys/sidewind-release.p12 -alias sidewind \
  -keyalg RSA -keysize 4096 -validity 36500 -dname "CN=Sidewind"
chmod 600 ~/Keys/sidewind-release.p12
```

The certificate is inside every APK for anyone to read, so it names only
Sidewind, not you. After the first signed release, put its fingerprint in
`.github/release-cert-sha256.txt` and the README.

Back the key up in two separate places, with its password. If it is lost, no
update can ever be installed over an existing Sidewind again; if it leaks,
someone else can publish updates that install over it.
