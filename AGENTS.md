# AGENTS.md

Notes for AI agents working on this repo.

## Always release after every change
Michael's standing rule (2026-12-28): every change that lands on `main` gets released right away. Follow
[RELEASING.md](RELEASING.md): raise `versionCode`, write `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`
(English, at most 500 characters), commit, `git tag vN && git push origin main vN`, then wait for the **Release**
workflow and check that the GitHub release has `OpenBanners-App-vN.apk` / `.aab`. Finishing a change means releasing it.
Mind Play's one-change-in-review limit (see RELEASING.md, "Speed notes").

## Navigation contract
`docs/navigation-contract.json` is byte-identical to the website's (Gamer1120/OpenBanners, same path): per page type
the required links and, per state, the ways out, plus shared labels (tab order, crumb start, key texts).
`NavigationContractTest` (Robolectric + Compose, faked network via `AppContainer.fakeNetwork`) renders every page in
every state and looks for testTag `nav:<key>`. Adding a page, link or error state: change the JSON in both repos in the
same go (copy it byte for byte) and keep both contract tests green.

## Speed
- The Gradle release build takes ~5.5 min locally (`tools/build.sh`, never plain `./gradlew`) and the Release CI
  ~4 min. Start them early and in the background, and do other work (changelog, docs) while they run.
- More speed notes: RELEASING.md, "Speed notes".
