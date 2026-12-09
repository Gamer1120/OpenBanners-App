// The website test's dense 40x30 grid (routeGenerator.test.js buildDenseDistanceDraft) as a UMM file.
import fs from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
const here = path.dirname(fileURLToPath(import.meta.url));
const missions = [];
let portalIndex = 0;
for (let rowIndex = 0; rowIndex < 40; rowIndex += 1) {
  for (let columnIndex = 0; columnIndex < 30; columnIndex += 1) {
    const missionIndex = Math.floor(portalIndex / 6);
    missions[missionIndex] ??= { missionTitle: "Imported Dense Mission " + (missionIndex + 1), portals: [] };
    missions[missionIndex].portals.push({
      guid: "dense-guid-" + portalIndex,
      title: "Dense Portal " + (portalIndex + 1),
      location: {
        latitude: 52.15 + rowIndex * 0.00055 + ((columnIndex + rowIndex) % 3) * 0.000012,
        longitude: 6.85 + columnIndex * 0.0008 + ((rowIndex + portalIndex) % 3) * 0.000012,
      },
      isStartPoint: portalIndex === 0,
    });
    portalIndex += 1;
  }
}
const set = { fileFormatVersion: 1, missionSetName: "Dense Distance Banner", missionSetDescription: "Dense import for long-distance reroute testing.", titleFormat: "T NN-M", plannedBannerLength: 6, missions };
fs.writeFileSync(path.resolve(here, "../../app/src/test/resources/rerouter/umm/dense-grid.umm.json"), JSON.stringify(set) + "\n");
