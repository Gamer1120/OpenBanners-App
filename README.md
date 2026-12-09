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
The release build is signed with a local test key from `~/.config/openbanners-app-test-signing/keystore.properties`
(not in the repo, not the Overlay's Play key). Without that file the release APK is unsigned.

Screenshots: `tools/emu.sh` (headless emulator helpers).
