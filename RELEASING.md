# Releasing OpenBanners for Android

Releases work like OpenBanners Overlay: the same OpenBanners signing key, the same GitHub workflows and Play scripts.
The details for Google Play are in [docs/google-play.md](docs/google-play.md).

State on 2026-12-28: v35 released; F-Droid: merge request open with v34 (6-month rule waived, tester reviews fixed in v32, v33 and v34). The app matches openbanners.org screen by screen (see
FEATURES.md, "Side-by-side check"). The store listing and screenshots are in `fastlane/metadata/android/en-US/`.

## Every release

1. Raise `versionCode` in `app/build.gradle.kts`. The version shown in the app is the same number ("OpenBanners v3").
2. Write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (at most 500 characters: it becomes the
   Play release notes).
3. Commit, then `git tag vN && git push origin main vN`.
4. The **Release** workflow builds the signed APK + AAB, publishes the GitHub release
   (`OpenBanners-App-vN.apk` / `.aab`) and uploads the AAB to Play's testing track.
5. The **Promote to production** workflow moves the newest tested version to production the next night, once the app
   has production access and releases go to open testing (see docs/google-play.md).

Every push to `main` and every pull request runs **App PR CI**: an unsigned release build plus the unit tests.

## One-time setup (needs your accounts)

1. **GitHub secrets** (Settings → Secrets and variables → Actions), from `~/.config/openbanners-signing/` on the
   machine that has the Overlay setup:
   - `SIGNING_KEYSTORE_BASE64`: `base64 -w0 <keystore>.jks`;
   - `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`;
   - `PLAY_SERVICE_ACCOUNT_JSON`.

   Without the signing secrets the Release workflow fails. Without the Play secret it skips the Play upload and the
   nightly promotion stays quiet.
2. **Local release builds:** the same `~/.config/openbanners-signing/keystore.properties` as Overlay (`storeFile`,
   `storePassword`, `keyAlias`, `keyPassword`). Without it, release builds use the local test key, or stay unsigned.
3. **Play Console:**
   - Create the app `org.openbanners.app` (Maps & Navigation).
   - Fill in the store listing and the app content forms; the answers are in docs/google-play.md.
   - Give the Overlay service account access to this app.
   - Upload the first AAB by hand, from the v3 GitHub release, to **closed testing**.
   - Start the closed test: 12 testers for 14 days, then apply for production. After that, set the repo variable
     `PLAY_TRACK=beta`, as Overlay does.
4. **openbanners.org `assetlinks.json`:** add the OpenBanners key (`35:ED:71:…:7D:58`) and Play's app signing key
   for this app (Play Console → App integrity). On 2026-12-13 the live file lists only the test key `42:ED:88:…`.
   Deploy the way the website's AGENTS.md says: push to `main`, wait for the Docker image workflow, let Watchtower
   update the server, then check `https://openbanners.org/.well-known/assetlinks.json`. Do this before testers
   install, or the sign-in redirect won't open the app.
5. **Website notice:** `tools/website-android-app-notice.patch` adds an "OpenBanners for Android" card for Android
   browsers (apply with `git am` in the website repo; not pushed anywhere). It stays hidden until
   `ANDROID_APP_LIVE = true` in `src/components/AndroidAppNotice.jsx`. Turn it on once the Play listing is public.

## F-Droid

Submitted with v5 and closed for the 6-month rule, then reopened: on 2026-12-13 the reviewer waived the rule because
the author already maintains OpenBanners Overlay on F-Droid. The merge request now has v6 (see `docs/fdroid/README.md`).
See `docs/fdroid/` (recipe, local test, merge request text). v5 passed `fdroid build`
locally: scanner clean (including Stream's WebRTC library) and byte-identical to the GitHub APK. If F-Droid's
reviewers object to the prebuilt WebRTC library anyway, the way out is a flavor without live rooms; snapshot invite
links still work without them.

## Not tested live (on purpose)

Anything that writes to a real account:
- To do / Done / Hide, notes, passphrase confirmations ("Were these passphrases correct?", the author's Verify) and suggestions;
- planner edits, settings sync, the Overlay backup, translation suggestions;
- Banner Together with other people.

Try these once with a test account before the closed test. They use the website's request code, and unit tests
cover them against a mock server.

## Speed notes (2026-12-23)
- Always build with `tools/build.sh`; plain `./gradlew` picks up Java 25 and fails. Under `systemd-run` give its absolute path
  (`/mnt/ssd/michael/openbanners-app/tools/build.sh`): the unit starts in `$HOME`, so `tools/build.sh` fails at once and no log appears.
- Freshly booted emulator: dismiss "System UI isn't responding" before taking screenshots.
- Emulator next to a Gradle build: start it as its own foreground unit (`systemd-run --user --collect --unit=obapp-emu $SDK/emulator/emulator -avd ob36 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect -read-only -no-snapshot -memory 2048`); started with `tools/emu.sh start` inside a unit, it shut down during the build (2026-12-28).
- `tools/emu.sh tap_text` crashes on screens with nodes without a text attribute (the Reroute menu); a tolerant copy was used for the v34 checks.
- Play accepts only one change in review at a time: don't tag a new release within ~1 hour of the previous one, or first check that Play finished reviewing it. Never use `cancel_review` by accident.
