# OpenBanners for Android (native, test build)

Native Kotlin + Jetpack Compose (Material 3) app for openbanners.org. Separate from the OpenBanners Overlay app
(`org.openbanners.overlay`); this one is `org.openbanners.app`.

- Data: Bannergress public API (`api.bannergress.com`, spaced requests: ≤3 at a time, ≥150 ms apart, one retry on 502/503/504)
  and the OpenBanners passphrase/notes service (`openbanners.org/_openbanners/passphrases/v1`), same as the website.
- Sign-in: Bannergress Keycloak client `openbanners`, OIDC + PKCE in a Custom Tab, redirect `https://openbanners.org/app/signin`.
- Cache: Room (`openbanners-cache.db`) for banners and result pages, Coil disk cache for pictures, osmdroid tile cache.
- Map: osmdroid with OpenStreetMap tiles (no API key).

See FEATURES.md for the website → app checklist.

## Build
```
JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64 ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1536m --max-workers=2 :app:testDebugUnitTest :app:assembleRelease
```
Signing (keys are never in the repo):
- Release key: the OpenBanners key, the same one OpenBanners Overlay uses, from
  `~/.config/openbanners-signing/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) or the
  `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` environment variables (CI).
  Its SHA-256 must be in openbanners.org's `/.well-known/assetlinks.json`, or App Links (including the sign-in
  redirect) won't open the app.
- Otherwise the local test key from `~/.config/openbanners-app-test-signing/keystore.properties`; without either the
  release APK is unsigned.
- `:app:assembleStaging` builds the release variant (R8, shrunk) signed with the debug key as
  `org.openbanners.app.staging`, installable next to the debug app to try the shrunk build.

Releases: push a tag `vN` with `versionCode` N. See [RELEASING.md](RELEASING.md).

Store listing (Play / F-Droid, fastlane layout): `fastlane/metadata/android/en-US/` with title, descriptions, changelogs
per versionCode and phone screenshots.

Screenshots: `tools/emu.sh` (headless emulator helpers).

## License

MIT, see [LICENSE](LICENSE).
