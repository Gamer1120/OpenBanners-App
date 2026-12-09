# Rerouter parity harness

Proves the app's Kotlin rerouter (`app/src/main/java/org/openbanners/app/rerouter/`) gives the same routes as the
website's JavaScript (`src/bannerRerouter/umm.js` + `routeGenerator.js`).

- `build.mjs [websiteSrc]` bundles the website's own rerouter files for node with esbuild (from
  ~/openbanners-src/node_modules), i18n replaced by an English stub. Default source: /mnt/ssd/michael/tmp/ob-app-ref/src.
- `make-fixtures.mjs` turns the saved Bannergress banners (`app/src/test/resources/rerouter/banners/`, fetched once
  from api.bannergress.com/bnrs/<id>) into UMM files with the same conversion as the app's BannerToUmm.kt;
  `make-dense.mjs` writes the website test's dense grid as a UMM file.
- `make-expected.mjs [scenario...]` runs the scenarios in `scenarios.json` (draft edits, `now`, seed offset) through
  the website code and writes `app/src/test/resources/rerouter/expected/` (import results and routes or errors).
- `make-math.mjs` writes V8 reference values for sin/cos/atan2/hypot/round/toFixed and Array.prototype.sort with
  non-transitive comparators.

`RerouterParityTest` (JUnit) runs the Kotlin port on the same inputs and requires identical portal order, summary
numbers (bit for bit), labels and error messages.

After a website change to the rerouter: `node build.mjs && node make-expected.mjs && node make-math.mjs`, then run
`:app:testDebugUnitTest --tests 'org.openbanners.app.rerouter.*'`.
Expected results are for node 24 (V8 13.6, TimSort); browsers with another sort may order ties in
tolerance-based comparators differently.
