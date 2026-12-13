# Releasing OpenBanners for Android

State on 2026-12-13: version 0.3 (versionCode 3). The app matches openbanners.org screen by screen (see
FEATURES.md, "Side-by-side check"). The release build (R8, shrunk) runs on the emulator as the `staging` variant. The
store listing is in `fastlane/metadata/android/en-US/`. What is left needs your accounts or your decisions.

## 1. Release key (decision: who keeps it)
Recommended: **Play App Signing**. Google keeps the app signing key and you keep only an upload key, which can be
reset if you lose it. GitHub/F-Droid APKs are then signed with a different key (see 4 and 5).

Make the upload key once, outside the repo:
```
keytool -genkeypair -v -keystore ~/.config/openbanners-app-release-signing/upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
```
and `~/.config/openbanners-app-release-signing/keystore.properties`:
```
storeFile=C:/Users/<you>/.config/openbanners-app-release-signing/upload.jks
storePassword=…
keyAlias=upload
keyPassword=…
```
Then `./gradlew :app:bundleRelease` gives `app/build/outputs/bundle/release/app-release.aab` for Play, and
`:app:assembleRelease` gives a signed APK. Back the keystore and passwords up somewhere other than this laptop.

## 2. App Links: add the release fingerprints to openbanners.org (needed, or sign-in breaks)
The sign-in redirect (`https://openbanners.org/app/signin`) and every openbanners.org link only open the app when
`public/.well-known/assetlinks.json` (website repo) lists the SHA-256 of the key that signed the installed app. It now
lists only the old test key (42:ED:88:…:CA:27). Add:
- the **app signing key** SHA-256 from Play Console → Test and release → App integrity (with Play App Signing), and
- the SHA-256 of the key you sign GitHub APKs with, and later F-Droid's, if those differ.

`keytool -list -v -keystore upload.jks` shows a key's SHA-256. Deploy the website before the app reaches users.

## 3. Google Play
- Create the app `org.openbanners.app` (needs a developer account; an organization account avoids the personal-account
  rule of a 12-tester closed test for 14 days before production).
- Listing: copy from `fastlane/metadata/android/en-US/` (title, short and full description, six phone screenshots,
  `images/icon.png` 512×512 and `images/featureGraphic.png` 1024×500, both drawn from the launcher icon).
- Privacy policy URL: https://openbanners.org/privacy (the app shows the same page under You → Privacy).
- Data safety (draft answers, check them): no data shared with third parties; data collected only when signed in
  and only for app functionality: user IDs (Bannergress account ID), user content (notes, plans, passphrase answers,
  synced settings), sent encrypted in transit, deletable on request (GitHub issue) or in Settings. Approximate and
  precise location are used on the device only (banners near you, map), not sent to OpenBanners. No ads, no analytics.
- Content rating questionnaire: no violence, no user-to-user chat (Banner Together compares lists, it has no messages).
- Start with **closed testing** (the beta in the plan), then production.

## 4. GitHub releases
`:app:assembleRelease` signed with your key → attach `app-release.apk` to a GitHub release with the changelog from
`fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`. The website's Overlay download dialog already links to
GitHub releases the same way.

## 5. F-Droid
The fastlane metadata is in the layout F-Droid reads. F-Droid builds from source and signs with its own key (add its
SHA-256 to assetlinks.json too). Watch out: `io.getstream:stream-webrtc-android` (Banner Together live rooms) ships prebuilt
native WebRTC libraries, which F-Droid may not accept. If they object, a flavor without live rooms (snapshot invite
links still work) is the way out.

## 6. Tell website visitors
`tools/website-android-app-notice.patch` is a commit for the website repo (apply with `git am`; tests included and passing, not pushed anywhere): a dismissible "OpenBanners for Android, Get the app"
card on the home page for Android browsers (not WebViews), linking to the Play Store. It is off: set
`ANDROID_APP_LIVE = true` in `src/components/AndroidAppNotice.jsx` once the Play listing is public. People with the
app installed don't see the site for openbanners.org links anyway (App Links).

## Not tested live (on purpose)
Anything that writes to a real account: To do/Done/Hide, notes, passphrase votes and suggestions, planner edits,
settings sync, Overlay backup, translation suggestions, Banner Together with other people. Do these once with a
test account (or your own, knowingly) before the closed test. They use the website's request code and are covered
by unit tests against a mock server.
