// Runs the website's rerouter on the scenarios and writes the expected results for the app's JUnit parity tests.
// Usage: node tools/rerouter-parity/build.mjs && node tools/rerouter-parity/make-expected.mjs [scenarioName...]
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";

const here = path.dirname(fileURLToPath(import.meta.url));
const res = path.resolve(here, "../../app/src/test/resources/rerouter");
const m = await import(process.env.REROUTER_BUNDLE ?? "/tmp/rerouter-bundle.mjs");
const scenarios = JSON.parse(fs.readFileSync(path.join(here, "scenarios.json"), "utf8"));
const only = process.argv.slice(2);
const NOW = 1765300000000;

// The page's buildDraftFromImport + finalizeDraft (BannerRerouterPage.jsx), plus the scenario's edits.
function buildDraft(scenario) {
  const text = fs.readFileSync(path.join(res, "umm", scenario.umm), "utf8");
  const imported = m.parseUmmMissionSet(text, scenario.umm);
  const pool = imported.portalPool;
  const key = (i) => pool[i].portalKey;
  const draft = {
    id: "draft-1", createdAt: 1, updatedAt: 1,
    source: { ...imported.source, importedAt: 1 },
    metadata: { ...imported.metadata, ...(scenario.missionCount ? { missionCount: scenario.missionCount } : {}) },
    importedMissionSet: imported.importedMissionSet,
    portalPool: pool,
    importSummary: imported.importSummary,
    excludedPortalKeys: (scenario.excluded ?? []).map(key),
    requiredPortalKeys: (scenario.required ?? []).map(key),
    selectedStartPortalKey: scenario.start != null ? key(scenario.start) : imported.selectedStartPortalKey,
    selectedEndPortalKey: scenario.end != null ? key(scenario.end) : null,
    routeOptions: { ...m.normalizeRouteOptions(imported.routeOptions), ...(scenario.routeOptions ?? {}) },
    currentGeneratedRoute: null,
    routeHistory: Array.from({ length: scenario.historyLength ?? 0 }, (_, i) => ({ id: "h" + i })),
  };
  const requiredPortalKeys = [...new Set(draft.requiredPortalKeys)];
  const excludedPortalKeys = [...new Set(draft.excludedPortalKeys)].filter((k) => !requiredPortalKeys.includes(k));
  const active = pool.filter((p) => !excludedPortalKeys.includes(p.portalKey));
  const start = active.some((p) => p.portalKey === draft.selectedStartPortalKey) ? draft.selectedStartPortalKey : active[0]?.portalKey ?? null;
  const end = active.some((p) => p.portalKey === draft.selectedEndPortalKey && p.portalKey !== start) ? draft.selectedEndPortalKey : null;
  return { ...draft, excludedPortalKeys, requiredPortalKeys, selectedStartPortalKey: start, selectedEndPortalKey: end, routeOptions: m.normalizeRouteOptions(draft.routeOptions) };
}

const outDir = path.join(res, "expected");
fs.mkdirSync(outDir, { recursive: true });

// Import results for every UMM fixture.
for (const file of fs.readdirSync(path.join(res, "umm"))) {
  const imported = m.parseUmmMissionSet(fs.readFileSync(path.join(res, "umm", file), "utf8"), file);
  imported.source.importedAt = 0;
  fs.writeFileSync(path.join(outDir, "import-" + file.replace(/\.umm\.json$/, "") + ".json"), JSON.stringify(imported, null, 1) + "\n");
}

for (const scenario of scenarios) {
  if (only.length && !only.includes(scenario.name)) continue;
  const draft = buildDraft(scenario);
  const started = Date.now();
  let result;
  try {
    const route = m.generateReroute(draft, {
      now: scenario.now ?? NOW,
      seedOffset: scenario.seedOffset ?? 0,
      maxContinuousSearchBatches: scenario.maxContinuousSearchBatches ?? Number.POSITIVE_INFINITY,
    });
    const umm = m.buildUmmMissionSet(route, draft);
    result = { ok: true, id: route.id, metadata: route.metadata, portalOrder: route.portalOrder, summary: route.summary, bounds: route.bounds,
      missionTitles: route.missions.map((x) => x.title), ummTitleFormat: umm.titleFormat };
  } catch (error) {
    result = { ok: false, error: error.message };
  }
  const ms = Date.now() - started;
  fs.writeFileSync(path.join(outDir, "route-" + scenario.name + ".json"), JSON.stringify({ scenario, result }, null, 1) + "\n");
  console.log(scenario.name, ms + "ms", result.ok ? result.summary.distanceLabel + " fit " + result.summary.targetFitLabel : "ERROR " + result.error);
}
