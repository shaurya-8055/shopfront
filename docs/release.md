# Releasing the Android app

## The signing key
- Keystore: `~/.shopfront-keys/shopfront-release.jks` (PKCS12, alias `shopfront`).
- Settings: `~/.shopfront-keys/key.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Gradle reads it at build time; it is never in the repo (`key.properties`, `*.jks`, `*.keystore` are gitignored).
- Without that file (CI) the release build is unsigned and Gradle prints a note. Point at another file with `-Pshopfront.keyProperties=/path`.
- Release SHA-1 (for the Android OAuth client, see `docs/setup.md`): `21:25:2C:83:B3:2B:00:49:6F:6F:AF:58:4B:8B:E7:3F:9F:B3:A6:29`

**Backup rule:** copy BOTH files and the password to a password manager or a private backup, now. If the key is lost, every installed copy can never update: Android refuses an update signed by a different key, so each device would need an uninstall and a fresh install (losing local data).

## Bump the version
In `android/app/build.gradle.kts` edit the literals `versionCode` (integer, must rise every release) and `versionName`. Commit. The script reads them from this file.

## Publish
```bash
tools/release.sh --dry-run 2 1.0.1 1 "What changed"   # build, test, sign, verify; prints the scp/ssh it would run
tools/release.sh 2 1.0.1 1 "What changed"             # the real thing
```
Arguments: `<versionCode> <versionName> [minSupported=1] [notes]`. `minSupported` is the lowest versionCode still allowed to run; raise it to force old installs to update.
It refuses if the arguments differ from the gradle file or the git tree is dirty. It then runs `lint testDebugUnitTest assembleRelease`, checks the APK signer against the keystore, uploads over `scp`, runs `publish-apk` on the VM as `shopfront`, and checks `/app/latest` shows the same sha256. `SHOPFRONT_SSH` overrides the default `opc@144.24.104.65`.

## Verify an update end to end
1. Publish v1. On a phone open `https://poojabookdipo.armymedicinesupplier.in/app`, install, sign in.
2. Bump the version, publish v2.
3. **Phone (owner/family):** reopen the app; the "Update available" banner appears. Tap Update, allow unknown sources if asked, confirm install. The app restarts on v2.
4. **Tablet (display mode, device owner):** it updates silently that night after closing time. To test now: hidden corner, PIN, settings, "Check for update". A tablet that is not device owner shows "Updates need device-owner setup" instead and never auto-updates.
