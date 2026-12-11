# Setup notes

## Google sign-in: Android OAuth clients
Create one Android OAuth client per signing key, both with package `com.shaurya.shopfront`:
- **Debug:** the SHA-1 of `~/.android/debug.keystore` (`keytool -list -v -keystore ~/.android/debug.keystore -storepass android`).
- **Release:** SHA-1 `21:25:2C:83:B3:2B:00:49:6F:6F:AF:58:4B:8B:E7:3F:9F:B3:A6:29` (the shop release key; see `docs/release.md`).

The app is not on Play, so there is no Play App Signing key. The web client ID goes into `SERVER_URL` / `WEB_CLIENT_ID` (`android/local.properties` or `-P`).
