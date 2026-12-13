#!/usr/bin/env bash
# Usage: tools/release.sh [--dry-run] <versionCode> <versionName> [minSupported=1] [notes]
# Builds the signed release APK, verifies it, uploads it and publishes it on the VM.
set -euo pipefail

DRY=0
if [[ "${1:-}" == "--dry-run" ]]; then DRY=1; shift; fi
if [[ $# -lt 2 || $# -gt 4 ]]; then
  echo "usage: $0 [--dry-run] <versionCode> <versionName> [minSupported] [notes]" >&2; exit 2
fi
CODE=$1; NAME=$2; MIN=${3:-1}; NOTES=${4:-}
# also accept the flag last, after the positional args
[[ "$MIN" == "--dry-run" ]] && { DRY=1; MIN=1; }
[[ "$NOTES" == "--dry-run" ]] && { DRY=1; NOTES=; }
# One line only: %q writes control characters as $'..', which only a bash login shell on the VM reads right.
[[ "$NOTES" =~ [[:cntrl:]] ]] && { echo "notes must be a single line" >&2; exit 2; }

SSH_TARGET=${SHOPFRONT_SSH:-opc@144.24.104.65}
HOST=https://poojabookdipo.armymedicinesupplier.in
ROOT=$(cd "$(dirname "$0")/.." && pwd)
ANDROID=$ROOT/android
GRADLE_FILE=$ANDROID/app/build.gradle.kts
APK=$ANDROID/app/build/outputs/apk/release/app-release.apk

[[ "$CODE" =~ ^[0-9]+$ && "$MIN" =~ ^[0-9]+$ ]] || { echo "versionCode and minSupported must be integers" >&2; exit 2; }

FILE_CODE=$(sed -nE 's/^[[:space:]]*versionCode = ([0-9]+).*/\1/p' "$GRADLE_FILE")
FILE_NAME=$(sed -nE 's/^[[:space:]]*versionName = "([^"]+)".*/\1/p' "$GRADLE_FILE")
if [[ "$CODE" != "$FILE_CODE" || "$NAME" != "$FILE_NAME" ]]; then
  echo "Version mismatch." >&2
  echo "  arguments:               versionCode=$CODE versionName=$NAME" >&2
  echo "  app/build.gradle.kts:    versionCode=$FILE_CODE versionName=$FILE_NAME" >&2
  exit 1
fi

if [[ -n "$(git -C "$ROOT" status --porcelain)" ]]; then
  echo "Git tree is dirty; commit or stash first." >&2
  git -C "$ROOT" status --short >&2
  exit 1
fi

cd "$ANDROID"
./gradlew --no-daemon -Dorg.gradle.jvmargs="-Xmx1100m -XX:MaxMetaspaceSize=512m" \
  -Pkotlin.compiler.execution.strategy=in-process lint testDebugUnitTest assembleRelease
[[ -f "$APK" ]] || { echo "No signed release APK at $APK (is key.properties present?)" >&2; exit 1; }

SDK=${ANDROID_HOME:-$HOME/Android/Sdk}
APKSIGNER=$(ls -d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)apksigner
[[ -x "$APKSIGNER" ]] || { echo "apksigner not found under $SDK/build-tools" >&2; exit 1; }

CERTS=$("$APKSIGNER" verify --print-certs "$APK")
echo "$CERTS" | grep -E 'Signer #1 certificate SHA-256'
APK_SHA=$(echo "$CERTS" | sed -nE 's/^Signer #1 certificate SHA-256 digest: ([0-9a-f]+).*/\1/p')

# Compare with the keystore's own fingerprint; the password is read from key.properties, never printed.
KP=${SHOPFRONT_KEY_PROPERTIES:-$HOME/.shopfront-keys/key.properties}
prop() { sed -nE "s/^$1=(.*)$/\1/p" "$KP" | head -1; }
export SHOPFRONT_STOREPASS; SHOPFRONT_STOREPASS=$(prop storePassword)
KS_SHA=$(keytool -list -v -keystore "$(prop storeFile)" -alias "$(prop keyAlias)" -storepass:env SHOPFRONT_STOREPASS </dev/null \
  | sed -nE 's/^[[:space:]]*SHA256: (.*)$/\1/p' | tr -d ':' | tr 'A-F' 'a-f')
if [[ -z "$KS_SHA" || "$KS_SHA" != "$APK_SHA" ]]; then
  echo "Signer SHA-256 does not match the keystore ($APK_SHA vs $KS_SHA)" >&2; exit 1
fi
echo "Signer matches the release keystore."

SHA=$(sha256sum "$APK" | cut -d' ' -f1)
echo "APK sha256: $SHA"

REMOTE_APK=/tmp/shopfront-$CODE.apk
# The remote command is built with printf %q so spaces and quotes in the notes survive two shells.
INNER=$(printf 'set -a; . /etc/shopfront/env; exec /opt/shopfront/shopfront publish-apk --file %q --version-code %q --version-name %q --min-supported %q --notes %q' \
  "$REMOTE_APK" "$CODE" "$NAME" "$MIN" "$NOTES")
REMOTE=$(printf 'sudo chmod 644 %q && sudo -u shopfront bash -c %q; rc=$?; rm -f %q; exit $rc' "$REMOTE_APK" "$INNER" "$REMOTE_APK")

if [[ $DRY == 1 ]]; then
  echo "--dry-run: not uploading. Would run:"
  printf '  scp %q %q\n' "$APK" "$SSH_TARGET:$REMOTE_APK"
  printf '  ssh %q %q\n' "$SSH_TARGET" "$REMOTE"
  exit 0
fi

scp "$APK" "$SSH_TARGET:$REMOTE_APK"
ssh "$SSH_TARGET" "$REMOTE"

echo "Feed: curl -fsS $HOST/api/v1/app/latest"
FEED=$(curl -fsS "$HOST/api/v1/app/latest")
echo "$FEED"
if [[ "$FEED" != *"$SHA"* ]]; then
  echo "Feed sha256 does not match the local APK ($SHA)" >&2; exit 1
fi
echo "Published $NAME ($CODE); feed sha256 matches."
