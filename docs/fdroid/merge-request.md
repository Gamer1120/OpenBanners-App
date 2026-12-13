<!--TEMPLATE FOR NEW APP INCLUSION! For updates or other types of MRs replace the text below-->

## Abstract for new app inclusion

### Please introduce the functions and usage of your app in summary, and also attach some screenshots.

OpenBanners is an app to find, plan and walk Ingress mission banners from Bannergress: banners near you or by
place, banner pages with missions and a route map, search, a map with To do / Done colours, and your Bannergress
lists (optional sign-in). It's the Android app of [openbanners.org](https://openbanners.org), from the author of
[OpenBanners Overlay](https://f-droid.org/packages/org.openbanners.overlay/), which is already on F-Droid.

* Source: https://github.com/Gamer1120/OpenBanners-App
* License: MIT
* Fastlane metadata (description, screenshots, changelogs) is in the repo under `fastlane/metadata/android/en-US`.

<img src="https://raw.githubusercontent.com/Gamer1120/OpenBanners-App/main/fastlane/metadata/android/en-US/images/phoneScreenshots/1_home.png" width="200" alt="Home"> <img src="https://raw.githubusercontent.com/Gamer1120/OpenBanners-App/main/fastlane/metadata/android/en-US/images/phoneScreenshots/2_banner.png" width="200" alt="Banner page"> <img src="https://raw.githubusercontent.com/Gamer1120/OpenBanners-App/main/fastlane/metadata/android/en-US/images/phoneScreenshots/4_route.png" width="200" alt="Route map"> <img src="https://raw.githubusercontent.com/Gamer1120/OpenBanners-App/main/fastlane/metadata/android/en-US/images/phoneScreenshots/6_map.png" width="200" alt="Banner map">

### Please elaborate why you wrote this app. Please highlight the unique functions it provides over other similar apps in F-Droid.

I run [openbanners.org](https://openbanners.org), an alternative open-source front-end for Bannergress (the community
database of Ingress mission banners), and wanted the same thing as a proper native Android app that works offline with
the banners you've seen. It's the companion to OpenBanners Overlay: you find and plan a banner here and start it in the
Overlay with one tap.

Things it does that the website alone can't do as well on a phone, and that I haven't seen in other apps:
* **Mission Day planner**: put missions from one or more banners in your own order and share the plan
* **Banner Rerouter**: make a new route out of the portals of existing banners
* **Banner Together**: compare To do / Done / Hidden lists with friends in a live room (end-to-end encrypted)
* **To do / Done map**: all banners on a map coloured by your Bannergress lists; tap one to see its route
* Passphrases for passphrase waypoints, private notes, light/dark theme, 16 languages

The only other Ingress-related apps on F-Droid I found are OpenBanners Overlay (mine, an overlay for walking a banner
while playing) and IITC-CE Mobile (the Intel map with plugins). Neither is for finding and planning Bannergress banners.

**Reproducible build:** The recipe uses `Binaries:` + `AllowedAPKSigningKeys:` (the same key as OpenBanners
Overlay). The upstream release APK is built by GitHub Actions with OpenJDK 21. I checked v6 locally with `fdroid build`
in `registry.gitlab.com/fdroid/docker-executable-fdroidserver:master`: `fdroid lint` is clean, the scanner passes,
and the built APK matches the release APK ("compared built binary to supplied reference binary successfully"). The
dependency-info block is disabled for APKs.

**Native code:** Banner Together live rooms use WebRTC data channels through `io.getstream:stream-webrtc-android`
(Maven Central, BSD-3-Clause, Google's libwebrtc built by Stream). The only other native library is AndroidX's small
`libandroidx.graphics.path.so`.

**Anti-features:**
* `NonFreeNet`: the app loads banners from the Bannergress API; notes, passphrases and Banner Together live rooms use
  services on openbanners.org, whose server code is public but not under a free license (CC BY-NC); the optional
  satellite map uses Esri tiles; live rooms use Google and Cloudflare STUN servers.
* `NonFreeDep`: the app is meant for Ingress (proprietary) and opens missions in it.

## Checklist

### Policy

* [x] The app complies with the [inclusion policy](https://f-droid.org/docs/Inclusion_Policy). _Pay special attention to Quality point 6._ _The app is younger than 3 months, but I maintain OpenBanners Overlay on F-Droid (see the discussion above)._
* [x] The original app author has been notified (and does not oppose the inclusion). If you are not the author, please paste the link of the reply from the author. _I'm the author._
* [x] The upstream app source code repo contains the app metadata in a [Fastlane](https://gitlab.com/snippets/1895688) or [Triple-T](https://gitlab.com/snippets/1901490) folder structure. The summary and description must be included and images, icon, and changelog should also be provided for better user experience. The `en-US` locale must be included.

### Docs

* [x] Please read [the guide](https://gitlab.com/fdroid/fdroiddata/-/blob/master/CONTRIBUTING.md) first if this is your first contribution.
* [x] Please make sure your metadata follows the best practice in [our templates](https://gitlab.com/fdroid/fdroiddata/tree/master/templates).
* [x] Please read the [Build Metadata Reference](https://f-droid.org/docs/Build_Metadata_Reference/) and make sure your metadata is valid.
* [x] Please read the [Quick Start Guide](https://f-droid.org/en/docs/Submitting_to_F-Droid_Quick_Start_Guide/).

### Merge Request Setup

* [x] The title of this merge request should follow "New app: app name" format.
* [x] Please make sure your fdroiddata fork is public and your branch is not protected. See <https://docs.gitlab.com/user/project/repository/branches/protected/>.
* [x] Please read [our Git guide](https://gitlab.com/fdroid/wiki/-/wikis/Tips-for-fdroiddata-contributors/Git-Usage) if you don't know how to rebase your branch. Don't rebase your branch if there is no conflict.
* [x] All related [fdroiddata](https://gitlab.com/fdroid/fdroiddata/issues) and [RFP issues](https://gitlab.com/fdroid/rfp/issues) have been referenced in this merge request. _There are none._
* [x] Please only submit one app in one MR.

### Metadata

* [x] Metadata must be put in `metadata/<applicationId>.yml`.
* [x] Metadata must be a valid YAML file.
* [x] Metadata must use LF as line ending.
* [x] Don't add summary/description/changelog/images or anything that should be provided in upstream repo. Please check the Changes tab to make sure there is no other unrelated files added in the MR.
* [x] Releases are tagged and auto update is enabled unless there is a special reason.
* [x] There is an issue tracker and contact info of the author so that we can report bugs and contact the author.
* [x] An AuthorName must be added. It doesn't need to be the real name.
* [ ] External repos are added as git submodules instead of srclibs. You can update git submodules without opening an MR in this repo and the submodule is covered by our scanner. _Not applicable: no external repos, submodules or srclibs._
* [x] Enable [Reproducible Builds](https://f-droid.org/docs/Reproducible_Builds). We'll use your signature for improved security/reliability, also allowing users to switch between different channels. Do note that if you don't enable reproducible build then the apk will be signed with our key so you can't enable it later. If you can't enable this, please add the reasons here.
* [ ] Setup abi split if the APK is large and the splitted ones can be much smaller. _Not yet: it's one universal APK (23 MB), the same as the GitHub release. Almost all of the native part is libwebrtc; the CI report shows per-ABI sizes of 7.1-8.5 MB. If you'd like the split, I can add it upstream (with per-ABI versionCodes and per-ABI release APKs so the build stays reproducible)._
* [x] Only the latest versions should be kept in the metadata before it's merged. If you update the metadata, please replace the old versions with the new ones.
* [x] Don't add any disabled versions in the metadata.
* [x] The `commit` field should be the full hash. Please don't use tag or branch in commit.

### Pipeline

* [x] All pipelines should pass.
* [x] All warnings and errors in the Reports tab should be fixed or explained. _Only info/minor items: the permissions (location for "banners near you" and the map, internet for the Bannergress API and openbanners.org), the ABI sizes (see the ABI split note above), the R8 marker, the signing key and the reproducible-build APK._
* [x] F-Droid CI runners are under GitLab's FOSS program, so there's no need for you to pay for any CI time. If Gitlab starts asking for phone numbers or credit cards don't submit anything, just leave a note in the MR so we know we need to trigger the CI.

---------------------

/label ~"New App"
