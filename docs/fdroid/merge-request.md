Title: New app: OpenBanners

Source branch: Gamer1120/fdroiddata:org.openbanners.app → fdroid/fdroiddata:master

---

OpenBanners is an app to find, plan and walk Ingress mission banners from Bannergress: banners near you or by
place, banner pages with missions and a route map, search, a map with To do / Done colours, and your Bannergress
lists (optional sign-in). It's the Android app of [openbanners.org](https://openbanners.org), from the author of
[OpenBanners Overlay](https://f-droid.org/packages/org.openbanners.overlay/), which is already on F-Droid.

* Source: https://github.com/Gamer1120/OpenBanners-App
* License: MIT
* Fastlane metadata (description, screenshots, changelogs) is in the repo under `fastlane/metadata/android/en-US`.

**Reproducible build:** The recipe uses `Binaries:` + `AllowedAPKSigningKeys:` (the same key as OpenBanners
Overlay). The upstream release APK is built by GitHub Actions with OpenJDK 21. I checked locally with `fdroid build`
in `registry.gitlab.com/fdroid/docker-executable-fdroidserver:master`: `fdroid lint` is clean, the scanner passes,
and the built APK matches the release APK ("compared built binary to supplied reference binary successfully"). The dependency-info block is
disabled for APKs.

**Native code:** Banner Together live rooms use WebRTC data channels through `io.getstream:stream-webrtc-android`
(Maven Central, BSD-3-Clause, Google's libwebrtc built by Stream).

**Anti-features:**
* `NonFreeNet`: the app loads banners from the Bannergress API; notes, passphrases and Banner Together live rooms use
  services on openbanners.org, whose server code is public but not under a free license (CC BY-NC); the optional
  satellite map uses Esri tiles; live rooms use Google and Cloudflare STUN servers.
* `NonFreeDep`: the app is meant for Ingress (proprietary) and opens missions in it.

### Required
* [x] The app complies with the [inclusion criteria](https://f-droid.org/docs/Inclusion_Policy)
* [x] The original app author has been notified (and does not oppose the inclusion): I'm the author.
* [x] All related [fdroiddata](https://gitlab.com/fdroid/fdroiddata/issues) and [RFP issues](https://gitlab.com/fdroid/rfp/issues) have been referenced in this merge request: none
* [x] Builds with `fdroid build` and all pipelines pass

### Strongly recommended
* [x] The upstream app source code repo contains the app metadata _(summary/description/images/changelog/etc)_ in a [Fastlane](https://gitlab.com/snippets/1895688) or [Triple-T](https://gitlab.com/snippets/1901490) folder structure
* [x] Releases are tagged

### Suggested
* [ ] External repos are added as git submodules instead of srclibs: n/a
* [x] Enable [Reproducible Builds](https://f-droid.org/docs/Reproducible_Builds)
* [ ] Multiple apks for native code: not yet (one universal APK, as on GitHub)
