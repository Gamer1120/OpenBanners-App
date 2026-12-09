# Shared rules for OpenBanners app feature workers

You are porting ONE website feature into the native OpenBanners Android app (Kotlin + Jetpack Compose, Material 3, package org.openbanners.app).
Michael likes the app because it feels native: build real Compose screens, never a WebView.

## Where things are
- Your worktree: given in your task (a git worktree of /mnt/ssd/michael/openbanners-app on its own branch). Work and commit ONLY there.
- Website source (read only, reference for behaviour and API calls): /mnt/ssd/michael/tmp/ob-app-ref (src/, server/). Do not modify it.
- App code: app/src/main/java/org/openbanners/app/. Read first: OpenBannersApp.kt (AppContainer: http, auth, bannergress, openBanners, repo, settings), data/BannergressApi.kt (BannergressApi + OpenBannersApi; use OpenBannersApi.call(path, method, body, authenticate) for /_openbanners/passphrases/v1 endpoints), data/Models.kt, ui/AppRoot.kt (AppNav, NavHost routes), ui/detail/BannerDetailScreen.kt (style reference), ui/map/OsmMap.kt (osmdroid map composable + labelMarker), ui/components/*.
- Translations: every UI text goes through org.openbanners.app.i18n.t("English text", "name" to value) / tn(one, other, count). Use the website's EXACT English wording when the website shows the same text (keys are in app/src/main/assets/i18n/keys.json; the website's locale files are bundled, so those texts are already translated). For texts the website doesn't have, write clear English; list them in your final report (they get translated centrally later). Never call t() at file level.

## Build (shared laptop, little RAM: builds MUST be serialised)
- JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
- Always: `flock /tmp/obapp-gradle.lock ./gradlew --no-daemon -Dorg.gradle.jvmargs=-Xmx1280m -Pkotlin.compiler.execution.strategy=in-process --max-workers=2 <tasks> > /tmp/obapp-<yourname>-build.log 2>&1`
  Run it in the background (e.g. systemd-run --user --unit=obapp-<yourname>-<n> bash -c '...') and poll the log; tool calls time out after ~10 s in the foreground.
- Tasks: :app:testDebugUnitTest (JVM tests in app/src/test, JUnit4, MockWebServer available) and :app:assembleRelease (or :app:compileReleaseKotlin for a quick check).
- Never touch ~/.config/openbanners-app-test-signing/ or the signing config. Don't change applicationId, versionCode/Name, or the manifest's autoVerify filters (you may ADD an intent-filter <data android:path.../> line for your feature's openbanners.org path if the website has a URL for it, inside the existing autoVerify filter).
- Emulator (optional, for a crash check of your screens): only while holding `flock /tmp/obapp-emu.lock`; helpers in tools/emu.sh (SDK /home/michael/.cache/machina-build-tools/android-sdk, AVD ob36, read-only). If it's not running, start it with tools/emu.sh start. Install with adb install -r, check `adb logcat -d | grep -E 'FATAL|AndroidRuntime'`. Release the lock when done (keep the emulator running). Never wipe/modify the AVD.

## Hard limits
- Do not push, publish, or send anything off the machine except normal read API calls (api.bannergress.com, openbanners.org read endpoints).
- Do NOT perform writes against real services: no plan creation, no edits, no posts to openbanners.org or Bannergress, no signing in. Verify write paths by matching the website's request code exactly and with unit tests against MockWebServer. Say clearly in the report which paths are untested live.
- Don't edit files outside your feature unless needed for wiring: keep wiring small (a route + entry point in ui/AppRoot.kt, an entry on ui/profile/ProfileScreen.kt or the banner page) and put everything else in your own new files/packages, so it merges cleanly with parallel work.
- Rate: Bannergress requests go through BannergressApi (rate limited). Never crawl.
- Commit in small working milestones on your branch (git -c user.name="OpenBanners app" -c user.email="app@openbanners.org" commit ...). The branch must compile and its unit tests must pass at the end.

## Report (final answer, concise)
Branch name and last commit; what you implemented (screens, routes, deep links); which website behaviours are matched vs simplified/left out and why; unit tests added; what's untested live; any new app-only English strings (list them exactly); files touched outside your package.
