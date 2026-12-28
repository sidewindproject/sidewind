#!/usr/bin/env bash
# Signs an unsigned release APK from the "Build unsigned release APK" workflow,
# on your own computer, so the key never goes near GitHub or CI.
#
#   sign-release.sh <keystore> <unsigned.apk>
#
# apksigner asks for the keystore password itself. The signed APK and a
# SHA256SUMS file are written next to the unsigned one. It stops if the APK
# was changed after CI built it, or if the key's certificate isn't the one in
# .github/release-cert-sha256.txt. Without CI's SHA256SUMS next to the APK, it
# asks you to compare the checksum yourself before it signs anything.
set -euo pipefail

KEYSTORE="${1:?usage: sign-release.sh <keystore> <unsigned.apk>}"
UNSIGNED="${2:?usage: sign-release.sh <keystore> <unsigned.apk>}"
ALIAS="${SIDEWIND_KEY_ALIAS:-sidewind}"
EXPECTED_FILE="$(cd "$(dirname "$0")/.." && pwd)/release-cert-sha256.txt"

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
BUILD_TOOLS="$(find "$SDK/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1)"
APKSIGNER="$BUILD_TOOLS/apksigner"
[ -x "$APKSIGNER" ] || { echo "apksigner not found under $SDK/build-tools" >&2; exit 1; }

case "$UNSIGNED" in
  *-unsigned.apk) ;;
  *) echo "Expected an *-unsigned.apk from the release workflow: $UNSIGNED" >&2; exit 1 ;;
esac
DIR="$(cd "$(dirname "$UNSIGNED")" && pwd)"
NAME="$(basename "$UNSIGNED")"
SIGNED="$DIR/${NAME%-unsigned.apk}.apk"

# The checksum CI published, when downloaded with the APK
# (CI writes the name as ./name; sha256sum may also mark it with *)
SUMLINE="$(awk -v n="$NAME" '{f=$2; sub(/^\*/, "", f); sub(/^\.\//, "", f)} f == n' \
  "$DIR/SHA256SUMS" 2>/dev/null || true)"
if [ -n "$SUMLINE" ]; then
  (cd "$DIR" && echo "$SUMLINE" | sha256sum --check --quiet) \
    || { echo "The APK does not match CI's checksum. Don't sign it." >&2; exit 1; }
  echo "Checksum matches what CI built."
elif [ -e "$DIR/SHA256SUMS" ]; then
  echo "CI's SHA256SUMS doesn't list $NAME. Don't sign it." >&2
  exit 1
else
  echo "No SHA256SUMS from CI next to the APK: compare its checksum with the workflow summary yourself:"
  sha256sum "$UNSIGNED"
  ANSWER=""
  read -r -p "Is it the same? Type yes to sign: " ANSWER || true
  [ "$ANSWER" = yes ] || { echo "Not signed." >&2; exit 1; }
fi

"$APKSIGNER" sign --ks "$KEYSTORE" --ks-key-alias "$ALIAS" --out "$SIGNED" "$UNSIGNED"
rm -f "$SIGNED.idsig"
# Leaves out the warnings about library files under META-INF, which only
# matter for the old JAR signature scheme that Sidewind's Android versions
# don't use.
"$APKSIGNER" verify "$SIGNED" 2>&1 | { grep -v '^WARNING: META-INF/' || true; }
[ "${PIPESTATUS[0]}" -eq 0 ] || { echo "The signed APK does not verify." >&2; exit 1; }

CERT="$("$APKSIGNER" verify --print-certs "$SIGNED" \
  | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | tr -d ':' | tr 'a-f' 'A-F')"
[ -n "$CERT" ] || { echo "Could not read the signing certificate." >&2; exit 1; }
PRETTY="$(echo "$CERT" | sed 's/../&:/g; s/:$//')"

EXPECTED="$(grep -v '^#' "$EXPECTED_FILE" 2>/dev/null | tr -d ' :\n' | tr 'a-f' 'A-F' || true)"
if [ -z "$EXPECTED" ]; then
  echo
  echo "First release: no fingerprint on record. This key's certificate is:"
  echo "  $PRETTY"
  echo "Put it in .github/release-cert-sha256.txt and the README, and commit."
elif [ "$CERT" != "$EXPECTED" ]; then
  rm -f "$SIGNED"
  echo "Signed with the wrong key: $PRETTY is not the release certificate." >&2
  echo "The APK was deleted; phones with Sidewind installed would refuse it." >&2
  exit 1
else
  echo "Signed with the release key: $PRETTY"
fi

(cd "$DIR" && sha256sum "$(basename "$SIGNED")" > SHA256SUMS.signed)
echo
echo "Done: $SIGNED"
echo "Checksum in $DIR/SHA256SUMS.signed (attach it to the release as SHA256SUMS)."
