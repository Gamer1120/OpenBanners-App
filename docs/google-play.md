# Publishing OpenBanners on Google Play

Application id: `org.openbanners.app`. The release flow, scripts and signing are the same as OpenBanners Overlay
(github.com/Gamer1120/OpenBanners-overlay, `docs/google-play.md`); this page lists what is the same and what differs.

## Build

- Raise `versionCode` in `app/build.gradle.kts` (the version shown is the same number), add
  `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` (at most 500 characters), commit, and push a tag
  `vN` with N = versionCode.
- The Release workflow builds the signed APK + AAB with the OpenBanners key and publishes a GitHub release with
  `OpenBanners-App-vN.apk` (sideloading) and `OpenBanners-App-vN.aab` (Play).
- Target SDK 36 (Android 16), as Play requires since 31 August 2026.

## Release flow: tag → testing, night → production

1. **Tag push → testing.** After the GitHub release, the "Google Play" job uploads that same AAB to the track in the
   repo variable `PLAY_TRACK`:
   - **`alpha` (closed testing), the default.** A new app from a personal developer account needs a closed test with
     at least 12 opted-in testers for 14 days in a row before Play allows open testing or production.
   - **`beta` (open testing).** Overlay's normal flow. Switch once production access is granted:
     `gh variable set PLAY_TRACK --body beta -R Gamer1120/OpenBanners-App`.
   The very first AAB has to be uploaded by hand in Play Console; the API only adds later versions.
2. **Night → production.** "Promote to production" (`.github/workflows/promote.yml`, `scripts/play_promote.py`)
   moves the newest version published on **beta** to production with the bundle that is already on Play: no rebuild.
   While releases go to alpha there is nothing on beta, so it does nothing. Without the `PLAY_SERVICE_ACCOUNT_JSON`
   secret, scheduled runs exit quietly.

Everything else works as in Overlay's `docs/google-play.md`:
- the nightly window (00:00–05:59 Europe/Amsterdam) and the cutoff;
- the switches: hold (`hold-vN` tag), pause (`PLAY_PROMOTION_PAUSED`), dry run, promote now;
- release notes built from the changelogs since production, at most 500 characters;
- `ERROR_IF_IN_REVIEW`, so nothing that is in review is cancelled by accident;
- manual uploads to another track or as a draft.

Repeat the commands there with `-R Gamer1120/OpenBanners-App`. Tests for the promotion logic:
`python3 -m unittest discover -s scripts -p 'test_*.py'` (the workflow runs them before every promotion).

## Secrets and variables (GitHub → Settings → Secrets and variables → Actions)

| Name | Kind | Value |
|---|---|---|
| `SIGNING_KEYSTORE_BASE64` | secret | `base64 -w0 <the OpenBanners .jks>` (from `~/.config/openbanners-signing/`, the same key as Overlay) |
| `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` | secrets | from `~/.config/openbanners-signing/keystore.properties` |
| `PLAY_SERVICE_ACCOUNT_JSON` | secret | the Play service account key (`~/.config/openbanners-signing/play-service-account.json`) |
| `PLAY_TRACK` | variable | unset or `alpha` until production access, then `beta` |
| `PLAY_PROMOTION_PAUSED` | variable | `true` to stop the nightly promotion |

The same service account as Overlay can be used. In Play Console → Users and permissions, give it access to this app:
"Release to testing tracks", "Release to production" and, for `scripts/play_listing.py`, "Edit store listing,
pricing & distribution".

## App signing and App Links

Play signs what it delivers with a key it generates for this app (Overlay's Play key is a different one). GitHub
(and later F-Droid) APKs are signed with the OpenBanners key,
SHA-256 `35:ED:71:71:43:9E:A0:0B:47:E5:56:00:5D:C6:DA:FC:EF:71:FD:F5:38:43:BC:F1:EA:5A:33:19:CF:2F:7D:58`.
So Play installs and GitHub installs can't update each other. Switching means uninstalling, which signs you out and
forgets local settings.

`https://openbanners.org/.well-known/assetlinks.json` must list, for `org.openbanners.app`:
- the OpenBanners key above;
- the Play app signing key (Play Console → Protected by Play → App signing), SHA-256
  `E5:A3:DA:E5:7F:8D:71:D8:C3:00:BA:78:34:FD:10:C2:88:F3:B9:62:E0:79:99:0B:40:4A:79:8A:DD:F2:F9:EF`
  (generated at the first upload, 2026-12-13);
- the test key `42:ED:88:…:CA:27`, already there, which can stay for local test builds.

Without the right fingerprint the sign-in redirect (`https://openbanners.org/app/signin`) opens the browser instead of
the app. Deploy the website before testers install.

## Store listing

- Texts: `fastlane/metadata/android/en-US/{title,short_description,full_description}.txt` (limits 30 / 80 / 4000).
  Upload with `python3 scripts/play_listing.py --check`, then `--dry-run`, then without a flag (as in Overlay).
  Only en-US exists today.
- Graphics: `fastlane/metadata/android/en-US/images/`: `icon.png` 512×512, `featureGraphic.png` 1024×500, six phone
  screenshots 1080×2400 (signed out, release build, demo status bar). Upload with
  `python3 scripts/play_images.py --dry-run`, then without a flag; each graphic type in the repo replaces that type
  on Play.
- **App name:** OpenBanners. **Category:** Maps & Navigation (alternative: Tools).
- **Privacy policy:** https://openbanners.org/privacy (the app shows the same page under You → Privacy).

## App content forms

- **Ads:** No ads.
- **App access:** browsing, search, maps and banner pages work without an account. To do / Done lists, notes, plans
  and settings sync need a Bannergress account (sign in with Google through Bannergress). If review asks for
  credentials, give a test Bannergress account; never your own.
- **Target audience:** 13+ (or 18+); not designed for children.
- **Content rating:** "Utility, productivity, communication, or other"; No to violence, sexuality, language,
  controlled substances, gambling. Users can't chat: Banner Together compares lists and has no messages. Shares
  location with other users: No.
- **Government / financial / health / news app:** No.

### Data safety (check before submitting)

- Collects or shares user data: **Yes**, only when signed in. Encrypted in transit: **Yes** (HTTPS only).
- Account creation: **OAuth** (Bannergress sign-in). Deletion: https://openbanners.org/privacy, plus Settings →
  "Remove my synced settings" and the Overlay backup Delete button in the app.
- Data types:
  - **App activity → Other user-generated content:** notes, Mission Day plans, passphrase answers, synced settings.
    Collected **Yes**, shared **No**, not ephemeral, optional, for app functionality only.
  - **Personal info → User IDs:** the Bannergress agent name, needed for the account features. Same answers.
  - **Location → Approximate location and Precise location:** "Closest first" (Home, Search, lists) sends the
    phone's coordinates to the Bannergress API to sort banners by distance. Play counts anything that leaves the
    device as collected, even when it goes straight to another service. Collected **Yes**; shared **No** (the user
    asked for banners near them, from the service the app is a front-end for); processed ephemerally **No** (we can't
    vouch for Bannergress's logs); **optional** (everything works without location); purpose **App functionality**.
- Not collected: no device IDs, no crash logs, no analytics, no ads. To do / Done / Hide go to the user's own
  Bannergress account at their request; Banner Together lists travel end-to-end encrypted between the people in
  the room.
- No data is shared with third parties for any other purpose.

### Permissions

- Location: foreground only (`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`), so no background location
  declaration is needed. No foreground service, no `AD_ID` permission (Advertising ID: No).
