# AGENTS.md

Notes for AI agents working on this repo.

## Always release after every change
Michael's standing rule (2026-12-28): every change that lands on `main` gets released right away. Follow
[RELEASING.md](RELEASING.md): raise `versionCode`, write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
(English, at most 500 characters), commit, `git tag vN && git push origin main vN`, then wait for the **Release**
workflow and check that the GitHub release has `OpenBanners-App-vN.apk` / `.aab`. Finishing a change means releasing it.
Mind Play's one-change-in-review limit (see RELEASING.md, "Speed notes").

## Speed
- The Gradle release build takes ~5.5 min locally (`tools/build.sh`, never plain `./gradlew`) and the Release CI
  ~4 min. Start them early and in the background, and do other work (changelog, docs) while they run.
- More speed notes: RELEASING.md, "Speed notes".
