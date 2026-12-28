# F-Droid

`org.openbanners.app.yml` is the recipe for [fdroiddata](https://gitlab.com/fdroid/fdroiddata)
(`metadata/org.openbanners.app.yml` there). It follows OpenBanners Overlay's recipe, which F-Droid accepted.

## Reproducible builds

F-Droid builds the tagged commit itself, checks that its unsigned APK is byte-identical to the APK on the GitHub
release (`Binaries:`), and then publishes **our** signed APK (cert sha256 in `AllowedAPKSigningKeys`, the same
OpenBanners key as Overlay). So F-Droid and GitHub installs can update each other. Google Play installs can't: Play
signs with its own key (see `docs/google-play.md`).

What keeps the build reproducible:
- `dependenciesInfo { includeInApk = false }` in `app/build.gradle.kts`: the APK has no Google dependency-info
  signing block (F-Droid's scanner rejects it). The AAB keeps it for Play's SDK Index.
- The Release workflow uses JDK 21, the same major version as the F-Droid buildserver (Debian trixie, OpenJDK 21).
  Do not change one without the other.
- AGP and build-tools are pinned in Gradle; the APK embeds the git commit
  (`META-INF/version-control-info.textproto`), so only release from a clean tagged commit.

Verified for versionCode 3, 4, 5, 6 (2026-12-13), 32 and 33 (2026-12-26), 34 (2026-12-28), fdroidserver Docker image: `fdroid lint` clean, scanner passes (also with
Stream's WebRTC library), and `fdroid build` reports "compared built binary to supplied reference binary
successfully" with the allowed signer.

## License

The app is MIT since commit bcbc811, so v4 is the first tag F-Droid can take (v1-v3 were CC BY-NC 4.0).

## Updates

`UpdateCheckMode: Tags ^v[0-9]+$` + `AutoUpdateMode: Version`: F-Droid's bot adds a new build when a tag `vN` is
pushed, as long as `versionCode` = N and the GitHub release APK is named `OpenBanners-App-vN.apk`. The bot only adds
the newest tag per check, so tags pushed in quick succession are skipped; one build-and-publish round takes a few
days.

Status checks:
- Published versions: `curl -sS https://f-droid.org/api/v1/packages/org.openbanners.app`
- Build log for version N: `curl -sS https://f-droid.org/repo/org.openbanners.app_N.log.gz | gunzip | tail`
  ("compared built binary to supplied reference binary successfully" = built, waiting for publication).

## Testing locally

In a folder with `metadata/org.openbanners.app.yml`, a `config.yml` (`repo_url: https://example.invalid/repo`) and
fdroiddata's `config/` folder (sparse clone of fdroiddata, `git sparse-checkout set config`), committed to a git
repo (fdroidserver takes `SOURCE_DATE_EPOCH` from its history). Pass git's `safe.directory` when running as your
own user (`-e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' -e HOME=/tmp`):

    docker run --rm -u $(id -u):$(id -g) -e HOME=/tmp -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' -v $PWD:/repo registry.gitlab.com/fdroid/docker-executable-fdroidserver:master lint org.openbanners.app
    docker run --rm -u $(id -u):$(id -g) -e HOME=/tmp -e GIT_CONFIG_COUNT=1 -e GIT_CONFIG_KEY_0=safe.directory -e GIT_CONFIG_VALUE_0='*' -v $PWD:/repo registry.gitlab.com/fdroid/docker-executable-fdroidserver:master build -v -l org.openbanners.app

## Merge request: reopened

Merge request: https://gitlab.com/fdroid/fdroiddata/-/merge_requests/62115 (fork branch
`Gamer1120/fdroiddata:org.openbanners.app`). Submitted 2026-12-13 with v5 and closed the same day for the 6-month rule
(new apps must have been maintained for more than 6 months). Reopened the same day: the reviewer waived the rule
because the author already maintains OpenBanners Overlay on F-Droid. Updated to v6 (full commit hash, as fdroiddata
requires) with the "App inclusion" template filled in. fdroiddata's CI runs `fdroid rewritemeta`: run it on the
recipe before copying it over (it rewraps long lines). The trailing space after `Binaries:` with the URL on the next
line is rewritemeta's own output for a long URL: keep it, or the rewritemeta CI job fails.

2026-12-26: a volunteer tester (zengtao227) reviewed v6 on the MR. Fixed in v32 and the MR updated to v32: location
buttons explain a permanently refused permission and open the app settings; NonFreeNet names Google's image server
(lh3.googleusercontent.com); the privacy page explains the position sent to Bannergress (now rounded to ~100 m).
The retest of v32 found that the map area (minLatitude/…/maxLongitude) still showed the exact position after "Near me":
v33 rounds it outwards to ~100 m from the rounded centre (`BannerQuery.roundBounds`) and the MR was updated to v33.
2026-12-28: a second tester (fearmikey) tested the signed-in features of v33 against a stand-in server and found four
ways to lose or misstate user data (note overwritten after a failed load, reroutes wiped on return or re-import,
stale To do / Done, offline plan ticks lost quietly), plus a note draft lost on tab switch and a sign-out on 429.
All fixed in v34 (PR #30); the MR is at v34 (reply note 4585817244).
Local check folder: `/mnt/ssd/michael/fdroid-openbanners-v34/test` (copy it without `build/`, `tmp/`, `unsigned/`, `repo/`, `logs/`, change the build
entry, `git commit`, then rewritemeta, lint, build). The fdroiddata fork clone is
`/mnt/ssd/michael/fdroid-openbanners-v6/fdroiddata`. The fork branch is pushed with the GitLab token in
`~/.config/gitlab-pat` (no credential helper is set up).

## Submitting

1. Release the tag (the workflow publishes the signed APK) and point the recipe at it.
2. Test locally as above.
3. Fork fdroiddata on GitLab, copy the recipe to `metadata/`, open a merge request with the "App inclusion" template
   (text: `merge-request.md`).
