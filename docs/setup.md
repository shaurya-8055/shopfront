# Google sign-in setup (owner does this once)

1. Open Google Cloud Console, create or pick a project, and go to **APIs & Services > OAuth consent screen**.
   Choose **External**. Fill in the app name and your email. Either add every family member's Google account under **Test users**, or click **Publish app**.
2. Go to **Credentials > Create credentials > OAuth client ID**, type **Web application**. Name it `shopfront-web`.
   Copy the client ID (`...apps.googleusercontent.com`). This one value goes in two places (steps 5 and 6).
3. Get the debug SHA-1:
   `keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android`
   and copy the `SHA1:` line.
4. **Create credentials > OAuth client ID**, type **Android**. Package name `com.shaurya.shopfront`, SHA-1 from step 3.
   Make a second Android client, same package, with the **release** key's SHA-1:
   `21:25:2C:83:B3:2B:00:49:6F:6F:AF:58:4B:8B:E7:3F:9F:B3:A6:29` (the shop release key, see `docs/release.md`).
   One Android client per signing key; without the release one, sign-in fails in the release APK.
   The app is not on Play, so there is no Play App Signing key to add.
5. App: put the Web client ID in `android/local.properties` as `WEB_CLIENT_ID=<id>` (or build with `-PWEB_CLIENT_ID=<id>`). Rebuild.
   While it is empty the Sign in button says "Sign-in not configured yet".
6. Server: on the VM edit `/etc/shopfront/env`, set `GOOGLE_CLIENT_IDS=<same Web client ID>` (comma-separated if more than one), then `sudo systemctl restart shopfront`.
7. Sign in once as the admin email (`ADMIN_EMAIL`): that account becomes ADMIN/ACTIVE. Anyone else lands on "Shaurya needs to approve you" until approved.
